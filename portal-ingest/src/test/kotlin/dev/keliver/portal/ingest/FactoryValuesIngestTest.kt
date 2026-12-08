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

import dev.keliver.portal.document.DocOp
import dev.keliver.portal.document.PropValue
import dev.keliver.portal.document.UiDocument
import dev.keliver.portal.ingest.ComposeFixtures.raws
import dev.keliver.portal.ingest.ComposeFixtures.widgets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.kotlin.psi.KtExpression

/** MS4-17i: `*Defaults` factory calls (`ButtonDefaults.buttonColors(…)`, the tooltip position providers) are values, not RawCode. */
class FactoryValuesIngestTest {
  private val m3 = "dev.keliver.compose.material3"
  private val popup = "dev.keliver.compose.ui.window.PopupPositionProvider"

  private fun screen(vararg body: String): String = (
    listOf(
      "package app.screens",
      "",
      "import androidx.compose.runtime.Composable",
      "import dev.keliver.compose.foundation.layout.Column",
      "import dev.keliver.compose.material3.Button",
      "import dev.keliver.compose.material3.ButtonDefaults",
      "import dev.keliver.compose.material3.Text",
      "import dev.keliver.compose.ui.graphics.Color",
      "",
      "@Composable",
      "fun S(b: SBindings) {",
      "  Column {",
    ) + body.map { "    $it" } + listOf("  }", "}", "", "interface SBindings {", "  fun go()", "}")
    ).joinToString("\n") + "\n"

  private fun expr(text: String): KtExpression = PsiEnv.factory.createExpression(text)

  @Test fun aColouredButtonIngestsWithNoRawCode() {
    val src = screen(
      "Button(",
      "  onClick = { b.go() },",
      "  colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF112233), contentColor = Color(0xFFFFFFFF)),",
      ") { Text(\"Go\") }",
    )
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    assertEquals(emptyList(), rec.rawReasons)
    assertEquals(emptyList(), raws(rec.root))
    val button = widgets(rec.root).single { it.type.startsWith("$m3.Button#") }
    val wire = Json.parseToJsonElement((button.props["colors"] as PropValue.Lit).s!!).jsonObject
    val factory = ComposeIngest.catalog().factories.single { it.tag == wire.getValue("f").jsonPrimitive.int }
    assertEquals("buttonColors", factory.name)
    assertEquals(setOf("containerColor", "contentColor"), factory.params.filter { it.tag.toString() in wire.getValue("a").jsonObject }.map { it.name }.toSet())
  }

  @Test fun theColoursOfTheOtherDefaultsFactoriesReadByTheSameRule() {
    val factories = ComposeIngest.catalog().factories
    for (name in listOf("elevatedButtonColors", "outlinedButtonColors", "textButtonColors", "filledTonalButtonColors")) {
      val f = assertNotNull(factories.firstOrNull { it.owner.endsWith(".ButtonDefaults") && it.name == name && it.params.any { p -> p.name == "containerColor" || p.name == "contentColor" } }, name)
      val param = f.params.first { it.name == "contentColor" || it.name == "containerColor" }
      val read = ComposeValues.read(expr("ButtonDefaults.$name(${param.name} = Color(0xFF123456))"), f.returns)
      assertTrue(read is ComposeValues.Read.Ok, "$name: $read")
    }
  }

  @Test fun theTooltipPositionProvidersAreValues() {
    for (name in listOf("rememberPlainTooltipPositionProvider", "rememberRichTooltipPositionProvider")) {
      val read = ComposeValues.read(expr("TooltipDefaults.$name()"), popup)
      assertTrue(read is ComposeValues.Read.Ok, "$name: $read")
      val wire = Json.parseToJsonElement((read as ComposeValues.Read.Ok).json).jsonObject
      assertEquals(name, ComposeIngest.catalog().factoryByTag(wire.getValue("f").jsonPrimitive.int)?.name)
    }
  }

  @Test fun aFactoryValueSpellsBackAsTheSameCallAndReadsBackAsTheSameWire() {
    val source = "ButtonDefaults.buttonColors(containerColor = Color(0xFF112233), contentColor = Color(0xFFFFFFFF))"
    val type = ComposeIngest.catalog().factories.first { it.name == "buttonColors" && it.params.size == 4 }.returns
    val json = (ComposeValues.read(expr(source), type) as ComposeValues.Read.Ok).json
    val spelled = ComposeValues.spell(type, json)
    assertEquals(source, spelled.text)
    assertTrue("$m3.ButtonDefaults" in spelled.imports)
    assertEquals(json, (ComposeValues.read(expr(spelled.text), type) as ComposeValues.Read.Ok).json)
    val tooltip = (ComposeValues.read(expr("TooltipDefaults.rememberPlainTooltipPositionProvider()"), popup) as ComposeValues.Read.Ok).json
    assertEquals("TooltipDefaults.rememberPlainTooltipPositionProvider()", ComposeValues.spell(popup, tooltip).text)
  }

  @Test fun aFactoryTheTableDoesNotKnowOrAnArgumentItCannotReadStaysRawCode() {
    val type = ComposeIngest.catalog().factories.first { it.name == "buttonColors" }.returns
    assertTrue(ComposeValues.read(expr("ButtonDefaults.noSuchColors()"), type) is ComposeValues.Read.No)
    assertTrue(ComposeValues.read(expr("ButtonDefaults.buttonColors(containerColor = someColor)"), type) is ComposeValues.Read.No)
  }

  @Test fun aColouredButtonRoundTripsAndOnlyAnEditedPropertyChanges() {
    val src = screen(
      "Button(",
      "  onClick = { b.go() },",
      "  colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF112233), contentColor = Color(0xFFFFFFFF)),",
      ") { Text(\"Go\") }",
    )
    val rec = Recognizer.recognize("app/screens/S.kt", src) ?: error("no screen")
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val text = widgets(rec.root).single { it.type.startsWith("$m3.Text#") }
    val edited = original.apply(DocOp.SetProp(text.handle, "text", PropValue.Lit("s", s = "Run"))).doc
    val merged = (WriteBack.attempt(src, edited, fileName = "S.kt", base = original) as? WriteBack.Outcome.Merged)?.text ?: error("refused")
    assertEquals(src.replace("Text(\"Go\")", "Text(\"Run\")"), merged)
  }

  private val coloredButton = screen(
    "Button(",
    "  onClick = { b.go() },",
    "  enabled = true,",
    "  colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF112233), contentColor = Color(0xFFFFFFFF)),",
    ") { Text(\"Go\") }",
  )

  /** Compiles against stubs of exactly the declarations this screen uses: it covers syntax and call shapes, not Compose's types. */
  private fun compiles(text: String): String? = KotlinCompileCheck.errors(
    mapOf(
      "Stubs.kt" to """
        package dev.keliver.compose.foundation.layout
        fun Column(content: () -> Unit) = content()
      """.trimIndent() + "\n",
      "Material.kt" to """
        package dev.keliver.compose.material3
        class ButtonColors
        object ButtonDefaults { fun buttonColors(containerColor: dev.keliver.compose.ui.graphics.Color = dev.keliver.compose.ui.graphics.Color(0), contentColor: dev.keliver.compose.ui.graphics.Color = dev.keliver.compose.ui.graphics.Color(0)) = ButtonColors() }
        fun Button(onClick: () -> Unit, enabled: Boolean = true, colors: ButtonColors = ButtonColors(), content: () -> Unit) = content()
        fun Text(text: String) {}
      """.trimIndent() + "\n",
      "Color.kt" to "package dev.keliver.compose.ui.graphics\nclass Color(val v: Long)\n",
      "S.kt" to text,
    ),
  )

  @Test fun editingAFactoryArgumentRespellsTheWholeColorsArgumentAndNothingElse() {
    val rec = Recognizer.recognize("app/screens/S.kt", coloredButton) ?: error("no screen")
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val button = widgets(rec.root).single { it.type.startsWith("$m3.Button#") }
    val old = button.props["colors"] as PropValue.Lit
    val type = ComposeIngest.catalog().factories.first { it.name == "buttonColors" }.returns
    val newJson = (ComposeValues.read(expr("ButtonDefaults.buttonColors(containerColor = Color(0xFF445566), contentColor = Color(0xFFFFFFFF))"), type) as ComposeValues.Read.Ok).json
    val edited = original.apply(DocOp.SetProp(button.handle, "colors", old.copy(s = newJson))).doc
    val outcome = WriteBack.attempt(coloredButton, edited, fileName = "S.kt", base = original)
    val merged = (outcome as? WriteBack.Outcome.Merged)?.text ?: error("write-back did not merge: $outcome")
    assertEquals(coloredButton.replace("0xFF112233", "0xFF445566"), merged)
    assertEquals(null, compiles(merged))
    // The result reads back into the document that was written.
    val again = Recognizer.recognize("app/screens/S.kt", merged) ?: error("no screen")
    assertEquals(emptyList(), again.rawReasons)
    val readBack = widgets(again.root).single { it.type.startsWith("$m3.Button#") }.props["colors"] as PropValue.Lit
    assertEquals(Json.parseToJsonElement(newJson), Json.parseToJsonElement(readBack.s!!))
  }

  @Test fun editingASiblingArgumentLeavesTheColorsBytesUntouched() {
    val rec = Recognizer.recognize("app/screens/S.kt", coloredButton) ?: error("no screen")
    val original = UiDocument("s", rec.root, rec.contract, version = 0, nextHandle = 1000)
    val button = widgets(rec.root).single { it.type.startsWith("$m3.Button#") }
    val edited = original.apply(DocOp.SetProp(button.handle, "enabled", PropValue.Lit("b", b = false))).doc
    val outcome = WriteBack.attempt(coloredButton, edited, fileName = "S.kt", base = original)
    val merged = (outcome as? WriteBack.Outcome.Merged)?.text ?: error("write-back did not merge: $outcome")
    assertEquals(coloredButton.replace("enabled = true", "enabled = false"), merged)
    val colorsLine = coloredButton.lines().single { "colors = " in it }
    assertTrue(colorsLine in merged.lines())
    assertEquals(null, compiles(merged))
  }
}
