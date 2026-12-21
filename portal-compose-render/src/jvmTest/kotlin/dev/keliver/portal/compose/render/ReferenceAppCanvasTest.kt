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
import dev.keliver.legacy.recipes.styledTextSendsSizeAndWeight
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.Handle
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
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-33 (U41): the web canvas's protocol equality for the reference app's seven named states
 * (`ReferenceAppGoldenAndroidTest`'s list; the app's own `InventoryState` reaches each one).
 *
 * The screen source (`reference/inventory/app-0.5/.../screens/inventory.kt`, `item.kt`) is ingested as the portal ingests it
 * (a screen, `asComponent = false`), with no RawCode, and drawn by [ComposeCanvas] with the state's values as its preview data
 * (what the app's own presenter answers for each binding: a Repeat's rows are maps). The wire that sends (widgets, properties,
 * children, modifiers, as [CanvasCorpusTest] compares it: the protocol's JSON, string for string) must equal the wire the
 * COMPILED screen sends as a guest, calling the same presenter.
 *
 * The one difference by design: the app's own `StyledText` is a host widget of the app's group (an app component with its
 * own tag; its guest function is not on this module's classpath), so BOTH sides draw it through a stand-in that is core
 * `Text` ([dev.keliver.legacy.recipes.StyledText], as the Android golden's). The canvas expands the component to a `Text` of
 * the instance's `text`: the component's size and weight map an `Int` to `sp` and a `Boolean` to a weight, values the
 * preview data cannot hold (a bound Compose value is not drawn). So the compiled stand-in is composed twice, with and
 * without its size and weight; the canvas must equal the second, and the first must differ from the second by exactly
 * those two properties of each `StyledText` (a list, [exactDifference], not a pattern).
 *
 * A browser run would add: the editor's wasm build of the same canvas (the JVM draws it through the same common code),
 * the host's pixels and the editor's selection hooks. It would not add protocol equality: that is this test's.
 */
class ReferenceAppCanvasTest {
  private val screens = File(System.getProperty("dev.keliver.portal.referenceApp.screens"))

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

  private fun compiled(state: State, sendsSizeAndWeight: Boolean): String {
    val inventory = InventoryState().also(state.reach)
    styledTextSendsSizeAndWeight = sendsSizeAndWeight
    try {
      return wire { if (state.screen == "inventory") InventoryScreen(InventoryPresenter(inventory)) else ItemScreen(ItemPresenter(inventory)) }
    } finally {
      styledTextSendsSizeAndWeight = true
    }
  }

  /** What the app's presenter answers for each binding the screen reads, as the editor's preview data holds it. */
  private fun previewData(state: State): Map<String, Any?> {
    val inventory = InventoryState().also(state.reach)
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

  /** The app's `StyledText`: a `Text` of the instance's `text` (the size and weight are not drawn: see the class comment). */
  private val styledText = TestComponent(
    name = "StyledText",
    body = DocNode.Widget(Handle(-1), "dev.keliver.compose.material3.Text#7", mapOf("text" to PropValue.Bind("text")), emptyMap(), emptyList()),
    params = setOf("text", "fontSize", "bold"),
    defaults = mapOf("bold" to false),
  )

  private class Drawn(val wire: String, val problems: List<String>, val rawCode: List<String>)

  private fun canvas(screen: String, text: String, data: Map<String, Any?>): Drawn {
    val rec = Recognizer.recognize("$screen.kt", text) ?: error("$screen.kt did not read as a screen")
    val problems = mutableListOf<String>()
    val env = testEnv(bind = { data[it] }, problem = { problems += it }, component = { if (it == "StyledText") styledText else null })
    return Drawn(wire { ComposeCanvas(rec.root, env) }, problems, rec.rawReasons)
  }

  @Test fun theScreensReadWithNoRawCode() {
    for (screen in listOf("inventory", "item")) {
      val rec = Recognizer.recognize("$screen.kt", source(screen)) ?: error("$screen.kt did not read as a screen")
      assertEquals(emptyList(), rec.rawReasons, "$screen.kt: RawCode in the app's screen")
    }
  }

  @Test fun theCanvasSendsWhatTheCompiledScreenSendsInEachNamedState() {
    val report = StringBuilder()
    val unequal = mutableListOf<String>()
    for (state in states) {
      val drawn = canvas(state.screen, source(state.screen), previewData(state))
      assertEquals(emptyList(), drawn.problems, "${state.name}: the canvas reported what it did not draw")
      assertEquals(emptyList(), drawn.rawCode, "${state.name}: RawCode")
      // Not equal because both are empty: the state's own texts are in the wire (the rows' names, the quantity line).
      val shown = if (state.screen == "inventory") {
        (previewData(state)["items"] as List<*>).map { (it as Map<*, *>)["name"] as String } + (previewData(state)["summary"] as String)
      } else {
        listOf(previewData(state)["quantityLabel"] as String)
      }
      for (text in shown) assertTrue(text.replace("\"", "\\\"") in drawn.wire, "${state.name}: the canvas's wire carries `$text`")
      val withSize = compiled(state, true)
      val withoutSize = compiled(state, false)
      val difference = exactDifference(withSize, withoutSize)
      if (drawn.wire != withoutSize) {
        unequal += state.name
        File("build/reference-app-canvas-diff").apply { mkdirs() }.let {
          File(it, "${state.name}.compiled.json").writeText(withoutSize.replace("},{", "},\n{"))
          File(it, "${state.name}.canvas.json").writeText(drawn.wire.replace("},{", "},\n{"))
        }
      }
      report.append("${state.name}\t${if (drawn.wire == withoutSize) "equal" else "UNEQUAL"}\tStyledText size and weight: $difference\n")
    }
    File("build/reference-app-canvas.tsv").apply { parentFile.mkdirs() }.writeText(report.toString())
    assertEquals(emptyList(), unequal, "the named states whose canvas wire differs from the compiled screen's")
    assertEquals(EXPECTED_REPORT, report.toString(), "each state's named difference (the exact list)")
  }

  /** The control: one changed property in the source (a literal, a spacer's height, a button's label) must fail the comparison. */
  @Test fun oneChangedPropertyInTheSourceFailsTheComparison() {
    val changes = listOf(
      Triple("inventory-list", "inventory", "\"Inventory\"" to "\"Inventorx\""),
      Triple("inventory-list", "inventory", "height(8.dp)" to "height(9.dp)"),
      Triple("inventory-empty", "inventory", "\"Clear search\"" to "\"Clear searcx\""),
      Triple("item-espresso", "item", "height(12.dp)" to "height(13.dp)"),
      Triple("item-low-stock", "item", "\"Receive 10\"" to "\"Receive 11\""),
    )
    for ((name, screen, change) in changes) {
      val state = states.single { it.name == name }
      val original = source(screen)
      assertTrue(change.first in original, "the control's target ${change.first} is in $screen.kt")
      val changed = canvas(screen, original.replace(change.first, change.second), previewData(state))
      assertNotEquals(compiled(state, false), changed.wire, "$name: `${change.first}` -> `${change.second}` must fail the comparison")
    }
    // And the unchanged source passes the same comparison (the controls are not failing for another reason).
    val state = states.first()
    assertEquals(compiled(state, false), canvas(state.screen, source(state.screen), previewData(state)).wire)
  }

  /**
   * How the compiled stand-in's wire with its size and weight differs from the one without: the changes only the first has,
   * which must be property changes, two per `StyledText` (its size and its weight), and none the second has alone.
   * Returned as the count of such changes, per widget kind.
   */
  private fun exactDifference(with: String, without: String): String {
    val a = Json.parseToJsonElement(with).jsonArray
    val b = Json.parseToJsonElement(without).jsonArray
    assertEquals(b.size, a.size, "the two stand-ins send the same number of changes")
    val differing = a.indices.filter { a[it] != b[it] }.map { a[it].jsonObject to b[it].jsonObject }
    for ((x, y) in differing) {
      assertEquals("property", x["type"]?.jsonPrimitive?.content, "only property changes differ: $x")
      assertEquals(x.filterKeys { it != "value" }, y.filterKeys { it != "value" }, "only a property's value differs: $x / $y")
      assertTrue(x["tag"]?.jsonPrimitive?.content in setOf(TEXT_FONT_SIZE, TEXT_FONT_WEIGHT), "only Text's size and weight differ: $x")
      // Without them the stand-in sends the default (an unspecified size, no weight).
      assertTrue(y["value"]?.jsonPrimitive?.content.let { it == null || it == "u" }, "the second stand-in sends Text's defaults: $y")
    }
    val perWidget = differing.groupBy { it.first["id"].toString() }
    assertTrue(perWidget.values.all { group -> group.mapNotNull { it.first["tag"]?.jsonPrimitive?.content }.sorted() == listOf(TEXT_FONT_SIZE, TEXT_FONT_WEIGHT) }, "exactly the size and the weight of each StyledText: $perWidget")
    return "${perWidget.size} StyledText x (Text fontSize tag $TEXT_FONT_SIZE, fontWeight tag $TEXT_FONT_WEIGHT)"
  }

  private companion object {
    /** Core's `Text`: property tags 5 (fontSize) and 7 (fontWeight) (the schema's; a tag is a protocol constant). */
    const val TEXT_FONT_SIZE = "5"
    const val TEXT_FONT_WEIGHT = "7"

    /**
     * The one named difference per state, exact: the number of `StyledText` instances drawn (the title, the summary, the empty
     * message; an item's name, details, quantity, the low-stock warning when low, the history), whose size and weight only the
     * stand-in on the compiled side sends. Re-record from build/reference-app-canvas.tsv when a screen or a state changes.
     */
    val EXPECTED_REPORT = listOf(
      "inventory-list" to 2,
      "inventory-search" to 2,
      "inventory-empty" to 3,
      "item-espresso" to 4,
      "item-adjusted" to 4,
      "item-low-stock" to 5,
      "item-floor" to 5,
    ).joinToString("") { (name, n) -> "$name\tequal\tStyledText size and weight: $n StyledText x (Text fontSize tag $TEXT_FONT_SIZE, fontWeight tag $TEXT_FONT_WEIGHT)\n" }
  }
}
