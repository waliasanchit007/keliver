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
package dev.keliver.compose.wire

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * MS4-51b slice 2b (docs/COMPOSE_GENERATOR_DESIGN.md §37.2): the output side of a per-frame form that drives
 * `Modifier.graphicsLayer { … }`'s layer-phase setters. A new OUTPUT kind, so a form that carries it is written as
 * **version 2** (the lowest version that carries it; the version rule of §37.1) and its `ctor` is `"Layer:<names>"`: the
 * setters it drives, comma-separated, in the order of its `out` components (`"Layer:alpha,translationX"`). The host sets
 * each named setter on its real `GraphicsLayerScope` in the layer phase, from that component's value for the input.
 * A setter the guest's block sets to a constant is NOT in the form: it travels in the block's recorded commands, as before.
 *
 * The form crosses inside the block's JSON array as one command whose tag is [COMMAND_TAG] (`{"c":-51,"a":{"form":{…}}}`),
 * which no scope command uses: a host that does not know it skips the command and reports it once (the unknown-command
 * rule of G3), and the layer keeps the recording at the value at rest.
 *
 * @form per-frame-layer v2
 */
@KeliverGeneratedApi
public object PerFrameLayerForm {
  public const val PREFIX: String = "Layer:"

  /** The command tag that carries the form in a graphicsLayer block's command array. Negative: no scope command has one. */
  public const val COMMAND_TAG: Int = -51

  /** The setters a form can drive, with the value `GraphicsLayerScope` starts at (what an unset setter is at rest). */
  public val SETTERS: Map<String, Float> = linkedMapOf(
    "alpha" to 1f,
    "translationX" to 0f,
    "translationY" to 0f,
    "scaleX" to 1f,
    "scaleY" to 1f,
    "rotationX" to 0f,
    "rotationY" to 0f,
    "rotationZ" to 0f,
  )

  /** The `ctor` of a form driving [names]. */
  public fun ctor(names: List<String>): String = PREFIX + names.joinToString(",")

  /** The setters a `ctor` names, or null when it is not a layer constructor. A malformed list is a [PerFrameFormException]. */
  public fun names(ctor: String?): List<String>? {
    if (ctor == null || !ctor.startsWith(PREFIX)) return null
    val names = ctor.removePrefix(PREFIX).split(',')
    if (names.isEmpty() || names.any { it !in SETTERS } || names.toSet().size != names.size) {
      throw PerFrameFormException("Keliver: a per-frame form this host cannot evaluate: an unknown layer setter list '$ctor'", PerFrameRefusal.UNKNOWN_PART)
    }
    return names
  }

  /** The command object a form travels as, in a block's command array. */
  public fun command(form: PerFrameForm): JsonElement =
    JsonObject(mapOf("c" to JsonPrimitive(COMMAND_TAG), "a" to JsonObject(mapOf("form" to form.json))))

  /** [form] when [command] is the form command (see [command]), else null. */
  public fun formOf(command: JsonElement): PerFrameForm? {
    val o = command as? JsonObject ?: return null
    if ((o["c"] as? JsonPrimitive)?.content != COMMAND_TAG.toString()) return null
    val json = (o["a"] as? JsonObject)?.get("form") ?: return null
    return PerFrameForm(json)
  }

  /**
   * The guest's side: [form] (every setter probed, one component each, [names] in order) narrowed to the components that
   * follow the input, as a version-2 layer form, or null when none does (a constant block: nothing is sent).
   */
  @KeliverGeneratedApi
  public fun narrow(form: PerFrameForm, names: List<String>): PerFrameForm? {
    val o = form.json as? JsonObject ?: return null
    val out = o["out"] as? JsonArray ?: return null
    val fb = o["fb"] as? JsonArray ?: return null
    val input = o["in"] ?: return null
    val keep = names.indices.filter { k -> (out[k] as? JsonObject)?.containsKey("k") != true }
    if (keep.isEmpty()) return null
    return of(keep, names, o, input, out, fb)
  }

  /**
   * The guest's side: [form] while its block waits for its probe (`PerFrameTurn`). Its inputs, so that the host runs their
   * animations, and one setter at rest, because a layer form names at least one; the block's recorded commands hold them all.
   */
  internal fun atRest(form: PerFrameForm, names: List<String>): PerFrameForm {
    val o = form.json as JsonObject
    return of(listOf(0), names, o, o.getValue("in"), o.getValue("out") as JsonArray, o.getValue("fb") as JsonArray)
  }

  private fun of(keep: List<Int>, names: List<String>, o: JsonObject, input: JsonElement, out: JsonArray, fb: JsonArray): PerFrameForm =
    PerFrameForm(
      JsonObject(
        buildMap {
          put("v", JsonPrimitive(2))
          put("in", input)
          // A block over two inputs (design §37.4): its components are over both, so the second input travels too.
          o["in2"]?.let { put("in2", it) }
          o["in3"]?.let { put("in3", it) }
          put("out", JsonArray(keep.map { out[it] }))
          put("ctor", JsonPrimitive(ctor(keep.map { names[it] })))
          put("fb", JsonArray(keep.map { fb[it] }))
        },
      ),
    )
}
