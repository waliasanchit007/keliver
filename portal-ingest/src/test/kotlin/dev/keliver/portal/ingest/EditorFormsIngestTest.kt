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
package dev.keliver.portal.ingest

import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.jetbrains.kotlin.psi.KtExpression

/**
 * MS4-29c, the forms the editor read as RawCode (found by MS4-31's output gate): a float range, lazy-list content, a scroll
 * state, `animateContentSize()` and an Int colour. Each: 0 RawCode on a screen that uses it, and an edit elsewhere on that
 * screen changes only the edited bytes (D14).
 */
class EditorFormsIngestTest {
  private fun expr(text: String): KtExpression = PsiEnv.factory.createExpression(text)

  private fun type(widget: String, param: String): String = ComposeIngest.catalog().widgets
    .first { it.guest.endsWith(".$widget") && it.param(param) != null }.param(param)!!.type!!

  /** [source] ingested with the product catalog; asserts 0 RawCode. */
  private fun ingest(source: String): Recognized {
    val rec = Recognizer.recognize("app/screens/S.kt", source) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    return rec
  }

  /** Sets [prop] of the first [widget] to [value], writes back, and returns the merged source. */
  private fun editText(source: String, rec: Recognized, widget: String, prop: String, value: PropValue): String {
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val node = widgets(rec.root).first { it.type.contains(".$widget#") }
    val edited = original.apply(DocOp.SetProp(node.handle, prop, value)).doc
    val outcome = WriteBack.attempt(source, edited, fileName = "S.kt", base = original)
    return (outcome as? WriteBack.Outcome.Merged)?.text ?: error("write-back did not merge: $outcome")
  }

  private fun header(vararg imports: String) = (
    listOf("package app.screens", "", "import androidx.compose.runtime.Composable") + imports.toList()
    ).joinToString("\n")

  // ── (1) ClosedFloatingPointRange<Float> ─────────────────────────────────────────────────────

  private val rangeScreen = header(
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.material3.ExperimentalMaterial3Api",
    "import dev.keliver.compose.material3.RangeSlider",
    "import dev.keliver.compose.material3.Slider",
    "import dev.keliver.compose.material3.Text",
  ) + """

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun S(b: SBindings) {
      Column {
        Text("Price")
        RangeSlider(
          value = 20f..60f,
          onValueChange = { b.moved() },
          valueRange = 0f..100f,
        )
        Slider(value = 0.5f, onValueChange = { b.moved() }, valueRange = -1f..1.5f, steps = 3)
      }
    }

    interface SBindings {
      fun moved()
    }
  """.trimIndent().let { "\n$it\n" }

  @Test fun aFloatRangeReadsAsItsWireAndSpellsBackAsTheSameSource() {
    val rangeType = type("RangeSlider", "value")
    for (text in listOf("0f..100f", "-1f..1.5f", "0.25f..0.75f", "20f..60f")) {
      val read = ComposeValues.read(expr(text), rangeType) as ComposeValues.Read.Ok
      assertEquals(text, ComposeValues.spell(rangeType, read.json).text, "spelled back")
    }
    assertEquals("[0,100]", (ComposeValues.read(expr("0f..100f"), rangeType) as ComposeValues.Read.Ok).json)
  }

  @Test fun anythingButFloatLiteralsAroundDotDotIsNotAFloatRange() {
    val rangeType = type("RangeSlider", "value")
    for (text in listOf("0..100", "lo..100f", "0f.rangeTo(1f)", "0f until 1f", "range", "0f..hi")) {
      assertTrue(ComposeValues.read(expr(text), rangeType) is ComposeValues.Read.No, text)
    }
  }

  @Test fun aScreenWithSlidersIngestsAtZeroRawCodeAndTheRangesAreValues() {
    val rec = ingest(rangeScreen)
    val range = widgets(rec.root).single { it.type.contains(".RangeSlider#") }
    assertEquals("[20,60]", (range.props.getValue("value") as PropValue.Lit).s)
    assertEquals("[0,100]", (range.props.getValue("valueRange") as PropValue.Lit).s)
    val slider = widgets(rec.root).single { it.type.contains(".Slider#") }
    assertEquals("[-1,1.5]", (slider.props.getValue("valueRange") as PropValue.Lit).s)
  }

  @Test fun editingARangeRespellsOnlyThatRange() {
    val rec = ingest(rangeScreen)
    val merged = editText(rangeScreen, rec, "RangeSlider", "valueRange", PropValue.Lit("c", s = "[10,90]"))
    assertEquals(rangeScreen.replace("valueRange = 0f..100f", "valueRange = 10f..90f"), merged)
    assertEquals(emptyList(), ingest(merged).rawReasons)
  }

  @Test fun editingATextBesideARangeLeavesTheRangesAlone() {
    val rec = ingest(rangeScreen)
    val merged = editText(rangeScreen, rec, "Text", "text", PropValue.Lit("s", s = "Budget"))
    assertEquals(rangeScreen.replace("Text(\"Price\")", "Text(\"Budget\")"), merged)
  }

  // ── (2) lazy-list content, (3) scroll states, (4) animateContentSize ────────────────────────

  private val listScreen = header(
    "import dev.keliver.compose.animation.animateContentSize",
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.layout.PaddingValues",
    "import dev.keliver.compose.foundation.layout.fillMaxSize",
    "import dev.keliver.compose.foundation.lazy.LazyColumn",
    "import dev.keliver.compose.foundation.lazy.LazyRow",
    "import dev.keliver.compose.foundation.lazy.items",
    "import dev.keliver.compose.foundation.lazy.itemsIndexed",
    "import dev.keliver.compose.foundation.lazy.rememberLazyListState",
    "import dev.keliver.compose.foundation.horizontalScroll",
    "import dev.keliver.compose.foundation.rememberScrollState",
    "import dev.keliver.compose.foundation.verticalScroll",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.Modifier",
    "import dev.keliver.compose.ui.unit.dp",
  ) + """

    @Composable
    fun S(b: SBindings) {
      Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).animateContentSize()) {
        Text("Inbox", Modifier.horizontalScroll(rememberScrollState(), enabled = false))
        LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(8.dp)) {
          item { Text("Header", Modifier.fillParentMaxWidth()) }
          items(b.messages, key = { it.title }) { m ->
            Text(m.title)
          }
          itemsIndexed(b.messages) { i, m ->
            Text(m.title)
          }
        }
        LazyRow {
          items(b.messages) { Text(it.title) }
        }
      }
    }

    interface SBindings {
      val messages: List<Message>
      fun moved()
    }

    data class Message(val title: String)
  """.trimIndent().let { "\n$it\n" }

  @Test fun aScreenWithLazyListsScrollsAndAnimateContentSizeIngestsAtZeroRawCode() {
    val rec = ingest(listScreen)
    val all = widgets(rec.root)
    val lazy = all.filter { it.type.startsWith("lazy:") }
    assertEquals(listOf("lazy:item", "lazy:items", "lazy:itemsIndexed", "lazy:items"), lazy.map { it.type })
    val items = lazy[1]
    assertEquals(PropValue.Lit("s", s = "b.messages"), items.props["items"])
    assertEquals(PropValue.Lit("s", s = "m"), items.props["item"])
    assertEquals(PropValue.Lit("s", s = "{ it.title }"), items.props["key"])
    assertEquals(PropValue.Lit("s", s = "it"), lazy[3].props["item"])
    // The scroll states and the lazy list's own state are code references; the items' Texts are bound to the item.
    val column = all.first { it.type.contains(".Column#") }
    val modifierValues = column.modifiers.values.filterIsInstance<PropValue.Lit>().mapNotNull { it.s }
    assertTrue(modifierValues.any { it == "{\"code\":\"rememberScrollState()\"}" }, modifierValues.toString())
    val list = all.first { it.type.contains(".LazyColumn#") }
    assertEquals(PropValue.Lit("c", s = "{\"code\":\"rememberLazyListState()\"}"), list.props["state"])
    assertEquals(PropValue.Bind("m.title"), lazy[1].children.filterIsInstance<DocNode.Widget>().single().props["text"])
    // `animateContentSize()` picked the one overload that takes no argument beyond the spec.
    assertTrue(column.modifiers.keys.any { it.contains("animateContentSize#") }, column.modifiers.keys.toString())
  }

  @Test fun editingATextInsideAnItemsBlockChangesOnlyThatText() {
    val rec = ingest(listScreen)
    val merged = editText(listScreen, rec, "Text", "text", PropValue.Lit("s", s = "Top"))
    assertEquals(listScreen.replace("Text(\"Inbox\"", "Text(\"Top\""), merged)
    // The Text in `item { }`:
    val header = widgets(rec.root).first { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Header" }
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val edited = original.apply(DocOp.SetProp(header.handle, "text", PropValue.Lit("s", s = "Welcome"))).doc
    val out = WriteBack.attempt(listScreen, edited, fileName = "S.kt", base = original)
    assertEquals(listScreen.replace("Text(\"Header\",", "Text(\"Welcome\","), (out as? WriteBack.Outcome.Merged)?.text ?: error("refused: $out"))
  }

  @Test fun editingTheListsOwnPropertyAndAnotherWidgetLeavesTheBlocksAlone() {
    val rec = ingest(listScreen)
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val list = widgets(rec.root).first { it.type.contains(".LazyColumn#") }
    val edited = original.apply(DocOp.SetProp(list.handle, "reverseLayout", PropValue.Lit("b", b = true))).doc
    val out = WriteBack.attempt(listScreen, edited, fileName = "S.kt", base = original)
    val merged = (out as? WriteBack.Outcome.Merged)?.text ?: error("refused: $out")
    assertEquals(listScreen.replace("contentPadding = PaddingValues(8.dp))", "contentPadding = PaddingValues(8.dp), reverseLayout = true)"), merged)
    assertEquals(emptyList(), ingest(merged).rawReasons)
  }

  @Test fun theItemsSourceStaysCodeAndAChangeToItIsRefusedWithAReason() {
    val rec = ingest(listScreen)
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val items = widgets(rec.root).first { it.type == "lazy:items" }
    val edited = original.apply(DocOp.SetProp(items.handle, "items", PropValue.Lit("s", s = "b.others"))).doc
    val out = WriteBack.attempt(listScreen, edited, fileName = "S.kt", base = original)
    assertTrue(out !is WriteBack.Outcome.Merged, out.toString())
  }

  @Test fun aStateFactoryReadsAsCodeAndSpellsBackVerbatim() {
    val scroll = "dev.keliver.compose.foundation.ScrollState"
    val read = ComposeValues.read(expr("rememberScrollState(initial = 120)"), scroll) as ComposeValues.Read.Ok
    assertEquals("rememberScrollState(initial = 120)", ComposeValues.spell(scroll, read.json).text)
    assertTrue(ComposeValues.read(expr("someOtherState"), scroll) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("rememberLazyListState()"), scroll) is ComposeValues.Read.No)
  }

  // ── (5) an Int colour ───────────────────────────────────────────────────────────────────────

  @Test fun anIntColourReadsAsItsArgbAndTheHexColourStillReads() {
    val colour = "dev.keliver.compose.ui.graphics.Color"
    fun json(t: String) = (ComposeValues.read(expr(t), colour) as ComposeValues.Read.Ok).json
    assertEquals(json("Color(0xFFFFFFFF)"), json("Color(-1)"))
    assertEquals(json("Color(0xFF000000)"), json("Color(-16777216)"))
    assertEquals(json("Color(0x00000001)"), json("Color(1)"))
    assertTrue(ComposeValues.read(expr("Color(4294967296)"), colour) is ComposeValues.Read.No)
    // Spelled back in the hex form the editor writes for every colour.
    assertEquals("Color(0xFFFFFFFF)", ComposeValues.spell(colour, json("Color(-1)")).text)
  }
}
