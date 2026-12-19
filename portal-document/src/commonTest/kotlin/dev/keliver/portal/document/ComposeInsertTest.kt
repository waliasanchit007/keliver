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
package dev.keliver.portal.document

import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.WidgetCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * MS4-30 slice 3 (remainder), in the document engine: a new generated widget built from the metadata, a modifier element and an
 * event handler as ops, the scope rule for a widget that extends a scope (MS4-53 precondition (a)), the document's kind
 * (precondition (b)) and the groups header (precondition (c)).
 */
class ComposeInsertTest {
  private val layout = "dev.keliver.compose.foundation.layout"
  private val m3 = "dev.keliver.compose.material3"
  private val ui = "dev.keliver.compose.ui"

  private val catalog = ComposeWidgetCatalog.parse(
    """
    {"group": "t", "widgets": [
      {"name": "Row", "guest": "$layout.Row", "tag": 5, "params": [
        {"name": "modifier", "kind": "modifier", "type": "$ui.Modifier", "default": "Modifier"},
        {"name": "content", "kind": "slot", "scope": "$layout.RowScope"}]},
      {"name": "Column", "guest": "$layout.Column", "tag": 6, "params": [
        {"name": "content", "kind": "slot", "scope": "$layout.ColumnScope"}]},
      {"name": "Box", "guest": "$layout.Box", "tag": 7, "params": [
        {"name": "content", "kind": "slot", "scope": "$layout.BoxScope"}]},
      {"name": "Text", "guest": "$m3.Text", "tag": 10, "params": [
        {"name": "text", "kind": "string", "type": "kotlin.String"},
        {"name": "modifier", "kind": "modifier", "type": "$ui.Modifier", "default": "Modifier"},
        {"name": "maxLines", "kind": "int", "type": "kotlin.Int", "default": "Int.MAX_VALUE"}]},
      {"name": "Button", "guest": "$m3.Button", "tag": 30, "params": [
        {"name": "onClick", "kind": "event"},
        {"name": "modifier", "kind": "modifier", "type": "$ui.Modifier", "default": "Modifier"},
        {"name": "content", "kind": "slot", "scope": "$layout.RowScope"}]},
      {"name": "NavigationBarItem", "guest": "$m3.NavigationBarItem", "tag": 41, "receiverScope": "$layout.RowScope", "params": [
        {"name": "selected", "kind": "boolean", "type": "kotlin.Boolean"},
        {"name": "onClick", "kind": "event"},
        {"name": "icon", "kind": "slot"},
        {"name": "label", "kind": "slot", "optional": true, "default": "null"}]},
      {"name": "Scaffold", "guest": "$m3.Scaffold", "tag": 50, "params": [
        {"name": "topBar", "kind": "slot", "optional": true, "default": "{}"},
        {"name": "content", "kind": "slot", "scope": "$layout.ColumnScope"}]},
      {"name": "AnimatedVisibility", "guest": "$m3.AnimatedVisibility", "tag": 70, "params": [
        {"name": "visible", "kind": "boolean", "type": "kotlin.Boolean"},
        {"name": "content", "kind": "slot"}]},
      {"name": "AnimatedVisibility", "guest": "$m3.AnimatedVisibility", "tag": 71, "receiverScope": "$layout.ColumnScope", "params": [
        {"name": "visible", "kind": "boolean", "type": "kotlin.Boolean"},
        {"name": "content", "kind": "slot"}]},
      {"name": "Icon", "guest": "$m3.Icon", "tag": 62, "params": [
        {"name": "imageVector", "kind": "imageVector", "type": "$ui.graphics.vector.ImageVector"}]},
      {"name": "Image", "guest": "$m3.Image", "tag": 60, "params": [
        {"name": "alignment", "kind": "alignment", "type": "$ui.Alignment"}]},
      {"name": "VerticalPager", "guest": "$m3.VerticalPager", "tag": 61, "params": [
        {"name": "pageContent", "kind": "lazy-content"}]}
    ], "modifiers": [
      {"name": "padding", "guest": "$layout.padding", "tag": 2, "params": [
        {"name": "all", "kind": "dp", "type": "$ui.unit.Dp"}]},
      {"name": "weight", "guest": "$layout.weight", "tag": 8, "scope": "$layout.RowScope", "params": [
        {"name": "weight", "kind": "float", "type": "kotlin.Float"}]},
      {"name": "clickable", "guest": "$ui.clickable", "tag": 9, "params": [
        {"name": "onClick", "kind": "event"}]}
    ]}
    """,
  )

  private fun entry(name: String) = catalog.widgetEntries.first { it.name == name }

  /** [chosen]: the action the user picked for a required event (the helper picks `moved` unless told otherwise). */
  private fun built(name: String, actions: List<String> = listOf("moved"), chosen: String? = actions.firstOrNull()) =
    (ComposeNodes.newNode(entry(name), actions, chosenAction = chosen) as ComposeNodes.NewNode.Built).node

  private fun refused(name: String, actions: List<String> = listOf("moved"), chosen: String? = null, icons: Boolean = true) =
    (ComposeNodes.newNode(entry(name), actions, chosenAction = chosen, iconsAvailable = icons) as ComposeNodes.NewNode.Refused).why

  // ── The node a palette row inserts ──────────────────────────────────────────────────────────

  @Test fun aPlainWidgetCarriesOnlyItsRequiredParameters() {
    val text = built("Text")
    assertEquals("dev.keliver.compose.material3.Text#10", text.type)
    assertEquals(mapOf<String, PropValue>("text" to PropValue.Lit("s", s = "Text")), text.props)
    assertTrue(text.modifiers.isEmpty() && text.children.isEmpty())
  }

  @Test fun aRequiredEventIsWiredToTheActionTheUserChose() {
    assertEquals(PropValue.Action("picked"), built("Button", listOf("moved", "picked"), chosen = "picked").props["onClick"])
  }

  @Test fun aRequiredEventWithNoChosenActionIsRefusedNotWiredSilently() {
    // Actions exist, but none was chosen: the first one is NOT taken.
    val why = refused("Button", listOf("moved", "picked"), chosen = null)
    assertTrue("choose" in why && "moved, picked" in why, why)
  }

  @Test fun aChosenActionThatIsNotArgumentFreeIsRefused() {
    assertTrue("takes no argument" in refused("Button", listOf("moved"), chosen = "other"))
  }

  @Test fun aRequiredEventWithNoActionIsRefusedNotWrittenEmpty() {
    assertTrue("no action to call" in refused("Button", actions = emptyList()), refused("Button", emptyList()))
  }

  @Test fun anIconPlaceholderNeedsTheIconsCoreGroup() {
    assertEquals(PropValue.Lit("c", s = "\"Filled.Add\""), built("Icon").props["imageVector"])
    val why = refused("Icon", icons = false)
    assertTrue("icons-core" in why, why)
    val modIcon = ComposeNodes.addModifierElement(textNode(), catalog.modifierEntries.first { it.name == "padding" }, emptyList(), iconsAvailable = false)
    assertTrue(modIcon is ComposeNodes.NewOps.Ops)
  }

  @Test fun severalSlotsAreEmptySlotNodesAndOnlyTheRequiredOnesAreWritten() {
    val item = built("NavigationBarItem")
    assertEquals(listOf("slot:icon"), item.children.map { (it as DocNode.Widget).type })
    assertEquals(PropValue.Lit("b", b = false), item.props["selected"])
    assertEquals(listOf("slot:content"), built("Scaffold").children.map { (it as DocNode.Widget).type })
  }

  @Test fun aSingleContentSlotIsTheNodesOwnEmptyChildren() {
    assertTrue(built("Row").children.isEmpty())
  }

  @Test fun aRequiredValueWithNoPlaceholderIsRefusedWithItsKind() {
    assertTrue("alignment" in refused("Image"), refused("Image"))
  }

  @Test fun aPagerIsRefused() {
    assertTrue("page" in refused("VerticalPager"), refused("VerticalPager"))
  }

  // ── Modifier elements and handlers ──────────────────────────────────────────────────────────

  private fun textNode(modifiers: Map<String, PropValue> = emptyMap()) =
    DocNode.Widget(Handle(7), "$m3.Text#10", mapOf("text" to PropValue.Lit("s", s = "x")), modifiers)

  @Test fun aModifierElementIsAppendedWithItsRequiredArgument() {
    val ops = (ComposeNodes.addModifierElement(textNode(), catalog.modifierEntries.first { it.name == "padding" }, emptyList()) as ComposeNodes.NewOps.Ops).ops
    assertEquals(
      listOf<DocOp>(
        DocOp.SetModifier(Handle(7), "0:padding#2", PropValue.Lit("b", b = true)),
        DocOp.SetModifier(Handle(7), "0:padding#2.all", PropValue.Lit("c", s = "0")),
      ),
      ops,
    )
  }

  @Test fun theNextElementTakesTheNextIndex() {
    val chain = mapOf<String, PropValue>("0:padding#2" to PropValue.Lit("b", b = true), "0:padding#2.all" to PropValue.Lit("c", s = "8"))
    assertEquals(1, ComposeNodes.nextElementIndex(textNode(chain)))
    val ops = (ComposeNodes.addModifierElement(textNode(chain), catalog.modifierEntries.first { it.name == "clickable" }, listOf("moved"), chosenAction = "moved") as ComposeNodes.NewOps.Ops).ops
    assertEquals(DocOp.SetModifier(Handle(7), "1:clickable#9.onClick", PropValue.Action("moved")), ops.last())
  }

  @Test fun aModifierWithARequiredEventAndNoChosenActionIsRefusedNotWiredToTheFirst() {
    val r = ComposeNodes.addModifierElement(textNode(), catalog.modifierEntries.first { it.name == "clickable" }, listOf("moved"))
    assertTrue(r is ComposeNodes.NewOps.Refused && "choose" in r.why, (r as? ComposeNodes.NewOps.Refused)?.why)
  }

  @Test fun aModifierWithARequiredEventAndNoActionIsRefused() {
    val r = ComposeNodes.addModifierElement(textNode(), catalog.modifierEntries.first { it.name == "clickable" }, emptyList())
    assertTrue(r is ComposeNodes.NewOps.Refused && "no action" in r.why)
  }

  // ── The scope rule for a scope-extension widget ─────────────────────────────────────────────

  private fun doc(root: DocNode) = UiDocument("s", root, Contract(), 0, 100, catalog)

  private fun col(vararg c: DocNode) = DocNode.Widget(Handle(1), "$layout.Column#6", children = c.toList())

  @Test fun aScopeExtensionIsOfferedUnderItsScopeOnly() {
    val item = entry("NavigationBarItem")
    assertTrue(catalog.fitsUnder(item, listOf("$layout.Row#5")))
    assertFalse(catalog.fitsUnder(item, listOf("$layout.Column#6")))
    assertFalse(catalog.fitsUnder(item, emptyList()))
    // The nearest receiver of the same marker wins: Row { Column { item } } has a ColumnScope receiver, not a RowScope.
    assertFalse(catalog.fitsUnder(item, listOf("$layout.Column#6", "$layout.Row#5")))
    assertTrue(catalog.fitsUnder(entry("Text"), emptyList()))
    assertEquals(listOf("Row", "Column", "Box", "Text").size, catalog.offeredUnder(emptyList()).count { it.name in setOf("Row", "Column", "Box", "Text") })
    assertTrue(catalog.offeredUnder(emptyList()).none { it.name == "NavigationBarItem" })
    assertTrue(catalog.offeredUnder(listOf("$layout.Row#5")).any { it.name == "NavigationBarItem" })
  }

  @Test fun thePlainOverloadIsNotOfferedWhereTheExtensionOverloadFits() {
    // Ingest binds `AnimatedVisibility { }` inside a Column to the ColumnScope overload, so the plain one would read back as it.
    val plain = catalog.widgetEntries.first { it.name == "AnimatedVisibility" && it.receiverScope == null }
    val extension = catalog.widgetEntries.first { it.name == "AnimatedVisibility" && it.receiverScope != null }
    assertFalse(catalog.fitsUnder(plain, listOf("$layout.Column#6")))
    assertTrue(catalog.fitsUnder(extension, listOf("$layout.Column#6")))
    assertTrue(catalog.fitsUnder(plain, listOf("$layout.Row#5")))
    assertFalse(catalog.fitsUnder(extension, listOf("$layout.Row#5")))
    assertTrue(catalog.fitsUnder(plain, emptyList()))
  }

  @Test fun aSlotOfAWidgetWithSeveralSlotsGivesItsOwnScope() {
    // `Scaffold`'s content slot gives ColumnScope (keyed on the owner), so a RowScope extension is not offered in it.
    val key = ComposeWidgetCatalog.slotScopeKey("$m3.Scaffold#50", "content")
    assertEquals(listOf("$layout.ColumnScope"), catalog.scopesGivenBy(key))
    assertFalse(catalog.fitsUnder(entry("NavigationBarItem"), listOf(key, "$m3.Scaffold#50")))
  }

  @Test fun theEngineRefusesAScopeExtensionOutsideItsScopeAndTakesItInsideIt() {
    val row = DocNode.Widget(Handle(2), "$layout.Row#5")
    val d = doc(col(row))
    val item = built("NavigationBarItem")
    val refusal = d.tryApply(DocOp.InsertNode(Handle(1), null, item)).error
    assertTrue(refusal != null && "RowScope" in refusal, refusal)
    assertNull(d.tryApply(DocOp.InsertNode(Handle(2), null, item)).error)
    // A scope extension inside a subtree inserted whole is checked against the subtree's own ancestors.
    val wrapped = DocNode.Widget(Handle(0), "$layout.Row#5", children = listOf(item))
    assertNull(d.tryApply(DocOp.InsertNode(Handle(1), null, wrapped)).error)
    val notWrapped = DocNode.Widget(Handle(0), "$layout.Box#7", children = listOf(item))
    assertTrue(d.tryApply(DocOp.InsertNode(Handle(1), null, notWrapped)).error != null)
  }

  @Test fun aScopedModifierIsValidUnderItsScopeOnly() {
    val weight = catalog.modifierSpec("0:weight#8")!!
    assertTrue(weight.scopes.contains("$layout.Row#5"))
    assertFalse(weight.scopes.contains("$layout.Column#6"))
  }

  // ── The document's kind and its catalog ─────────────────────────────────────────────────────

  @Test fun aDocumentIsTypedByTheCatalogOfItsKind() {
    val generated = DocNode.Widget(Handle(1), "$layout.Column#6", children = listOf(DocNode.Widget(Handle(2), "$m3.Text#10")))
    val legacy = DocNode.Widget(Handle(1), "Column", children = listOf(DocNode.Widget(Handle(2), "Text")))
    assertEquals(DocumentKind.Generated, documentKindOf(generated))
    assertEquals(DocumentKind.Legacy, documentKindOf(legacy))
    assertEquals(DocumentKind.Neutral, documentKindOf(DocNode.Widget(Handle(1), "Column").copy(type = "Condition")))
    val l = object : WidgetCatalog by WidgetCatalog.Empty {}
    assertSame(catalog, UiDocument("s", generated, Contract(), 0, 5, WidgetCatalog.Empty).typedByItsKind(catalog, l, DocumentKind.Legacy).catalog)
    assertSame(l, UiDocument("s", legacy, Contract(), 0, 5, WidgetCatalog.Empty).typedByItsKind(catalog, l, DocumentKind.Generated).catalog)
    // Neither kind: the caller's default; a generated screen with no catalog is never typed by legacy.
    val empty = DocNode.Widget(Handle(1), "Condition")
    assertSame(catalog, UiDocument("s", empty, Contract(), 0, 5, WidgetCatalog.Empty).typedByItsKind(catalog, l, DocumentKind.Generated).catalog)
    assertSame(WidgetCatalog.Empty, UiDocument("s", generated, Contract(), 0, 5, WidgetCatalog.Empty).typedByItsKind(null, l, DocumentKind.Legacy).catalog)
  }

  @Test fun aScreenOfOnlyAppComponentsIsGeneratedNotLegacy() {
    // An app component's node type is its guest `<fq>#<tag>` (`dev.keliver.legacy.recipes.StyledText#100`), a tagged generated type.
    val appOnly = DocNode.Widget(Handle(1), "dev.keliver.legacy.recipes.StyledText#100")
    assertEquals(DocumentKind.Generated, documentKindOf(appOnly))
    val l = object : WidgetCatalog by WidgetCatalog.Empty {}
    assertSame(catalog, UiDocument("s", appOnly, Contract(), 0, 5, WidgetCatalog.Empty).typedByItsKind(catalog, l, DocumentKind.Legacy).catalog)
  }

  @Test fun noGroupsHeaderMeansEveryGroup() {
    assertNull(ComposeWidgetCatalog.groupsFromHeader(null))
    assertNull(ComposeWidgetCatalog.groupsFromHeader(""))
    assertEquals(listOf("core", "coil", "values"), ComposeWidgetCatalog.groupsFromHeader("core, coil,values"))
  }
}
