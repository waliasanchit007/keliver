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
    val chosen = column.modifiers.keys.filter { it.contains("animateContentSize#") && '.' !in it }
    assertEquals(1, chosen.size, column.modifiers.keys.toString())
    val tag = chosen.single().substringAfter('#').toInt()
    val overloads = ComposeIngest.catalog().modifiersNamed("animateContentSize")
    assertEquals(listOf(34, 35), overloads.map { it.tag }.sorted())
    // Tag 34 takes the animation spec alone; tag 35 adds the alignment.
    assertEquals(34, tag)
    assertEquals(null, overloads.single { it.tag == 34 }.param("alignment"))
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
    assertTrue(out is WriteBack.Outcome.NotSurgical && "code the editor keeps as written" in out.reason, out.toString())
  }

  @Test fun aStateFactoryReadsAsCodeAndSpellsBackVerbatim() {
    val scroll = "dev.keliver.compose.foundation.ScrollState"
    val read = ComposeValues.read(expr("rememberScrollState(initial = 120)"), scroll) as ComposeValues.Read.Ok
    assertEquals("rememberScrollState(initial = 120)", ComposeValues.spell(scroll, read.json).text)
    assertTrue(ComposeValues.read(expr("someOtherState"), scroll) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("rememberLazyListState()"), scroll) is ComposeValues.Read.No)
  }

  // ── Review fixes (2026-12-12): lazy placement, literal-only state factories, byte-for-byte range spellings ──

  private fun document(rec: Recognized) = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)

  private fun node(rec: Recognized, match: (DocNode.Widget) -> Boolean): DocNode.Widget = widgets(rec.root).first(match)

  /** [root] with the node [handle] rewritten by [f] (a document a client could send, which the document layer's ops would refuse). */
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

  @Test fun writeBackRefusesContentThatIsNotAnItemBlockInsideALazyList() {
    val rec = ingest(listScreen)
    val list = node(rec) { it.type.contains(".LazyColumn#") }
    val inbox = node(rec) { it.type.contains(".Text#") }
    val reason = refused(listScreen, rec, rewrite(rec.root, list.handle) { it.copy(children = it.children + inbox.copy(handle = dev.keliver.portal.document.Handle(900))) })
    assertTrue("holds `item { }`" in reason, reason)
  }

  @Test fun writeBackRefusesAnItemBlockOutsideALazyList() {
    val rec = ingest(listScreen)
    val column = node(rec) { it.type.contains(".Column#") }
    val item = node(rec) { it.type == "lazy:item" }
    val reason = refused(listScreen, rec, rewrite(rec.root, column.handle) { it.copy(children = it.children + item.copy(handle = dev.keliver.portal.document.Handle(901))) })
    assertTrue("outside a LazyColumn/LazyRow's content" in reason, reason)
  }

  @Test fun writeBackRefusesAnItemVariableReadOutsideItsItemsBlock() {
    val rec = ingest(listScreen)
    val inbox = node(rec) { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Inbox" }
    val reason = refused(listScreen, rec, rewrite(rec.root, inbox.handle) { it.copy(props = it.props + ("text" to PropValue.Bind("m.title"))) })
    assertTrue("reads `m`, the item of an items block" in reason, reason)
  }

  @Test fun writeBackRefusesALazyItemScopeModifierOutsideAnItem() {
    val rec = ingest(listScreen)
    val inItem = node(rec) { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Header" }
    val inbox = node(rec) { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Inbox" }
    val reason = refused(listScreen, rec, rewrite(rec.root, inbox.handle) { it.copy(modifiers = inItem.modifiers) })
    assertTrue("LazyItemScope modifier" in reason, reason)
  }

  @Test fun theEditorRefusesTheSameMovesAndNotTheLegitimateOnes() {
    val rec = ingest(listScreen)
    val doc = document(rec)
    val list = node(rec) { it.type.contains(".LazyColumn#") }
    val column = node(rec) { it.type.contains(".Column#") }
    val inbox = node(rec) { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Inbox" }
    val header = node(rec) { it.type.contains(".Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Header" }
    val items = node(rec) { it.type == "lazy:items" }
    val bound = items.children.filterIsInstance<DocNode.Widget>().single()
    val item = node(rec) { it.type == "lazy:item" }
    // (i) other content into a LazyColumn; (ii) an item block out of it; the item variable and the item scope out of their block.
    assertTrue("holds `item { }`" in doc.tryApply(DocOp.MoveNode(inbox.handle, list.handle, null)).error.orEmpty())
    assertTrue("belongs directly in a LazyColumn" in doc.tryApply(DocOp.MoveNode(item.handle, column.handle, null)).error.orEmpty())
    // The item variable's move is the editor's DeclarationScope check (the forEach's check, extended to items blocks).
    val leaving = DeclarationScope.problem(doc, doc.apply(DocOp.MoveNode(bound.handle, column.handle, null)).doc)
    assertTrue(leaving != null && "item `m` of an items block" in leaving, leaving.toString())
    assertEquals(null, DeclarationScope.problem(doc, doc.apply(DocOp.MoveNode(bound.handle, items.handle, null)).doc))
    assertTrue("LazyItemScope modifier" in doc.tryApply(DocOp.MoveNode(header.handle, column.handle, null)).error.orEmpty())
    // Legitimate: reordering the blocks of the list, and a Text moved from one item block to another.
    assertEquals(null, doc.tryApply(DocOp.MoveNode(item.handle, list.handle, items.handle)).error)
    assertEquals(null, doc.tryApply(DocOp.MoveNode(header.handle, items.handle, null)).error)
  }

  @Test fun anItemVariableIsInScopeInsideItsItemsBlockForTheDocumentLayer() {
    val rec = ingest(listScreen)
    val doc = document(rec)
    val bound = node(rec) { it.type == "lazy:items" }.children.filterIsInstance<DocNode.Widget>().single()
    // `m.title` is read inside `items { m -> }`: the document layer does not call it "outside a Repeat".
    assertEquals(null, doc.tryApply(DocOp.SetProp(bound.handle, "text", PropValue.Bind("m.title"))).error)
    // The index of `itemsIndexed { i, m -> }` is declared by its block too.
    val indexed = node(rec) { it.type == "lazy:itemsIndexed" }
    assertEquals(PropValue.Lit("s", s = "i"), indexed.props["index"])
  }

  @Test fun anEditInsideTheSecondOfTwoIdenticalItemTextsLandsOnThatOne() {
    val rec = ingest(listScreen)
    val original = document(rec)
    // `items(b.messages) { m -> Text(m.title) }` and `itemsIndexed(b.messages) { i, m -> Text(m.title) }`: two identical statements.
    val second = widgets(rec.root).filter { it.type.contains(".Text#") && it.props["text"] == PropValue.Bind("m.title") }.last()
    val edited = original.apply(DocOp.SetProp(second.handle, "maxLines", PropValue.Lit("i", i = 2))).doc
    val merged = (WriteBack.attempt(listScreen, edited, fileName = "S.kt", base = original) as? WriteBack.Outcome.Merged)?.text ?: error("refused")
    val at = listScreen.lastIndexOf("Text(m.title)")
    assertEquals(listScreen.substring(0, at) + "Text(m.title, maxLines = 2)" + listScreen.substring(at + "Text(m.title)".length), merged)
    assertEquals(1, Regex(Regex.escape("Text(m.title)")).findAll(merged).count()) // the first, unedited, is still there once
  }

  private val spelledRanges = header(
    "import dev.keliver.compose.foundation.layout.Column",
    "import dev.keliver.compose.material3.ExperimentalMaterial3Api",
    "import dev.keliver.compose.material3.RangeSlider",
    "import dev.keliver.compose.material3.Text",
  ) + """

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun S(b: SBindings) {
      Column {
        Text("Price")
        RangeSlider(value = 0F..1F, onValueChange = { b.moved() }, valueRange = -1f..-0.5f)
      }
    }

    interface SBindings {
      fun moved()
    }
  """.trimIndent().let { "\n$it\n" }

  @Test fun rangesAreKeptByteForByteBesideASiblingEdit() {
    val rec = ingest(spelledRanges)
    val slider = widgets(rec.root).single { it.type.contains(".RangeSlider#") }
    assertEquals("[0,1]", (slider.props.getValue("value") as PropValue.Lit).s)
    assertEquals("[-1,-0.5]", (slider.props.getValue("valueRange") as PropValue.Lit).s)
    val merged = editText(spelledRanges, rec, "Text", "text", PropValue.Lit("s", s = "Budget"))
    assertEquals(spelledRanges.replace("Text(\"Price\")", "Text(\"Budget\")"), merged)
    assertTrue("0F..1F" in merged && "-1f..-0.5f" in merged)
  }

  @Test fun aStateFactoryIsReadOnlyWhenEveryArgumentIsALiteral() {
    val scroll = "dev.keliver.compose.foundation.ScrollState"
    val lazy = "dev.keliver.compose.foundation.lazy.LazyListState"
    for (ok in listOf("rememberScrollState()", "rememberScrollState(initial = 120)", "rememberScrollState(-1)")) {
      assertTrue(ComposeValues.read(expr(ok), scroll) is ComposeValues.Read.Ok, ok)
    }
    val no = ComposeValues.read(expr("rememberLazyListState(initialFirstVisibleItemIndex = b.start)"), lazy) as ComposeValues.Read.No
    assertTrue("is not a literal" in no.why && "out of scope after a move" in no.why, no.why)
    assertTrue(ComposeValues.read(expr("rememberScrollState(initial = start)"), scroll) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("rememberScrollState(\"\$x\".length)"), scroll) is ComposeValues.Read.No)
    // A trailing lambda is no literal either: `rememberPagerState { 3 }` is not read.
    assertTrue(ComposeValues.read(expr("rememberPagerState { 3 }"), "dev.keliver.compose.foundation.pager.PagerState") is ComposeValues.Read.No)
    // The `{"code":…}` spelling is for `<X>State` types only.
    val json = (ComposeValues.read(expr("rememberScrollState()"), scroll) as ComposeValues.Read.Ok).json
    assertTrue(runCatching { ComposeValues.spell("dev.keliver.compose.ui.unit.Dp", json) }.isFailure)
  }

  @Test fun aBindingArgumentOfAStateFactoryStaysRawCodeInAScreen() {
    val source = listScreen.replace("rememberLazyListState()", "rememberLazyListState(initialFirstVisibleItemIndex = b.messages.size)")
    val rec = Recognizer.recognize("app/screens/S.kt", source) ?: error("no screen")
    assertTrue(rec.rawReasons.any { "is not a literal" in it && "rememberLazyListState" in it }, rec.rawReasons.toString())
  }

  @Test fun pagerContentIsNotReadWithTheLazyListRules() {
    val source = header(
      "import dev.keliver.compose.foundation.pager.HorizontalPager",
      "import dev.keliver.compose.foundation.pager.rememberPagerState",
      "import dev.keliver.compose.material3.Text",
    ) + """

      @Composable
      fun S(b: SBindings) {
        HorizontalPager(state = rememberPagerState(0)) { page -> Text("p") }
      }

      interface SBindings {
        fun moved()
      }
    """.trimIndent().let { "\n$it\n" }
    val rec = Recognizer.recognize("app/screens/S.kt", source) ?: error("no screen")
    assertTrue(raws(rec.root).isNotEmpty())
    // The state reads (a literal argument), so the call reaches the content block, whose own reason says why it is not read.
    assertTrue(rec.rawReasons.any { "`pageContent` is HorizontalPager's content block" in it && "LazyColumn and LazyRow only" in it }, rec.rawReasons.toString())
    assertTrue(rec.rawReasons.none { "takes no trailing lambda" in it || "lazy list's content" in it }, rec.rawReasons.toString())
    assertTrue(widgets(rec.root).none { it.type.startsWith("lazy:") })
  }

  @Test fun aForEachItemOfTheSameNameDoesNotBlockWriteBackBesideAnItemsBlock() {
    val source = header(
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.foundation.lazy.LazyRow",
      "import dev.keliver.compose.foundation.lazy.items",
      "import dev.keliver.compose.material3.Text",
    ) + """

      @Composable
      fun S(b: SBindings) {
        Column {
          Text("Inbox")
          LazyRow {
            items(b.messages) { Text(it.title) }
          }
          b.tags.forEach { Text(it.name) }
        }
      }

      interface SBindings {
        val messages: List<Message>
        val tags: List<Tag>
      }

      data class Message(val title: String)

      data class Tag(val name: String)
    """.trimIndent().let { "\n$it\n" }
    val rec = ingest(source)
    assertEquals(listOf("lazy:items"), widgets(rec.root).map { it.type }.filter { it.startsWith("lazy:") })
    assertTrue(widgets(rec.root).any { it.type == "Repeat" })
    val merged = editText(source, rec, "Text", "text", PropValue.Lit("s", s = "Top"))
    assertEquals(source.replace("Text(\"Inbox\")", "Text(\"Top\")"), merged)
    // The item of the forEach is not the items block's: moving the items block's Text out of it is still refused.
    val doc = document(rec)
    val bound = widgets(rec.root).first { it.type == "lazy:items" }.children.filterIsInstance<DocNode.Widget>().single()
    val column = widgets(rec.root).first { it.type.contains(".Column#") }
    val leaving = DeclarationScope.problem(doc, doc.apply(DocOp.MoveNode(bound.handle, column.handle, null)).doc)
    assertTrue(leaving != null && "item `it` of an items block" in leaving, leaving.toString())
  }

  @Test fun theOverloadPrefixRuleNeedsTheSameTypesOnTheSharedParameters() {
    fun catalog(secondType: String): ComposeCatalog {
      val extra = ComposeCatalog.parse(
        """{"group": "fx", "widgets": [], "modifiers": [
        {"name": "wobble", "compose": "x.wobble", "guest": "dev.keliver.compose.ui.wobble", "tag": 901, "params": [
          {"name": "spec", "kind": "int", "type": "kotlin.Int", "default": "0", "defaultCase": "literal"}]},
        {"name": "wobble", "compose": "x.wobble", "guest": "dev.keliver.compose.ui.wobble", "tag": 902, "params": [
          {"name": "spec", "kind": "$secondType", "type": "kotlin.${secondType.replaceFirstChar { it.uppercase() }}", "default": "0", "defaultCase": "literal"},
          {"name": "alignment", "kind": "int", "type": "kotlin.Int", "default": "0", "defaultCase": "literal"}]}
      ]}""",
      )
      val base = ComposeIngest.catalog()
      return ComposeCatalog(base.widgets, base.modifiers + extra.modifiers, base.factories)
    }
    fun reasons(c: ComposeCatalog) = ComposeIngest.with(c) {
      val src = header(
        "import dev.keliver.compose.ui.wobble",
        "import dev.keliver.compose.ui.Modifier",
        "import dev.keliver.compose.foundation.layout.Column",
      ) + "\n\n@Composable\nfun S(b: SBindings) {\n  Column(Modifier.wobble()) {}\n}\n\ninterface SBindings { fun moved() }\n"
      Recognizer.recognize("app/screens/S.kt", src)?.rawReasons.orEmpty()
    }
    // Same names and types: the shorter overload wins. Same names, a different type: still ambiguous.
    assertTrue(reasons(catalog("int")).none { "ambiguous" in it }, reasons(catalog("int")).toString())
    assertTrue(reasons(catalog("boolean")).any { "ambiguous between overloads #901, #902" in it }, reasons(catalog("boolean")).toString())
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
