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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * How deep a value of the wire may be nested. Decoding, comparing and replaying one take a call for each level, and a stack that is used
 * up cannot be caught on every platform, so a host looks at the depth before it does any of them, and leaves out what is deeper.
 *
 * A value in a message is looked at when the JSON library has read the message ([JsonCodec]): that reading has the library's own bound,
 * `maxNestingDepth` (400), above which it refuses the whole message (docs/KNOWN_BUGS.md, U92). A text the host parses by itself is looked
 * at before it is parsed ([parse], [parseCommands]).
 */
@KeliverGeneratedApi
public object WireDepth {
  /**
   * The most arrays and objects inside each other. A nested block of a recorded drawing is 3 of them, so 33 blocks fit: a stack of
   * 768 KB replays about 60, and the smallest main stack of the platforms (iOS) is 1 MB.
   */
  public const val MAX: Int = 100

  /** Whether [json] is nested at most [levels] deep. */
  public fun isWithin(json: JsonElement, levels: Int = MAX): Boolean = when (json) {
    is JsonPrimitive -> true
    is JsonObject -> levels > 0 && json.values.all { isWithin(it, levels - 1) }
    is JsonArray -> levels > 0 && json.all { isWithin(it, levels - 1) }
  }

  /** [text] as JSON. Throws an [IllegalArgumentException] for text that is not JSON, or is nested deeper than [MAX]. */
  public fun parse(text: String): JsonElement {
    var depth = 0
    scan(text) { _, c ->
      if (c == '[' || c == '{') {
        depth++
        require(depth <= MAX) { "nested deeper than $MAX levels" }
      } else if (c == ']' || c == '}') {
        depth--
      }
    }
    return Json.parseToJsonElement(text)
  }

  /**
   * The most commands of a recording. A recording is replayed on every draw, so its size is what each frame costs: an honest drawing
   * records tens of commands, a chart a few hundred.
   */
  public const val MAX_COMMANDS: Int = 10_000

  /**
   * The most arrays and objects in a recording, nested blocks included (a command is one object and a few values inside it), so a block
   * inside one command cannot hold more than the recording may.
   */
  public const val MAX_COMMAND_VALUES: Int = 100_000

  /**
   * [text], a JSON array of commands, without the commands that are nested deeper than [MAX], and without those after the first
   * [MAX_COMMANDS]; from the first command that would take the kept ones past [MAX_COMMAND_VALUES] arrays and objects in all, it
   * and every command after it are left out. [leftOut] is called when any is.
   * Throws an [IllegalArgumentException] for text that is not JSON.
   */
  public fun parseCommands(text: String, leftOut: () -> Unit): JsonElement {
    val kept = StringBuilder("[")
    var depth = 0
    var from = 0
    var deepest = 0
    var tooDeep = 0
    var commands = 0
    var values = 0
    var keptValues = 0
    // Set by the first command past MAX_COMMAND_VALUES: it and every command after it are left out, smaller ones too.
    var full = false
    fun endCommand(at: Int) {
      if (deepest <= MAX && keptValues + values > MAX_COMMAND_VALUES) full = true
      if (full || deepest > MAX || commands >= MAX_COMMANDS) {
        tooDeep++
      } else {
        if (kept.length > 1) kept.append(',')
        kept.appendRange(text, from, at)
        keptValues += values
      }
      commands++
      from = at + 1
      deepest = 0
      values = 0
    }
    scan(text) { i, c ->
      when (c) {
        '[', '{' -> {
          if (depth == 0) {
            from = i + 1
          } else {
            deepest = maxOf(deepest, depth)
            values++
          }
          depth++
        }
        ']', '}' -> {
          require(depth > 0) { "an end with no start" }
          depth--
          if (depth == 0) endCommand(i)
        }
        ',' -> if (depth == 1) endCommand(i)
      }
    }
    // The end of a deep command is missing: the text is not JSON, so it is not handed to the parser.
    require(deepest <= MAX) { "nested deeper than $MAX levels, with no end" }
    if (tooDeep == 0) return Json.parseToJsonElement(text)
    leftOut()
    return Json.parseToJsonElement(kept.append(']').toString())
  }

  /** Calls [each] with every character of [text] that is not in a string. */
  private inline fun scan(text: String, each: (Int, Char) -> Unit) {
    var inString = false
    var i = 0
    while (i < text.length) {
      val c = text[i]
      if (inString) {
        if (c == '\\') {
          i++
        } else if (c == '"') {
          inString = false
        }
      } else if (c == '"') {
        inString = true
      } else {
        each(i, c)
      }
      i++
    }
  }
}
