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
package dev.keliver.compose.perframe

import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/**
 * A recording as two lists: its numbers, and everything else ([shape]). Two recordings with the same shape are the same commands with
 * other numbers. A trial run of a drawing (docs/MOVING_DRAWINGS.md) is written like this, which costs a tenth of its JSON.
 *
 * The numbers stand in the order of the JSON. A colour is one number, its ARGB bits as an `Int`; a packed `CornerRadius` is two.
 */
@KeliverGeneratedApi
public class FlatRecording {
  internal var numbers = DoubleArray(32)
    private set
  internal var size = 0
    private set
  internal val shape = ArrayList<Any>()

  /** Which of the shapes its [DrawingSampler] has met it has ([-1]: not asked yet): they are compared once, not for every number. */
  internal var shapeId = -1

  public fun number(x: Double) {
    if (size == numbers.size) numbers = numbers.copyOf(size * 2)
    numbers[size++] = x
  }

  /** Something that is not a number to fit: another one makes another drawing. */
  public fun shape(x: Any) {
    shape.add(x)
  }

  /** Commands that were recorded as JSON. */
  public fun json(commands: JsonArray) {
    for (c in commands) add(c, null, null, null, null)
  }

  /** What [commands] are as numbers, and where each stands. */
  internal fun json(commands: JsonArray, leaves: MutableList<Leaf>) {
    val path = ArrayList<Any>()
    commands.forEachIndexed { i, c ->
      path += i
      add(c, null, null, path, leaves)
      path.removeAt(path.lastIndex)
    }
  }

  internal fun sameShape(other: FlatRecording): Boolean {
    if (size != other.size || shape.size != other.shape.size) return false
    for (i in shape.indices) if (shape[i] != other.shape[i]) return false
    return true
  }

  /** [name] is the argument [e] belongs to and [tag] the call it is an argument of. */
  private fun add(e: JsonElement, name: String?, tag: String?, path: ArrayList<Any>?, leaves: MutableList<Leaf>?) {
    when (e) {
      is JsonObject -> {
        shape(e.size)
        // A command is `{"c":tag,"a":{…}}`, a value inside one `{"call":tag,"args":{…}}`: another tag is another drawing, not a number.
        val call = ((e["c"] ?: e["call"]) as? JsonPrimitive)?.content
        for ((k, v) in e) {
          shape(k)
          if (v is JsonPrimitive && (k == "c" || k == "call")) {
            shape(v.content)
            continue
          }
          path?.add(k)
          add(v, k, call ?: tag, path, leaves)
          path?.removeAt(path.lastIndex)
        }
      }
      is JsonArray -> {
        shape(-1 - e.size)
        for (i in e.indices) {
          path?.add(i)
          add(e[i], elementName(name, i), tag, path, leaves)
          path?.removeAt(path.lastIndex)
        }
      }
      is JsonPrimitive -> {
        val x = if (e.isString) null else e.doubleOrNull
        // From a number that is not finite no line leads to another: where a drawing has one, it is another drawing.
        val kind = if (x == null || !x.isFinite()) null else kindOf(name, tag)
        if (x == null || kind == null) {
          shape(if (e.isString) "\"${e.content}" else e.content)
          return
        }
        if (path != null) leaves?.add(Leaf(path.toList(), kind, size))
        if (kind == Leaf.CORNER) {
          val bits = e.longOrNull ?: 0L
          number(Float.fromBits((bits ushr 32).toInt()).toDouble())
          number(Float.fromBits(bits.toInt()).toDouble())
        } else {
          number(if (kind == Leaf.COLOR) x.toLong().toInt().toDouble() else x)
        }
      }
    }
  }
}

/** A number, a colour or a corner's two radii of a recording: at [path] in its JSON, and from [at] in its [FlatRecording]. */
internal class Leaf(val path: List<Any>, val kind: Int, val at: Int) {
  /** How many numbers move it: a colour's four channels, a corner's two radii. */
  val parts: Int get() = if (kind == COLOR) {
    4
  } else if (kind == CORNER) {
    2
  } else {
    1
  }

  /** Number [part] of it in [r]; a colour's are 0 to 255. */
  fun number(r: FlatRecording, part: Int): Double =
    if (kind == COLOR) ((r.numbers[at].toInt() ushr (24 - 8 * part)) and 0xFF).toDouble() else r.numbers[at + part]

  fun json(numbers: List<JsonElement>): JsonElement = JsonObject(
    mapOf(
      "at" to JsonArray(path.map { if (it is Int) JsonPrimitive(it) else JsonPrimitive(it as String) }),
      when (kind) {
        COLOR -> "argb" to JsonArray(numbers)
        CORNER -> "xy" to JsonArray(numbers)
        else -> "n" to numbers.single()
      },
    ),
  )

  companion object {
    const val NUMBER = 0
    const val COLOR = 1
    const val CORNER = 2
  }
}

/** The lock tag of `CornerRadius(packedValue)`: the one packed value whose parts are numbers of a drawing. */
private const val CORNER_RADIUS_TAG = "323"

/** A gradient's `colorStops` are pairs of a stop and a colour. */
private fun elementName(name: String?, index: Int): String? = when (name) {
  "colorStops" -> "colorStop"
  "colorStop" -> if (index == 1) "color" else "stop"
  else -> name
}

private fun kindOf(name: String?, tag: String?): Int? = when {
  name == "packedValue" -> if (tag == CORNER_RADIUS_TAG) Leaf.CORNER else null
  name == "color" || name == "colors" || name == "background" || name?.endsWith("Color") == true -> Leaf.COLOR
  else -> Leaf.NUMBER
}
