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
 * MS4-29d: the forms MS4-31's slice 2 still reported: a grid's `GridCells` and `item`/`items` content, pager and sheet state
 * factories, `KeyboardOptions(..)`, and the overload picks of `AsyncImage` and `padding()`. Each: 0 RawCode on a screen that uses
 * it, and an edit elsewhere on that screen changes only the edited bytes (D14).
 */
class RemainingReadsIngestTest {
  private fun expr(text: String): KtExpression = PsiEnv.factory.createExpression(text)

  private fun header(vararg imports: String) = (
    listOf("package app.screens", "", "import androidx.compose.runtime.Composable") + imports.toList()
    ).joinToString("\n")

  private fun ingest(source: String): Recognized {
    val rec = Recognizer.recognize("app/screens/S.kt", source) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    return rec
  }

  private fun document(rec: Recognized) = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)

  private fun edit(source: String, rec: Recognized, match: (DocNode.Widget) -> Boolean, prop: String, value: PropValue): String {
    val original = document(rec)
    val node = widgets(rec.root).first(match)
    val edited = original.apply(DocOp.SetProp(node.handle, prop, value)).doc
    val outcome = WriteBack.attempt(source, edited, fileName = "S.kt", base = original)
    return (outcome as? WriteBack.Outcome.Merged)?.text ?: error("write-back did not merge: $outcome")
  }

  // ── GridCells and grid content ──────────────────────────────────────────────────────────────

  private val gridScreen = header(
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.lazy.grid.GridCells",
    "import dev.keliver.compose.foundation.lazy.grid.LazyHorizontalGrid",
    "import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid",
    "import dev.keliver.compose.foundation.lazy.grid.items",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.unit.dp",
  ) + """

    @Composable
    fun S(b: SBindings) {
      Column {
        Text("Photos")
        LazyVerticalGrid(columns = GridCells.Fixed(2)) {
          item { Text("Header") }
          items(b.messages) { m -> Text(m.title) }
        }
        LazyHorizontalGrid(rows = GridCells.Adaptive(96.dp)) {
          item { Text("x") }
        }
      }
    }

    interface SBindings {
      val messages: List<Message>
    }

    data class Message(val title: String)
  """.trimIndent().let { "\n$it\n" }

  @Test fun aScreenWithGridsIngestsAtZeroRawCode() {
    val rec = ingest(gridScreen)
    val all = widgets(rec.root)
    assertEquals(listOf("lazy:item", "lazy:items", "lazy:item"), all.filter { it.type.startsWith("lazy:") }.map { it.type })
    val vertical = all.first { it.type.contains(".LazyVerticalGrid#") }
    assertEquals("[\"f\",2]", (vertical.props["columns"] as PropValue.Lit).s)
    val horizontal = all.first { it.type.contains(".LazyHorizontalGrid#") }
    assertEquals("[\"a\",96.0]", (horizontal.props["rows"] as PropValue.Lit).s)
    // The item's Text binds to the item variable, as in a lazy list.
    assertEquals(PropValue.Bind("m.title"), all.first { it.type == "lazy:items" }.children.filterIsInstance<DocNode.Widget>().single().props["text"])
  }

  @Test fun gridCellsSpellBackTheWayTheyWereWritten() {
    val type = ComposeValues.GRID_CELLS
    for (source in listOf("GridCells.Fixed(3)", "GridCells.Adaptive(96.dp)", "GridCells.FixedSize(120.5.dp)")) {
      val read = ComposeValues.read(expr(source), type) as ComposeValues.Read.Ok
      assertEquals(source, ComposeValues.spell(type, read.json).text)
    }
    val staggered = ComposeValues.read(expr("StaggeredGridCells.Fixed(2)"), ComposeValues.STAGGERED_GRID_CELLS) as ComposeValues.Read.Ok
    assertEquals("StaggeredGridCells.Fixed(2)", ComposeValues.spell(ComposeValues.STAGGERED_GRID_CELLS, staggered.json).text)
    // A count that is not a literal, or a different owner, is not read.
    for (source in listOf("GridCells.Fixed(n)", "GridCells.Fixed(0)", "GridCells.Adaptive(x)", "Other.Fixed(2)", "GridCells.Weird(2)")) {
      assertTrue(ComposeValues.read(expr(source), type) is ComposeValues.Read.No, source)
    }
  }

  @Test fun anEditElsewhereOnAGridScreenChangesOnlyTheEditedBytes() {
    val rec = ingest(gridScreen)
    val merged = edit(gridScreen, rec, { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Header" }, "text", PropValue.Lit("s", s = "Welcome"))
    assertEquals(gridScreen.replace("Text(\"Header\"", "Text(\"Welcome\""), merged)
    assertEquals(emptyList(), ingest(merged).rawReasons)
    // The grid's own cells are an editable value.
    val cells = edit(gridScreen, rec, { it.type.contains(".LazyVerticalGrid#") }, "columns", PropValue.Lit("c", s = "[\"f\",3]"))
    assertEquals(gridScreen.replace("GridCells.Fixed(2)", "GridCells.Fixed(3)"), cells)
  }

  @Test fun onlyTheGeneratorsWidgetAliasesReadAsCallRecordsAndHandCodecsAreNotMisread() {
    // Aliases: the generator's `widgetAliases` (a typealias in GeneratedCallAliases.kt).
    for (alias in listOf(
      "dev.keliver.compose.foundation.text.KeyboardOptions",
      "dev.keliver.compose.material3.FabPosition",
      "dev.keliver.compose.material3.TooltipAnchorPosition",
      "dev.keliver.compose.ui.text.input.KeyboardType",
    )) {
      assertTrue(GeneratedComposeValueTable.supports(alias), alias)
    }
    // Hand-written classes with their own wire: not aliases, so not read as a recorded call.
    for (hand in listOf("dev.keliver.compose.foundation.BorderStroke", "dev.keliver.compose.foundation.layout.IntrinsicSize", "dev.keliver.compose.ui.graphics.ColorFilter")) {
      assertTrue(!GeneratedComposeValueTable.supports(hand), hand)
    }
    val stroke = ComposeValues.read(expr("BorderStroke(1.dp, Color.Red)"), "dev.keliver.compose.foundation.BorderStroke")
    assertTrue(stroke !is ComposeValues.Read.Ok || "\"call\"" !in stroke.json, stroke.toString())
  }

  // ── Pager and sheet state factories ─────────────────────────────────────────────────────────

  private val pagerScreen = header(
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.pager.HorizontalPager",
    "import dev.keliver.compose.foundation.pager.VerticalPager",
    "import dev.keliver.compose.foundation.pager.rememberPagerState",
    "import dev.keliver.compose.material3.ModalBottomSheet",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.material3.rememberModalBottomSheetState",
  ) + """

    @Composable
    fun S(b: SBindings) {
      Column {
        Text("Pages")
        HorizontalPager(state = rememberPagerState(initialPage = 1) { 3 }) { page ->
          Text("Page")
          Text("Number")
        }
        VerticalPager(state = rememberPagerState { 2 }) { Text("v") }
        ModalBottomSheet(
          onDismissRequest = { b.close() },
          sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
          Text("Sheet")
        }
      }
    }

    interface SBindings {
      fun close()
    }
  """.trimIndent().let { "\n$it\n" }

  @Test fun aScreenWithPagersAndASheetIngestsAtZeroRawCode() {
    val rec = ingest(pagerScreen)
    val all = widgets(rec.root)
    val pages = all.filter { it.type == "lazy:page" }
    assertEquals(listOf("page", "it"), pages.map { (it.props["item"] as PropValue.Lit).s })
    val pager = all.first { it.type.contains(".HorizontalPager#") }
    assertEquals(PropValue.Lit("c", s = "{\"code\":\"rememberPagerState(initialPage = 1) { 3 }\"}"), pager.props["state"])
    val sheet = all.first { it.type.contains(".ModalBottomSheet#") }
    assertEquals(PropValue.Lit("c", s = "{\"code\":\"rememberModalBottomSheetState(skipPartiallyExpanded = true)\"}"), sheet.props["sheetState"])
  }

  @Test fun anEditInsideAPageChangesOnlyTheEditedBytes() {
    val rec = ingest(pagerScreen)
    val merged = edit(pagerScreen, rec, { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Page" }, "text", PropValue.Lit("s", s = "Intro"))
    assertEquals(pagerScreen.replace("Text(\"Page\")", "Text(\"Intro\")"), merged)
    assertEquals(emptyList(), ingest(merged).rawReasons)
  }

  @Test fun stateFactoriesReadWhenTheirArgumentsAreLiteralOnly() {
    val pager = "dev.keliver.compose.foundation.pager.PagerState"
    val sheet = "dev.keliver.compose.material3.SheetState"
    for (source in listOf("rememberPagerState { 3 }", "rememberPagerState(initialPage = 2, pageCount = { 5 })")) {
      val read = ComposeValues.read(expr(source), pager) as ComposeValues.Read.Ok
      assertEquals(source, ComposeValues.spell(pager, read.json).text)
    }
    assertTrue(ComposeValues.read(expr("rememberModalBottomSheetState()"), sheet) is ComposeValues.Read.Ok)
    // A page count read from a binding or a local may be out of scope after a move: not read.
    for (source in listOf("rememberPagerState { b.count }", "rememberPagerState { n -> 3 }", "rememberPagerState(initialPage = start) { 3 }")) {
      assertTrue(ComposeValues.read(expr(source), pager) is ComposeValues.Read.No, source)
    }
    assertTrue(ComposeValues.read(expr("rememberModalBottomSheetState(skipPartiallyExpanded = flag)"), sheet) is ComposeValues.Read.No)
  }

  // ── Placement by the parent's kind (review of #449, finding 3) ──────────────────────────────

  private val mixedScreen = header(
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.lazy.LazyColumn",
    "import dev.keliver.compose.foundation.lazy.grid.GridCells",
    "import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid",
    "import dev.keliver.compose.foundation.pager.HorizontalPager",
    "import dev.keliver.compose.foundation.pager.rememberPagerState",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.Modifier",
  ) + """

    @Composable
    fun S(b: SBindings) {
      Column {
        LazyColumn {
          item { Text("L", Modifier.fillParentMaxWidth()) }
        }
        LazyVerticalGrid(columns = GridCells.Fixed(2)) {
          item { Text("G") }
        }
        HorizontalPager(state = rememberPagerState { 2 }) { Text("P") }
      }
    }

    interface SBindings {
      fun moved()
    }
  """.trimIndent().let { "\n$it\n" }

  private fun mixedNode(rec: Recognized, match: (DocNode.Widget) -> Boolean) = widgets(rec.root).first(match)

  private fun text(rec: Recognized, s: String) = mixedNode(rec) { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == s }

  @Test fun aListsItemModifierCannotMoveIntoAGridOrAPagerAndAPageCannotMoveIntoAList() {
    val rec = ingest(mixedScreen)
    val doc = document(rec)
    val listText = text(rec, "L")
    val gridItem = mixedNode(rec) { it.type == "lazy:item" && it.children.filterIsInstance<DocNode.Widget>().any { c -> (c.props["text"] as? PropValue.Lit)?.s == "G" } }
    val page = mixedNode(rec) { it.type == "lazy:page" }
    val listItem = mixedNode(rec) { it.type == "lazy:item" && it.children.filterIsInstance<DocNode.Widget>().any { c -> (c.props["text"] as? PropValue.Lit)?.s == "L" } }
    val list = mixedNode(rec) { it.type.contains(".LazyColumn#") }
    val pager = mixedNode(rec) { it.type.contains(".HorizontalPager#") }
    // (1) fillParentMaxWidth into a grid item: refused (a grid item's scope has none); and a Text without it moves fine.
    assertTrue("grid item's has not" in doc.tryApply(DocOp.MoveNode(listText.handle, gridItem.handle, null)).error.orEmpty(), "grid")
    assertEquals(null, doc.tryApply(DocOp.MoveNode(text(rec, "G").handle, mixedNode(rec) { it.type == "lazy:item" && it !== gridItem }.handle, null)).error)
    // (2) the same modifier into a pager's page: refused.
    assertTrue("pager's page content has not" in doc.tryApply(DocOp.MoveNode(listText.handle, page.handle, null)).error.orEmpty(), "page")
    // (3) a page block into a list, and a list's item block into a pager: refused.
    assertTrue("belongs directly in a HorizontalPager" in doc.tryApply(DocOp.MoveNode(page.handle, list.handle, null)).error.orEmpty(), "page->list")
    assertTrue("belongs directly in a LazyColumn" in doc.tryApply(DocOp.MoveNode(listItem.handle, pager.handle, null)).error.orEmpty(), "item->pager")
    // Write-back refuses the same documents (a client could send them).
    val intoGrid = rewrite(rec.root, gridItem.handle) { it.copy(children = it.children + listText.copy(handle = dev.keliver.portal.document.Handle(910))) }
    assertTrue("modifier of LazyItemScope" in refused(mixedScreen, rec, intoGrid), "write-back grid")
    val intoPage = rewrite(rec.root, page.handle) { it.copy(children = it.children + listText.copy(handle = dev.keliver.portal.document.Handle(911))) }
    assertTrue("modifier of LazyItemScope" in refused(mixedScreen, rec, intoPage), "write-back page")
    val pageInList = rewrite(rec.root, list.handle) { it.copy(children = it.children + page.copy(handle = dev.keliver.portal.document.Handle(912))) }
    assertTrue("belongs in a pager" in refused(mixedScreen, rec, pageInList), "write-back page in list")
    // The document itself, untouched, is placed correctly.
    assertEquals(null, LazyPlacement.misfit(rec.root))
  }

  private val animatedScreen = header(
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.lazy.LazyColumn",
    "import dev.keliver.compose.foundation.lazy.grid.GridCells",
    "import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.Modifier",
  ) + """

    @Composable
    fun S(b: SBindings) {
      Column {
        LazyColumn {
          item { Text("L", Modifier.animateItem()) }
          item { Text("L2") }
        }
        LazyVerticalGrid(columns = GridCells.Fixed(2)) {
          item { Text("G", Modifier.animateItem()) }
          item { Text("G2") }
        }
      }
    }

    interface SBindings {
      fun moved()
    }
  """.trimIndent().let { "\n$it\n" }

  // The maintainer's ruling on review 2 (Low 1): the list, grid and staggered `animateItem` are three catalog modifiers; a move that
  // would carry one into another scope is refused in the editor, as write-back refuses it on save. Not retagged.
  @Test fun animateItemMovesWithinItsScopeAndIsRefusedAcrossScopes() {
    val rec = ingest(animatedScreen)
    val doc = document(rec)
    fun item(text: String) = mixedNode(rec) { it.type == "lazy:item" && it.children.filterIsInstance<DocNode.Widget>().any { c -> (c.props["text"] as? PropValue.Lit)?.s == text } }
    // List → grid and grid → list: refused.
    assertTrue("another item scope" in doc.tryApply(DocOp.MoveNode(text(rec, "L").handle, item("G2").handle, null)).error.orEmpty(), "list->grid")
    assertTrue("another item scope" in doc.tryApply(DocOp.MoveNode(text(rec, "G").handle, item("L2").handle, null)).error.orEmpty(), "grid->list")
    // Within its own kind: allowed (list → list's other item, grid → grid's other item).
    assertEquals(null, doc.tryApply(DocOp.MoveNode(text(rec, "L").handle, item("L2").handle, null)).error, "list->list")
    assertEquals(null, doc.tryApply(DocOp.MoveNode(text(rec, "G").handle, item("G2").handle, null)).error, "grid->grid")
    // Write-back refuses the cross-scope document too.
    val gridItem = item("G2")
    val intoGrid = rewrite(rec.root, gridItem.handle) { it.copy(children = it.children + text(rec, "L").copy(handle = dev.keliver.portal.document.Handle(920))) }
    assertTrue("modifier of LazyItemScope" in refused(animatedScreen, rec, intoGrid), "write-back")
  }

  // UiDocument cannot see the catalog, so it names the item-scope modifiers' tags itself; this pins them to the catalog's scopes.
  @Test fun theEditorsItemScopeModifierTagsMatchTheCatalog() {
    val scopes = setOf(LAZY_ITEM_SCOPE, LAZY_GRID_ITEM_SCOPE, LAZY_STAGGERED_GRID_ITEM_SCOPE, CAROUSEL_ITEM_SCOPE)
    val byScope = ComposeIngest.catalog().modifiers.filter { it.scope in scopes }.groupBy({ it.scope }, { it.tag })
    assertEquals(setOf(27, 28, 29, 30), byScope.getValue(LAZY_ITEM_SCOPE).toSet())
    assertEquals(setOf(60), byScope.getValue(LAZY_GRID_ITEM_SCOPE).toSet())
    // MS4-29e: the staggered grids' and carousels' item scopes.
    assertEquals(setOf(61), byScope.getValue(LAZY_STAGGERED_GRID_ITEM_SCOPE).toSet())
    assertEquals(setOf(69, 70), byScope.getValue(CAROUSEL_ITEM_SCOPE).toSet())
    // UiDocument's item-scope modifier names cover every one of them.
    assertEquals(
      setOf("fillParentMaxWidth", "fillParentMaxHeight", "fillParentMaxSize", "animateItem", "maskClip", "maskBorder"),
      ComposeIngest.catalog().modifiers.filter { it.scope in scopes }.map { it.name }.toSet(),
    )
  }

  private fun rewrite(root: DocNode, handle: dev.keliver.portal.document.Handle, f: (DocNode.Widget) -> DocNode.Widget): DocNode = when {
    root !is DocNode.Widget -> root
    root.handle == handle -> f(root)
    else -> root.copy(children = root.children.map { rewrite(it, handle, f) })
  }

  private fun refused(source: String, rec: Recognized, root: DocNode): String {
    val target = UiDocument("s", root, rec.contract, version = 0, nextHandle = 1000)
    val out = WriteBack.attempt(source, target, fileName = "S.kt", base = document(rec))
    return (out as? WriteBack.Outcome.NotSurgical)?.reason ?: error("expected a refusal, got $out")
  }

  // ── KeyboardOptions ─────────────────────────────────────────────────────────────────────────

  private val keyboardScreen = header(
    "import dev.keliver.calls.compose.foundation.text.KeyboardOptions",
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.material3.OutlinedTextField",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.text.input.ImeAction",
    "import dev.keliver.compose.ui.text.input.KeyboardType",
  ) + """

    @Composable
    fun S(b: SBindings) {
      Column {
        Text("Phone")
        OutlinedTextField(
          value = "a",
          onValueChange = { b.moved() },
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        )
      }
    }

    interface SBindings {
      fun moved()
    }
  """.trimIndent().let { "\n$it\n" }

  @Test fun keyboardOptionsReadAndAnEditElsewhereIsSurgical() {
    val rec = ingest(keyboardScreen)
    val field = widgets(rec.root).first { it.type.contains(".OutlinedTextField#") }
    assertTrue((field.props["keyboardOptions"] as PropValue.Lit).s!!.contains("\"call\""), field.props.toString())
    val merged = edit(keyboardScreen, rec, { it.type.contains(".Text#") }, "text", PropValue.Lit("s", s = "Mobile"))
    assertEquals(keyboardScreen.replace("Text(\"Phone\")", "Text(\"Mobile\")"), merged)
  }

  // ── Overload picks ──────────────────────────────────────────────────────────────────────────

  private val overloadScreen = header(
    "import dev.keliver.coil3.compose.AsyncImage",
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.foundation.layout.padding",
    "import dev.keliver.compose.material3.IconButton",
    "import dev.keliver.compose.material3.Text",
    "import dev.keliver.compose.ui.Modifier",
  ) + """

    @Composable
    fun S(b: SBindings) {
      Column(Modifier.padding()) {
        Text("Avatar")
        IconButton(onClick = { b.close() }) { AsyncImage(model = "https://example.com/i.png", contentDescription = null) }
        AsyncImage(model = "https://example.com/a.png", contentDescription = "a", modifier = Modifier.padding())
      }
    }

    interface SBindings {
      fun close()
    }
  """.trimIndent().let { "\n$it\n" }

  @Test fun asyncImageAndEmptyPaddingPickTheOverloadTheCompilerPicks() {
    val rec = ingest(overloadScreen)
    val all = widgets(rec.root)
    val images = all.filter { it.type.contains(".AsyncImage#") }
    assertEquals(2, images.size)
    // Both the call with and the call without a modifier bind to the overload with no placeholder/error (the fewer unused defaults).
    assertEquals(1, images.map { it.type }.distinct().size, images.map { it.type }.toString())
    // WHICH overload: the one without `placeholder`/`error` (the compiler's pick, OverloadResolutionProbeTest).
    val tag = images.first().type.substringAfter('#')
    val picked = ComposeIngest.catalog().widgets.first { it.type.endsWith("#$tag") && it.guest.endsWith(".AsyncImage") }
    assertEquals(null, picked.param("placeholder"))
    assertTrue(all.first { it.type.contains(".Column#") }.modifiers.keys.any { it.contains("padding#") })
    val merged = edit(overloadScreen, rec, { it.type.contains(".Text#") }, "text", PropValue.Lit("s", s = "Me"))
    assertEquals(overloadScreen.replace("Text(\"Avatar\")", "Text(\"Me\")"), merged)
  }
}
