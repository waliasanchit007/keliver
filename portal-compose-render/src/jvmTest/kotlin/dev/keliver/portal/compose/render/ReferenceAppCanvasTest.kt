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
@file:OptIn(ExperimentalRecipeExpansions::class)

package dev.keliver.portal.compose.render

import androidx.compose.runtime.Composable
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.PropValue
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
 * **What is NOT equal: the app's own widget.** The app's `StyledText` is an app component, and the editor draws it as
 * `canvasComponentOf` does (portal-editor `EditorComponents.kt`): the registry's component from the app's own
 * `components/.../legacy/recipes/StyledText.kt` read by the relay's path (`Recognizer.recognizeComponent`; mirrored in
 * [editorComponent], because `canvasComponentOf` is internal to the editor's wasm source set), expanded from `RecipeExpansions`
 * only because the file IS the known recipe (package, parameter types, fingerprint). The editor then draws an expanded Material 3
 * `Text` carrying the call's text, size and weight (U83). The device sends the app's own widget (`GenStyledText1`: the text, size,
 * weight and eleven more properties). What is left of U83 and of this row: the canvas does not draw the app's own widget, only
 * an expanded `Text` standing for it, so the comparison is of the canvas with the recipe's body as a table says it, not with the
 * device's widget; the general route (hosting the app's component group in the editor) is U83's follow-up.
 *
 * The compiled side cannot send `GenStyledText1` here (the app's widget is not in this module's protocol), so
 * [dev.keliver.legacy.recipes.StyledText] composes the recipe's `Text` for the app's arguments (text, size, bold) with the guest's
 * own stubs. Every `StyledText` call's text, size and weight are checked to be in the canvas's wire (the source's own calls), and
 * everything else on the screens (every other widget, property, child, modifier and event, in order) is compared exactly. The
 * table against the recipe's body, run, is [RecipeExpansionBodyTest]; the table against the recipe file, [RecipeFingerprintTest].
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
    val recipe = if (body == null) RecipeExpansions.resolve(spec.name, spec.packageName, spec.paramTypes, spec.fingerprint, spec.diagnostic) else null
    TestComponent(
      name = spec.name,
      body = body,
      params = spec.paramTypes.keys.filterTo(LinkedHashSet()) { it !in events && it !in slots && it != "modifier" },
      events = events,
      defaults = spec.defaults,
      slots = slots,
      reason = (recipe?.reason ?: spec.diagnostic) ?: "its definition is not read from Compose code",
      expand = recipe?.expand,
    )
  }

  private fun compiled(state: State, inventory: InventoryState): String {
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

  /** What the editor draws for StyledText: the table's expansion (the body is the host's Compose code, which the ingest does not read). */
  @Test fun theEditorExpandsTheAppsStyledTextFromTheTable() {
    assertEquals(null, editorComponent.body, "StyledText's body is read by the ingest: the table is no longer needed; rewrite")
    assertTrue(editorComponent.expand != null, "the app's StyledText is the known recipe: its fingerprint, package and parameter types match the table")
  }

  /** What the call sites say: each `StyledText` in the screen's tree as (text key, size, bold). The text key is a binding's name or the literal. */
  private class Call(val text: PropValue, val size: Int, val bold: Boolean)

  private fun calls(n: DocNode, out: MutableList<Call> = mutableListOf()): List<Call> {
    if (n is DocNode.Widget) {
      if (n.type == "StyledText") {
        val size = (n.props["fontSize"] as? PropValue.Lit)?.i ?: 14
        out += Call(n.props.getValue("text"), size, (n.props["bold"] as? PropValue.Lit)?.b ?: false)
      }
      n.children.forEach { calls(it, out) }
    }
    return out
  }

  @Test fun theCanvasSendsWhatTheCompiledScreenSendsInEachNamedState() {
    val report = StringBuilder()
    val unequal = mutableListOf<String>()
    for (state in states) {
      val inventory = InventoryState().also(state.reach)
      val data = previewData(state, inventory)
      val drawn = canvas(state.screen, source(state.screen), data)
      // The canvas reports nothing: every StyledText is expanded, nothing is a placeholder.
      assertEquals(emptyList(), drawn.problems, "${state.name}: the canvas reported what it did not draw")
      assertEquals(emptyList(), drawn.rawCode, "${state.name}: RawCode")
      val expected = compiled(state, inventory)
      if (drawn.wire != expected) {
        unequal += state.name
        File("build/reference-app-canvas-diff").apply { mkdirs() }.let {
          File(it, "${state.name}.compiled.json").writeText(expected.replace("},{", "},\n{"))
          File(it, "${state.name}.canvas.json").writeText(drawn.wire.replace("},{", "},\n{"))
        }
      }
      // Every StyledText call's text, size and weight are in the canvas's wire (the calls the source makes: its literal title, and
      // the bindings this state shows).
      val shown = if (state.screen == "inventory") {
        listOf("summary") + (if (data["isEmpty"] == true) listOf("emptyMessage") else emptyList())
      } else {
        listOf("name", "details", "quantityLabel", "historyLabel") + (if (data["isLowStock"] == true) listOf("lowStockWarning") else emptyList())
      }
      val drawnCalls = calls(Recognizer.recognize("${state.screen}.kt", source(state.screen))!!.root).filter {
        val t = it.text
        t is PropValue.Lit || (t is PropValue.Bind && t.field in shown)
      }
      for (call in drawnCalls) {
        val t = call.text
        val text = if (t is PropValue.Lit) t.s!! else data[(t as PropValue.Bind).field] as String
        val node = textNodeJson(drawn.wire, text)
        assertTrue(node != null, "${state.name}: StyledText's text `$text` is in the canvas's wire")
        // Text's properties on the wire: tag 5 is fontSize and tag 7 fontWeight (the generated catalog's tags, `Text#7`'s properties).
        assertTrue("\"tag\":5,\"value\":\"${call.size}sp\"" in node!!, "${state.name}: `$text` is drawn at ${call.size}sp: $node")
        assertTrue("\"tag\":7,\"value\":${if (call.bold) 700 else 400}}" in node, "${state.name}: `$text` is drawn ${if (call.bold) "bold" else "regular"}: $node")
      }
      val styledTexts = drawnCalls.size
      // Texts that are not StyledText's (the inventory's rows) are in the canvas's wire.
      if (state.screen == "inventory") {
        for (row in data["items"] as List<*>) assertTrue((row as Map<*, *>)["name"] as String in drawn.wire, "${state.name}: the row's name is in the wire")
      }
      report.append("${state.name}\t${if (drawn.wire == expected) "equal" else "UNEQUAL"}\tStyledText calls expanded: $styledTexts (device: GenStyledText1 each)\n")
    }
    File("build/reference-app-canvas.tsv").apply { parentFile.mkdirs() }.writeText(report.toString())
    assertEquals(emptyList(), unequal, "the named states whose canvas wire differs from the compiled screen's")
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
    // A changed StyledText text or size is seen now: the canvas carries them.
    assertNotEquals(
      expected.getValue("inventory-list"),
      canvas("inventory", source("inventory").replace("\"Inventory\"", "\"Inventorx\""), data.getValue("inventory-list")).wire,
      "a changed StyledText text fails the comparison",
    )
    assertNotEquals(
      expected.getValue("inventory-list"),
      canvas("inventory", source("inventory").replace("fontSize = 28", "fontSize = 29"), data.getValue("inventory-list")).wire,
      "a changed StyledText size fails the comparison",
    )
    // And the unchanged source passes the same comparison (the controls are not failing for another reason).
    val state = states.first()
    assertEquals(expected.getValue(state.name), canvas(state.screen, source(state.screen), data.getValue(state.name)).wire)
  }

  /**
   * The wire's property events of the widget whose property has the string value [text] (the first such event's widget), joined,
   * or null when no property has it. The wire is a stream of `{"type":"property","id":..,"widget":W,"tag":T,"value":V}` events.
   */
  private fun textNodeJson(wire: String, text: String): String? {
    val quoted = text.replace("\\", "\\\\").replace("\"", "\\\"")
    val at = wire.indexOf("\"value\":\"$quoted\"").takeIf { it >= 0 } ?: return null
    val widget = Regex("\"widget\":(\\d+)").findAll(wire.substring(0, at)).last().groupValues[1]
    return Regex("\\{\"type\":\"property\"[^{}]*\"widget\":$widget,[^{}]*\\}").findAll(wire).joinToString("\n") { it.value }
  }

  private companion object {
    /**
     * Per state, exact: the canvas's wire equals the compiled screen's, and how many `StyledText` calls it expanded (the title, the
     * summary, the empty message; an item's name, details, quantity, the low-stock warning when low, the history), where the device
     * sends `GenStyledText1` (the part not compared: U83). Re-record from build/reference-app-canvas.tsv when a screen or a state changes.
     */
    val EXPECTED_REPORT = listOf(
      "inventory-list" to 2,
      "inventory-search" to 2,
      "inventory-empty" to 3,
      "item-espresso" to 4,
      "item-adjusted" to 4,
      "item-low-stock" to 5,
      "item-floor" to 5,
    ).joinToString("") { (name, n) -> "$name\tequal\tStyledText calls expanded: $n (device: GenStyledText1 each)\n" }
  }
}
