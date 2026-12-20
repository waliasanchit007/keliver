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
import dev.keliver.portal.PropKind
import dev.keliver.portal.WidgetCatalog
import dev.keliver.portal.editableProps
import dev.keliver.portal.isValidUnder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-53 slice 2: the editor metadata read as a [WidgetCatalog] (common code: jvm, js, wasm). The
 * product groups' snapshot is portal-ingest's `ComposeWidgetCatalogSnapshotTest`.
 */
class ComposeWidgetCatalogTest {
  private val ui = "dev.keliver.compose.ui"
  private val layout = "dev.keliver.compose.foundation.layout"
  private val m3 = "dev.keliver.compose.material3"

  private val metadata = """
    {"group": "t", "widgets": [
      {"name": "Row", "guest": "$layout.Row", "tag": 5, "doc": "A row.", "params": [
        {"name": "modifier", "kind": "modifier", "type": "$ui.Modifier", "default": "Modifier"},
        {"name": "horizontalArrangement", "kind": "horizontal", "type": "$layout.Arrangement.Horizontal", "default": "Arrangement.Start"},
        {"name": "verticalAlignment", "kind": "vertical", "type": "$ui.Alignment.Vertical", "default": "Alignment.Top"},
        {"name": "content", "kind": "slot", "scope": "$layout.RowScope"}]},
      {"name": "Box", "guest": "$layout.Box", "tag": 7, "params": [
        {"name": "modifier", "kind": "modifier", "type": "$ui.Modifier", "default": "Modifier"},
        {"name": "contentAlignment", "kind": "alignment", "type": "$ui.Alignment", "default": "Alignment.TopStart"},
        {"name": "content", "kind": "slot", "scope": "$layout.BoxScope"}]},
      {"name": "Text", "guest": "$m3.Text", "tag": 10, "params": [
        {"name": "text", "kind": "string", "type": "kotlin.String", "doc": "The text."},
        {"name": "modifier", "kind": "modifier", "type": "$ui.Modifier", "default": "Modifier"},
        {"name": "color", "kind": "color", "type": "$ui.graphics.Color", "default": "Color.Unspecified"},
        {"name": "fontSize", "kind": "textUnit", "type": "$ui.unit.TextUnit", "default": "TextUnit.Unspecified"},
        {"name": "maxLines", "kind": "int", "type": "kotlin.Int", "default": "Int.MAX_VALUE"},
        {"name": "style", "kind": "textStyle", "type": "$ui.text.TextStyle", "default": "LocalTextStyle.current"}]},
      {"name": "Text", "guest": "$m3.Text", "tag": 11, "params": [
        {"name": "text", "kind": "annotatedString", "type": "$ui.text.AnnotatedString"}]},
      {"name": "Button", "guest": "$m3.Button", "tag": 30, "params": [
        {"name": "onClick", "kind": "event"},
        {"name": "modifier", "kind": "modifier", "type": "$ui.Modifier", "default": "Modifier"},
        {"name": "enabled", "kind": "boolean", "type": "kotlin.Boolean", "default": "true"},
        {"name": "shape", "kind": "shape", "type": "$ui.graphics.Shape", "default": "ButtonDefaults.shape"},
        {"name": "interactionSource", "kind": "unsupported", "nullable": true, "default": "null"},
        {"name": "content", "kind": "slot", "scope": "$layout.RowScope"}]},
      {"name": "ListItem", "guest": "$m3.ListItem", "tag": 20, "params": [
        {"name": "headlineContent", "kind": "slot"},
        {"name": "leadingContent", "kind": "slot", "optional": true, "default": "null"}]},
      {"name": "TopAppBar", "guest": "$m3.TopAppBar", "tag": 25, "params": [
        {"name": "title", "kind": "slot"},
        {"name": "actions", "kind": "slot", "scope": "$layout.RowScope", "optional": true}]},
      {"name": "Icon", "guest": "$m3.Icon", "tag": 40, "params": [
        {"name": "imageVector", "kind": "imageVector", "type": "$ui.graphics.vector.ImageVector"},
        {"name": "contentDescription", "kind": "string", "type": "kotlin.String", "nullable": true}]},
      {"name": "LazyColumn", "guest": "dev.keliver.compose.foundation.lazy.LazyColumn", "tag": 50, "params": [
        {"name": "contentPadding", "kind": "paddingValues", "type": "$layout.PaddingValues", "default": "PaddingValues(0.dp)"},
        {"name": "content", "kind": "lazy-content"}]},
      {"name": "Column", "guest": "$layout.Column", "tag": 6, "params": [
        {"name": "content", "kind": "slot", "scope": "$layout.ColumnScope"}]},
      {"name": "Scaffold", "guest": "$m3.Scaffold", "tag": 80, "params": [
        {"name": "topBar", "kind": "slot", "optional": true, "default": "{}"},
        {"name": "content", "kind": "slot"}]},
      {"name": "Sheet", "guest": "$m3.Sheet", "tag": 81, "params": [
        {"name": "footer", "kind": "slot", "optional": true, "default": "{}"},
        {"name": "content", "kind": "slot", "scope": "$layout.ColumnScope"}]}
    ], "modifiers": [
      {"name": "padding", "guest": "$layout.padding", "tag": 2, "params": [
        {"name": "all", "kind": "dp", "type": "$ui.unit.Dp"}]},
      {"name": "weight", "guest": "$layout.weight", "tag": 41, "scope": "$layout.RowScope", "params": [
        {"name": "weight", "kind": "float", "type": "kotlin.Float"},
        {"name": "fill", "kind": "boolean", "type": "kotlin.Boolean", "default": "true"}]},
      {"name": "fillParentMaxWidth", "guest": "dev.keliver.compose.foundation.lazy.fillParentMaxWidth", "tag": 60,
       "scope": "${ComposeWidgetCatalog.LAZY_ITEM_SCOPE}", "params": [
        {"name": "fraction", "kind": "float", "type": "kotlin.Float", "default": "1f"}]},
      {"name": "nowhere", "guest": "x.nowhere", "tag": 70, "scope": "x.FooScope", "params": []},
      {"name": "weight", "guest": "$layout.weight", "tag": 42, "scope": "$layout.ColumnScope", "params": [
        {"name": "weight", "kind": "float", "type": "kotlin.Float"}]},
      {"name": "align", "guest": "$layout.align", "tag": 43, "scope": "$layout.ColumnScope", "params": [
        {"name": "alignment", "kind": "horizontal", "type": "$ui.Alignment.Horizontal"}]},
      {"name": "align", "guest": "$layout.align", "tag": 44, "scope": "$layout.BoxScope", "params": [
        {"name": "alignment", "kind": "alignment", "type": "$ui.Alignment"}]},
      {"name": "matchParentSize", "guest": "$layout.matchParentSize", "tag": 45, "scope": "$layout.BoxScope", "params": []}
    ]}
  """.trimIndent()

  private val catalog = ComposeWidgetCatalog.parse(metadata)

  @Test fun widgetsAreTypedByGuestAndTag() {
    assertEquals(listOf("t"), catalog.groups)
    assertEquals(
      listOf("$layout.Row#5", "$layout.Box#7", "$m3.Text#10", "$m3.Button#30", "$m3.ListItem#20", "$m3.TopAppBar#25", "$m3.Icon#40", "dev.keliver.compose.foundation.lazy.LazyColumn#50", "$layout.Column#6", "$m3.Scaffold#80", "$m3.Sheet#81"),
      catalog.widgets.map { it.type },
      "Text(AnnotatedString) is left out (MS4-49)",
    )
    val text = assertNotNull(catalog.widgetSpec("$m3.Text#10"))
    assertEquals("t", text.category)
    assertFalse(text.acceptsChildren)
    assertEquals(
      listOf("text" to PropKind.Text, "color" to PropKind.Color, "fontSize" to PropKind.TextUnit, "maxLines" to PropKind.Int, "style" to PropKind.Code),
      text.props.map { it.name to it.kind },
    )
    assertEquals("Font size", text.props.single { it.name == "fontSize" }.label)
    assertEquals(mapOf<String, Any?>("text" to "Text"), text.sampleProps, "only the required scalar parameters get a sample")
    assertNull(catalog.widgetSpec("Text"), "a legacy name is not a generated type")
    assertNull(catalog.widgetSpec("$m3.Text#11"))
  }

  @Test fun composeKindsMapOntoPropKind() {
    val row = assertNotNull(catalog.widgetSpec("$layout.Row#5"))
    assertEquals(listOf("horizontalArrangement" to PropKind.Arrangement, "verticalAlignment" to PropKind.Alignment), row.props.map { it.name to it.kind })
    assertEquals(PropKind.Alignment, catalog.editableProps("$layout.Box#7").single().kind)
    assertEquals(listOf(PropKind.Icon, PropKind.Text), catalog.editableProps("$m3.Icon#40").map { it.kind })
    assertEquals(listOf(PropKind.Code), catalog.editableProps("dev.keliver.compose.foundation.lazy.LazyColumn#50").map { it.kind })
    val button = assertNotNull(catalog.widgetSpec("$m3.Button#30"))
    assertEquals(listOf("enabled" to PropKind.Bool, "shape" to PropKind.Shape), button.props.map { it.name to it.kind }, "no event, slot, modifier or unsupported parameter")
    assertEquals(listOf("onClick"), button.events)
    assertTrue(button.acceptsChildren)
    // propKindOf is internal: its mapping shows through a widget's props.
    val kinds = ComposeWidgetCatalog.parse(
      """{"group": "k", "widgets": [{"name": "K", "guest": "x.K", "tag": 1, "params": [
        {"name": "a", "kind": "dp", "type": "$ui.unit.Dp"}, {"name": "b", "kind": "float", "type": "kotlin.Float"},
        {"name": "c", "kind": "long", "type": "kotlin.Long"}, {"name": "d", "kind": "borderStroke", "type": "$ui.BorderStroke"},
        {"name": "e", "kind": "modifier"}, {"name": "f", "kind": "slot"}, {"name": "g", "kind": "lazy-content"},
        {"name": "h", "kind": "event"}, {"name": "i", "kind": "unsupported"}]}], "modifiers": []}""",
    )
    assertEquals(listOf("a" to PropKind.Dp, "b" to PropKind.Double, "c" to PropKind.Int, "d" to PropKind.Code), kinds.widgetSpec("x.K#1")!!.props.map { it.name to it.kind })
  }

  @Test fun slotsAndEntries() {
    val listItem = assertNotNull(catalog.entry("$m3.ListItem#20"))
    assertNull(listItem.singleContentSlot, "two slots: a slot:<name> node each")
    assertEquals(listOf("headlineContent", "leadingContent"), listItem.slots.map { it.name })
    assertEquals("$layout.RowScope", catalog.entry("$layout.Row#5")?.singleContentSlot?.scope)
    assertEquals("The text.", catalog.entry("$m3.Text#10")?.params?.first()?.doc)
    assertEquals("A row.", catalog.entry("$layout.Row#5")?.doc)
    assertEquals("Arrangement.Start", catalog.entry("$layout.Row#5")?.params?.get(1)?.default)
  }

  @Test fun modifiersAreKeyedByNameAndTagAndReadFromElementKeys() {
    assertEquals(listOf("padding#2", "weight#41", "fillParentMaxWidth#60", "nowhere#70", "weight#42", "align#43", "align#44", "matchParentSize#45"), catalog.modifiers.map { it.name })
    val padding = assertNotNull(catalog.modifierSpec("padding#2"))
    assertEquals(padding, catalog.modifierSpec("3:padding#2"), "a modifier-map element key names the same modifier")
    assertEquals("padding", padding.extension)
    assertEquals(listOf("Dp"), padding.argTypes)
    assertNull(catalog.modifierSpec("Padding"), "legacy's name is not a generated key")
    assertNull(catalog.modifierSpec("0:padding#3"))
    assertEquals("$layout.padding", catalog.modifierEntry("0:padding#2")?.guest)
  }

  @Test fun scopedModifiersAreValidUnderTheWidgetsThatGiveTheirScope() {
    val weight = assertNotNull(catalog.modifierSpec("weight#41"))
    // A widget whose children sit under `slot:<name>` nodes gives the scope through them.
    assertEquals(listOf("$layout.Row#5", "$m3.Button#30", "$m3.TopAppBar#25/slot:actions"), weight.scopes)
    assertTrue(weight.isValidUnder("$layout.Row#5"))
    assertFalse(weight.isValidUnder("$layout.Box#7"))
    assertFalse(weight.isValidUnder(null))
    val fill = assertNotNull(catalog.modifierSpec("fillParentMaxWidth#60"))
    assertEquals(listOf("lazy:item", "lazy:items", "lazy:itemsIndexed"), fill.scopes)
    assertTrue(assertNotNull(catalog.modifierSpec("nowhere#70")).isValidUnder("$layout.Box#7"), "a scope no widget gives is never stripped")
    assertTrue(padding().isValidUnder(null))
  }

  /** M2 (review of slice 2): a `slot:<name>` scope is the owner's slot, not any slot of that name. */
  @Test fun aSlotsScopeBelongsToItsOwner() {
    fun c(json: String) = PropValue.Lit("c", s = json)
    fun text(h: Long, vararg mods: String) = DocNode.Widget(Handle(h), "$m3.Text#10", modifiers = linkedMapOf(*mods.map { it to c("{}") }.toTypedArray()))
    val sheetContent = "$m3.Sheet#81/slot:content"
    assertEquals(listOf(sheetContent), assertNotNull(catalog.modifierSpec("weight#42")).scopes.filter { "slot:" in it })
    assertEquals(listOf(sheetContent), assertNotNull(catalog.modifierSpec("align#43")).scopes.filter { "slot:" in it })
    assertTrue(assertNotNull(catalog.modifierSpec("weight#41")).scopes.none { it.endsWith("slot:content") }, "Row's weight is not offered under a `content` slot")
    // Handles: 1 Scaffold > 2 slot:content > 3 Text; 4 Sheet > 5 slot:content > 6 Text; both under a Box root 10 (a screen root has no scope).
    val scaffold = DocNode.Widget(Handle(1), "$m3.Scaffold#80", children = listOf(DocNode.Widget(Handle(2), "slot:content", children = listOf(text(3)))))
    val sheet = DocNode.Widget(Handle(4), "$m3.Sheet#81", children = listOf(DocNode.Widget(Handle(5), "slot:content", children = listOf(text(6)))))
    val doc = UiDocument("s", DocNode.Widget(Handle(10), "dev.keliver.compose.foundation.layout.Root#99", children = listOf(scaffold, sheet)), Contract(), 0, 11, catalog)
    // Case 1: a Scaffold's `content` has no receiver: nothing scoped may sit under it.
    for (key in listOf("0:weight#41", "0:weight#42", "0:align#43", "0:align#44", "0:matchParentSize#45")) {
      assertNotNull(doc.tryApply(DocOp.SetModifier(Handle(3), key, c("{}"))).error, "$key under Scaffold's content")
    }
    // Case 2: a ColumnScope slot refuses BoxScope's (and RowScope's) `align`/`weight`, and takes ColumnScope's.
    assertNotNull(doc.tryApply(DocOp.SetModifier(Handle(6), "0:align#44", c("{}"))).error)
    assertNotNull(doc.tryApply(DocOp.SetModifier(Handle(6), "0:matchParentSize#45", c("{}"))).error)
    assertNull(doc.tryApply(DocOp.SetModifier(Handle(6), "0:align#43", c("{}"))).error)
    // Case 3: `weight` under the ColumnScope slot is ColumnScope's tag (#42); RowScope's #41 is refused, so a
    // write-back never re-ingests under another tag.
    assertNotNull(doc.tryApply(DocOp.SetModifier(Handle(6), "0:weight#41", c("{}"))).error)
    assertNull(doc.tryApply(DocOp.SetModifier(Handle(6), "0:weight#42", c("{}"))).error)
    // Moving a node between the two slots strips what the new owner's slot does not give, and the inverse restores it.
    val withWeight = doc.apply(DocOp.SetModifier(Handle(6), "0:weight#42", c("{}"))).doc
    val moved = withWeight.apply(DocOp.MoveNode(Handle(6), Handle(2), null))
    assertEquals(emptyList(), (moved.doc.find(Handle(6)) as DocNode.Widget).modifiers.keys.toList())
    assertEquals(withWeight.root, moved.doc.apply(assertNotNull(moved.inverse)).doc.root)
    // An insert is sanitized against the slot it lands in.
    val inserted = doc.apply(DocOp.InsertNode(Handle(5), null, text(0, "0:weight#41", "1:weight#42"))).doc
    assertEquals(listOf("1:weight#42"), (inserted.find(Handle(5)) as DocNode.Widget).children.first().let { (it as DocNode.Widget).modifiers.keys.toList() })
  }

  private fun padding() = assertNotNull(catalog.modifierSpec("padding#2"))

  @Test fun dpKeysAndSourceTypes() {
    assertTrue(catalog.isDpProp("$m3.Text#10", "mod.0:padding#2.all"))
    assertFalse(catalog.isDpProp("$m3.Text#10", "mod.0:weight#41.weight"))
    assertFalse(catalog.isDpProp("$m3.Text#10", "fontSize"))
    assertEquals("String", catalog.widgetPropSourceType("$m3.Text#10", "text"))
    assertEquals("Color", catalog.widgetPropSourceType("$m3.Text#10", "color"))
    assertEquals("Arrangement.Horizontal", catalog.widgetPropSourceType("$layout.Row#5", "horizontalArrangement"))
    assertNull(catalog.widgetPropSourceType("$m3.Text#10", "modifier"))
    assertEquals("Dp", catalog.propSourceType("$m3.Text#10", "mod.1:padding#2.all"))
    assertEquals("Float", catalog.propSourceType("$layout.Box#7", "mod.0:weight#41.weight"))
    assertEquals("Boolean", catalog.propSourceType("$layout.Box#7", "mod.0:weight#41.fill"))
    assertNull(catalog.eventParamType("$m3.Button#30", "onClick"), "the metadata names no event type")
  }

  @Test fun theRelaysArrayAndDuplicates() {
    val both = ComposeWidgetCatalog.parseCatalog("[$metadata, {\"group\": \"u\", \"widgets\": [], \"modifiers\": []}]")
    assertEquals(listOf("t", "u"), both.groups)
    assertEquals(catalog.widgets, both.widgets)
    val twice = assertFailsWith<IllegalStateException> { ComposeWidgetCatalog.parse(metadata, metadata.replace("\"group\": \"t\"", "\"group\": \"v\"")) }
    assertTrue("defined 2 times (groups t and v)" in twice.message.orEmpty(), twice.message)
  }

  /** MS4-34 slice 2b: an event's callback arguments are read when present, and unknown (null) in metadata written before. */
  @Test fun anEventsSignatureIsAdditive() {
    val withArgs = ComposeWidgetCatalog.parse(
      """
      {"group": "e", "widgets": [
        {"name": "Field", "guest": "$m3.Field", "tag": 1, "params": [
          {"name": "onValueChange", "kind": "event", "eventArgs": [{"name": "newValue", "type": "kotlin.String"}]},
          {"name": "onCheckedChange", "kind": "event", "nullable": true, "eventArgs": [{"type": "kotlin.Boolean"}]},
          {"name": "onMove", "kind": "event", "eventArgs": [{"name": "from", "type": "kotlin.Int"}, {"type": "kotlin.Int"}]},
          {"name": "onClick", "kind": "event", "eventArgs": []},
          {"name": "title", "kind": "string", "type": "kotlin.String"}]}],
       "modifiers": []}
      """.trimIndent(),
    )
    fun arg(name: String) = withArgs.widgetEntries.single().params.single { it.name == name }.eventArgs
    assertEquals(listOf("newValue: kotlin.String"), arg("onValueChange")?.map { it.toString() })
    assertEquals(listOf(null), arg("onCheckedChange")?.map { it.name })
    assertTrue(withArgs.widgetEntries.single().params.single { it.name == "onCheckedChange" }.nullable)
    assertEquals(listOf("from: kotlin.Int", "kotlin.Int"), arg("onMove")?.map { it.toString() })
    assertEquals(emptyList(), arg("onClick"))
    assertNull(arg("title"), "a value parameter has no event arguments")
    // The metadata before slice 2b: the same event, no field: unknown, not "no arguments", and nothing fails.
    val old = catalog.widgetEntries.single { it.name == "Button" }.params.single { it.name == "onClick" }
    assertNull(old.eventArgs)
    // MS4-34 follow-up: eventParamType is the one argument's type, null for none, several or unknown.
    val field = "$m3.Field#1"
    assertEquals("String", withArgs.eventParamType(field, "onValueChange"))
    assertEquals("Boolean", withArgs.eventParamType(field, "onCheckedChange"))
    assertNull(withArgs.eventParamType(field, "onMove"), "two arguments")
    assertNull(withArgs.eventParamType(field, "onClick"), "no arguments")
    assertNull(withArgs.eventParamType(field, "title"), "not an event")
    assertNull(catalog.eventParamType("$m3.Button#30", "onClick"), "unknown arguments")
    val other = ComposeWidgetCatalog.parse(
      """
      {"group": "e", "widgets": [
        {"name": "Slider", "guest": "$m3.Slider", "tag": 2, "params": [
          {"name": "onValueChangeFinished", "kind": "event", "eventArgs": [{"type": "kotlin.ranges.ClosedFloatingPointRange<kotlin.Float>"}]},
          {"name": "onSize", "kind": "event", "eventArgs": [{"type": "dev.keliver.compose.ui.unit.IntSize"}]},
          {"name": "onF", "kind": "event", "eventArgs": [{"type": "kotlin.Float"}]}]}],
       "modifiers": []}
      """.trimIndent(),
    )
    assertEquals("kotlin.ranges.ClosedFloatingPointRange<kotlin.Float>", other.eventParamType("$m3.Slider#2", "onValueChangeFinished"))
    assertEquals("dev.keliver.compose.ui.unit.IntSize", other.eventParamType("$m3.Slider#2", "onSize"))
    assertEquals("Float", other.eventParamType("$m3.Slider#2", "onF"))
  }

  /** MS4-34 follow-up: the bindings types `{ onToggle(it) }` by the event's argument, not `String` for every event. */
  @Test fun aBindingsActionTakesTheEventsArgumentType() {
    val switch = ComposeWidgetCatalog.parse(
      """
      {"group": "e", "widgets": [
        {"name": "Switch", "guest": "$m3.Switch", "tag": 3, "params": [
          {"name": "checked", "kind": "boolean", "type": "kotlin.Boolean"},
          {"name": "onCheckedChange", "kind": "event", "eventArgs": [{"type": "kotlin.Boolean"}]}]},
        {"name": "Button", "guest": "$m3.Button", "tag": 4, "params": [{"name": "onClick", "kind": "event"}]}],
       "modifiers": []}
      """.trimIndent(),
    )
    val tree = dev.keliver.portal.WidgetNode(
      "$m3.Switch#3",
      props = mapOf("checked" to dev.keliver.portal.Bind("on"), "onCheckedChange" to dev.keliver.portal.Action("onToggle", "it")),
    )
    val contract = dev.keliver.portal.collectContract(switch, tree)
    assertEquals(listOf("onToggle"), contract.actions)
    assertEquals(mapOf("onToggle" to "Boolean"), contract.actionParams)
    // Unknown arguments keep the old answer, `String`.
    val unknown = dev.keliver.portal.WidgetNode("$m3.Button#4", props = mapOf("onClick" to dev.keliver.portal.Action("go", "it")))
    assertEquals(mapOf("go" to "String"), dev.keliver.portal.collectContract(switch, unknown).actionParams)
  }

  /** The reader drives a generated document's ops: scoped modifiers by the parent's content scope, as legacy's do. */
  @Test fun aGeneratedDocumentUnderTheReader() {
    fun c(json: String) = PropValue.Lit("c", s = json)
    val root = DocNode.Widget(
      Handle(1),
      "$layout.Box#7",
      children = listOf(
        DocNode.Widget(
          Handle(2),
          "$layout.Row#5",
          children = listOf(
            DocNode.Widget(
              Handle(3),
              "$m3.Text#10",
              props = mapOf("text" to PropValue.Lit("s", s = "Hi")),
              modifiers = linkedMapOf("0:weight#41" to c("{}"), "0:weight#41.weight" to PropValue.Lit("d", d = 1.0), "1:padding#2" to c("{}"), "1:padding#2.all" to c("8")),
            ),
          ),
        ),
      ),
    )
    fun doc(catalog: WidgetCatalog) = UiDocument("s", root, Contract(), 0, 4, catalog)
    val read = doc(catalog)
    // A RowScope modifier is refused on a node outside a Row…
    assertNotNull(read.tryApply(DocOp.SetModifier(Handle(2), "0:weight#41.weight", PropValue.Lit("d", d = 1.0))).error)
    // …kept inside one, and stripped (with the inverse restoring it) when its node moves out.
    val moved = read.apply(DocOp.MoveNode(Handle(3), Handle(1), Handle(2)))
    val text = moved.doc.find(Handle(3)) as DocNode.Widget
    assertEquals(listOf("1:padding#2", "1:padding#2.all"), text.modifiers.keys.toList())
    val back = moved.doc.apply(assertNotNull(moved.inverse)).doc
    assertEquals(root, back.root)
    // A Compose value is wire JSON: the Dp clamp leaves it alone.
    val set = read.apply(DocOp.SetModifier(Handle(3), "1:padding#2.all", c("-4"))).doc
    assertEquals(c("-4"), (set.find(Handle(3)) as DocNode.Widget).modifiers["1:padding#2.all"])
    // Under the empty catalog nothing is scoped: the same move strips nothing.
    val kept = doc(WidgetCatalog.Empty).apply(DocOp.MoveNode(Handle(3), Handle(1), Handle(2))).doc.find(Handle(3)) as DocNode.Widget
    assertEquals(4, kept.modifiers.size)
  }
}
