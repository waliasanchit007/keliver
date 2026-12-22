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

import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * NF5 B4c: what the editor does with `Row(Modifier.clickable { … }.revealsPrepared(OrderKind)) { … }`. `revealsPrepared` is
 * keliver-nav's marker. The editor reads it as ONE element of the modifier chain, kept in its place, its argument kept as written
 * (a bare name); every other element stays editable. An argument that is not a name, or a second marker, stays RawCode with a reason.
 */
class RevealsPreparedIngestTest {
  private fun source(body: String, extraImports: List<String> = emptyList()): String = (
    listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.foundation.clickable",
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.foundation.layout.Row",
      "import dev.keliver.compose.foundation.layout.padding",
      "import dev.keliver.compose.foundation.lazy.LazyColumn",
      "import dev.keliver.compose.foundation.lazy.items",
      "import dev.keliver.compose.material3.Card",
      "import dev.keliver.compose.material3.Text",
      "import dev.keliver.compose.ui.Modifier",
      "import dev.keliver.compose.ui.unit.dp",
      "import dev.keliver.nav.core.revealsPrepared",
    ) + extraImports.map { "import $it" } + listOf("", "@Composable", "fun S(b: SBindings) {") +
      body.trimIndent().lines().map { "  $it" } +
      listOf("}", "", "interface SBindings {", "  fun open()", "}")
    ).joinToString("\n") + "\n"

  private fun read(source: String) = assertNotNull(Recognizer.recognize("app/screens/S.kt", source))

  private fun docOf(rec: Recognized) = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)

  private fun row(rec: Recognized) = widgets(rec.root).first { it.type.contains(".Row#") }

  private fun merge(src: String, edited: UiDocument, base: UiDocument): String =
    when (val o = WriteBack.attempt(src, edited, fileName = "S.kt", base = base)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("not surgical: ${o.reason}")
    }

  /** The Text [from] edited to [to] through the document, written back; the exact text the edit must produce. */
  private fun editText(src: String, from: String, to: String): String {
    val rec = read(src)
    val original = docOf(rec)
    val text = widgets(rec.root).first { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == from }
    val edited = original.apply(DocOp.SetProp(text.handle, "text", PropValue.Lit("s", s = to))).doc
    return merge(src, edited, original)
  }

  /** The row's padding set to [dp] through the document, written back. */
  private fun editPadding(src: String, dp: String): String {
    val rec = read(src)
    val original = docOf(rec)
    val r = row(rec)
    val key = r.modifiers.keys.first { it.contains("padding#") && it.endsWith(".all") }
    return merge(src, original.apply(DocOp.SetModifier(r.handle, key, PropValue.Lit("c", s = dp))).doc, original)
  }

  private val marked = source("Row(Modifier.clickable { b.open() }.revealsPrepared(OrderKind)) { Text(\"row\") }")

  @Test fun aRowWithClickableBeforeTheMarkerIsReadWithNoRawCodeAndTheMarkerIsAnElement() {
    val rec = read(marked)
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val r = row(rec)
    assertEquals(PropValue.Lit("b", b = true), r.modifiers["1:revealsPrepared#519"])
    assertEquals(PropValue.Lit("s", s = "OrderKind"), r.modifiers["1:revealsPrepared#519.kind"])
    assertTrue(r.modifiers.keys.any { it.startsWith("0:clickable#") })
    assertEquals(marked.replace("\"row\"", "\"row 2\""), editText(marked, "row", "row 2"))
  }

  @Test fun theMarkerFirstInTheChainStaysFirstWhenAnotherElementIsEdited() {
    val src = source("Row(Modifier.revealsPrepared(OrderKind).clickable { b.open() }.padding(8.dp)) { Text(\"row\") }")
    assertEquals(emptyList(), read(src).rawReasons)
    assertEquals(src.replace(".padding(8.dp)", ".padding(12.dp)"), editPadding(src, "12"))
  }

  @Test fun theMarkerInTheMiddleOfTheChainStaysInTheMiddleWhenAnotherElementIsEdited() {
    val src = source("Row(Modifier.clickable { b.open() }.revealsPrepared(OrderKind).padding(8.dp)) { Text(\"row\") }")
    assertEquals(emptyList(), read(src).rawReasons)
    assertEquals(src.replace(".padding(8.dp)", ".padding(12.dp)"), editPadding(src, "12"))
  }

  @Test fun aRowWithClickableAfterTheMarkerKeepsTheOrder() {
    val src = source("Row(Modifier.revealsPrepared(OrderKind).clickable { b.open() }) { Text(\"row\") }")
    val rec = read(src)
    assertEquals(emptyList(), rec.rawReasons)
    val r = row(rec)
    assertEquals(PropValue.Lit("s", s = "OrderKind"), r.modifiers["0:revealsPrepared#519.kind"])
    assertTrue(r.modifiers.keys.any { it.startsWith("1:clickable#") })
    assertEquals(src.replace("\"row\"", "\"row 2\""), editText(src, "row", "row 2"))
  }

  @Test fun aCardWithAnOnClickIsReadWithNoRawCode() {
    val src = source("Card(onClick = { b.open() }, modifier = Modifier.revealsPrepared(OrderKind)) { Text(\"card\") }")
    val rec = read(src)
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val card = widgets(rec.root).first { it.type.contains(".Card#") }
    assertEquals(PropValue.Lit("s", s = "OrderKind"), card.modifiers["0:revealsPrepared#519.kind"])
    assertEquals(src.replace("\"card\"", "\"card 2\""), editText(src, "card", "card 2"))
    assertEquals(emptyList(), rec.notes)
  }

  @Test fun aMarkedRowInALazyListIsReadWithNoRawCode() {
    val src = source(
      """
      LazyColumn {
        items(3) { Row(Modifier.clickable { b.open() }.revealsPrepared(OrderKind)) { Text("row") } }
      }
      """,
    )
    val rec = read(src)
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    assertTrue(row(rec).modifiers.containsKey("1:revealsPrepared#519"))
    assertEquals(src.replace("\"row\"", "\"row 2\""), editText(src, "row", "row 2"))
  }

  @Test fun aMarkerOnAWidgetWithNoClickIsANoteNotAnError() {
    val src = source("Row(Modifier.revealsPrepared(OrderKind)) { Text(\"row\") }")
    val rec = read(src)
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val note = rec.notes.single()
    assertTrue("does nothing: this widget has no click" in note, note)
    // Still an ordinary, editable element.
    assertEquals(src.replace("\"row\"", "\"row 2\""), editText(src, "row", "row 2"))
    assertEquals(emptyList(), read(marked).notes)
  }

  @Test fun aQualifiedKindIsRefusedWithItsReason() {
    val src = source("Row(Modifier.clickable { b.open() }.revealsPrepared(Kinds.Order)) { Text(\"row\") }")
    val rec = read(src)
    assertEquals(1, raws(rec.root).size)
    assertTrue("not a kind's name" in rec.rawReasons.single(), rec.rawReasons.single())
    assertTrue("Kinds.Order" in rec.rawReasons.single(), rec.rawReasons.single())
  }

  private val other = source("Column { Text(\"other\") }")

  private fun insertRowInto(target: String, imports: List<String> = emptyList()): WriteBack.Outcome {
    val markedRow = row(read(marked))
    val text = target.replace("import androidx.compose.runtime.Composable", imports.joinToString("") { "import $it\n" } + "import androidx.compose.runtime.Composable")
    val rec = read(text)
    val d = docOf(rec)
    val column = widgets(rec.root).first { it.type.contains(".Column#") }
    val edited = d.applyBatch(listOf(DocOp.InsertNode(column.handle, null, markedRow))).result?.doc ?: error("batch refused")
    return WriteBack.attempt(text, edited, fileName = "S.kt", base = d)
  }

  /** The editor has no copy-to-another-file or extract-component operation today; the writer itself still refuses it. */
  @Test fun aMarkedRowWrittenIntoAFileThatDoesNotKnowItsKindIsRefusedWithAReason() {
    val o = insertRowInto(other)
    assertTrue(o is WriteBack.Outcome.NotSurgical, o.toString())
    val why = o.reason
    assertTrue("`OrderKind` is neither declared nor imported in this file" in why, why)
  }

  @Test fun aMarkedRowWrittenIntoAFileThatImportsItsKindIsWritten() {
    val o = insertRowInto(other, listOf("app.kinds.OrderKind"))
    assertTrue(o is WriteBack.Outcome.Merged, o.toString())
    val text = o.text
    assertTrue(".revealsPrepared(OrderKind)" in text, text)
  }

  /** A realistic screen: header, a marked row among plain ones, a trailing text. Nothing of it is RawCode, before or after an edit. */
  private val screen = source(
    """
    Column(Modifier.padding(16.dp)) {
      Text("Orders")
      Row(
        Modifier
          .padding(8.dp)
          .clickable { b.open() }
          .revealsPrepared(OrderKind),
      ) {
        Text("Order 17")
        Text("Open")
      }
      Row(Modifier.clickable { b.open() }) { Text("Order 18") }
    }
    """,
  )

  @Test fun aRealScreenWithAMarkedRowHasNoRawCodeBeforeAndAfterAnEdit() {
    val rec = read(screen)
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val original = docOf(rec)
    val text = widgets(rec.root).first { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Order 17" }
    val edited = original.apply(DocOp.SetProp(text.handle, "text", PropValue.Lit("s", s = "Order 71"))).doc
    val merged = merge(screen, edited, original)
    assertEquals(screen.replace("Order 17", "Order 71"), merged)
    val again = read(merged)
    assertEquals(emptyList(), again.rawReasons)
    assertEquals(emptyList(), raws(again.root))
  }

  @Test fun editingAnotherPropertyOfTheRowLeavesTheMarkerAsWritten() {
    val rec = read(screen)
    val original = docOf(rec)
    val r = widgets(rec.root).first { it.type.contains(".Row#") }
    val key = r.modifiers.keys.first { it.endsWith(".all") || it.contains("padding#") && it.contains('.') }
    val edited = original.apply(DocOp.SetModifier(r.handle, key, PropValue.Lit("c", s = "12"))).doc
    val merged = merge(screen, edited, original)
    assertEquals(screen.replace(".padding(8.dp)", ".padding(12.dp)"), merged)
    assertTrue(".revealsPrepared(OrderKind)" in merged)
  }

  @Test fun addingAnotherModifierKeepsTheMarkerWhereItStands() {
    val rec = read(marked)
    val original = docOf(rec)
    val r = row(rec)
    // Insert `padding(8.dp)` between clickable (0) and the marker (1): the marker's keys move to index 2.
    val ops = listOf(
      DocOp.RemoveModifier(r.handle, "1:revealsPrepared#519.kind"),
      DocOp.RemoveModifier(r.handle, "1:revealsPrepared#519"),
      DocOp.SetModifier(r.handle, "1:padding#1", PropValue.Lit("b", b = true)),
      DocOp.SetModifier(r.handle, "1:padding#1.all", PropValue.Lit("c", s = "8")),
      DocOp.SetModifier(r.handle, "2:revealsPrepared#519", PropValue.Lit("b", b = true)),
      DocOp.SetModifier(r.handle, "2:revealsPrepared#519.kind", PropValue.Lit("s", s = "OrderKind")),
    )
    val edited = original.applyBatch(ops).result?.doc ?: error("batch refused")
    val merged = merge(marked, edited, original)
    assertTrue(merged.contains("clickable { b.open() }.padding(8.dp).revealsPrepared(OrderKind)"), merged)
  }

  @Test fun undoLeavesTheSourceByteIdentical() {
    val rec = read(screen)
    val original = docOf(rec)
    val text = widgets(rec.root).first { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Order 17" }
    val applied = original.applyBatch(listOf(DocOp.SetProp(text.handle, "text", PropValue.Lit("s", s = "Order 71")))).result!!
    val mid = merge(screen, applied.doc, original)
    val undone = applied.doc.replay(applied.inverseBatch)
    assertEquals(screen, merge(mid, undone, applied.doc))
  }

  @Test fun movingTheRowKeepsTheMarker() {
    val src = source(
      """
      Column {
        Row(Modifier.clickable { b.open() }.revealsPrepared(OrderKind)) { Text("a") }
        Row(Modifier.clickable { b.open() }) { Text("b") }
      }
      """,
    )
    val rec = read(src)
    val original = docOf(rec)
    val rows = widgets(rec.root).filter { it.type.contains(".Row#") }
    val column = widgets(rec.root).first { it.type.contains(".Column#") }
    val edited = original.apply(DocOp.MoveNode(rows[0].handle, column.handle, rows[1].handle)).doc
    val merged = merge(src, edited, original)
    assertTrue(merged.indexOf("Text(\"b\")") < merged.indexOf("Text(\"a\")"), merged)
    assertTrue(merged.contains("clickable { b.open() }.revealsPrepared(OrderKind)"), merged)
    assertEquals(emptyList(), read(merged).rawReasons)
  }

  @Test fun deletingTheMarkerIsAnOrdinaryEdit() {
    val rec = read(marked)
    val original = docOf(rec)
    val r = row(rec)
    val edited = original.applyBatch(
      listOf(DocOp.RemoveModifier(r.handle, "1:revealsPrepared#519.kind"), DocOp.RemoveModifier(r.handle, "1:revealsPrepared#519")),
    ).result?.doc ?: error("refused")
    val merged = merge(marked, edited, original)
    // The import goes with its last use, as for any modifier.
    assertEquals(marked.replace(".revealsPrepared(OrderKind)", "").replace("import dev.keliver.nav.core.revealsPrepared\n", ""), merged)
  }

  @Test fun twoMarkersAreRefusedWithAReason() {
    val src = source("Row(Modifier.revealsPrepared(OrderKind).clickable { b.open() }.revealsPrepared(OtherKind)) { Text(\"row\") }")
    val rec = read(src)
    assertEquals(1, raws(rec.root).size)
    assertTrue("written twice" in rec.rawReasons.single(), rec.rawReasons.single())
    assertTrue("OtherKind" in raws(rec.root).single().text, "RawCode keeps the bytes")
  }

  @Test fun anArgumentThatIsNotANameIsRefusedWithAReason() {
    val src = source("Row(Modifier.clickable { b.open() }.revealsPrepared(kinds.first())) { Text(\"row\") }")
    val rec = read(src)
    assertEquals(1, raws(rec.root).size)
    assertTrue("not a kind's name" in rec.rawReasons.single(), rec.rawReasons.single())
  }
}
