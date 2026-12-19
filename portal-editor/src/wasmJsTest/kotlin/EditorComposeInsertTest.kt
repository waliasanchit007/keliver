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
import dev.keliver.portal.document.Contract
import dev.keliver.portal.document.DocNode
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.DocumentKind
import dev.keliver.portal.document.Handle
import dev.keliver.portal.document.PropValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.browser.document
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLOptionElement
import org.w3c.dom.HTMLSelectElement

/**
 * MS4-30 slice 3 (remainder): the palette on the generated metadata, the document's kind, the scope each row is offered under, and
 * the inspector's "add a modifier" and event controls (they send the same ops portal-ingest's InsertWriteBackTest writes and undoes).
 */
class EditorComposeInsertTest {
  private val m3 = "dev.keliver.compose.material3"
  private val layout = "dev.keliver.compose.foundation.layout"

  private val catalog = ComposeWidgetCatalog.parseCatalog(
    """
    [{"group":"core","widgets":[
      {"name":"Row","guest":"$layout.Row","tag":5,"params":[
        {"name":"modifier","kind":"modifier","default":"Modifier"},
        {"name":"content","kind":"slot","scope":"$layout.RowScope"}]},
      {"name":"Column","guest":"$layout.Column","tag":6,"params":[
        {"name":"content","kind":"slot","scope":"$layout.ColumnScope"}]},
      {"name":"Text","guest":"$m3.Text","tag":10,"doc":"Shows text.","params":[
        {"name":"text","kind":"string","type":"kotlin.String"},
        {"name":"modifier","kind":"modifier","default":"Modifier"}]},
      {"name":"Slider","guest":"$m3.Slider","tag":20,"params":[
        {"name":"onValueChange","kind":"event"},
        {"name":"onValueChangeFinished","kind":"event","nullable":true,"default":"null"}]},
      {"name":"NavigationBarItem","guest":"$m3.NavigationBarItem","tag":41,"receiverScope":"$layout.RowScope","doc":"An item.","params":[
        {"name":"selected","kind":"boolean","type":"kotlin.Boolean"},
        {"name":"icon","kind":"slot"}]}
    ],"modifiers":[
      {"name":"padding","guest":"$layout.padding","tag":2,"params":[{"name":"all","kind":"dp","type":"dev.keliver.compose.ui.unit.Dp"}]},
      {"name":"weight","guest":"$layout.weight","tag":8,"scope":"$layout.RowScope","params":[{"name":"weight","kind":"float","type":"kotlin.Float"}]}
    ]},
    {"group":"coil","widgets":[],"modifiers":[]}]
    """,
  )

  private fun w(h: Long, type: String, vararg children: DocNode, props: Map<String, PropValue> = emptyMap()) =
    DocNode.Widget(Handle(h), type, props, children = children.toList())

  private val row = "$layout.Row#5"
  private val column = "$layout.Column#6"
  private val text = "$m3.Text#10"

  // ── The document's kind ──

  @Test fun aScreensKindDecidesItsCatalog() {
    assertTrue(documentIsGenerated(w(1, column), legacyPlugged = true))
    assertFalse(documentIsGenerated(w(1, "Column", w(2, "Text")), legacyPlugged = false))
    // No widget of either kind: generated in an editor with no legacy, legacy where it is plugged in (the dogfood).
    assertTrue(documentIsGenerated(null, legacyPlugged = false))
    assertFalse(documentIsGenerated(null, legacyPlugged = true))
    assertEquals(DocumentKind.Generated, neutralKind(legacyPlugged = false))
    assertEquals(DocumentKind.Legacy, neutralKind(legacyPlugged = true))
  }

  @Test fun theActionsAHandlerMayCallTakeNoValue() {
    assertEquals(listOf("moved"), argumentFreeActions(Contract(actions = listOf("moved", "picked"), actionParams = mapOf("picked" to "Int"))))
  }

  @Test fun theIconPlaceholderNeedsIconsCoreInTheAppsGroups() {
    assertTrue(composeIconsAvailable(null)) // no header: every group
    assertTrue(composeIconsAvailable(listOf("core", "icons-core")))
    assertFalse(composeIconsAvailable(listOf("core", "coil")))
  }

  // ── The palette ──

  private fun rows(ancestors: List<String>, query: String = "", groups: List<String>? = null) =
    paletteSections(catalog, ancestors, query, groups).flatMap { s -> s.rows.map { it.entry.name } }

  @Test fun theAppsGroupsWidgetsAreListedByGroupWithTheirKdoc() {
    val sections = paletteSections(catalog, emptyList(), "")
    assertEquals(listOf("core"), sections.map { it.group }, "a group with no widget has no section")
    assertEquals(listOf("Row", "Column", "Text", "Slider"), sections.single().rows.map { it.entry.name })
    assertTrue("Shows text." in sections.single().rows.single { it.entry.name == "Text" }.title)
  }

  @Test fun aScopeExtensionIsOfferedOnlyUnderItsScope() {
    assertFalse("NavigationBarItem" in rows(emptyList()))
    assertFalse("NavigationBarItem" in rows(scopeKeysFrom(w(1, column, w(2, text)), 1)))
    val inRow = w(1, column, w(2, row, w(3, text)))
    assertTrue("NavigationBarItem" in rows(scopeKeysFrom(inRow, 2)))
    // A Column inside the Row has a ColumnScope receiver, not the Row's.
    val columnInRow = w(1, row, w(2, column))
    assertFalse("NavigationBarItem" in rows(scopeKeysFrom(columnInRow, 2)))
    assertTrue("NavigationBarItem" in rows(scopeKeysFrom(columnInRow, 1)))
  }

  @Test fun theQueryAndTheAppsGroupHeaderFilterTheRows() {
    assertEquals(listOf("Text"), rows(emptyList(), "tex"))
    assertEquals(emptyList(), rows(emptyList(), groups = listOf("coil")))
    assertEquals(4, rows(emptyList(), groups = null).size, "no header = every group")
  }

  @Test fun scopeKeysAreTheParentsAndTheirAncestorsInnermostFirstWithSlotKeysKeyedOnTheirOwner() {
    val tree = w(1, "$m3.Scaffold#50", w(2, "slot:content", w(3, column, w(4, text))))
    assertEquals(
      listOf(column, ComposeWidgetCatalog.slotScopeKey("$m3.Scaffold#50", "content"), "$m3.Scaffold#50"),
      scopeKeysFrom(tree, 3),
    )
  }

  // ── The inspector's controls ──

  private fun panel(node: DocNode.Widget, root: DocNode, actions: List<String>, sent: MutableList<List<DocOp>>): HTMLElement {
    val host = document.createElement("div") as HTMLElement
    renderComposeInspector(host, node, ComposeInspectorEnv(catalog, root) { sent += it }.also { it.actions = actions })
    return host
  }

  private fun selects(host: HTMLElement): List<HTMLSelectElement> = host.querySelectorAll("select").let { s -> (0 until s.length).map { s.item(it) as HTMLSelectElement } }

  private fun labels(sel: HTMLSelectElement) = (0 until sel.options.length).map { (sel.options.item(it) as HTMLOptionElement).textContent.orEmpty() }

  private fun change(sel: HTMLSelectElement, value: String) {
    sel.value = value
    sel.dispatchEvent(org.w3c.dom.events.Event("change"))
  }

  @Test fun aModifierElementIsAddedFromTheScopeValidOnes() {
    val node = w(2, text, props = mapOf("text" to PropValue.Lit("s", s = "x")))
    val root = w(1, column, node)
    val sent = mutableListOf<List<DocOp>>()
    val add = selects(panel(node, root, emptyList(), sent)).single { "+ add a modifier…" in labels(it) }
    assertTrue(labels(add).any { it.startsWith(".padding(all)") })
    assertFalse(labels(add).any { it.startsWith(".weight") }, "weight needs a RowScope parent")
    change(add, "padding#2")
    assertEquals(
      listOf(
        listOf<DocOp>(
          DocOp.SetModifier(Handle(2), "0:padding#2", PropValue.Lit("b", b = true)),
          DocOp.SetModifier(Handle(2), "0:padding#2.all", PropValue.Lit("c", s = "0")),
        ),
      ),
      sent,
    )
  }

  @Test fun aScopedModifierIsOfferedUnderItsScope() {
    val node = w(2, text)
    val add = selects(panel(node, w(1, row, node), emptyList(), mutableListOf())).single { "+ add a modifier…" in labels(it) }
    assertTrue(labels(add).any { it.startsWith(".weight(weight)") })
  }

  @Test fun anUnwiredEventIsWiredToABindingsActionAndAWiredOneIsReplacedOrCleared() {
    val unwired = w(2, "$m3.Slider#20", props = mapOf("onValueChange" to PropValue.Action("moved")))
    val sent = mutableListOf<List<DocOp>>()
    // The unwired optional event starts at "not wired"; the required one (already wired) offers only the actions.
    val optional = selects(panel(unwired, w(1, column, unwired), listOf("moved", "saved"), sent)).single { labels(it).first() == "not wired" }
    assertEquals("", optional.value)
    change(optional, "saved")
    assertEquals(listOf<List<DocOp>>(listOf(DocOp.SetProp(Handle(2), "onValueChangeFinished", PropValue.Action("saved")))), sent)
    sent.clear()
    // A wired optional event goes back to "not wired" with a RemoveProp; a required one has no such choice.
    val wired = w(2, "$m3.Slider#20", props = mapOf("onValueChange" to PropValue.Action("moved"), "onValueChangeFinished" to PropValue.Action("saved")))
    val picks = selects(panel(wired, w(1, column, wired), listOf("moved", "saved"), sent))
    val clearable = picks.single { "not wired" in labels(it) }
    change(clearable, "")
    assertEquals(listOf<List<DocOp>>(listOf(DocOp.RemoveProp(Handle(2), "onValueChangeFinished"))), sent)
    assertFalse(picks.filter { "not wired" !in labels(it) }.isEmpty(), "the required event offers only actions")
  }

  @Test fun anEventWithNoActionToCallSaysSoInsteadOfOfferingAnEmptyHandler() {
    val node = w(2, "$m3.Slider#20", props = mapOf("onValueChange" to PropValue.Action("moved")))
    val host = panel(node, w(1, column, node), emptyList(), mutableListOf())
    assertTrue("no action: add one in code" in host.textContent.orEmpty(), host.textContent)
  }
}
