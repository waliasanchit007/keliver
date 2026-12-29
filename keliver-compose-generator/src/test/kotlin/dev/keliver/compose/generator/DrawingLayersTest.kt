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
package dev.keliver.compose.generator

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * Round 7 of the host limits: every widget and modifier of the core schema and the optional groups says how many drawing
 * layers its host code nests (`@DrawingLayers`, 0 = reviewed plain), so a new member cannot be forgotten. The generated
 * members get it from their config's `drawingLayers` lists (generation fails on a member in neither); the hand-written extras
 * carry it by hand, which this test holds. Round 8 adds the older schemas (material, layout, lazy layout, basic), all by hand.
 */
class DrawingLayersTest {
  private val schemaDirs = listOf(
    "../keliver-compose-core-schema/src/main/kotlin/dev/keliver/compose/core",
    "../keliver-compose-coil-schema/src/main/kotlin/dev/keliver/compose/coil",
    "../keliver-compose-material3-pickers-schema/src/main/kotlin/dev/keliver/compose/material3pickers",
    "../keliver-compose-material3-overlays-schema/src/main/kotlin/dev/keliver/compose/material3overlays",
    // Round 8: the older schemas, annotated by hand from their composeui renderers.
    "../keliver-material-schema/src/main/kotlin/dev/keliver/material",
    "../keliver-layout-schema/src/main/kotlin/dev/keliver/layout",
    "../keliver-lazylayout-schema/src/main/kotlin/dev/keliver/lazylayout",
    "../keliver-ui-basic-schema/src/main/kotlin/dev/keliver/ui/basic",
  )

  private val member = Regex("""^@(Widget|Modifier)\(\d+""")

  @Test fun everyMemberOfTheSchemasDeclaresItsDrawingLayers() {
    val undeclared = mutableListOf<String>()
    var members = 0
    for (dir in schemaDirs) {
      val files = File(dir).listFiles { f -> f.name.endsWith(".kt") }.orEmpty()
      assertTrue(files.isNotEmpty(), "no schema sources in $dir")
      for (file in files) {
        val lines = file.readLines()
        for ((i, line) in lines.withIndex()) {
          if (!member.containsMatchIn(line)) continue
          members++
          // The member's annotations: the lines above it that start with `@`.
          val annotations = generateSequence(i - 1) { it - 1 }
            .takeWhile { it >= 0 && lines[it].trimStart().startsWith("@") }
            .map { lines[it] }
          if (annotations.none { it.trimStart().startsWith("@DrawingLayers(") }) undeclared += "${file.name}:${i + 1}: $line"
        }
      }
    }
    assertTrue(members > 400, "expected every member of the eight schemas, found $members")
    assertEquals(
      emptyList(),
      undeclared,
      "a member without @DrawingLayers: read its host code and Compose's for drawing layers (graphicsLayer, clip, " +
        "placeWithLayer, a scroll) and list it in its config's drawingLayers (generated) or annotate it (an extra)",
    )
  }

  private fun section(json: String) = loadDrawingLayers(Json.parseToJsonElement(json).jsonObject)

  @Test fun anEntryNeedsACountInRangeAndAReason() {
    assertFailsWith<IllegalArgumentException> { section("""{"layers": [{"name": "GenA1", "count": 0, "why": "x"}]}""") }
    assertFailsWith<IllegalArgumentException> { section("""{"layers": [{"name": "GenA1", "count": 17, "why": "x"}]}""") }
    assertFailsWith<IllegalArgumentException> { section("""{"layers": [{"name": "GenA1", "count": 1, "why": " "}]}""") }
    val ok = section("""{"layers": [{"name": "GenA1", "count": 2, "why": "a clip and a shadow"}], "plain": ["GenB1"]}""")
    assertEquals(listOf("GenA1"), ok.layers.map { it.name })
    assertEquals(listOf("GenB1"), ok.plain)
  }

  /** The checked-in configs: generation would fail on any of these, so a config error never reaches a schema. */
  @Test fun theCheckedInConfigsListEveryGeneratedMemberOnce() {
    for (name in listOf("core.json", "coil.json", "material3-pickers.json", "material3-overlays.json")) {
      val config = loadConfig(configFile(name))
      val section = config.drawingLayers
      assertTrue(section != null, "$name has no drawingLayers section")
      val listed = section.layers.map { it.name } + section.plain
      assertEquals(listed.toSet().size, listed.size, "$name lists a member twice")
    }
  }
}
