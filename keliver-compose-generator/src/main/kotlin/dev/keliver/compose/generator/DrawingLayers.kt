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

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A group's drawing layers (keliver-protocol-host's `TreeWeights`): how many drawing layers (Android's RenderNodes) the host's
 * code for each declaration nests around its content. Android draws a frame on one thread whose stack ends the app at about
 * 214 nested layers, so a layer weighs 11 units of the one tree-weight limit. Every generated declaration of a group with
 * this section is in exactly one of [layers] (one or more layers, with the reason) and [plain] (none, reviewed), named by its
 * generated schema class (`GenCard1`; the lock pins the names), so a new declaration cannot be forgotten: generation fails on
 * a declaration in neither list, in both, or on an entry that names nothing. A layer that exists only in some state (a clip
 * while animating, a scroll's layer) counts always.
 */
class DrawingLayersConfig(
  val layers: List<DrawingLayersEntry>,
  val plain: List<String>,
)

/** One declaration (its generated class [name]) that nests [count] drawing layers, with the evidence. */
class DrawingLayersEntry(val name: String, val count: Int, val why: String)

/** The most layers one declaration may declare (keliver-tooling-schema's parser refuses more). */
private const val MAX_LAYERS = 16

fun loadDrawingLayers(o: JsonObject): DrawingLayersConfig = DrawingLayersConfig(
  layers = o["layers"]?.jsonArray.orEmpty().map { e ->
    val x = e.jsonObject
    val name = requireNotNull(x["name"]?.jsonPrimitive?.content) { "drawingLayers: a layers entry names a class: $x" }
    val count = requireNotNull(x["count"]?.jsonPrimitive?.int) { "drawingLayers: a layers entry has a count: $x" }
    require(count in 1..MAX_LAYERS) { "drawingLayers: a count is 1..$MAX_LAYERS (a plain declaration goes in `plain`): $x" }
    val why = x["why"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
    requireNotNull(why) { "drawingLayers: every layers entry says why: $x" }
    DrawingLayersEntry(name, count, why)
  },
  plain = o["plain"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content },
)

/** The `@DrawingLayers` of a group's generated declarations (`Emit.kt` calls it), and the check that each is listed once. */
class DrawingLayersEmitter(private val config: Config, private val generated: List<Plan.Generated>) {
  private val section = config.drawingLayers
  private val counts: Map<String, Int> = section?.layers.orEmpty().associate { it.name to it.count } +
    section?.plain.orEmpty().associateWith { 0 }

  /**
   * Fails unless every generated declaration is in exactly one list and every entry names a generated declaration. Called once
   * per generation, with every declaration.
   */
  fun check() {
    val section = section ?: return
    val file = "${config.group}.json drawingLayers"
    val listed = section.layers.map { it.name } + section.plain
    val twice = listed.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    require(twice.isEmpty()) { "$file: listed more than once (in both lists, or twice in one): $twice" }
    val names = generated.map { it.entry.name }.toSet()
    val unknown = listed.filter { it !in names }
    require(unknown.isEmpty()) { "$file: names no generated declaration (a rename, or it left the config): $unknown" }
    val missing = generated.map { it.entry.name }.distinct().filter { it !in counts }
    require(missing.isEmpty()) {
      "$file: in neither list (read the host code and Compose's for drawing layers: graphicsLayer, clip, placeWithLayer, a " +
        "scroll; list it under `layers` with its count and why, or under `plain`): $missing"
    }
  }

  /** `@DrawingLayers(n)` for [p]'s schema class, or "" for a group without the section. */
  fun memberAnnotation(p: Plan.Generated): String {
    if (section == null) return ""
    val count = counts[p.entry.name] ?: error("${config.group}: ${p.entry.name} is in neither drawingLayers list")
    return "@DrawingLayers($count)\n"
  }

  /** The import line, or "". */
  fun import(): String = if (section == null) "" else "import dev.keliver.schema.DrawingLayers\n"
}
