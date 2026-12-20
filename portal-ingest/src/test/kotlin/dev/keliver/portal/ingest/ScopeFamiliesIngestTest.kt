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

import dev.keliver.compose.foundation.shape.CornerSize
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.shape.ZeroCornerSize
import dev.keliver.compose.ui.graphics.RectangleShape
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * MS4-17i: the editor reads the scope-receiving families (design §31) at the D14 bar: 0 RawCode, and a surgical write-back
 * round trip. Each case is a screen in D6's grammar (bindings, not `var by remember`), the shape the editor's own screens have.
 */
class ScopeFamiliesIngestTest {
  private val m3 = "dev.keliver.compose.material3"

  private fun source(imports: List<String>, body: List<String>, extra: List<String> = emptyList()): String = (
    listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.material3.Text",
    ) + imports.map { "import $it" } + listOf("", "@Composable", "fun S(b: SBindings) {", "  Column {") +
      body.map { "    $it" } + listOf(
        "  }",
        "}",
        "",
        "interface SBindings {",
        "  val on: Boolean",
        "  val off: Boolean",
        "  fun pick(index: Int)",
        "  fun toggle()",
        "}",
      ) + extra
    ).joinToString("\n") + "\n"

  private fun read(source: String) = Recognizer.recognize("app/screens/S.kt", source) ?: error("no screen")

  private fun shapeOf(node: dev.keliver.portal.document.DocNode.Widget) =
    ShapeCodec.fromJson(Json.parseToJsonElement((node.props["shape"] as PropValue.Lit).s!!))

  // ── SegmentedButtonDefaults.itemShape ──────────────────────────────────────────────────────

  private val segmentedImports = listOf(
    "$m3.SegmentedButton",
    "$m3.SegmentedButtonDefaults",
    "$m3.SingleChoiceSegmentedButtonRow",
  )

  private val segmentedBody = listOf(
    "SingleChoiceSegmentedButtonRow {",
    "  SegmentedButton(selected = b.on, onClick = { b.toggle() }, shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3)) { Text(\"A\") }",
    "  SegmentedButton(selected = b.off, onClick = { b.toggle() }, shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3)) { Text(\"B\") }",
    "  SegmentedButton(selected = b.off, onClick = { b.toggle() }, shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3)) { Text(\"C\") }",
    "}",
  )

  @Test fun anIdiomaticSegmentedRowIngestsWithItsItemShapes() {
    val rec = read(source(segmentedImports, segmentedBody))
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val buttons = widgets(rec.root).filter { it.type.startsWith("$m3.SegmentedButton#") }
    assertEquals(3, buttons.size)
    // Compose's arithmetic (the guest's `itemShape`): the circle's start, a rectangle between, its end.
    assertEquals(
      RoundedCornerShape(CornerSize(50), ZeroCornerSize, ZeroCornerSize, CornerSize(50)),
      shapeOf(buttons[0]),
    )
    assertEquals(RectangleShape, shapeOf(buttons[1]))
    assertEquals(
      RoundedCornerShape(ZeroCornerSize, CornerSize(50), CornerSize(50), ZeroCornerSize),
      shapeOf(buttons[2]),
    )
  }

  @Test fun oneButtonGetsTheBaseShapeAndABaseShapeIsHonoured() {
    val one = listOf(
      "SingleChoiceSegmentedButtonRow {",
      "  SegmentedButton(selected = b.on, onClick = { b.toggle() }, shape = SegmentedButtonDefaults.itemShape(index = 0, count = 1)) { Text(\"A\") }",
      "}",
    )
    val circle = widgets(read(source(segmentedImports, one)).root).single { it.type.startsWith("$m3.SegmentedButton#") }
    assertEquals(RoundedCornerShape(CornerSize(50), CornerSize(50), CornerSize(50), CornerSize(50)), shapeOf(circle))
    val based = listOf(
      "SingleChoiceSegmentedButtonRow {",
      "  SegmentedButton(selected = b.on, onClick = { b.toggle() }, shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2, baseShape = RoundedCornerShape(8.dp))) { Text(\"A\") }",
      "}",
    )
    val rec = read(source(segmentedImports + listOf("dev.keliver.compose.foundation.shape.RoundedCornerShape", "dev.keliver.compose.ui.unit.dp"), based))
    assertEquals(emptyList(), rec.rawReasons)
    val button = widgets(rec.root).single { it.type.startsWith("$m3.SegmentedButton#") }
    assertEquals(RoundedCornerShape(CornerSize(dev.keliver.compose.ui.unit.Dp(8f)), ZeroCornerSize, ZeroCornerSize, CornerSize(dev.keliver.compose.ui.unit.Dp(8f))), shapeOf(button))
  }

  @Test fun anItemShapeOverAThemeShapeStaysRawCodeNotSquareCorners() {
    // A theme shape's corners come from the host; the portal has no snapshot, so reading them would store zeros.
    for (count in listOf(1, 3)) {
      val body = listOf(
        "SingleChoiceSegmentedButtonRow {",
        "  SegmentedButton(selected = b.on, onClick = { b.toggle() }, shape = SegmentedButtonDefaults.itemShape(index = 0, count = $count, baseShape = MaterialTheme.shapes.medium)) { Text(\"A\") }",
        "}",
      )
      val rec = read(source(segmentedImports + "dev.keliver.compose.material3.MaterialTheme", body))
      assertEquals(1, raws(rec.root).size, "count=$count")
      assertTrue("shape" in rec.rawReasons.single(), rec.rawReasons.single())
    }
  }

  @Test fun anItemShapeWithANonLiteralIndexStaysRawCodeWithItsReason() {
    val body = listOf(
      "SingleChoiceSegmentedButtonRow {",
      "  SegmentedButton(selected = b.on, onClick = { b.toggle() }, shape = SegmentedButtonDefaults.itemShape(index = b.count, count = 2)) { Text(\"A\") }",
      "}",
    )
    val rec = read(source(segmentedImports, body).replace("val on: Boolean", "val on: Boolean\n  val count: Int"))
    assertEquals(1, raws(rec.root).size)
    assertTrue("shape" in rec.rawReasons.single(), rec.rawReasons.single())
  }

  @Test fun theItemShapeSurvivesAWriteBackOfAnotherEdit() {
    val src = source(segmentedImports, segmentedBody)
    val rec = read(src)
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val text = widgets(rec.root).single { it.type.startsWith("$m3.Text#") && (it.props["text"] as? PropValue.Lit)?.s == "B" }
    val edited = original.apply(DocOp.SetProp(text.handle, "text", PropValue.Lit("s", s = "Bee"))).doc
    val outcome = WriteBack.attempt(src, edited, fileName = "S.kt", base = original)
    val merged = (outcome as? WriteBack.Outcome.Merged)?.text ?: error("write-back refused: $outcome")
    assertEquals(src.replace("Text(\"B\")", "Text(\"Bee\")"), merged)
  }

  // ── A scoped widget nested under a wrapper, and a screen's own scoped function ─────────────

  @Test fun aNavigationBarItemInsideAnAnimatedVisibilityMatchesItsOverload() {
    val rec = read(
      source(
        listOf("$m3.NavigationBar", "$m3.NavigationBarItem", "dev.keliver.compose.animation.AnimatedVisibility"),
        listOf(
          "NavigationBar {",
          "  AnimatedVisibility(visible = b.on) {",
          "    NavigationBarItem(selected = b.on, onClick = { b.toggle() }, icon = { Text(\"H\") }, label = { Text(\"Home\") })",
          "  }",
          "  NavigationBarItem(selected = b.off, onClick = { b.toggle() }, icon = { Text(\"S\") }, label = { Text(\"Search\") })",
          "}",
        ),
      ),
    )
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    assertEquals(2, widgets(rec.root).count { it.type.startsWith("$m3.NavigationBarItem#") })
  }

  @Test fun aScopedWidgetOutsideItsScopeStillMatchesNoOverload() {
    val rec = read(
      source(
        listOf("$m3.NavigationBarItem"),
        listOf("NavigationBarItem(selected = b.on, onClick = { b.toggle() }, icon = { Text(\"H\") })"),
      ),
    )
    assertEquals(1, raws(rec.root).size)
    assertTrue("matches no generated overload" in rec.rawReasons.single() || "NavigationBarItem" in rec.rawReasons.single(), rec.rawReasons.single())
  }

  @Test fun aScopedFunctionsTopLevelWidgetReadsAgainstItsReceiversOverloads() {
    val src = listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.material3.MultiChoiceSegmentedButtonRowScope",
      "import dev.keliver.compose.material3.SegmentedButton",
      "import dev.keliver.compose.material3.SegmentedButtonDefaults",
      "import dev.keliver.compose.material3.Text",
      "",
      "@Composable",
      "fun MultiChoiceSegmentedButtonRowScope.Italic(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {",
      "  SegmentedButton(",
      "    checked = checked,",
      "    onCheckedChange = onCheckedChange,",
      "    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),",
      "  ) { Text(\"Italic\") }",
      "}",
    ).joinToString("\n") + "\n"
    val component = Recognizer.recognizeComponentNamed("Italic.kt", src, "Italic") ?: error("no component")
    assertEquals(emptyList(), component.rawReasons)
    val root = component.root ?: error("no body")
    assertEquals(emptyList(), raws(root))
    assertEquals(PropValue.Bind("checked"), (root as dev.keliver.portal.document.DocNode.Widget).props["checked"])
  }

  // ── Edits through the new readings (D14's write-back leg) ──────────────────────────────────

  @Test fun editingAnItemShapeSpellsAConcreteShapeAndLeavesTheOtherButtonsUntouched() {
    val src = source(segmentedImports, segmentedBody)
    val rec = read(src)
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val second = widgets(rec.root).filter { it.type.startsWith("$m3.SegmentedButton#") }[1]
    val shape = RoundedCornerShape(CornerSize(25), CornerSize(25), CornerSize(25), CornerSize(25))
    val old = second.props["shape"] as PropValue.Lit
    val edited = original.apply(DocOp.SetProp(second.handle, "shape", old.copy(s = ShapeCodec.toJson(shape).toString()))).doc
    val outcome = WriteBack.attempt(src, edited, fileName = "S.kt", base = original)
    val merged = (outcome as? WriteBack.Outcome.Merged)?.text ?: error("write-back did not merge: $outcome")
    // Only the edited button's line differs (now a concrete RoundedCornerShape, the arithmetic is not kept), plus its import.
    val expected = src
      .replace("shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3)", "shape = RoundedCornerShape(percent = 25)")
      .replace(
        "import dev.keliver.compose.material3.Text\n",
        "import dev.keliver.compose.foundation.shape.RoundedCornerShape\nimport dev.keliver.compose.material3.Text\n",
      )
    assertEquals(expected, merged)
    val again = read(merged)
    assertEquals(emptyList(), again.rawReasons)
    val buttons = widgets(again.root).filter { it.type.startsWith("$m3.SegmentedButton#") }
    assertEquals(shape, shapeOf(buttons[1]))
    assertEquals(RoundedCornerShape(CornerSize(50), ZeroCornerSize, ZeroCornerSize, CornerSize(50)), shapeOf(buttons[0]))
  }

  private val nestedItems = listOf(
    "NavigationBar {",
    "  AnimatedVisibility(visible = b.on) {",
    "    NavigationBarItem(selected = b.on, onClick = { b.toggle() }, icon = { Text(\"H\") }, label = { Text(\"Home\") })",
    "  }",
    "}",
  )
  private val nestedImports = listOf("$m3.NavigationBar", "$m3.NavigationBarItem", "dev.keliver.compose.animation.AnimatedVisibility")

  @Test fun editingTheLabelOfANestedScopedWidgetWritesBackSurgically() {
    val src = source(nestedImports, nestedItems)
    val rec = read(src)
    assertEquals(emptyList(), rec.rawReasons)
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val label = widgets(rec.root).single { it.type.startsWith("$m3.Text#") && (it.props["text"] as? PropValue.Lit)?.s == "Home" }
    val edited = original.apply(DocOp.SetProp(label.handle, "text", PropValue.Lit("s", s = "Start"))).doc
    val outcome = WriteBack.attempt(src, edited, fileName = "S.kt", base = original)
    val merged = (outcome as? WriteBack.Outcome.Merged)?.text ?: error("write-back did not merge: $outcome")
    assertEquals(src.replace("Text(\"Home\")", "Text(\"Start\")"), merged)
    // The edited text still reads against the nested scope's overload.
    assertEquals(emptyList(), read(merged).rawReasons)
  }

  // ── Which scope wins ───────────────────────────────────────────────────────────────────────

  private val visibility = "dev.keliver.compose.animation.AnimatedVisibility"
  private val layoutPkg = "dev.keliver.compose.foundation.layout"
  private fun overloadIn(scope: String): String =
    ComposeIngest.catalog().widgetOverloads(visibility).single { it.receiverScope == "$layoutPkg.$scope" }.type

  private fun visibilityTypes(source: String): List<String> {
    val rec = read(source)
    assertEquals(emptyList(), rec.rawReasons)
    return widgets(rec.root).map { it.type }.filter { it.startsWith("$visibility#") }
  }

  @Test fun theInnermostEnclosingReceiverWinsWhenTwoOfferTheName() {
    val src = source(
      listOf("$layoutPkg.Row", visibility),
      listOf("Row {", "  AnimatedVisibility(visible = b.on) { Text(\"x\") }", "}"),
    )
    assertEquals(listOf(overloadIn("RowScope")), visibilityTypes(src))
    // Column { Row { … } }: Row's scope is the nearest, so RowScope's overload is chosen, not ColumnScope's.
    assertTrue(overloadIn("RowScope") != overloadIn("ColumnScope"))
  }

  @Test fun theReceiverSurvivesAnIfAndAForEachBetweenTheWrapperAndTheCall() {
    val imports = listOf("$layoutPkg.Row", visibility)
    val withItems = { s: String -> s.replace("val on: Boolean", "val on: Boolean\n  val items: List<String>") }
    val viaIf = source(imports, listOf("Row {", "  if (b.on) {", "    AnimatedVisibility(visible = b.off) { Text(\"x\") }", "  }", "}"))
    assertEquals(listOf(overloadIn("RowScope")), visibilityTypes(viaIf))
    val viaForEach = withItems(
      source(imports, listOf("Row {", "  b.items.forEach { item ->", "    AnimatedVisibility(visible = b.off) { Text(item) }", "  }", "}")),
    )
    assertEquals(listOf(overloadIn("RowScope")), visibilityTypes(viaForEach))
    val both = withItems(
      source(imports, listOf("Row {", "  if (b.on) {", "    b.items.forEach { item ->", "      AnimatedVisibility(visible = b.off) { Text(item) }", "    }", "  }", "}")),
    )
    assertEquals(listOf(overloadIn("RowScope")), visibilityTypes(both))
  }

  @Test fun anExplicitThisQualifiedScopedCallStaysRawCode() {
    val src = listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import $layoutPkg.RowScope",
      "import $visibility",
      "import dev.keliver.compose.material3.Text",
      "",
      "@Composable",
      "fun RowScope.Rowy(on: Boolean) {",
      "  this@Rowy.AnimatedVisibility(visible = on) { Text(\"x\") }",
      "}",
    ).joinToString("\n") + "\n"
    val component = Recognizer.recognizeComponentNamed("Rowy.kt", src, "Rowy") ?: error("no component")
    val root = component.root
    assertTrue(component.rawReasons.isNotEmpty() || (root != null && raws(root).isNotEmpty()), "an explicit receiver reads as a call: ${component.rawReasons}")
  }

  @Test fun aScopedFunctionWithoutAnImportedReceiverStaysRawCode() {
    val src = listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.material3.SegmentedButton",
      "import dev.keliver.compose.material3.SegmentedButtonDefaults",
      "import dev.keliver.compose.material3.Text",
      "",
      "@Composable",
      "fun SomeOtherScope.Italic(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {",
      "  SegmentedButton(checked = checked, onCheckedChange = onCheckedChange, shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)) { Text(\"Italic\") }",
      "}",
    ).joinToString("\n") + "\n"
    val component = Recognizer.recognizeComponentNamed("Italic.kt", src, "Italic") ?: error("no component")
    assertEquals(1, component.rawReasons.size)
  }
}
