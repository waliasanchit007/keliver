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

import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.AlignmentCodec
import dev.keliver.compose.ui.HorizontalAlignmentCodec
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextAlignCodec
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-30 slice 3: the generated inspector's edits, as the relay writes them. The inspector stores a value as its `c`-tagged
 * wire JSON (the guest codec's), and write-back spells it with the value table (ComposeValues). For each kind the inspector
 * has a control for (colour, dp, text unit, shape, alignment, arrangement, icon, padding, float range, enum), one edit
 * writes only its token and the undo gives the file back byte for byte (D14's "undo restores every byte"); an edit that
 * changes an import checks the token, re-ingests at 0 RawCode, and its undo restores every byte.
 *
 * Also the slice's structure edits: whole `item { }` blocks of a lazy list inserted and moved, and (U71) an edit on a
 * screen whose body the recognizer wraps in a made-up root.
 */
class InspectorWriteBackTest {
  private fun header(vararg imports: String) = (
    listOf("package app.screens", "", "import androidx.compose.runtime.Composable") + imports.toList()
    ).joinToString("\n")

  private val kindsScreen = header(
    "import dev.keliver.compose.foundation.layout.Arrangement",
    "import dev.keliver.compose.foundation.layout.Box",
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.layout.PaddingValues",
    "import dev.keliver.compose.foundation.layout.padding",
    "import dev.keliver.compose.foundation.lazy.LazyColumn",
    "import dev.keliver.compose.foundation.shape.RoundedCornerShape",
    "import dev.keliver.compose.material.icons.Icons",
    "import dev.keliver.compose.material.icons.filled.Search",
    "import dev.keliver.compose.material3.ExperimentalMaterial3Api",
    "import dev.keliver.compose.material3.Icon",
    "import dev.keliver.compose.material3.RangeSlider",
    "import dev.keliver.compose.material3.Surface",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.Alignment",
    "import dev.keliver.compose.ui.Modifier",
    "import dev.keliver.compose.ui.graphics.Color",
    "import dev.keliver.compose.ui.text.style.TextAlign",
    "import dev.keliver.compose.ui.unit.dp",
    "import dev.keliver.compose.ui.unit.sp",
  ) + """

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun S(b: SBindings) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.Start) {
        Text("Title", Modifier.padding(8.dp), color = Color(0xFF112233), fontSize = 16.sp, textAlign = TextAlign.Start)
        Icon(Icons.Filled.Search, contentDescription = "Find")
        Surface(shape = RoundedCornerShape(8.dp), tonalElevation = 2.dp) {
          Box(contentAlignment = Alignment.Center) {
            Text("Inside")
          }
        }
        LazyColumn(contentPadding = PaddingValues(8.dp)) {
          item {
            Text("Row")
          }
        }
        RangeSlider(value = 20f..60f, onValueChange = { b.moved() }, valueRange = 0f..100f)
      }
    }

    interface SBindings {
      fun moved()
    }
  """.trimIndent().let { "\n$it\n" }

  /** [source] ingested with the product catalog at 0 RawCode, as a document. */
  private fun ingest(source: String): UiDocument {
    val rec = Recognizer.recognize("app/screens/S.kt", source) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    return UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
  }

  private fun merge(text: String, target: UiDocument, base: UiDocument): String =
    when (val o = WriteBack.attempt(text, target, fileName = "S.kt", base = base)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("the change is written surgically, not: ${o.reason}")
    }

  /** Applies [ops] to [text]'s document, writes it back, then writes back their inverse: (mid, end). */
  private fun roundTrip(text: String, ops: (UiDocument) -> List<DocOp>): Pair<String, String> {
    val d0 = ingest(text)
    val applied = d0.applyBatch(ops(d0)).let { it.result ?: error(it.error!!) }
    val mid = merge(text, applied.doc, d0)
    val undone = applied.doc.replay(applied.inverseBatch)
    val end = merge(mid, undone, applied.doc)
    return mid to end
  }

  private fun node(d: UiDocument, simpleName: String, i: Int = 0): DocNode.Widget =
    widgets(d.root).filter { it.type.substringBefore('#').substringAfterLast('.') == simpleName }[i]

  private fun c(json: String) = PropValue.Lit("c", s = json)

  /** [text] with [old] (which occurs once) replaced by [new]. */
  private fun splice(text: String, old: String, new: String): String {
    assertEquals(1, text.split(old).size - 1, "occurs once: $old")
    return text.replace(old, new)
  }

  /** One prop of the [i]th [simpleName] set to [json]: the token changes to [after], the undo restores every byte. */
  private fun propEdit(simpleName: String, prop: String, json: String, before: String, after: String, i: Int = 0) {
    val (mid, end) = roundTrip(kindsScreen) { d -> listOf(DocOp.SetProp(node(d, simpleName, i).handle, prop, c(json))) }
    assertEquals(splice(kindsScreen, before, after), mid)
    assertEquals(kindsScreen, end)
  }

  @Test fun aColourWritesItsArgbLiteral() =
    propEdit("Text", "color", (0xFF445566L).toString(), "color = Color(0xFF112233)", "color = Color(0xFF445566)")

  @Test fun aColourWritesAThemeReferenceAndItsUndoRestoresEveryByte() {
    val (mid, end) = roundTrip(kindsScreen) { d -> listOf(DocOp.SetProp(node(d, "Text").handle, "color", c("""{"ref":"colorScheme.primary"}"""))) }
    assertTrue("color = MaterialTheme.colorScheme.primary," in mid, mid)
    assertTrue("import dev.keliver.compose.material3.MaterialTheme\n" in mid, mid)
    ingest(mid)
    assertEquals(kindsScreen, end)
  }

  @Test fun aDpWritesItsDp() = propEdit("Surface", "tonalElevation", "4", "tonalElevation = 2.dp", "tonalElevation = 4.dp")

  @Test fun aModifierDpWritesItsDp() {
    val (mid, end) = roundTrip(kindsScreen) { d ->
      val text = node(d, "Text")
      val key = text.modifiers.keys.single { it.contains(":padding#") && it.contains('.') }
      listOf(DocOp.SetModifier(text.handle, key, c("12")))
    }
    assertEquals(splice(kindsScreen, "Modifier.padding(8.dp)", "Modifier.padding(12.dp)"), mid)
    assertEquals(kindsScreen, end)
  }

  @Test fun aTextUnitWritesItsSp() = propEdit("Text", "fontSize", "\"18sp\"", "fontSize = 16.sp", "fontSize = 18.sp")

  @Test fun aShapeWritesItsCorners() =
    propEdit("Surface", "shape", """{"rr":[12,12,12,12]}""", "shape = RoundedCornerShape(8.dp)", "shape = RoundedCornerShape(12.dp)")

  // An alignment's wire is its bias, a Float: `1.0`, as the guest codec writes it (the editor writes it with the same codec).
  @Test fun anAlignmentWritesItsName() = propEdit(
    "Box",
    "contentAlignment",
    AlignmentCodec.toJson(Alignment.BottomEnd).toString(),
    "contentAlignment = Alignment.Center",
    "contentAlignment = Alignment.BottomEnd",
  )

  @Test fun aHorizontalAlignmentWritesItsName() = propEdit(
    "Column",
    "horizontalAlignment",
    HorizontalAlignmentCodec.toJson(Alignment.CenterHorizontally).toString(),
    "horizontalAlignment = Alignment.Start",
    "horizontalAlignment = Alignment.CenterHorizontally",
  )

  @Test fun anArrangementWritesSpacedBy() =
    propEdit("Column", "verticalArrangement", """{"sp":12}""", "Arrangement.spacedBy(8.dp)", "Arrangement.spacedBy(12.dp)")

  @Test fun anArrangementWritesANamedArrangement() =
    propEdit("Column", "verticalArrangement", "\"sb\"", "Arrangement.spacedBy(8.dp)", "Arrangement.SpaceBetween")

  @Test fun anIconWritesItsNameAndImportAndItsUndoRestoresEveryByte() {
    val (mid, end) = roundTrip(kindsScreen) { d -> listOf(DocOp.SetProp(node(d, "Icon").handle, "imageVector", c("\"Filled.Home\""))) }
    assertTrue("Icon(Icons.Filled.Home, contentDescription = \"Find\")" in mid, mid)
    assertTrue("import dev.keliver.compose.material.icons.filled.Home\n" in mid, mid)
    assertTrue("import dev.keliver.compose.material.icons.filled.Search\n" !in mid, mid)
    ingest(mid)
    assertEquals(kindsScreen, end)
  }

  @Test fun aPaddingWritesOneSizeForEqualSides() =
    propEdit("LazyColumn", "contentPadding", "[16,16,16,16]", "PaddingValues(8.dp)", "PaddingValues(16.dp)")

  @Test fun aPaddingWritesItsSides() {
    val (mid, end) = roundTrip(kindsScreen) { d -> listOf(DocOp.SetProp(node(d, "LazyColumn").handle, "contentPadding", c("[16,8,16,8]"))) }
    assertTrue("contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)" in mid, mid)
    ingest(mid)
    assertEquals(kindsScreen, end)
  }

  @Test fun aFloatRangeWritesItsBounds() = propEdit("RangeSlider", "valueRange", "[10,90]", "valueRange = 0f..100f", "valueRange = 10f..90f")

  @Test fun anEnumWritesItsName() =
    propEdit("Text", "textAlign", TextAlignCodec.toJson(TextAlign.Center).toString(), "textAlign = TextAlign.Start", "textAlign = TextAlign.Center")

  @Test fun resetToTheDefaultRemovesTheArgumentAndItsUndoPutsItBack() {
    val (mid, end) = roundTrip(kindsScreen) { d -> listOf(DocOp.RemoveProp(node(d, "Text").handle, "textAlign")) }
    // `TextAlign` lost its last use, so its import goes too; the undo brings both back where they were.
    val expected = splice(kindsScreen, ", textAlign = TextAlign.Start)", ")").replace("import dev.keliver.compose.ui.text.style.TextAlign\n", "")
    assertEquals(expected, mid)
    assertEquals(kindsScreen, end)
  }

  // ── Whole `item { }` blocks ─────────────────────────────────────────────────────────────────

  private val listScreen = header(
    "import dev.keliver.compose.foundation.lazy.LazyColumn",
    "import dev.keliver.compose.foundation.lazy.items",
    "import dev.keliver.compose.material3.Text",
  ) + """

    @Composable
    fun S(b: SBindings) {
      LazyColumn {
        item {
          Text("Header")
        }
        items(b.messages) { m ->
          Text(m.title)
        }
        item {
          Text("Footer")
          Text("More")
        }
      }
    }

    interface SBindings {
      val messages: List<Message>
    }

    data class Message(val title: String)
  """.trimIndent().let { "\n$it\n" }

  private fun lazyBlocks(d: UiDocument) = widgets(d.root).filter { it.type.startsWith("lazy:") }

  private fun emptyItem() = DocNode.Widget(Handle(0), "lazy:item")

  @Test fun anEmptyItemBlockIsInsertedAtItsPlaceAndItsUndoRestoresEveryByte() {
    val (mid, end) = roundTrip(listScreen) { d ->
      listOf(DocOp.InsertNode(node(d, "LazyColumn").handle, lazyBlocks(d)[0].handle, emptyItem()))
    }
    assertEquals(splice(listScreen, "      Text(\"Header\")\n    }\n", "      Text(\"Header\")\n    }\n    item {\n    }\n"), mid)
    assertEquals(listScreen, end)
  }

  private val gridScreen = header(
    "import dev.keliver.compose.foundation.lazy.grid.GridCells",
    "import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid",
    "import dev.keliver.compose.material3.Text",
  ) + """

    @Composable
    fun S() {
      LazyVerticalGrid(columns = GridCells.Fixed(2)) {
        item { Text("Header") }
      }
    }
  """.trimIndent().let { "\n$it\n" }

  // MS4-29d's grids hold the same `item { }` blocks: one is added after a one-line block.
  @Test fun anItemBlockIsAddedToAGridAndItsUndoRestoresEveryByte() {
    val (mid, end) = roundTrip(gridScreen) { d ->
      val grid = node(d, "LazyVerticalGrid")
      listOf(DocOp.InsertNode(grid.handle, lazyBlocks(d)[0].handle, emptyItem()))
    }
    assertEquals(splice(gridScreen, "    item { Text(\"Header\") }\n", "    item { Text(\"Header\") }\n    item {\n    }\n"), mid)
    assertEquals(gridScreen, end)
  }

  @Test fun anEmptyItemBlockIsInsertedLast() {
    val (mid, end) = roundTrip(listScreen) { d ->
      listOf(DocOp.InsertNode(node(d, "LazyColumn").handle, lazyBlocks(d).last().handle, emptyItem()))
    }
    assertEquals(splice(listScreen, "      Text(\"More\")\n    }\n", "      Text(\"More\")\n    }\n    item {\n    }\n"), mid)
    assertEquals(listScreen, end)
  }

  @Test fun anItemBlockWithAKeyIsRefusedWithAReason() {
    val d0 = ingest(listScreen)
    val keyed = DocNode.Widget(Handle(0), "lazy:item", props = mapOf("key" to PropValue.Lit("s", s = "\"top\"")))
    val target = d0.apply(DocOp.InsertNode(node(d0, "LazyColumn").handle, null, keyed)).doc
    val out = WriteBack.attempt(listScreen, target, fileName = "S.kt", base = d0)
    assertTrue(out is WriteBack.Outcome.NotSurgical && "without a key" in out.reason, out.toString())
  }

  @Test fun aTextMovedIntoANewItemBlockLandsAtTheBlocksDepth() {
    val d0 = ingest(listScreen)
    val withBlock = d0.apply(DocOp.InsertNode(node(d0, "LazyColumn").handle, lazyBlocks(d0).last().handle, emptyItem())).doc
    val text1 = merge(listScreen, withBlock, d0)
    // The relay re-reads the file before the next edit: the next base is the file as written.
    val d1 = ingest(text1)
    val blocks = lazyBlocks(d1)
    val moved = d1.apply(DocOp.MoveNode(blocks[2].children[1].handle, blocks[3].handle, null)).doc
    val text2 = merge(text1, moved, d1)
    val expected = splice(listScreen, "      Text(\"Footer\")\n      Text(\"More\")\n    }\n", "      Text(\"Footer\")\n    }\n    item {\n      Text(\"More\")\n    }\n")
    assertEquals(expected, text2)
  }

  @Test fun aWholeItemBlockMovesWithItsStatementsAndItsUndoRestoresEveryByte() {
    val (mid, end) = roundTrip(listScreen) { d ->
      val blocks = lazyBlocks(d)
      listOf(DocOp.MoveNode(blocks[2].handle, node(d, "LazyColumn").handle, null)) // the footer block first
    }
    val footer = "    item {\n      Text(\"Footer\")\n      Text(\"More\")\n    }\n"
    val expected = splice(listScreen, footer, "").let { splice(it, "  LazyColumn {\n", "  LazyColumn {\n$footer") }
    assertEquals(expected, mid)
    assertEquals(listScreen, end)
  }

  @Test fun aTextMovedIntoAnotherItemBlockKeepsTheBlocksIndent() {
    val (mid, end) = roundTrip(listScreen) { d ->
      val blocks = lazyBlocks(d)
      val more = blocks[2].children[1]
      listOf(DocOp.MoveNode(more.handle, blocks[0].handle, blocks[0].children[0].handle))
    }
    val expected = splice(listScreen, "      Text(\"Footer\")\n      Text(\"More\")\n", "      Text(\"Footer\")\n")
      .let { splice(it, "      Text(\"Header\")\n", "      Text(\"Header\")\n      Text(\"More\")\n") }
    assertEquals(expected, mid)
    assertEquals(listScreen, end)
  }

  /**
   * U70: moving the only statement of an `item { }` block out left the block empty. The editor sends the move and the emptied
   * block's deletion as one batch (one undo step); the undo is a new block holding a moved node, which is written too.
   */
  @Test fun anItemsLastStatementMovedOutTakesTheEmptiedBlockWithItAndItsUndoRestoresEveryByte() {
    val (mid, end) = roundTrip(listScreen) { d ->
      val blocks = lazyBlocks(d)
      val header = blocks[0].children.single()
      listOf(DocOp.MoveNode(header.handle, blocks[2].handle, blocks[2].children[0].handle), DocOp.DeleteNode(blocks[0].handle))
    }
    val expected = splice(listScreen, "    item {\n      Text(\"Header\")\n    }\n", "")
      .let { splice(it, "      Text(\"Footer\")\n", "      Text(\"Footer\")\n      Text(\"Header\")\n") }
    assertEquals(expected, mid)
    assertEquals(listScreen, end)
  }

  /** U70: the D14 screen's item blocks are one-liners (`item { Text(…) }`). */
  private val oneLineItems = header(
    "import dev.keliver.compose.foundation.lazy.LazyColumn",
    "import dev.keliver.compose.material3.Text",
  ) + """

    @Composable
    fun S() {
      LazyColumn {
        item { Text("Header") }
        item { Text("Footer") }
      }
    }
  """.trimIndent().let { "\n$it\n" }

  @Test fun aTextMovedAfterAOneLineItemsTextLandsAtTheBlocksDepth() {
    // U70: the moved statement landed at column 0.
    val (mid, end) = roundTrip(oneLineItems) { d ->
      val blocks = lazyBlocks(d)
      listOf(DocOp.MoveNode(blocks[1].children[0].handle, blocks[0].handle, blocks[0].children[0].handle))
    }
    assertEquals(
      splice(oneLineItems, "    item { Text(\"Header\") }\n    item { Text(\"Footer\") }\n", "    item {\n      Text(\"Header\")\n      Text(\"Footer\")\n    }\n    item { }\n"),
      mid,
    )
    undoReadsBack(end)
  }

  /**
   * What the undo gives back after a move into a one-line block: NOT every byte. The block the move opened onto lines stays
   * open (the file does not remember it was a one-liner: a source that was written multi-line must stay so), so the file
   * differs from the original in whitespace only. This checks exactly that: the same tree, no statement at column 0, and the
   * file equal to the original once each block's whitespace is collapsed (U70, KNOWN_BUGS). Through the relay the undo IS byte-exact
   * (it writes back the text it remembered: portal-relay's `OneLineBlockUndoRelayTest`); this pins the stateless call's behaviour.
   */
  private fun undoReadsBack(end: String) {
    assertTrue(end.lines().none { it.startsWith("Text(") }, end)
    assertTrue(WriteBack.sameTree(ingest(end).root, ingest(oneLineItems).root), end)
    assertEquals(oneLineItems.replace(Regex("\\s+"), ""), end.replace(Regex("\\s+"), ""), "the undo changed more than whitespace")
    assertTrue(end != oneLineItems, "the undo is now byte-exact: say so in KNOWN_BUGS U70 and the PR body")
  }

  @Test fun aTextMovedBeforeAOneLineItemsTextLandsAtTheBlocksDepth() {
    val (mid, end) = roundTrip(oneLineItems) { d ->
      val blocks = lazyBlocks(d)
      listOf(DocOp.MoveNode(blocks[1].children[0].handle, blocks[0].handle, null))
    }
    assertEquals(
      splice(oneLineItems, "    item { Text(\"Header\") }\n    item { Text(\"Footer\") }\n", "    item {\n      Text(\"Footer\")\n      Text(\"Header\")\n    }\n    item { }\n"),
      mid,
    )
    undoReadsBack(end)
  }

  // ── U71: a made-up root ─────────────────────────────────────────────────────────────────────

  private val twoRoots = header(
    "import dev.keliver.compose.material3.Text",
  ) + """

    @Composable
    fun S() {
      Text("First")
      Text("Second")
    }
  """.trimIndent().let { "\n$it\n" }

  @Test fun anEditOnAScreenWithAMadeUpRootIsWritten() {
    val d0 = ingest(twoRoots)
    assertTrue((d0.root as DocNode.Widget).synthetic)
    val (mid, end) = roundTrip(twoRoots) { d -> listOf(DocOp.SetProp(node(d, "Text", 1).handle, "text", PropValue.Lit("s", s = "Later"))) }
    assertEquals(splice(twoRoots, "Text(\"Second\")", "Text(\"Later\")"), mid)
    assertEquals(twoRoots, end)
  }

  @Test fun aStatementMovedUnderAMadeUpRootIsWritten() {
    val (mid, end) = roundTrip(twoRoots) { d ->
      listOf(DocOp.MoveNode(node(d, "Text", 1).handle, d.root.handle, null))
    }
    assertEquals(twoRoots.replace("  Text(\"First\")\n  Text(\"Second\")\n", "  Text(\"Second\")\n  Text(\"First\")\n"), mid)
    assertEquals(twoRoots, end)
  }

  // ── U71 on a LEGACY screen (two statements of the old widget schema) ───────────────────────────

  private val legacyTwo = """

    package app.screens

    import androidx.compose.runtime.Composable
    import dev.keliver.material.compose.StyledText

    @Composable
    fun S() {
      StyledText(text = "First", fontSize = 20)
      StyledText(text = "Second", fontSize = 12)
    }
  """.trimIndent().let { "\n$it\n" }

  @Test fun anEditOnALegacyScreenWithAMadeUpRootIsWrittenAndUndoneByteForByte() {
    assertTrue((ingest(legacyTwo).root as DocNode.Widget).synthetic)
    val (mid, end) = roundTrip(legacyTwo) { d -> listOf(DocOp.SetProp(node(d, "StyledText", 1).handle, "fontSize", PropValue.Lit("i", i = 30))) }
    assertEquals(splice(legacyTwo, "fontSize = 12", "fontSize = 30"), mid)
    assertEquals(legacyTwo, end)
  }

  @Test fun aReorderOnALegacyScreenWithAMadeUpRootIsWrittenAndUndoneByteForByte() {
    val (mid, end) = roundTrip(legacyTwo) { d -> listOf(DocOp.MoveNode(node(d, "StyledText", 1).handle, d.root.handle, null)) }
    assertEquals(
      splice(legacyTwo, "  StyledText(text = \"First\", fontSize = 20)\n  StyledText(text = \"Second\", fontSize = 12)\n", "  StyledText(text = \"Second\", fontSize = 12)\n  StyledText(text = \"First\", fontSize = 20)\n"),
      mid,
    )
    assertEquals(legacyTwo, end)
  }

  @Test fun anInsertOnALegacyScreenWithAMadeUpRootIsWrittenAndUndoneByteForByte() {
    val (mid, end) = roundTrip(legacyTwo) { d ->
      val first = node(d, "StyledText", 0)
      listOf(DocOp.InsertNode(d.root.handle, first.handle, first.copy(handle = Handle(900), props = mapOf("text" to PropValue.Lit("s", s = "Middle"), "fontSize" to PropValue.Lit("i", i = 16)))))
    }
    assertEquals(splice(legacyTwo, "  StyledText(text = \"Second\"", "  StyledText(\n    text = \"Middle\",\n    fontSize = 16,\n  )\n  StyledText(text = \"Second\""), mid)
    assertEquals(legacyTwo, end)
  }

  // ── a component with derived `val` locals: the made-up root's first position is AFTER them ─────────

  private val localsComponent = header(
    "import dev.keliver.compose.material3.Text",
  ) + """

    @Composable
    fun InfoPanel(title: String, enabled: Boolean, loading: Boolean) {
      val active = enabled && !loading
      val busy = loading
      Text(title)
      if (active) {
        Text("Ready")
      }
      if (busy) {
        Text("Busy")
      }
    }
  """.trimIndent().let { "\n$it\n" }

  private fun ingestComponent(source: String): UiDocument {
    val rec = Recognizer.recognize("app/screens/Card.kt", source, asComponent = true) ?: error("no component")
    assertEquals(emptyList(), rec.rawReasons)
    return UiDocument("c", rec.root, rec.contract, version = 0, nextHandle = 1000)
  }

  private fun mergeComponent(text: String, target: UiDocument, base: UiDocument): WriteBack.Outcome =
    WriteBack.attempt(text, target, fileName = "Card.kt", base = base, asComponent = true)

  private fun componentRoundTrip(text: String, ops: (UiDocument) -> List<DocOp>): Pair<String, String> {
    val d0 = ingestComponent(text)
    val applied = d0.applyBatch(ops(d0)).let { it.result ?: error(it.error!!) }
    fun written(o: WriteBack.Outcome) = (o as? WriteBack.Outcome.Merged)?.text ?: throw AssertionError("written surgically, not: $o")
    val mid = written(mergeComponent(text, applied.doc, d0))
    val end = written(mergeComponent(mid, applied.doc.replay(applied.inverseBatch), applied.doc))
    return mid to end
  }

  @Test fun aConditionMovedToTheFirstPositionOfAComponentLandsAfterItsLocalsAndTheUndoRestoresEveryByte() {
    val (mid, end) = componentRoundTrip(localsComponent) { d ->
      val busy = (d.root as DocNode.Widget).children.last() // `if (busy)`, which reads the second local
      listOf(DocOp.MoveNode(busy.handle, d.root.handle, null))
    }
    // After both locals, above `Text(title)`; never above `val active`.
    assertTrue(mid.indexOf("val busy") < mid.indexOf("if (busy)"), mid)
    assertTrue(mid.indexOf("if (busy)") < mid.indexOf("Text(title)"), mid)
    assertEquals(
      splice(localsComponent, "  if (busy) {\n    Text(\"Busy\")\n  }\n", "").let {
        splice(it, "  Text(title)\n", "  if (busy) {\n    Text(\"Busy\")\n  }\n  Text(title)\n")
      },
      mid,
    )
    assertEquals(localsComponent, end)
  }

  @Test fun aNodeInsertedAtTheFirstPositionOfAComponentLandsAfterItsLocalsAndTheUndoRestoresEveryByte() {
    val (mid, end) = componentRoundTrip(localsComponent) { d ->
      // (A generated widget is not inserted yet; a code statement is.)
      listOf(DocOp.InsertNode(d.root.handle, null, DocNode.RawCode(Handle(900), "println(\"top\")")))
    }
    assertTrue(mid.indexOf("val busy") < mid.indexOf("println(\"top\")"), mid)
    assertEquals(splice(localsComponent, "  Text(title)\n", "  println(\"top\")\n  Text(title)\n"), mid)
    assertEquals(localsComponent, end)
  }

  @Test fun aMoveToTheFirstPositionRefusesWhenALocalIsDeclaredBelowTheFirstStatement() {
    val source = splice(localsComponent, "  val busy = loading\n  Text(title)\n", "  Text(title)\n  val busy = loading\n")
    val d0 = ingestComponent(source)
    val last = (d0.root as DocNode.Widget).children.last()
    val target = d0.apply(DocOp.MoveNode(last.handle, d0.root.handle, null)).doc
    val out = mergeComponent(source, target, d0)
    assertTrue(out is WriteBack.Outcome.NotSurgical && "derived `val` local" in out.reason, out.toString())
  }

  @Test fun theMadeUpRootTakesNoArguments() {
    val d0 = ingest(twoRoots)
    val target = d0.copy(root = (d0.root as DocNode.Widget).copy(props = mapOf("spacing" to PropValue.Lit("i", i = 4))))
    val out = WriteBack.attempt(twoRoots, target, fileName = "S.kt", base = d0)
    assertTrue(out is WriteBack.Outcome.NotSurgical && "not in the source" in out.reason, out.toString())
  }
}
