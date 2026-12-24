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

import dev.keliver.portal.COMPONENT_FORWARDS_MODIFIER_PROP
import dev.keliver.portal.document.Contract
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.ed0
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * MS4-30 (decision 8's follow-up): a Compose-shaped app component that forwards its `modifier` parameter to ONE widget, or
 * reads a `Color`/`Dp`/`TextUnit` parameter, is recognized (it was RawCode, so drawn as a placeholder).
 */
class ComponentComposeParamsTest {
  private val imports = """
    package app.components
    import androidx.compose.runtime.Composable
    import dev.keliver.compose.foundation.background
    import dev.keliver.compose.foundation.layout.Box
    import dev.keliver.compose.foundation.layout.Row
    import dev.keliver.compose.foundation.layout.padding
    import dev.keliver.compose.foundation.layout.size
    import dev.keliver.compose.foundation.shape.RoundedCornerShape
    import dev.keliver.compose.material3.Card
    import dev.keliver.compose.material3.Text
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.graphics.Color
    import dev.keliver.compose.ui.unit.Dp
    import dev.keliver.compose.ui.unit.TextUnit
    import dev.keliver.compose.ui.unit.dp
    import dev.keliver.compose.ui.unit.sp
  """.trimIndent()

  private fun component(signature: String, body: String, name: String = "StatusChip"): RecognizedComponent = ed0 {
    Recognizer.recognizeComponent("$name.kt", "$imports\n@Composable\nfun $name($signature) {\n$body\n}\n")!!
  }

  private fun forwarders(c: RecognizedComponent) = widgets(c.root!!).filter { it.props[COMPONENT_FORWARDS_MODIFIER_PROP] != null }

  @Test fun theCanvasAndThePortalNameTheForwardingPropTheSame() {
    assertEquals("portal.forwardsModifier", COMPONENT_FORWARDS_MODIFIER_PROP)
  }

  @Test fun aModifierForwardedToOneWidgetIsRecognized() {
    val c = component("label: String, modifier: Modifier = Modifier", "Card(modifier = modifier) { Text(text = label) }")
    assertTrue(c.spec.transparent, c.spec.diagnostic)
    assertEquals(listOf("dev.keliver.compose.material3.Card"), forwarders(c).map { it.type.substringBeforeLast('#') })
    assertTrue(forwarders(c).single().modifiers.isEmpty())
  }

  @Test fun theBodysOwnChainAfterTheParameterIsKept() {
    val c = component("label: String, modifier: Modifier = Modifier", "Card(modifier = modifier.padding(8.dp)) { Text(text = label) }")
    assertTrue(c.spec.transparent, c.spec.diagnostic)
    val card = forwarders(c).single()
    assertEquals(1, card.modifiers.keys.count { '.' !in it && it.startsWith("0:padding#") })
  }

  @Test fun theForwardingWidgetNeedNotBeTheRoot() {
    val c = component(
      "label: String, modifier: Modifier = Modifier",
      "Row { Text(text = label)\n Card(modifier = modifier) { Text(text = label) } }",
    )
    assertTrue(c.spec.transparent, c.spec.diagnostic)
    assertEquals(1, forwarders(c).size)
  }

  @Test fun aModifierForwardedToTwoWidgetsStaysOpaqueWithItsReason() {
    val c = component(
      "label: String, modifier: Modifier = Modifier",
      "Row(modifier = modifier) { Card(modifier = modifier) { Text(text = label) } }",
    )
    assertFalse(c.spec.transparent)
    assertTrue("forwarded to two widgets" in c.spec.diagnostic.orEmpty(), c.spec.diagnostic)
  }

  @Test fun aModifierUsedOtherwiseStaysOpaqueWithItsReason() {
    val c = component(
      "label: String, modifier: Modifier = Modifier",
      "Card(modifier = Modifier.padding(4.dp).then(modifier)) { Text(text = label) }",
    )
    assertFalse(c.spec.transparent)
    assertTrue("`.then(…)` is not a generated modifier" in c.spec.diagnostic.orEmpty(), c.spec.diagnostic)
    val conditional = component(
      "label: String, modifier: Modifier = Modifier",
      "Card(modifier = if (label.isEmpty()) modifier else Modifier) { Text(text = label) }",
    )
    assertFalse(conditional.spec.transparent)
    assertTrue("uses the `modifier` parameter other than as the start of a chain" in conditional.spec.diagnostic.orEmpty(), conditional.spec.diagnostic)
  }

  @Test fun aColorParameterIsABinding() {
    val c = component(
      "label: String, color: Color = Color(0xFF112233)",
      "Box(modifier = Modifier.background(color)) { Text(text = label, color = color) }",
    )
    assertTrue(c.spec.transparent, c.spec.diagnostic)
    val text = widgets(c.root!!).first { it.type.contains("Text") }
    assertEquals(PropValue.Bind("color"), text.props["color"])
    val box = widgets(c.root!!).first { it.type.contains("Box") }
    assertEquals(PropValue.Bind("color"), box.modifiers["0:background#1.color"] ?: box.modifiers.entries.single { it.key.endsWith(".color") }.value)
    // The signature's default is the value's wire JSON, which the canvas decodes.
    assertNotNull(c.spec.defaults["color"], "${c.spec.defaults}")
  }

  @Test fun aDpAndATextUnitParameterAreBindings() {
    val c = component(
      "label: String, pad: Dp, size: TextUnit",
      "Card(modifier = Modifier.padding(pad)) { Text(text = label, fontSize = size) }",
    )
    assertTrue(c.spec.transparent, c.spec.diagnostic)
    val text = widgets(c.root!!).first { it.type.contains("Text") }
    assertEquals(PropValue.Bind("size"), text.props["fontSize"])
  }

  // ── Instances ───────────────────────────────────────────────────────────────────────────────

  private val chip by lazy {
    component(
      "label: String, color: Color = Color(0xFF112233), pad: Dp = 4.dp, size: TextUnit = 12.sp, modifier: Modifier = Modifier",
      "Card(modifier = modifier.padding(pad)) { Text(text = label, color = color, fontSize = size) }",
    )
  }

  private val screen = """
    package app.screens
    import androidx.compose.runtime.Composable
    import app.components.StatusChip
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.foundation.layout.padding
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.graphics.Color
    import dev.keliver.compose.ui.unit.dp
    import dev.keliver.compose.ui.unit.sp

    @Composable
    fun HomeScreen(b: HomeScreenBindings) {
      Column {
        StatusChip(
          label = "New",
          color = Color(0xFFE53935),
          pad = 8.dp,
          size = 14.sp,
          modifier = Modifier.padding(4.dp),
        )
      }
    }

    interface HomeScreenBindings
  """.trimIndent()

  private val registry get() = dev.keliver.portal.MapComponentRegistry(listOf(chip.spec))

  private fun home(text: String = screen) = ed0 { Recognizer.recognize("app/screens/HomeScreen.kt", text, registry)!! }

  @Test fun anInstanceReadsComposeLiteralsAsArguments() {
    val rec = home()
    assertEquals(emptyList(), rec.rawReasons)
    val instance = widgets(rec.root).single { it.type == "StatusChip" }
    assertEquals("c", (instance.props.getValue("color") as PropValue.Lit).tag)
    assertEquals("c", (instance.props.getValue("pad") as PropValue.Lit).tag)
    assertEquals("c", (instance.props.getValue("size") as PropValue.Lit).tag)
    assertEquals(PropValue.Lit("s", s = "New"), instance.props["label"])
  }

  @Test fun anInstanceTakesAComposeModifierChain() {
    val instance = widgets(home().root).single { it.type == "StatusChip" }
    assertTrue(instance.modifiers.keys.any { it.startsWith("0:padding#") && '.' !in it }, "${instance.modifiers}")
  }

  /** The screen with the instance edited by [ops], written back, then the inverse written back: (mid, end). */
  private fun roundTrip(ops: (UiDocument) -> List<DocOp>): Pair<String, String> = ed0 {
    val name = "app/screens/HomeScreen.kt"
    fun merge(text: String, target: UiDocument, base: UiDocument): String =
      when (val o = WriteBack.attempt(text, target, registry, fileName = name, base = base)) {
        is WriteBack.Outcome.Merged -> o.text
        is WriteBack.Outcome.NotSurgical -> throw AssertionError("the change is written surgically, not: ${o.reason}")
      }
    val rec = home()
    val d0 = UiDocument("home", rec.root, rec.contract, 0, 1000)
    val applied = d0.applyBatch(ops(d0)).result ?: error(d0.applyBatch(ops(d0)).error!!)
    val mid = merge(screen, applied.doc, d0)
    val end = merge(mid, applied.doc.replay(applied.inverseBatch), applied.doc)
    mid to end
  }

  private fun instanceOf(d: UiDocument) = widgets(d.root).single { it.type == "StatusChip" }

  /**
   * [old] became [new] in the screen's source: the edit is the document change between the two readings (the value is read
   * from the changed source, as the inspector hands the writer the value it spelled), written back byte for byte, and undone.
   */
  private fun check(old: String, new: String) {
    val changed = instanceOf(UiDocument("home", home(screen.replace(old, new)).root, Contract(), 0, 1000))
    val (mid, end) = roundTrip { d ->
      val before = instanceOf(d)
      before.props.filter { (k, v) -> changed.props[k] != v }.map { (k, _) -> DocOp.SetProp(before.handle, k, changed.props.getValue(k)) } +
        before.modifiers.filter { (k, v) -> changed.modifiers[k] != v }.map { (k, _) -> DocOp.SetModifier(before.handle, k, changed.modifiers.getValue(k)) }
    }
    assertEquals(screen.replace(old, new), mid)
    assertEquals(screen, end)
  }

  @Test fun anInstancesColorArgumentIsWrittenSurgically() = check("Color(0xFFE53935)", "Color(0xFF1E88E5)")

  @Test fun anInstancesDpArgumentIsWrittenSurgically() = check("pad = 8.dp", "pad = 12.dp")

  @Test fun anInstancesTextUnitArgumentIsWrittenSurgically() = check("size = 14.sp", "size = 18.sp")

  @Test fun anInstancesModifierValueIsWrittenSurgically() = check("Modifier.padding(4.dp)", "Modifier.padding(6.dp)")

  /** The component's own file, opened as a document: an edit inside the body leaves the forwarded `modifier` alone. */
  @Test fun aBodyEditKeepsTheForwardedModifierAndItsOwnChainByteForByte() = ed0 {
    val name = "app/components/StatusChip.kt"
    val source = "$imports\n@Composable\nfun StatusChip(label: String, modifier: Modifier = Modifier) {\n  Card(modifier = modifier.padding(8.dp)) {\n    Text(text = label)\n  }\n}\n"
    fun read(text: String) = Recognizer.recognize(name, text, asComponent = true)!!.let { UiDocument("component:StatusChip", it.root, it.contract, 0, 1000) }
    val d0 = read(source)
    val changed = read(source.replace("padding(8.dp)", "padding(12.dp)").replace("text = label", "text = \"Hi\""))
    fun text(d: UiDocument) = widgets(d.root).single { it.type.contains("Text") }
    fun card(d: UiDocument) = widgets(d.root).single { it.type.contains("Card") }
    val ops = listOf(DocOp.SetProp(text(d0).handle, "text", text(changed).props.getValue("text"))) +
      card(d0).modifiers.filter { (k, v) -> card(changed).modifiers[k] != v }.map { (k, _) -> DocOp.SetModifier(card(d0).handle, k, card(changed).modifiers.getValue(k)) }
    assertEquals(2, ops.size)
    val applied = d0.applyBatch(ops).result!!
    val mid = when (val o = WriteBack.attempt(source, applied.doc, fileName = name, base = d0, asComponent = true)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("not surgical: ${o.reason}")
    }
    assertEquals(source.replace("padding(8.dp)", "padding(12.dp)").replace("text = label", "text = \"Hi\""), mid)
  }

  @Test fun removingTheOwnChainLeavesTheForwardedParameter() = ed0 {
    val name = "app/components/StatusChip.kt"
    val source = "$imports\n@Composable\nfun StatusChip(label: String, modifier: Modifier = Modifier) {\n  Card(modifier = modifier.padding(8.dp)) {\n    Text(text = label)\n  }\n}\n"
    fun read(text: String) = Recognizer.recognize(name, text, asComponent = true)!!.let { UiDocument("component:StatusChip", it.root, it.contract, 0, 1000) }
    val d0 = read(source)
    val card = widgets(d0.root).single { it.type.contains("Card") }
    val applied = d0.applyBatch(card.modifiers.keys.map { DocOp.RemoveModifier(card.handle, it) }).result!!
    val mid = when (val o = WriteBack.attempt(source, applied.doc, fileName = name, base = d0, asComponent = true)) {
      is WriteBack.Outcome.Merged -> o.text
      is WriteBack.Outcome.NotSurgical -> throw AssertionError("not surgical: ${o.reason}")
    }
    // `padding` and `dp` lost their last use, so their imports go with it.
    val expected = source.replace("modifier.padding(8.dp)", "modifier")
      .replace("import dev.keliver.compose.foundation.layout.padding\n", "")
      .replace("import dev.keliver.compose.ui.unit.dp\n", "")
    assertEquals(expected, mid)
  }

  @Test fun anInstanceArgumentOfTheWrongKindIsRawWithItsReason() {
    val rec = home(screen.replace("color = Color(0xFFE53935)", "color = 12.dp"))
    assertTrue(rec.rawReasons.any { "StatusChip" in it && "color" in it }, "${rec.rawReasons}")
  }

  // ── Review fixes (rv-515) ───────────────────────────────────────────────────────────────────

  private val screenImports = """
    package app.screens
    import androidx.compose.runtime.Composable
    import app.components.Widget
    import dev.keliver.compose.foundation.layout.Column
    import dev.keliver.compose.foundation.layout.padding
    import dev.keliver.compose.foundation.shape.RoundedCornerShape
    import dev.keliver.compose.ui.Modifier
    import dev.keliver.compose.ui.unit.dp
  """.trimIndent()

  /** A screen holding one `Widget(…)` instance with [args] and a following [bindings] body, whose [component] is `Widget`. */
  private class Case(val component: RecognizedComponent, val screen: String)

  private fun case(signature: String, body: String, instance: String, bindings: String = ""): Case =
    Case(
      component(signature, body, name = "Widget"),
      "$screenImports\n\n@Composable\nfun HomeScreen(b: HomeScreenBindings) {\n  Column {\n$instance\n  }\n}\n\ninterface HomeScreenBindings {\n$bindings\n}\n",
    )

  private fun checkCase(c: Case, old: String, new: String) {
    val reg = dev.keliver.portal.MapComponentRegistry(listOf(c.component.spec))
    val name = "app/screens/HomeScreen.kt"
    fun read(text: String) = ed0 { Recognizer.recognize(name, text, reg)!! }
    fun instanceOf(d: UiDocument) = widgets(d.root).single { it.type == "Widget" }
    val first = read(c.screen)
    assertEquals(emptyList(), first.rawReasons)
    val edited = c.screen.replace(old, new)
    assertTrue(edited != c.screen, "the edit changes the screen")
    val changed = instanceOf(UiDocument("home", read(edited).root, Contract(), 0, 1000))
    val d0 = UiDocument("home", first.root, first.contract, 0, 1000)
    val before = instanceOf(d0)
    val ops = before.props.filter { (k, v) -> changed.props[k] != v }.map { (k, _) -> DocOp.SetProp(before.handle, k, changed.props.getValue(k)) } +
      before.modifiers.filter { (k, v) -> changed.modifiers[k] != v }.map { (k, _) -> DocOp.SetModifier(before.handle, k, changed.modifiers.getValue(k)) }
    assertTrue(ops.isNotEmpty(), "the edit is a document change")
    val applied = d0.applyBatch(ops).result ?: error(d0.applyBatch(ops).error!!)
    fun merge(text: String, target: UiDocument, base: UiDocument): String = ed0 {
      when (val o = WriteBack.attempt(text, target, reg, fileName = name, base = base)) {
        is WriteBack.Outcome.Merged -> o.text
        is WriteBack.Outcome.NotSurgical -> throw AssertionError("the change is written surgically, not: ${o.reason}")
      }
    }
    val mid = merge(c.screen, applied.doc, d0)
    assertEquals(edited, mid)
    assertEquals(c.screen, merge(mid, applied.doc.replay(applied.inverseBatch), applied.doc))
  }

  private val body = "Card(modifier = modifier) { Text(text = label) }"

  @Test fun aDoubleArgumentDoesNotMakeTheModifierEditAddASecondOne() = checkCase(
    case(
      "label: String, ratio: Double, modifier: Modifier = Modifier",
      body,
      "    Widget(label = \"A\", ratio = 0.5, modifier = Modifier.padding(4.dp))",
    ),
    "padding(4.dp)",
    "padding(6.dp)",
  )

  @Test fun aListBindingDoesNotMakeTheModifierEditAddASecondOne() = checkCase(
    case(
      "label: String, tags: List<String>, modifier: Modifier = Modifier",
      body,
      "    Widget(label = \"A\", tags = b.tags, modifier = Modifier.padding(4.dp))",
      "  val tags: List<String>",
    ),
    "padding(4.dp)",
    "padding(6.dp)",
  )

  @Test fun aStringLabelOnARoutedInstanceIsWrittenByteForByte() = checkCase(
    case(
      "label: String, pad: Dp = 4.dp, modifier: Modifier = Modifier",
      body,
      "    Widget(\n      label = \"A\", // the label\n      pad = 8.dp,\n      modifier = Modifier.padding(4.dp),\n    )",
    ),
    "\"A\"",
    "\"Beta\"",
  )

  @Test fun anEventOnARoutedInstanceIsWrittenByteForByte() = checkCase(
    case(
      "label: String, onTap: () -> Unit, modifier: Modifier = Modifier",
      body,
      "    Widget(label = \"A\", onTap = { b.go() }, modifier = Modifier.padding(4.dp))",
      "  fun go()\n  fun stop()",
    ),
    "b.go()",
    "b.stop()",
  )

  @Test fun aShapeArgumentIsWrittenSurgically() = checkCase(
    case(
      "label: String, shape: Shape = RoundedCornerShape(8.dp), modifier: Modifier = Modifier",
      "Card(modifier = modifier, shape = shape) { Text(text = label) }",
      "    Widget(label = \"A\", shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(4.dp))",
    ),
    "RoundedCornerShape(12.dp)",
    "RoundedCornerShape(16.dp)",
  )

  @Test fun aShapeParameterIsABinding() {
    val c = component("label: String, shape: Shape = RoundedCornerShape(8.dp)", "Card(shape = shape) { Text(text = label) }")
    assertTrue(c.spec.transparent, c.spec.diagnostic)
    assertEquals(PropValue.Bind("shape"), widgets(c.root!!).first { it.type.contains("Card") }.props["shape"])
    assertNotNull(c.spec.defaults["shape"], "${c.spec.defaults}")
  }

  @Test fun aDuplicateNamedArgumentIsRawCodeWithItsReason() {
    val c = case("label: String, modifier: Modifier = Modifier", body, "    Widget(label = \"A\", modifier = Modifier.padding(4.dp), modifier = Modifier.padding(6.dp))")
    val rec = ed0 { Recognizer.recognize("app/screens/HomeScreen.kt", c.screen, dev.keliver.portal.MapComponentRegistry(listOf(c.component.spec)))!! }
    assertTrue(rec.rawReasons.any { "`modifier` given twice" in it }, "${rec.rawReasons}")
  }

  @Test fun aStringParameterFeedsNoColorArgument() {
    val c = component("label: String, modifier: Modifier = Modifier", "Card(modifier = modifier) { Text(text = label, color = label) }")
    assertFalse(c.spec.transparent)
    assertTrue("String parameter, not a Color" in c.spec.diagnostic.orEmpty(), c.spec.diagnostic)
  }

  @Test fun aLegacyRootForwarderAndAComposeForwarderCountAsTwoWidgets() {
    val other = component("label: String, modifier: Modifier = Modifier", body, name = "Other")
    val c = ed0 {
      Recognizer.recognizeComponent(
        "Both.kt",
        "$imports\nimport app.components.Other\n@Composable\nfun Both(label: String, modifier: Modifier = Modifier) {\n" +
          "  Row {\n    Other(label = label, modifier = modifier)\n    Card(modifier = modifier) { Text(text = label) }\n  }\n}\n",
        dev.keliver.portal.MapComponentRegistry(listOf(other.spec)),
      )!!
    }
    assertFalse(c.spec.transparent, "forwarding to Other and to Card is two widgets: ${c.spec.diagnostic}")
  }

  @Test fun aParameterSpelledFullyQualifiedIsRecognizedOnlyAsTheGuestsOwnType() {
    val color = component("label: String, tint: dev.keliver.compose.ui.graphics.Color", "Card { Text(text = label, color = tint) }")
    assertTrue(color.spec.transparent, color.spec.diagnostic)
    val dp = component("label: String, gap: dev.keliver.compose.ui.unit.Dp", "Card(modifier = Modifier.padding(gap)) { Text(text = label) }")
    assertTrue(dp.spec.transparent, dp.spec.diagnostic)
    // androidx's `Color` is not the guest's: an edit would write the guest's value into it.
    val androidx = component("label: String, tint: androidx.compose.ui.graphics.Color", "Card { Text(text = label, color = tint) }")
    assertFalse(androidx.spec.transparent)
    val other = component("label: String, tint: my.theme.Color", "Card { Text(text = label, color = tint) }")
    assertFalse(other.spec.transparent)
    // A shape subtype is read as a plain `Shape`, which the parameter would reject: refused, as before.
    val shape = component("label: String, shape: RoundedCornerShape", "Card(shape = shape) { Text(text = label) }")
    assertFalse(shape.spec.transparent)
  }

  /** U76: a `TextFieldValue` component parameter or Bindings field takes the value overload, never the `String` one. */
  @Test fun aTextFieldValueNeverTakesTheStringOverload() {
    val tfvImports = "$imports\nimport dev.keliver.compose.foundation.text.BasicTextField\nimport dev.keliver.compose.ui.text.input.TextFieldValue"

    // The core group's own widgets (ed0's Gate A group has no text field).
    val core = ComposeCatalog.loadGroups(java.io.File(System.getProperty("dev.keliver.portal.ms410.schemaRoot")))
    fun read(signature: String, body: String): RecognizedComponent = ComposeIngest.with(core) {
      Recognizer.recognizeComponent("Field.kt", "$tfvImports\n@Composable\nfun Field($signature) {\n$body\n}\n")!!
    }

    val value = read("note: TextFieldValue, onNote: (TextFieldValue) -> Unit", "BasicTextField(value = note, onValueChange = onNote)")
    assertTrue(value.spec.transparent, value.spec.diagnostic)
    assertEquals(listOf("dev.keliver.compose.foundation.text.BasicTextField#133"), widgets(value.root!!).map { it.type })

    val string = read("name: String, onName: (String) -> Unit", "BasicTextField(value = name, onValueChange = onName)")
    assertEquals(listOf("dev.keliver.compose.foundation.text.BasicTextField#34"), widgets(string.root!!).map { it.type })

    val asText = read("note: TextFieldValue", "Text(text = note)")
    assertFalse(asText.spec.transparent)
    assertTrue("TextFieldValue" in asText.spec.diagnostic.orEmpty(), asText.spec.diagnostic)

    val screen = ComposeIngest.with(core) {
      Recognizer.recognize(
        "app/screens/HomeScreen.kt",
        "package app.screens\nimport androidx.compose.runtime.Composable\nimport dev.keliver.compose.foundation.layout.Column\n" +
          "import dev.keliver.compose.foundation.text.BasicTextField\nimport dev.keliver.compose.ui.text.input.TextFieldValue\n" +
          "@Composable\nfun HomeScreen(b: HomeScreenBindings) {\n  Column {\n" +
          "    BasicTextField(value = b.note, onValueChange = b::noteChanged)\n" +
          "    BasicTextField(value = b.name, onValueChange = b::nameChanged)\n  }\n}\n\n" +
          "interface HomeScreenBindings {\n  val note: TextFieldValue\n  val name: String\n" +
          "  fun noteChanged(v: TextFieldValue)\n  fun nameChanged(v: String)\n}\n",
        dev.keliver.portal.MapComponentRegistry(emptyList()),
      )!!
    }
    assertEquals(emptyList(), screen.rawReasons)
    assertEquals(
      listOf("dev.keliver.compose.foundation.text.BasicTextField#133", "dev.keliver.compose.foundation.text.BasicTextField#34"),
      widgets(screen.root).map { it.type }.filter { "TextField" in it },
    )
  }

  @Test fun aColorParameterFeedsOnlyAColorArgument() {
    val c = component("label: String, color: Color", "Card { Text(text = color) }")
    assertFalse(c.spec.transparent)
    assertTrue("Color parameter, not a String" in c.spec.diagnostic.orEmpty(), c.spec.diagnostic)
  }
}
