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
import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLSelectElement

/**
 * MS4-30 slice 3: the generated inspector's values and ops. The wire forms asserted here are the ones portal-ingest's
 * InspectorWriteBackTest writes into the source and reads back (JVM, the same codecs): the editor must produce the same
 * bytes on wasm, or the relay's safety net refuses the edit ("its properties would read differently").
 */
class EditorComposeInspectorTest {
  private val material = "dev.keliver.compose.material3"
  private val layout = "dev.keliver.compose.foundation.layout"

  private val catalog = ComposeWidgetCatalog.parseCatalog(
    """
    [{"group":"core","widgets":[
      {"name":"Text","guest":"$material.Text","tag":12,"doc":"Shows text.","params":[
        {"name":"text","kind":"string","type":"kotlin.String"},
        {"name":"modifier","kind":"modifier","default":"Modifier"},
        {"name":"color","kind":"color","type":"dev.keliver.compose.ui.graphics.Color","default":"Color.Unspecified","doc":"The text's colour."},
        {"name":"fontSize","kind":"textUnit","type":"dev.keliver.compose.ui.unit.TextUnit","default":"TextUnit.Unspecified"},
        {"name":"textAlign","kind":"textAlign","type":"dev.keliver.compose.ui.text.style.TextAlign","nullable":true,"default":"null"},
        {"name":"maxLines","kind":"int","type":"kotlin.Int","default":"Int.MAX_VALUE"},
        {"name":"onTextLayout","kind":"unsupported","nullable":true,"default":"null"},
        {"name":"style","kind":"textStyle","type":"dev.keliver.compose.ui.text.TextStyle","default":"LocalTextStyle.current"}]},
      {"name":"Column","guest":"$layout.Column","tag":3,"params":[
        {"name":"modifier","kind":"modifier","default":"Modifier"},
        {"name":"verticalArrangement","kind":"vertical","type":"$layout.Arrangement.Vertical","default":"Arrangement.Top"},
        {"name":"horizontalAlignment","kind":"horizontal","type":"dev.keliver.compose.ui.Alignment.Horizontal","default":"Alignment.Start"},
        {"name":"content","kind":"slot","scope":"$layout.ColumnScope"}]},
      {"name":"Card","guest":"$material.Card","tag":40,"params":[
        {"name":"onClick","kind":"event"},
        {"name":"content","kind":"slot","scope":"$layout.ColumnScope"}]},
      {"name":"Scaffold","guest":"$material.Scaffold","tag":50,"params":[
        {"name":"topBar","kind":"slot","optional":true,"default":"{}"},
        {"name":"content","kind":"slot","scope":"$layout.PaddingValues"}]},
      {"name":"LazyColumn","guest":"dev.keliver.compose.foundation.lazy.LazyColumn","tag":30,"params":[
        {"name":"contentPadding","kind":"paddingValues","type":"$layout.PaddingValues","default":"PaddingValues(0.dp)"},
        {"name":"content","kind":"lazy-content"}]}
    ],"modifiers":[
      {"name":"padding","guest":"$layout.padding","tag":2,"params":[{"name":"all","kind":"dp","type":"dev.keliver.compose.ui.unit.Dp"}]},
      {"name":"size","guest":"$layout.size","tag":5,"params":[{"name":"size","kind":"dp","type":"dev.keliver.compose.ui.unit.Dp"}]}
    ]}]
    """.trimIndent(),
  )

  private val text = "$material.Text#12"
  private val column = "$layout.Column#3"
  private val lazyColumn = "dev.keliver.compose.foundation.lazy.LazyColumn#30"

  // ── Wire forms (as portal-ingest writes and reads them) ──

  @Test fun encodersWriteTheFormsIngestReads() {
    assertEquals("4", dpJson(4.0))
    assertEquals("\"18sp\"", textUnitJson(18.0, em = false))
    assertEquals("\"1.5em\"", textUnitJson(1.5, em = true))
    assertEquals((0xFF445566L).toString(), argbColorJson(0xFF445566L.toInt()))
    assertEquals("""{"rr":[12,12,12,12]}""", cornerShapeJson(12.0, cut = false))
    assertEquals("[16,8,16,8]", paddingJson(16.0, 8.0, 16.0, 8.0))
    assertEquals("[10,90]", floatRangeJson(10.0, 90.0))
    assertEquals("""{"sp":12}""", spacedByJson(12.0, horizontal = false))
    assertEquals("\"Filled.Home\"", iconJson("Icons.Filled.Home"))
    assertEquals("\"AutoMirrored.Filled.ArrowBack\"", iconJson("AutoMirrored.Filled.ArrowBack"))
  }

  @Test fun choicesWriteTheCodecsBytes() {
    // A bias is a Float the codec writes as `1.0`: `[1,1]` would read back differently and be refused.
    assertEquals("[1.0,1.0]", ALIGNMENT_CHOICES.single { it.label == "BottomEnd" }.json)
    assertEquals("0.0", HORIZONTAL_ALIGNMENT_CHOICES.single { it.label == "CenterHorizontally" }.json)
    assertEquals("\"sb\"", arrangementChoices(horizontal = false).single { it.label == "SpaceBetween" }.json)
    assertEquals(listOf("Top", "Bottom", "Center", "SpaceBetween", "SpaceAround", "SpaceEvenly"), arrangementChoices(false).map { it.label })
    assertEquals(listOf("Start", "End"), arrangementChoices(true).take(2).map { it.label })
    assertEquals("3", enumChoices("textAlign").single { it.label == "Center" }.json)
    assertEquals("""{"ref":"colorScheme.primary"}""", THEME_COLOR_CHOICES.single { it.label == "primary" }.json)
    assertEquals(9, enumChoices("fontWeight").size)
    assertTrue(enumChoices("nope").isEmpty())
    assertTrue(SHAPE_CHOICES.any { it.label == "Theme medium" })
  }

  @Test fun decodersReadWhatTheEncodersWrite() {
    assertEquals(4.0, dpOf(dpJson(4.0)))
    assertEquals(18.0 to false, textUnitOf(textUnitJson(18.0, false)))
    assertEquals(1.5 to true, textUnitOf(textUnitJson(1.5, true)))
    assertNull(textUnitOf("\"u\""))
    assertEquals(0xFF445566L.toInt(), argbOf(argbColorJson(0xFF445566L.toInt())))
    assertNull(argbOf("""{"ref":"colorScheme.primary"}"""))
    assertEquals("colorScheme.primary", colorRefOf("""{"ref":"colorScheme.primary","a":0.5}"""))
    assertEquals(12.0 to false, cornerShapeOf(cornerShapeJson(12.0, false)))
    assertEquals(6.0 to true, cornerShapeOf(cornerShapeJson(6.0, true)))
    assertNull(cornerShapeOf("""{"rr":[1,2,3,4]}"""), "unequal corners are code")
    assertNull(cornerShapeOf("""{"rr":["50%","50%","50%","50%"]}"""), "percent corners are code")
    assertEquals(listOf(16.0, 8.0, 16.0, 8.0), paddingOf(paddingJson(16.0, 8.0, 16.0, 8.0)))
    assertNull(paddingOf("7"), "a host's padding handle")
    assertEquals(10.0 to 90.0, floatRangeOf(floatRangeJson(10.0, 90.0)))
    assertEquals("Filled.Home", iconOf("\"Filled.Home\""))
    assertEquals(12.0, spacedByOf(spacedByJson(12.0, false)))
    assertNull(spacedByOf("\"sb\""))
  }

  @Test fun anIconIsThemeAndName() {
    assertNull(iconJson("Search"))
    assertNull(iconJson("Fancy.Search"))
    assertNull(iconJson("Filled.search"))
    assertNull(iconJson("Outlined.Filled.Search"))
  }

  @Test fun aChoiceMatchesByValue() {
    assertEquals("BottomEnd", choiceOf(ALIGNMENT_CHOICES, "[1,1]")?.label)
    assertEquals("Center", choiceOf(enumChoices("textAlign"), "3")?.label)
    assertNull(choiceOf(ALIGNMENT_CHOICES, "[0.3,1]"))
    assertNull(choiceOf(ALIGNMENT_CHOICES, null))
  }

  @Test fun eachKindHasItsControl() {
    fun of(name: String) = composeControlOf(catalog.entry(text)!!.params.single { it.name == name })
    assertEquals(ComposeControl.Text, of("text"))
    assertNull(of("modifier"))
    assertEquals(ComposeControl.Color, of("color"))
    assertEquals(ComposeControl.TextUnit, of("fontSize"))
    assertEquals(ComposeControl.Enum, of("textAlign"))
    assertEquals(ComposeControl.Int, of("maxLines"))
    assertNull(of("onTextLayout"))
    assertEquals(ComposeControl.Code, of("style"))
    val col = catalog.entry(column)!!.params
    assertEquals(ComposeControl.VerticalArrangement, composeControlOf(col.single { it.name == "verticalArrangement" }))
    assertEquals(ComposeControl.HorizontalAlignment, composeControlOf(col.single { it.name == "horizontalAlignment" }))
    assertEquals(ComposeControl.Padding, composeControlOf("paddingValues", null))
    assertEquals(ComposeControl.FloatRange, composeControlOf("closedFloatingPointRange", null))
    assertEquals(ComposeControl.Icon, composeControlOf("imageVector", null))
    assertEquals(ComposeControl.Shape, composeControlOf("shape", null))
    assertEquals(ComposeControl.Alignment, composeControlOf("alignment", null))
    assertNull(composeControlOf("event", null))
    assertNull(composeControlOf("lazy-content", null))
  }

  // ── Outline ──

  @Test fun theOutlineNamesGeneratedNodesByTheirCall() {
    assertEquals("Text", outlineLabel(text))
    assertEquals("item", outlineLabel("lazy:item"))
    assertEquals("items", outlineLabel("lazy:items"))
    assertEquals("topBar", outlineLabel("slot:topBar"))
    assertEquals("Screen body", outlineLabel("Column", synthetic = true))
    assertEquals("Column", outlineLabel("Column"), "a legacy type is left as it is")
    val items = mapOf("items" to PropValue.Lit("s", s = "b.messages"), "item" to PropValue.Lit("s", s = "m"))
    assertEquals("b.messages { m -> }", lazyHint(items, "lazy:items"))
    assertNull(lazyHint(emptyMap(), "lazy:item"))
    assertEquals("page", outlineLabel("lazy:page"))
    assertEquals("{ page -> }", lazyHint(mapOf("item" to PropValue.Lit("s", s = "page")), "lazy:page"))
  }

  @Test fun aPagersPageBlockIsNotMovedOrAdded() {
    val pager = w(20, "dev.keliver.compose.foundation.pager.HorizontalPager#60", w(21, "lazy:page", w(22, text)))
    val host = panel(pager.children[0] as DocNode.Widget, pager)
    assertEquals(0, host.querySelectorAll("button").length)
  }

  @Test fun whatTakesChildren() {
    assertTrue(composeAcceptsChildren(column, catalog), "one content slot")
    assertTrue(composeAcceptsChildren(lazyColumn, catalog), "lazy content")
    assertTrue(composeAcceptsChildren("lazy:item", catalog))
    assertTrue(composeAcceptsChildren("slot:topBar", catalog))
    assertFalse(composeAcceptsChildren(text, catalog))
    assertFalse(composeAcceptsChildren("$material.Scaffold#50", catalog), "two slots: its slot nodes take children")
    assertFalse(composeAcceptsChildren(column, null), "no metadata: nothing is offered")
    assertFalse(composeAcceptsChildren("Column", catalog), "legacy types are the legacy catalog's")
    assertTrue(isLazyList(lazyColumn))
    assertTrue(isLazyList("dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid#31"))
    assertFalse(isLazyList("dev.keliver.compose.foundation.pager.HorizontalPager#60"), "a pager's content is one page block")
    assertFalse(isLazyList(column))
  }

  @Test fun aGeneratedRootTakesNewNodesOnlyWhenItTakesChildren() {
    assertTrue(generatedRootTakesChildren(column, catalog))
    assertFalse(generatedRootTakesChildren("$material.Scaffold#50", catalog), "a Scaffold root: its slots are nodes of their own")
    assertFalse(generatedRootTakesChildren("Column", catalog), "a legacy root")
  }

  @Test fun theInspectedNodes() {
    assertTrue(usesComposeInspector(DocNode.Widget(Handle(1), text)))
    assertTrue(usesComposeInspector(DocNode.Widget(Handle(1), "lazy:item")))
    assertTrue(usesComposeInspector(DocNode.Widget(Handle(1), "slot:topBar")))
    assertTrue(usesComposeInspector(DocNode.Widget(Handle(1), "Column", synthetic = true)))
    assertFalse(usesComposeInspector(DocNode.Widget(Handle(1), "Column")))
    assertFalse(usesComposeInspector(DocNode.RawCode(Handle(1), "x()")))
    assertFalse(usesComposeInspector(null))
  }

  // ── Ops ──

  private fun w(h: Long, type: String, vararg children: DocNode, props: Map<String, PropValue> = emptyMap(), modifiers: Map<String, PropValue> = emptyMap()) =
    DocNode.Widget(Handle(h), type, props = props, modifiers = modifiers, children = children.toList())

  @Test fun removingAModifierElementRenumbersTheRest() {
    val node = w(
      1,
      text,
      modifiers = mapOf(
        "0:padding#2" to PropValue.Lit("b", b = true),
        "0:padding#2.all" to PropValue.Lit("c", s = "8"),
        "1:size#5" to PropValue.Lit("b", b = true),
        "1:size#5.size" to PropValue.Lit("c", s = "24"),
      ),
    )
    assertEquals(listOf("0:padding#2", "1:size#5"), modifierElements(node).map { it.first })
    val ops = removeModifierElementOps(node, "0:padding#2")
    assertEquals(
      listOf<DocOp>(
        DocOp.RemoveModifier(Handle(1), "0:padding#2"),
        DocOp.RemoveModifier(Handle(1), "0:padding#2.all"),
        DocOp.RemoveModifier(Handle(1), "1:size#5"),
        DocOp.RemoveModifier(Handle(1), "1:size#5.size"),
        DocOp.SetModifier(Handle(1), "0:size#5", PropValue.Lit("b", b = true)),
        DocOp.SetModifier(Handle(1), "0:size#5.size", PropValue.Lit("c", s = "24")),
      ),
      ops,
    )
    assertEquals(
      listOf<DocOp>(DocOp.RemoveModifier(Handle(1), "1:size#5"), DocOp.RemoveModifier(Handle(1), "1:size#5.size")),
      removeModifierElementOps(node, "1:size#5"),
    )
  }

  @Test fun aParameterOrAModifierArgumentIsSetAndReset() {
    val v = PropValue.Lit("c", s = "4")
    assertEquals(DocOp.SetProp(Handle(3), "tonalElevation", v), composeSetOp(3, "tonalElevation", v))
    assertEquals(DocOp.SetModifier(Handle(3), "0:padding#2.all", v), composeSetOp(3, "all", v, "0:padding#2"))
    assertEquals(DocOp.RemoveProp(Handle(3), "textAlign"), composeRemoveOp(3, "textAlign"))
  }

  private val list = w(
    10,
    lazyColumn,
    w(11, "lazy:item", w(12, text)),
    w(13, "lazy:items", w(14, text)),
    w(15, "lazy:item", w(16, text), w(17, text)),
  )

  @Test fun aBlockMovesAmongItsListsBlocks() {
    assertEquals(DocOp.MoveNode(Handle(13), Handle(10), null), moveBlockOp(list, Handle(13), up = true))
    assertEquals(DocOp.MoveNode(Handle(13), Handle(10), Handle(15)), moveBlockOp(list, Handle(13), up = false))
    assertEquals(DocOp.MoveNode(Handle(11), Handle(10), Handle(13)), moveBlockOp(list, Handle(11), up = false))
    assertNull(moveBlockOp(list, Handle(11), up = true))
    assertNull(moveBlockOp(list, Handle(15), up = false))
  }

  @Test fun anItemBlockIsAddedEmpty() {
    assertEquals(DocOp.InsertNode(Handle(10), Handle(15), DocNode.Widget(Handle(0), "lazy:item")), addItemBlockOp(list))
    assertEquals(DocOp.InsertNode(Handle(10), Handle(11), DocNode.Widget(Handle(0), "lazy:item")), addItemBlockOp(list, Handle(11)))
  }

  @Test fun movingTheLastStatementOutOfAnItemBlockTakesTheBlock() {
    val move = DocOp.MoveNode(Handle(12), Handle(15), Handle(16))
    assertEquals(listOf(move, DocOp.DeleteNode(Handle(11))), withEmptiedItemBlock(list, 12, 15, move))
    val stay = DocOp.MoveNode(Handle(16), Handle(11), Handle(12))
    assertEquals(listOf(stay), withEmptiedItemBlock(list, 16, 11, stay), "its block keeps a statement")
    val inside = DocOp.MoveNode(Handle(12), Handle(11), null)
    assertEquals(listOf(inside), withEmptiedItemBlock(list, 12, 11, inside), "a move within the block")
    val fromItems = DocOp.MoveNode(Handle(14), Handle(15), null)
    assertEquals(listOf(fromItems), withEmptiedItemBlock(list, 14, 15, fromItems), "items(…) is the author's list: never deleted here")
  }

  @Test fun parentsAndHandles() {
    assertEquals(Handle(15), docParentOf(list, 17)?.handle)
    assertEquals(Handle(10), docParentOf(list, 11)?.handle)
    assertNull(docParentOf(list, 10))
    assertEquals(lazyColumn, (findDocNode(list, 10) as DocNode.Widget).type)
    assertEquals(setOf(10L, 11L, 12L, 13L, 14L, 15L, 16L, 17L), docWidgetsByHandle(list).keys)
  }

  // ── The panel ──

  private fun panel(node: DocNode.Widget, root: DocNode = node, sent: MutableList<List<DocOp>> = mutableListOf()): HTMLElement {
    val host = document.createElement("div") as HTMLElement
    renderComposeInspector(host, node, ComposeInspectorEnv(catalog, root) { sent += it })
    return host
  }

  @Test fun theMadeUpRootOffersNoControls() {
    val root = w(1, "Column", w(2, text), w(3, text)).copy(synthetic = true)
    val host = panel(root)
    assertTrue("Screen body" in host.textContent.orEmpty())
    assertEquals(0, host.querySelectorAll("input, select, textarea, button").length, "U71: nothing that does nothing")
  }

  @Test fun aWidgetShowsItsKdocKindsAndDefaults() {
    val node = w(2, text, props = mapOf("text" to PropValue.Lit("s", s = "Hi"), "textAlign" to PropValue.Lit("c", s = "3")))
    val host = panel(node)
    val all = host.textContent.orEmpty()
    assertTrue("Shows text." in all, all)
    assertTrue("core · #12" in all, all)
    assertTrue("default: Color.Unspecified" in all, all)
    assertTrue("Not editable here (no generated value): onTextLayout" in all, all)
    val align = host.querySelectorAll("select").let { s -> (0 until s.length).map { s.item(it) as HTMLSelectElement } }
      .single { sel -> (0 until sel.options.length).any { sel.options.item(it)?.textContent == "Justify" } }
    assertEquals("3", align.value, "TextAlign.Center is selected")
  }

  @Test fun pickingAChoiceSendsItsWire() {
    val sent = mutableListOf<List<DocOp>>()
    val node = w(2, column)
    val host = panel(node, sent = sent)
    val sel = host.querySelectorAll("select").let { s -> (0 until s.length).map { s.item(it) as HTMLSelectElement } }
      .single { sel -> (0 until sel.options.length).any { sel.options.item(it)?.textContent == "CenterHorizontally" } }
    sel.value = HORIZONTAL_ALIGNMENT_CHOICES.single { it.label == "CenterHorizontally" }.json
    sel.dispatchEvent(org.w3c.dom.events.Event("change"))
    assertEquals(listOf(listOf<DocOp>(DocOp.SetProp(Handle(2), "horizontalAlignment", PropValue.Lit("c", s = "0.0")))), sent)
  }

  @Test fun aSetValueTheControlCannotShowIsShownAsCodeNotAnEmptyControl() {
    // Color.Unspecified, a text unit "u", an icon in code, a padding in code: D6, loud.
    assertTrue(undecodable(ComposeControl.Color, "\"u\""))
    assertFalse(undecodable(ComposeControl.Color, "4279312947"))
    assertTrue(undecodable(ComposeControl.TextUnit, "\"u\""))
    assertFalse(undecodable(ComposeControl.TextUnit, "\"16sp\""))
    assertTrue(undecodable(ComposeControl.Icon, "{\"code\":\"myIcon\"}"))
    assertTrue(undecodable(ComposeControl.Padding, "{\"code\":\"insets\"}"))
    assertFalse(undecodable(ComposeControl.Padding, "[8.0,8.0,8.0,8.0]"))
    val node = w(2, "$material.Text#12").copy(props = mapOf("color" to PropValue.Lit("c", s = "\"u\"")))
    assertTrue("Other (in code)" in panel(node).textContent.orEmpty())
  }

  @Test fun anUnknownWidgetSaysWhy() {
    val all = panel(w(2, "$material.Nope#99")).textContent.orEmpty()
    assertTrue("Not a widget of this app's generated groups" in all, all)
  }

  @Test fun anItemBlockMovesAndAddsBlocks() {
    val sent = mutableListOf<List<DocOp>>()
    val host = panel(list.children[2] as DocNode.Widget, list, sent)
    val buttons = host.querySelectorAll("button").let { b -> (0 until b.length).map { b.item(it) as HTMLElement } }
    buttons.single { it.textContent == "↑" }.click()
    buttons.single { it.textContent == "+ item block after" }.click()
    assertTrue(buttons.single { it.textContent == "↓" }.hasAttribute("disabled"), "the last block")
    assertEquals(
      listOf(
        listOf<DocOp>(DocOp.MoveNode(Handle(15), Handle(10), Handle(11))),
        listOf<DocOp>(DocOp.InsertNode(Handle(10), Handle(15), DocNode.Widget(Handle(0), "lazy:item"))),
      ),
      sent,
    )
  }
}
