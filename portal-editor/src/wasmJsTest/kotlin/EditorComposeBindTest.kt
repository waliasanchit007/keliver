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
import androidx.compose.ui.geometry.Rect
import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.document.Contract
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
import org.w3c.dom.HTMLTextAreaElement
import org.w3c.dom.events.KeyboardEvent
import org.w3c.dom.events.KeyboardEventInit

/**
 * MS4-30: the generated editor's in-place text edit, the `@` bind / unbind controls of its inspector, and the palette's count: the
 * features the 0.4 editor had on its legacy tree. The relay's side (a bind spelled `b.field`, a required argument's refusal) is
 * pinned by portal-ingest's ComposeWriteBackTest.
 */
class EditorComposeBindTest {
  private val material = "dev.keliver.compose.material3"

  private val catalog = ComposeWidgetCatalog.parseCatalog(
    """
    [{"group":"core","widgets":[
      {"name":"Text","guest":"$material.Text","tag":12,"params":[
        {"name":"text","kind":"string","type":"kotlin.String"},
        {"name":"modifier","kind":"modifier","default":"Modifier"},
        {"name":"color","kind":"color","type":"dev.keliver.compose.ui.graphics.Color","default":"Color.Unspecified"},
        {"name":"maxLines","kind":"int","type":"kotlin.Int","default":"Int.MAX_VALUE"}]},
      {"name":"Badge","guest":"$material.Badge","tag":13,"params":[
        {"name":"label","kind":"string","type":"kotlin.String"},
        {"name":"count","kind":"int","type":"kotlin.Int"}]},
      {"name":"Pair","guest":"$material.Pair","tag":14,"params":[
        {"name":"first","kind":"string","type":"kotlin.String"},
        {"name":"second","kind":"string","type":"kotlin.String"}]},
      {"name":"Named","guest":"$material.Named","tag":15,"params":[
        {"name":"first","kind":"string","type":"kotlin.String"},
        {"name":"text","kind":"string","type":"kotlin.String"}]}
    ],"modifiers":[]}]
    """.trimIndent(),
  )

  private val text = "$material.Text#12"
  private val badge = "$material.Badge#13"
  private val pair = "$material.Pair#14"
  private val named = "$material.Named#15"

  private val contract = Contract(fields = mapOf("title" to "String", "subtitle" to "String", "lines" to "Int", "open" to "Boolean"))

  private fun lit(s: String) = PropValue.Lit("s", s = s)

  private fun w(h: Long, type: String, props: Map<String, PropValue> = emptyMap()) = DocNode.Widget(Handle(h), type, props = props)

  // ── Which widgets are edited in place ──

  @Test fun theRequiredLiteralStringIsWhatIsEditedInPlace() {
    assertEquals("text", inlineTextKey(w(2, text, mapOf("text" to lit("Hi"))), catalog.entry(text)))
    assertEquals("label", inlineTextKey(w(2, badge, mapOf("label" to lit("New"), "count" to PropValue.Lit("i", i = 3))), catalog.entry(badge)), "Badge's label")
    assertEquals("text", inlineTextKey(w(2, named, mapOf("first" to lit("a"), "text" to lit("b"))), catalog.entry(named)), "of several, the one called text")
  }

  @Test fun aTextThatIsNotALiteralOpensNothing() {
    assertNull(inlineTextKey(w(2, text, mapOf("text" to PropValue.Bind("title"))), catalog.entry(text)), "a binding is code")
    assertNull(inlineTextKey(w(2, text, mapOf("text" to PropValue.Template(listOf(lit("Hi "), PropValue.Bind("title"))))), catalog.entry(text)))
    assertNull(inlineTextKey(w(2, pair, mapOf("first" to lit("a"), "second" to lit("b"))), catalog.entry(pair)), "two strings, none called text: which one?")
    assertNull(inlineTextKey(w(2, text, mapOf("text" to lit("Hi"))), null), "no metadata")
  }

  // ── The in-place box ──

  /** A `.frame` with [handle] drawn at a rect, as the canvas reports it; [run] gets the frame, then everything is cleaned up. */
  private fun withFrame(handle: Int, run: (HTMLElement) -> Unit) {
    val frame = document.createElement("div") as HTMLElement
    frame.className = "frame"
    document.body!!.appendChild(frame)
    val before = editorSelection
    editorSelection = DefaultEditorSelection().also { it.report(handle, Any(), Rect(10f, 20f, 210f, 60f)) }
    try {
      run(frame)
    } finally {
      editorSelection = before
      frame.remove()
    }
  }

  private fun key(box: HTMLElement, key: String) {
    box.dispatchEvent(KeyboardEvent("keydown", KeyboardEventInit(key = key, bubbles = true, cancelable = true)))
  }

  @Test fun enterOpensTheBoxAndOneEnterWritesOneSetProp() {
    withFrame(2) { frame ->
      val sent = mutableListOf<List<DocOp>>()
      val node = w(2, text, mapOf("text" to lit("Synced this morning")))
      assertTrue(editGeneratedTextInline(node, catalog.entry(text)) { sent += it })
      val box = frame.querySelector(".inline-edit") as HTMLTextAreaElement
      assertEquals("Synced this morning", box.value)
      box.value = "Synced this morning!"
      key(box, "Enter")
      assertEquals(listOf(listOf<DocOp>(DocOp.SetProp(Handle(2), "text", lit("Synced this morning!")))), sent, "one write, on Enter")
      assertNull(frame.querySelector(".inline-edit"), "the box is closed")
      // Leaving the (removed) box afterwards must not write again.
      box.dispatchEvent(org.w3c.dom.events.Event("blur"))
      assertEquals(1, sent.size)
    }
  }

  @Test fun escapeAndAnUnchangedTextWriteNothing() {
    withFrame(2) { frame ->
      val sent = mutableListOf<List<DocOp>>()
      val node = w(2, text, mapOf("text" to lit("Hi")))
      assertTrue(editGeneratedTextInline(node, catalog.entry(text)) { sent += it })
      val box = frame.querySelector(".inline-edit") as HTMLTextAreaElement
      box.value = "Changed"
      key(box, "Escape")
      assertNull(frame.querySelector(".inline-edit"))
      assertTrue(sent.isEmpty(), "Escape cancels")
      assertTrue(editGeneratedTextInline(node, catalog.entry(text)) { sent += it })
      key(frame.querySelector(".inline-edit") as HTMLElement, "Enter")
      assertTrue(sent.isEmpty(), "Enter on an unchanged text writes nothing")
    }
  }

  @Test fun aBoundTextOrAnUndrawnNodeOpensNoBox() {
    withFrame(2) { frame ->
      val bound = w(2, text, mapOf("text" to PropValue.Bind("title")))
      assertFalse(editGeneratedTextInline(bound, catalog.entry(text)) { error("nothing to write") })
      assertNull(frame.querySelector(".inline-edit"))
      val undrawn = w(7, text, mapOf("text" to lit("Hi")))
      assertFalse(editGeneratedTextInline(undrawn, catalog.entry(text)) { error("nothing to write") }, "no canvas rect for handle 7")
    }
  }

  // ── The inspector's bind and unbind ──

  private fun panel(node: DocNode.Widget, withContract: Boolean = true, sent: MutableList<List<DocOp>> = mutableListOf()): HTMLElement {
    val host = document.createElement("div") as HTMLElement
    renderComposeInspector(host, node, ComposeInspectorEnv(catalog, node) { sent += it }.also { if (withContract) it.contract = contract })
    return host
  }

  private fun HTMLElement.rowOf(label: String): HTMLElement {
    val rows = querySelectorAll(".prop")
    return (0 until rows.length).map { rows.item(it) as HTMLElement }.first { it.querySelector(".prop-label")?.textContent == label }
  }

  private fun HTMLElement.buttonLabelled(label: String): HTMLElement? {
    val all = querySelectorAll("button")
    return (0 until all.length).map { all.item(it) as HTMLElement }.firstOrNull { it.textContent?.trim() == label }
  }

  private fun HTMLElement.offered(): List<String?> {
    val rows = querySelectorAll("[data-field]")
    return (0 until rows.length).map { (rows.item(it) as HTMLElement).getAttribute("data-field") }
  }

  @Test fun theTextRowHasAnAtButtonThatOffersTheStringFieldsAndBindsOneWithoutTouchingTheContract() {
    val sent = mutableListOf<List<DocOp>>()
    val host = panel(w(2, text, mapOf("text" to lit("Synced this morning"))), sent = sent)
    val row = host.rowOf("text")
    val at = row.buttonLabelled("@") ?: error("the Text row has an @ button")
    at.click()
    assertEquals(listOf<String?>("subtitle", "title"), row.offered(), "the screen's String fields, not its Int or Boolean ones")
    assertTrue(sent.isEmpty(), "opening the picker writes nothing")
    assertFalse("New field…" in row.textContent.orEmpty(), "a new field is declared in the source, not from here")
    (row.querySelector("[data-field=subtitle]") as HTMLElement).click()
    assertEquals(listOf(listOf<DocOp>(DocOp.SetProp(Handle(2), "text", PropValue.Bind("subtitle")))), sent, "one SetProp, no ContractEdit")
  }

  private fun declarable(node: DocNode.Widget, sent: MutableList<List<DocOp>>): HTMLElement {
    val host = document.createElement("div") as HTMLElement
    renderComposeInspector(
      host,
      node,
      ComposeInspectorEnv(catalog, node) { sent += it }.also {
        it.contract = contract
        it.canDeclare = true
      },
    )
    return host
  }

  @Test fun newFieldDeclaresAFieldOfTheParametersTypeAndBindsItInOneBatch() {
    val sent = mutableListOf<List<DocOp>>()
    val host = declarable(w(2, text, mapOf("text" to lit("Synced this morning"))), sent)
    val row = host.rowOf("text")
    row.buttonLabelled("@")!!.click()
    row.buttonLabelled("New field…")!!.click()
    assertTrue(sent.isEmpty(), "opening the form writes nothing")
    val name = row.querySelector("[aria-label='new field name']") as org.w3c.dom.HTMLInputElement
    assertEquals("text", name.value, "suggested from the parameter")
    name.value = "headline"
    name.dispatchEvent(org.w3c.dom.events.Event("input"))
    row.buttonLabelled("Add field and bind")!!.click()
    assertEquals(
      listOf(
        listOf(
          DocOp.ContractEdit(contract.copy(fields = contract.fields + ("headline" to "String"))),
          DocOp.SetProp(Handle(2), "text", PropValue.Bind("headline")),
        ),
      ),
      sent,
      "the contract edit and the bind are one batch (one undo step)",
    )
  }

  @Test fun theNewFieldTakesTheParametersKind() {
    val sent = mutableListOf<List<DocOp>>()
    val host = declarable(w(2, text, mapOf("text" to lit("Hi"))), sent)
    val row = host.rowOf("maxLines")
    row.buttonLabelled("@")!!.click()
    row.buttonLabelled("New field…")!!.click()
    val name = row.querySelector("[aria-label='new field name']") as org.w3c.dom.HTMLInputElement
    name.value = "limit"
    name.dispatchEvent(org.w3c.dom.events.Event("input"))
    row.buttonLabelled("Add field and bind")!!.click()
    val ops = sent.single()
    assertEquals(DocOp.ContractEdit(contract.copy(fields = contract.fields + ("limit" to "Int"))), ops[0])
    assertEquals(DocOp.SetProp(Handle(2), "maxLines", PropValue.Bind("limit")), ops[1])
  }

  @Test fun pickingAFieldTheContractHasDeclaresNothingEvenWhereNewFieldIsOffered() {
    val sent = mutableListOf<List<DocOp>>()
    val host = declarable(w(2, text, mapOf("text" to lit("Hi"))), sent)
    val row = host.rowOf("text")
    row.buttonLabelled("@")!!.click()
    (row.querySelector("[data-field=subtitle]") as HTMLElement).click()
    assertEquals(listOf(listOf<DocOp>(DocOp.SetProp(Handle(2), "text", PropValue.Bind("subtitle")))), sent)
  }

  @Test fun aFieldNameTheContractHasWithAnotherTypeIsRefusedAndNothingIsSent() {
    val sent = mutableListOf<List<DocOp>>()
    val host = declarable(w(2, text, mapOf("text" to lit("Hi"))), sent)
    val row = host.rowOf("text")
    row.buttonLabelled("@")!!.click()
    row.buttonLabelled("New field…")!!.click()
    val name = row.querySelector("[aria-label='new field name']") as org.w3c.dom.HTMLInputElement
    name.value = "lines" // an Int field
    name.dispatchEvent(org.w3c.dom.events.Event("input"))
    row.buttonLabelled("Add field and bind")!!.click()
    assertTrue(sent.isEmpty(), "a name already used for another type is refused inline")
  }

  @Test fun aNumberRowOffersTheIntFieldsAndAColourRowNoBinding() {
    val host = panel(w(2, text, mapOf("text" to lit("Hi"))))
    val lines = host.rowOf("maxLines")
    lines.buttonLabelled("@")!!.click()
    assertEquals(listOf<String?>("lines"), lines.offered())
    assertNull(lines.buttonLabelled("{}"), "a template is for text")
    assertNull(host.rowOf("color").buttonLabelled("@"), "a colour is not a contract field's type")
    assertNotNullButton(host.rowOf("text").buttonLabelled("{}"))
  }

  private fun assertNotNullButton(b: HTMLElement?) = assertTrue(b != null, "the text row has a {} template button")

  @Test fun withoutAContractThereIsNothingToBindTo() {
    val host = panel(w(2, text, mapOf("text" to lit("Hi"))), withContract = false)
    assertNull(host.rowOf("text").buttonLabelled("@"))
  }

  @Test fun theTemplateButtonStartsATemplateFromTheTextSoFar() {
    val sent = mutableListOf<List<DocOp>>()
    val host = panel(w(2, text, mapOf("text" to lit("Hello "))), sent = sent)
    val row = host.rowOf("text")
    row.buttonLabelled("{}")!!.click()
    (row.querySelector("[data-field=title]") as HTMLElement).click()
    assertEquals(listOf(listOf<DocOp>(DocOp.SetProp(Handle(2), "text", startTemplate("Hello ", "title")))), sent)
  }

  @Test fun aBoundRowShowsTheFieldAndUnbindingAnOptionalArgumentRemovesIt() {
    val sent = mutableListOf<List<DocOp>>()
    val host = panel(w(2, text, mapOf("text" to lit("Hi"), "maxLines" to PropValue.Bind("lines"))), sent = sent)
    val row = host.rowOf("maxLines")
    assertEquals("@ lines", row.querySelector(".pill.bound")?.textContent)
    assertNull(row.buttonLabelled("@"), "bound: it offers another field (⇄), not a first one")
    assertEquals("Unbind (back to the default: the argument is removed)", row.buttonLabelled("unbind")!!.getAttribute("title"))
    row.buttonLabelled("unbind")!!.click()
    assertEquals(listOf(listOf<DocOp>(DocOp.RemoveProp(Handle(2), "maxLines"))), sent, "the literal default is back: the argument goes")
    sent.clear()
    row.buttonLabelled("⇄")!!.click()
    (row.querySelector("[data-field=lines]") as HTMLElement).click()
    assertEquals(listOf(listOf<DocOp>(DocOp.SetProp(Handle(2), "maxLines", PropValue.Bind("lines")))), sent)
  }

  @Test fun unbindingARequiredArgumentIsSentAndSaysThatTheRelayRefusesIt() {
    val sent = mutableListOf<List<DocOp>>()
    val host = panel(w(2, text, mapOf("text" to PropValue.Bind("title"))), sent = sent)
    val unbind = host.rowOf("text").buttonLabelled("unbind") ?: error("the bound Text row has an unbind button")
    assertTrue("required" in unbind.getAttribute("title").orEmpty(), unbind.getAttribute("title"))
    unbind.click()
    // The document accepts it; the relay's write-back refuses it by name (ComposeWriteBackTest), and the pill says "Change refused".
    assertEquals(listOf(listOf<DocOp>(DocOp.RemoveProp(Handle(2), "text"))), sent)
  }

  @Test fun aNullableParameterWithoutADefaultIsRequiredToo() {
    // Kotlin wants the argument (`Note(label = null)`), and write-back's Param.required says so: editor, tooltip and relay agree.
    val nullable = ComposeWidgetCatalog.parseCatalog(
      """
      [{"group":"core","widgets":[
        {"name":"Note","guest":"$material.Note","tag":20,"params":[
          {"name":"label","kind":"string","type":"kotlin.String","nullable":true},
          {"name":"hint","kind":"string","type":"kotlin.String","nullable":true,"default":"null"}]}
      ],"modifiers":[]}]
      """.trimIndent(),
    )
    val type = "$material.Note#20"
    val entry = nullable.entry(type)!!
    assertTrue(isRequiredArgument(entry.params.first { it.name == "label" }))
    assertFalse(isRequiredArgument(entry.params.first { it.name == "hint" }))
    assertEquals("label", inlineTextKey(w(2, type, mapOf("label" to lit("Hi"))), entry))
    val sent = mutableListOf<List<DocOp>>()
    val host = document.createElement("div") as HTMLElement
    val node = w(2, type, mapOf("label" to PropValue.Bind("title")))
    renderComposeInspector(host, node, ComposeInspectorEnv(nullable, node) { sent += it }.also { it.contract = contract })
    val unbind = host.rowOf("label").buttonLabelled("unbind") ?: error("a bound row has unbind")
    assertTrue("required" in unbind.getAttribute("title").orEmpty(), unbind.getAttribute("title"))
  }

  @Test fun theHintForAGeneratedWidgetWithNothingToEditInPlaceIsNotTheLegacyNoSuchComponent() {
    val hint = noInlineTextHint("Text")
    assertTrue("inspector" in hint && "no such component" !in hint, hint)
  }

  // ── The palette ──

  @Test fun thePaletteSearchCountsWhatItLists() {
    assertEquals("Search 0 widgets…", paletteSearchPlaceholder(0))
    assertEquals("Search 1 widget…", paletteSearchPlaceholder(1))
    assertEquals("Search 76 widgets…", paletteSearchPlaceholder(76))
    // The count is the rows of the generated palette, not the legacy catalog's size.
    val rows = paletteSections(catalog, emptyList(), "", null).sumOf { it.rows.size }
    assertEquals(4, rows)
    assertEquals("Search 4 widgets…", paletteSearchPlaceholder(rows))
  }
}
