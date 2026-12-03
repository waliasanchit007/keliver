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
import kotlinx.serialization.json.jsonObject

class GeneratedComposeValuesTest {
  private val factory = PsiEnv.factory

  private class CannotBuildExample : RuntimeException()

  @Test
  fun everyGeneratedCallRecordTypeHasAReaderAndSpeller() {
    val editorFile = File(requireNotNull(System.getProperty("dev.keliver.portal.valuesEditor")))
    val expected = Json.parseToJsonElement(editorFile.readText()).jsonObject.getValue("types").jsonObject.keys
    assertEquals(expected, GeneratedComposeValueTable.sourceTypes, "G1 call-record types need generated reader/speller entries")

    for (type in expected) {
      val value = exampleCall(type, emptySet())
      val json = value.toString()
      val spelled = ComposeValues.spell(type, json)
      val expression = factory.createExpression(spelled.text)
      val result = ComposeValues.read(expression, type)
      val read = assertIs<ComposeValues.Read.Ok>(result, "$type: ${spelled.text}: $result")
      assertEquals(Json.parseToJsonElement(json), Json.parseToJsonElement(read.json), "$type: ${spelled.text}")
    }
  }

  @Test
  fun unsupportedArgumentsAndUnknownProducersStayOutsideTheTable() {
    val unknown = factory.createExpression("UnknownShape(8.dp)")
    assertEquals(
      ComposeValues.Read.No("`UnknownShape(8.dp)` is not a Shape the ED0 value table reads"),
      ComposeValues.read(unknown, ComposeValues.SHAPE),
    )
    val unsupported = factory.createExpression("RoundedCornerShape(brandRadius)")
    assertEquals(
      ComposeValues.Read.No("`RoundedCornerShape(brandRadius)` is not a Shape the ED0 value table reads"),
      ComposeValues.read(unsupported, ComposeValues.SHAPE),
    )
  }

  private fun exampleCall(type: String, visiting: Set<String>): JsonObject {
    if (type in visiting) {
      if (type == "androidx.compose.material3.Typography") return buildJsonObject { put("ref", JsonPrimitive("typography")) }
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
    throw AssertionError("$type has no non-recursive replayable producer")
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
      "kotlin.collections.List" -> JsonArray(listOf(exampleArgument(arguments.single(), visiting)))
      "kotlin.Pair" -> JsonArray(arguments.map { exampleArgument(it, visiting) })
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
