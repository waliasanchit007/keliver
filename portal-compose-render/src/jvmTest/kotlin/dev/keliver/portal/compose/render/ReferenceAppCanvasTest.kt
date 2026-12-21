/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package dev.keliver.portal.compose.render

import androidx.compose.runtime.Composable
import dev.keliver.legacy.recipes.styledTextPlaceholderReason
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.ingest.Recognizer
import inventory.logic.InventoryPresenter
import inventory.logic.InventoryState
import inventory.logic.ItemPresenter
import inventory.screens.InventoryScreen
import inventory.screens.ItemScreen
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * MS4-33 (U41): the web canvas's protocol equality for the reference app's seven named states
 * (`ReferenceAppGoldenAndroidTest`'s list; the app's own `InventoryState` reaches each one).
 *
 * The screen source (`reference/inventory/app-0.5/.../screens/inventory.kt`, `item.kt`) is ingested as the portal ingests it
 * (a screen, `asComponent = false`), with no RawCode, and drawn by [ComposeCanvas] with the state's values as its preview data
 * (what the app's own presenter answers for each binding: a Repeat's rows are maps). The wire it sends (widgets, properties,
 * children, modifiers, as [CanvasCorpusTest] compares it: the protocol's JSON, string for string) is compared with the wire the
 * COMPILED screen sends as a guest, calling the same presenter.
 *
 * **A state is "equal except its StyledText nodes", never "equal".** The app's `StyledText` is an app component, and the editor
 * draws it as `canvasComponentOf` does (portal-editor `EditorComponents.kt`): the registry's component from the app's own
 * `components/.../legacy/recipes/StyledText.kt` read by the relay's path (`Recognizer.recognizeComponent`, the body kept when it
 * is transparent and Compose-shaped; mirrored in [editorComponent], because `canvasComponentOf` is internal to the editor's wasm
 * source set). Its body has a `val` and `when` expressions the ingest does not read, so the component is opaque and the editor
 * draws a PLACEHOLDER (decision 8): a tinted box reading "▢ StyledText: <why>". The device sends the app's own widget
 * (`GenStyledText1`: the text, size, weight and eleven more properties). So in every state each `StyledText` call, the title, the
 * summary, the item's name and details and its quantity, is a placeholder in the editor that shows NONE of its text, size or
 * weight; the author of the reference app sees these boxes in the portal. That is the named difference, held to an exact list
 * ([EXPECTED_REPORT]: how many nodes per state), and it is checked from the canvas's wire: the placeholders are counted in it and
 * none of the calls' texts is in it (so the day the editor draws the body, this fails and the row is rewritten).
 *
 * The compiled side cannot send `GenStyledText1` here (the app's widget is not in this module's protocol), so
 * [dev.keliver.legacy.recipes.StyledText] composes the placeholder's shape with the guest's own stubs. Everything else on the
 * screens (every other widget, property, child, modifier and event, in order) is compared exactly, and the state's own texts that
 * are not StyledText (the inventory's rows) are checked to be in the canvas's wire.
 *
 * A browser run would add: the editor's wasm build of the same canvas (the JVM draws it through the same common code), the
 * relay's own component registry (here its path is mirrored), the host's pixels and the editor's selection hooks. It would not
 * add protocol equality: that is this test's.
 */
class ReferenceAppCanvasTest {
  private val screens = File(System.getProperty("dev.keliver.portal.referenceApp.screens"))
  private val components = File(System.getProperty("dev.keliver.portal.referenceApp.components"))

  private class State(val name: String, val screen: String, val reach: (InventoryState) -> Unit)

  /** The seven named states, as `ReferenceAppGoldenAndroidTest` reaches them (E1-E10 of the app's EXPECTATIONS.md). */
  private val states = listOf(
    State("inventory-list", "inventory") { },
    State("inventory-search", "inventory") { it.search("bean") },
    State("inventory-empty", "inventory") { it.search("zzz") },
    State("item-espresso", "item") { it.open("bean-dark") },
    State("item-adjusted", "item") {
      it.open("bean-dark")
      repeat(3) { _ -> it.adjust(+1) }
    },
    State("item-low-stock", "item") { it.open("bean-light") },
    State("item-floor", "item") {
      it.open("bean-light")
      repeat(5) { _ -> it.adjust(-1) }
    },
  )

  private fun source(screen: String): String = File(screens, "$screen.kt").readText()

  private fun wire(content: @Composable () -> Unit): String {
    val g = GuestWire(content)
    return try {
      g.take()
    } finally {
      g.cancel()
    }
  }

  /** The app's own `StyledText` as the editor's registry holds it (the relay's `rebuild`, then `canvasComponentOf`). */
  private val editorComponent: TestComponent by lazy {
    val file = File(components, "StyledText.kt")
    val rc = Recognizer.recognizeComponent("StyledText.kt", file.readText()) ?: error("StyledText.kt did not read as a component")
    val spec = rc.spec

    // The relay keeps the body only when the component is transparent and Compose-shaped (ComponentRegistryState.rebuild).
    fun composeShaped(n: DocNode): Boolean = n is DocNode.Widget && ('#' in n.type || n.children.any(::composeShaped))
    val body = rc.root?.takeIf { spec.transparent && composeShaped(it) }
    val events = spec.events.mapTo(HashSet()) { it.name }
    val slots = spec.slots.mapTo(LinkedHashSet()) { it.name }
    TestComponent(
      name = spec.name,
      body = body,
      params = spec.paramTypes.keys.filterTo(LinkedHashSet()) { it !in events && it !in slots && it != "modifier" },
      events = events,
      defaults = spec.defaults,
      slots = slots,
      reason = spec.diagnostic ?: "its definition is not read from Compose code",
    )
  }

  private fun compiled(state: State, inventory: InventoryState): String {
    styledTextPlaceholderReason = editorComponent.reason!!
    return wire { if (state.screen == "inventory") InventoryScreen(InventoryPresenter(inventory)) else ItemScreen(ItemPresenter(inventory)) }
  }

  /** What the app's presenter answers for each binding the screen reads, as the editor's preview data holds it. */
  private fun previewData(state: State, inventory: InventoryState): Map<String, Any?> {
    val data = mutableMapOf<String, Any?>()
    val g = GuestWire {
      if (state.screen == "inventory") {
        val b = InventoryPresenter(inventory)
        data["query"] = b.query
        data["summary"] = b.summary
        data["isEmpty"] = b.isEmpty
        data["emptyMessage"] = b.emptyMessage
        data["items"] = b.items.map { mapOf("id" to it.id, "name" to it.name, "stockLine" to it.stockLine) }
      } else {
        val b = ItemPresenter(inventory)
        data["name"] = b.name
        data["details"] = b.details
        data["quantityLabel"] = b.quantityLabel
        data["isLowStock"] = b.isLowStock
        data["lowStockWarning"] = b.lowStockWarning
        data["historyLabel"] = b.historyLabel
      }
    }
    g.take()
    g.cancel()
    return data
  }

  private class Drawn(val wire: String, val problems: List<String>, val rawCode: List<String>)

  private fun canvas(screen: String, text: String, data: Map<String, Any?>): Drawn {
    val rec = Recognizer.recognize("$screen.kt", text) ?: error("$screen.kt did not read as a screen")
    val problems = mutableListOf<String>()
    val env = testEnv(bind = { data[it] }, problem = { problems += it }, component = { if (it == "StyledText") editorComponent else null })
    return Drawn(wire { ComposeCanvas(rec.root, env) }, problems, rec.rawReasons)
  }

  @Test fun theScreensReadWithNoRawCode() {
    for (screen in listOf("inventory", "item")) {
      val rec = Recognizer.recognize("$screen.kt", source(screen)) ?: error("$screen.kt did not read as a screen")
      assertEquals(emptyList(), rec.rawReasons, "$screen.kt: RawCode in the app's screen")
    }
  }

  /** What the editor draws for StyledText today: a placeholder (the component's body is not read), and why. */
  @Test fun theEditorDrawsTheAppsStyledTextAsAPlaceholder() {
    assertEquals(null, editorComponent.body, "StyledText's body is read by the ingest: the editor now expands it; rewrite the named difference")
    assertTrue(editorComponent.reason!!.isNotBlank())
    File("build/reference-app-canvas-reason.txt").apply { parentFile.mkdirs() }.writeText(editorComponent.reason!! + "\n")
  }

  @Test fun theCanvasSendsWhatTheCompiledScreenSendsInEachNamedStateExceptStyledText() {
    val report = StringBuilder()
    val unequal = mutableListOf<String>()
    for (state in states) {
      val inventory = InventoryState().also(state.reach)
      val data = previewData(state, inventory)
      val drawn = canvas(state.screen, source(state.screen), data)
      // The one problem the canvas reports: each StyledText is an app component drawn as a placeholder. Nothing else is not drawn.
      assertTrue(drawn.problems.all { it.startsWith("StyledText is an app component drawn as a placeholder") }, "${state.name}: the canvas reported what it did not draw: ${drawn.problems}")
      assertEquals(emptyList(), drawn.rawCode, "${state.name}: RawCode")
      val expected = compiled(state, inventory)
      if (drawn.wire != expected) {
        unequal += state.name
        File("build/reference-app-canvas-diff").apply { mkdirs() }.let {
          File(it, "${state.name}.compiled.json").writeText(expected.replace("},{", "},\n{"))
          File(it, "${state.name}.canvas.json").writeText(drawn.wire.replace("},{", "},\n{"))
        }
      }
      // The named difference, from the canvas's wire: how many StyledText placeholders it sends, and that none of their texts is in it.
      val placeholders = Regex(Regex.escape("▢ StyledText:")).findAll(drawn.wire).count()
      val styledTexts = if (state.screen == "inventory") {
        listOf("summary") + (if (data["isEmpty"] == true) listOf("emptyMessage") else emptyList())
      } else {
        listOf("name", "details", "quantityLabel", "historyLabel") + (if (data["isLowStock"] == true) listOf("lowStockWarning") else emptyList())
      }
      for (field in styledTexts) assertTrue((data[field] as String).replace("\"", "\\\"") !in drawn.wire, "${state.name}: the editor's wire shows StyledText's `$field`: it expands the component now")
      // Texts that are not StyledText's (the inventory's rows) are in the canvas's wire.
      if (state.screen == "inventory") {
        for (row in data["items"] as List<*>) assertTrue((row as Map<*, *>)["name"] as String in drawn.wire, "${state.name}: the row's name is in the wire")
      }
      report.append("${state.name}\t${if (drawn.wire == expected) "equal except StyledText" else "UNEQUAL"}\tStyledText placeholders: $placeholders (device: GenStyledText1 each)\n")
    }
    File("build/reference-app-canvas.tsv").apply { parentFile.mkdirs() }.writeText(report.toString())
    assertEquals(emptyList(), unequal, "the named states whose canvas wire differs from the compiled screen's beyond the StyledText placeholders")
    assertEquals(EXPECTED_REPORT, report.toString(), "each state's named difference (the exact list)")
  }

  /** The control: one changed property in the source (a value, or the screen's structure) must fail the comparison. */
  @Test fun oneChangedPropertyInTheSourceFailsTheComparison() {
    val changes = listOf(
      Triple("inventory-list", "inventory", "\"Search by name or SKU\"" to "\"Search by name or SKX\""),
      Triple("inventory-list", "inventory", "height(8.dp)" to "height(9.dp)"),
      Triple("inventory-empty", "inventory", "\"Clear search\"" to "\"Clear searcx\""),
      Triple("item-espresso", "item", "height(12.dp)" to "height(13.dp)"),
      Triple("item-low-stock", "item", "\"Receive 10\"" to "\"Receive 11\""),
      // Structure: a widget removed (the Spacer), a modifier removed (`.clickable`), a child removed (the trailing icon).
      Triple("inventory-list", "inventory", "    Spacer(modifier = Modifier.height(8.dp))\n" to ""),
      Triple("inventory-list", "inventory", "Modifier.clickable { b.open(item.id) }.fillMaxWidth()" to "Modifier.fillMaxWidth()"),
      Triple("inventory-list", "inventory", ", trailingContent = { Icon(imageVector = Icons.Filled.KeyboardArrowRight, contentDescription = \"KeyboardArrowRight\") }" to ""),
    )
    val data = mutableMapOf<String, Map<String, Any?>>()
    val expected = mutableMapOf<String, String>()
    for (state in states) {
      val inventory = InventoryState().also(state.reach)
      data[state.name] = previewData(state, inventory)
      expected[state.name] = compiled(state, inventory)
    }
    for ((name, screen, change) in changes) {
      val state = states.single { it.name == name }
      val original = source(screen)
      assertTrue(change.first in original, "the control's target ${change.first} is in $screen.kt")
      val changed = canvas(screen, original.replace(change.first, change.second), data.getValue(name))
      assertNotEquals(expected.getValue(name), changed.wire, "$name: `${change.first}` -> `${change.second}` must fail the comparison")
    }
    // The blind spot, named: a changed StyledText argument is NOT seen (the editor's placeholder carries none of them).
    val blind = canvas("inventory", source("inventory").replace("\"Inventory\"", "\"Inventorx\"").replace("fontSize = 28", "fontSize = 29"), data.getValue("inventory-list"))
    assertEquals(expected.getValue("inventory-list"), blind.wire, "a changed StyledText text or size is invisible to the comparison, as to the editor")
    // And the unchanged source passes the same comparison (the controls are not failing for another reason).
    val state = states.first()
    assertEquals(expected.getValue(state.name), canvas(state.screen, source(state.screen), data.getValue(state.name)).wire)
  }

  private companion object {
    /**
     * The one named difference per state, exact: every `StyledText` call is a placeholder in the editor (the title, the summary,
     * the empty message; an item's name, details, quantity, the low-stock warning when low, the history), where the device sends
     * `GenStyledText1`. Re-record from build/reference-app-canvas.tsv when a screen or a state changes.
     */
    val EXPECTED_REPORT = listOf(
      "inventory-list" to 2,
      "inventory-search" to 2,
      "inventory-empty" to 3,
      "item-espresso" to 4,
      "item-adjusted" to 4,
      "item-low-stock" to 5,
      "item-floor" to 5,
    ).joinToString("") { (name, n) -> "$name\tequal except StyledText\tStyledText placeholders: $n (device: GenStyledText1 each)\n" }
  }
}
