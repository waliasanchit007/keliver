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

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

class GeneratedComposeValuesTest {
  private val factory = PsiEnv.factory

  private class CannotBuildExample : RuntimeException()

  @Test
  fun everyGeneratedCallRecordTypeHasAReaderAndSpeller() {
    val editorFile = File(requireNotNull(System.getProperty("dev.keliver.portal.valuesEditor")))
    val typeObjects = Json.parseToJsonElement(editorFile.readText()).jsonObject.getValue("types").jsonObject
    val expected = typeObjects.keys
    assertEquals(expected, GeneratedComposeValueTable.sourceTypes, "G1 call-record types need generated reader/speller entries")
    val producer = typeObjects.values.first().jsonObject.getValue("producers").jsonArray.first().jsonObject
    assertEquals(setOf("tag", "key", "call", "params"), producer.keys)
    assertEquals(setOf("name", "type", "optional", "vararg"), producer.getValue("params").jsonArray.first().jsonObject.keys)
    assertEquals(null, GeneratedComposeValueTable.producers.first { it.kind == "package_fn" }.owner)

    val withoutNonRecursiveProducer = linkedSetOf<String>()
    for (type in expected) {
      val value = try {
        exampleCall(type, emptySet())
      } catch (_: CannotBuildExample) {
        withoutNonRecursiveProducer += type
        continue
      }
      val json = value.toString()
      val spelled = ComposeValues.spell(type, json)
      val expression = factory.createExpression(spelled.text)
      val result = ComposeValues.read(expression, type)
      val read = assertIs<ComposeValues.Read.Ok>(result, "$type: ${spelled.text}: $result")
      assertEquals(Json.parseToJsonElement(json), Json.parseToJsonElement(read.json), "$type: ${spelled.text}")
    }
    assertEquals(setOf("androidx.compose.material3.Typography"), withoutNonRecursiveProducer)
    assertIs<ComposeValues.Read.No>(
      ComposeValues.read(factory.createExpression("MaterialTheme.typography"), "androidx.compose.material3.Typography"),
    )
  }

  @Test
  fun independentSourceWireSpellingAndImportGoldens() {
    data class Golden(val type: String, val source: String, val wire: String, val spelling: String, val imports: Set<String>)
    val cases = listOf(
      Golden(
        "dev.keliver.calls.compose.ui.graphics.Shape",
        "RoundedCornerShape(8.dp)",
        """{"call":192,"args":{"size":8}}""",
        "RoundedCornerShape(8.dp)",
        setOf("dev.keliver.calls.compose.foundation.shape.RoundedCornerShape", "dev.keliver.compose.ui.unit.dp"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.graphics.Shape",
        "RoundedCornerShape(percent = 25)",
        """{"call":191,"args":{"percent":25}}""",
        "RoundedCornerShape(25)",
        setOf("dev.keliver.calls.compose.foundation.shape.RoundedCornerShape"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.graphics.Shape",
        "RoundedCornerShape(topStart = 8.dp)",
        """{"call":194,"args":{"topStart":8}}""",
        "RoundedCornerShape(topStart = 8.dp)",
        setOf("dev.keliver.calls.compose.foundation.shape.RoundedCornerShape", "dev.keliver.compose.ui.unit.dp"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.Alignment",
        "Alignment.Center",
        """{"call":310}""",
        "Alignment.Center",
        setOf("dev.keliver.calls.compose.ui.Alignment"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.text.font.FontWeight",
        "FontWeight.SemiBold",
        """{"call":576}""",
        "FontWeight.SemiBold",
        setOf("dev.keliver.calls.compose.ui.text.font.FontWeight"),
      ),
      Golden(
        "dev.keliver.calls.compose.animation.EnterTransition",
        "EnterTransition.None.plus(EnterTransition.None)",
        """{"call":5,"on":{"call":6},"args":{"enter":{"call":6}}}""",
        "EnterTransition.None.plus(EnterTransition.None)",
        setOf("dev.keliver.calls.compose.animation.EnterTransition"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.graphics.Brush",
        "Brush.horizontalGradient()",
        """{"call":374,"args":{"colorStops":[]}}""",
        "Brush.horizontalGradient()",
        setOf("dev.keliver.calls.compose.ui.graphics.Brush"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.graphics.Brush",
        "Brush.horizontalGradient(0.5f to Color.Red)",
        """{"call":374,"args":{"colorStops":[[0.5,4294901760]]}}""",
        "Brush.horizontalGradient(Pair(0.5f, Color(0xFFFF0000)))",
        setOf("dev.keliver.calls.compose.ui.graphics.Brush", "dev.keliver.compose.ui.graphics.Color"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.unit.DpSize",
        "DpSize(8.dp, 4.dp)",
        """{"call":735,"args":{"width":8,"height":4}}""",
        "DpSize(8.dp, 4.dp)",
        setOf("dev.keliver.calls.compose.ui.unit.DpSize", "dev.keliver.compose.ui.unit.dp"),
      ),
      Golden(
        "dev.keliver.calls.compose.foundation.text.KeyboardOptions",
        "KeyboardOptions(autoCorrectEnabled = null)",
        """{"call":201,"args":{"autoCorrectEnabled":null}}""",
        "KeyboardOptions(autoCorrectEnabled = null)",
        setOf("dev.keliver.calls.compose.foundation.text.KeyboardOptions"),
      ),
      // MS4-17e (§30.2): a Char in a record travels as a one-character string; the bullet is spelled as its escape.
      Golden(
        "dev.keliver.calls.compose.ui.text.input.PasswordVisualTransformation",
        "PasswordVisualTransformation('*')",
        """{"call":641,"args":{"mask":"*"}}""",
        "PasswordVisualTransformation('*')",
        setOf("dev.keliver.calls.compose.ui.text.input.PasswordVisualTransformation"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.text.input.PasswordVisualTransformation",
        "PasswordVisualTransformation('\\u2022')",
        "{\"call\":641,\"args\":{\"mask\":\"\\u2022\"}}",
        "PasswordVisualTransformation('\\u2022')",
        setOf("dev.keliver.calls.compose.ui.text.input.PasswordVisualTransformation"),
      ),
      Golden(
        "dev.keliver.calls.compose.foundation.text.input.TextObfuscationMode",
        "TextObfuscationMode.Hidden",
        """{"call":956}""",
        "TextObfuscationMode.Hidden",
        setOf("dev.keliver.calls.compose.foundation.text.input.TextObfuscationMode"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.unit.DpSize",
        "DpSize(8.dp, 4.dp).times(2)",
        """{"call":734,"on":{"call":735,"args":{"width":8,"height":4}},"args":{"other":2}}""",
        "DpSize(8.dp, 4.dp).times(2)",
        setOf("dev.keliver.calls.compose.ui.unit.DpSize", "dev.keliver.compose.ui.unit.dp"),
      ),
      Golden(
        "dev.keliver.calls.compose.ui.unit.DpSize",
        "DpSize(8.dp, 4.dp).times(2f)",
        """{"call":733,"on":{"call":735,"args":{"width":8,"height":4}},"args":{"other":2.0}}""",
        "DpSize(8.dp, 4.dp).times(2.0f)",
        setOf("dev.keliver.calls.compose.ui.unit.DpSize", "dev.keliver.compose.ui.unit.dp"),
      ),
    )
    for (golden in cases) {
      val result = ComposeValues.read(factory.createExpression(golden.source), golden.type)
      val read = assertIs<ComposeValues.Read.Ok>(result, "${golden.source}: $result")
      assertEquals(Json.parseToJsonElement(golden.wire), Json.parseToJsonElement(read.json), golden.source)
      val spelled = ComposeValues.spell(golden.type, golden.wire)
      assertEquals(golden.spelling, spelled.text, golden.source)
      assertEquals(golden.imports, spelled.imports, golden.source)
    }
  }

  @Test
  fun mainHandValueWireFormatsRemainPinned() {
    data class Golden(val type: String, val source: String, val wire: String)
    val cases = listOf(
      Golden(ComposeValues.DP, "16.dp", "16"),
      Golden(ComposeValues.TEXT_UNIT, "12.sp", "\"12sp\""),
      Golden(ComposeValues.COLOR, "Color(0xFF000000)", "4278190080"),
      Golden(ComposeValues.SHAPE, "RoundedCornerShape(12.dp)", """{"rr":[12,12,12,12]}"""),
      Golden(ComposeValues.TEXT_STYLE, "MaterialTheme.typography.titleMedium", """{"ref":"typography.titleMedium"}"""),
      Golden(ComposeValues.FONT_WEIGHT, "FontWeight.SemiBold", "600"),
      Golden(ComposeValues.FONT_STYLE, "FontStyle.Italic", "1"),
      Golden(ComposeValues.FONT_FAMILY, "FontFamily.Monospace", "\"mono\""),
      Golden(ComposeValues.TEXT_ALIGN, "TextAlign.Center", "3"),
      Golden(ComposeValues.TEXT_OVERFLOW, "TextOverflow.Ellipsis", "2"),
      Golden(ComposeValues.TEXT_DECORATION, "TextDecoration.Underline", "1"),
      Golden(ComposeValues.ALIGNMENT, "Alignment.Center", "[0.0,0.0]"),
      Golden(ComposeValues.ALIGNMENT_H, "Alignment.CenterHorizontally", "0.0"),
      Golden(ComposeValues.ALIGNMENT_V, "Alignment.CenterVertically", "0.0"),
      Golden(ComposeValues.ARRANGEMENT_H, "Arrangement.SpaceBetween", "\"sb\""),
      Golden(ComposeValues.ARRANGEMENT_V, "Arrangement.Top", "\"top\""),
      Golden(ComposeValues.PADDING_VALUES, "PaddingValues(16.dp)", "[16,16,16,16]"),
      Golden(ComposeValues.CONTENT_SCALE, "ContentScale.Crop", "\"Crop\""),
      Golden(ComposeValues.IMAGE_VECTOR, "Icons.Filled.Search", "\"Filled.Search\""),
      Golden(ComposeValues.FILTER_QUALITY, "FilterQuality.High", "3"),
    )
    for (golden in cases) {
      val result = ComposeValues.read(factory.createExpression(golden.source), golden.type)
      val read = assertIs<ComposeValues.Read.Ok>(result, "${golden.source}: $result")
      assertEquals(Json.parseToJsonElement(golden.wire), Json.parseToJsonElement(read.json), "${golden.type}: ${golden.source}")
      assertEquals(false, GeneratedComposeValueTable.supports(golden.type), "hand type must not enter the generated table: ${golden.type}")
    }
    val shapeSpelling = ComposeValues.spell(ComposeValues.SHAPE, """{"rr":[12,12,12,12]}""")
    assertEquals("RoundedCornerShape(12.dp)", shapeSpelling.text)
    assertEquals(
      setOf("dev.keliver.compose.foundation.shape.RoundedCornerShape", "dev.keliver.compose.ui.unit.dp"),
      shapeSpelling.imports,
    )
  }

  @Test
  fun nonLiteralAndUncertainSourcesStayOutsideTheGeneratedTable() {
    fun notRead(source: String, type: String) {
      assertIs<ComposeValues.Read.No>(ComposeValues.read(factory.createExpression(source), type), source)
    }
    val shape = "dev.keliver.calls.compose.ui.graphics.Shape"
    val transition = "dev.keliver.calls.compose.animation.EnterTransition"
    val annotatedString = "dev.keliver.calls.compose.ui.text.AnnotatedString"
    notRead("RoundedCornerShape(brandRadius)", shape)
    notRead("RoundedCornerShape(unknown = 8.dp)", shape)
    notRead("transition.plus(EnterTransition.None)", transition)
    notRead("SizeTransform { _, _ -> tween() }", "dev.keliver.calls.compose.animation.SizeTransform")
    notRead("SizeTransform(sizeAnimationSpec = { _, _ -> tween() })", "dev.keliver.calls.compose.animation.SizeTransform")
    notRead("AnnotatedString(\"\"\"Hi \$name\"\"\")", annotatedString)
    notRead("FontWeight(3000000000)", ComposeValues.FONT_WEIGHT)
    notRead("DpSize(8.dp, 4.dp).times(3000000000)", "dev.keliver.calls.compose.ui.unit.DpSize")
    notRead("Size(1f, 2f)", "dev.keliver.calls.compose.ui.geometry.Offset")
  }

  @Test
  fun floatAndIntOverloadsNeedTheirKotlinLiteralTypes() {
    val type = "dev.keliver.calls.compose.ui.unit.DpSize"
    val int = assertIs<ComposeValues.Read.Ok>(
      ComposeValues.read(factory.createExpression("DpSize(8.dp, 4.dp).times(2)"), type),
    )
    val float = assertIs<ComposeValues.Read.Ok>(
      ComposeValues.read(factory.createExpression("DpSize(8.dp, 4.dp).times(2f)"), type),
    )
    val nan = assertIs<ComposeValues.Read.Ok>(
      ComposeValues.read(factory.createExpression("DpSize(8.dp, 4.dp).times(Float.NaN)"), type),
    )
    assertEquals(734, Json.parseToJsonElement(int.json).jsonObject.getValue("call").toString().toInt())
    assertEquals(733, Json.parseToJsonElement(float.json).jsonObject.getValue("call").toString().toInt())
    assertEquals(733, Json.parseToJsonElement(nan.json).jsonObject.getValue("call").toString().toInt())
    val spelled = ComposeValues.spell(type, nan.json)
    assertEquals("DpSize(8.dp, 4.dp).times(Float.NaN)", spelled.text)
    assertEquals(false, spelled.imports.any { it == "kotlin.Float" })
  }

  private fun exampleCall(type: String, visiting: Set<String>): JsonObject {
    if (type in visiting) {
      throw CannotBuildExample()
    }
    val candidates = GeneratedComposeValueTable.producersFor(type)
    assertNotNull(candidates.firstOrNull(), "$type has no replayable producer")
    val lineage = visiting + type
    for (producer in candidates) {
      try {
        val args = linkedMapOf<String, JsonElement>()
        for (parameter in producer.params) {
          if (parameter.vararg) {
            args[parameter.name] = JsonArray(listOf(exampleArgument(parameter.type, lineage)))
          } else {
            args[parameter.name] = exampleArgument(parameter.type, lineage)
          }
        }
        val receiver = if (producer.kind == "member") {
          exampleCall(requireNotNull(producer.owner), lineage)
        } else {
          null
        }
        return buildJsonObject {
          put("call", JsonPrimitive(producer.tag))
          if (args.isNotEmpty()) put("args", JsonObject(args))
          if (receiver != null) put("on", receiver)
        }
      } catch (_: CannotBuildExample) {
        // Try the next producer when this one has a recursive argument/receiver.
      }
    }
    throw CannotBuildExample()
  }

  private fun exampleArgument(typeText: String, visiting: Set<String>): JsonElement {
    val type = typeText.removeSuffix("?")
    val base = type.substringBefore('<')
    val arguments = type.substringAfter('<', "").removeSuffix(">").takeIf { '<' in type }?.splitTypeArguments().orEmpty()
    return when (base) {
      "kotlin.Boolean" -> JsonPrimitive(true)
      "kotlin.Int" -> JsonPrimitive(1)
      "kotlin.Long" -> JsonPrimitive(1L)
      "kotlin.Float", "kotlin.Double" -> JsonPrimitive(1.25)
      "kotlin.String" -> JsonPrimitive("value")
      "kotlin.Char" -> JsonPrimitive("*")
      "kotlin.collections.List" -> JsonArray(listOf(exampleArgument(arguments.single(), visiting)))
      "kotlin.Pair" -> JsonArray(arguments.map { exampleArgument(it, visiting) })
      ComposeValues.FLOAT_RANGE -> JsonArray(listOf(JsonPrimitive(-1.5f), JsonPrimitive(2f)))
      "androidx.compose.ui.unit.Dp" -> readExample("8.dp", ComposeValues.DP)
      "androidx.compose.ui.unit.TextUnit" -> readExample("12.sp", ComposeValues.TEXT_UNIT)
      "androidx.compose.ui.graphics.Color" -> readExample("Color(0xFF00FF00)", ComposeValues.COLOR)
      "androidx.compose.ui.geometry.Offset" -> JsonArray(listOf(JsonPrimitive(1f), JsonPrimitive(2f)))
      "androidx.compose.ui.geometry.Size" -> JsonArray(listOf(JsonPrimitive(1f), JsonPrimitive(2f)))
      "androidx.compose.ui.geometry.Rect" -> JsonArray(listOf(JsonPrimitive(0f), JsonPrimitive(0f), JsonPrimitive(2f), JsonPrimitive(2f)))
      else -> exampleCall(base, visiting)
    }
  }

  private fun readExample(text: String, type: String): JsonElement {
    val read = assertIs<ComposeValues.Read.Ok>(ComposeValues.read(factory.createExpression(text), type), "$text as $type")
    return Json.parseToJsonElement(read.json)
  }

  private fun String.splitTypeArguments(): List<String> {
    val result = mutableListOf<String>()
    var depth = 0
    var start = 0
    for (index in indices) {
      when (this[index]) {
        '<' -> depth++
        '>' -> depth--
        ',' -> if (depth == 0) {
          result += substring(start, index).trim()
          start = index + 1
        }
      }
    }
    if (isNotEmpty()) result += substring(start).trim()
    return result
  }
}
