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

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * What an app's own `VisualTransformation` gave for a text field's text, and for the texts likely to come next
 * (docs/COMPOSE_GENERATOR_DESIGN.md §58): the guest runs the author's `filter`, the host draws these results.
 *
 * `{"t": text, "o": breaks, "i": breaks, "f": text, "a": [entry, …]}`
 *
 * - `t`: the transformed text: a string, or `[text, [annotation, …]]` (form `annotated-string`) when it has annotations.
 * - `o`: the transformed offset of each original one; `i`: the original offset of each transformed one. Flat breaks
 *   `[at0, value0, at1, value1, …]` with rising `at`: from each `at` on the value is `value`, one more per offset. Before the first
 *   break the value is the offset itself; left out, all of it is.
 * - `f`: the original text the result is for. Left out: the widget's own `value`.
 * - `a`: results sent ahead, each `[at, delete, insert, {t, o, i}, holes]`: for the original text with `delete` characters at `at`
 *   replaced by `insert`. Without `holes`: for that text only. With `holes`: for any inserted characters of the same kinds ([kindOf])
 *   as those of `insert`; `holes` is flat triples `[k, j, form]`: the transformed character `k` is the `j`-th inserted one, as typed
 *   (0), in upper case (1) or in lower case (2). An empty `holes` is a mask: no inserted character is shown.
 *
 * Append-only: a host leaves out keys and elements it does not know, does not use an entry with a hole form it does not know, and
 * never throws. Offsets outside the text are clamped and falling ones made to rise ([offsets]).
 *
 * It holds what the user typed: the property is never stored in a cached first frame (`@NeverCached`), and no report quotes it.
 *
 * @form transformed-text v1
 */
@Immutable
@Serializable(with = TransformedTextWire.Codec::class)
public class TransformedTextWire(public val json: JsonElement) {
  override fun equals(other: Any?): Boolean = other is TransformedTextWire && other.json == json
  override fun hashCode(): Int = json.hashCode()

  /** Names the type only: the text is the user's. */
  override fun toString(): String = "TransformedTextWire"

  @KeliverGeneratedApi
  public object Codec : JsonCodec<TransformedTextWire>("dev.keliver.compose.wire.TransformedTextWire") {
    override fun toJson(value: TransformedTextWire): JsonElement = value.json
    override fun fromJson(json: JsonElement): TransformedTextWire = TransformedTextWire(json)
    override fun harmless(): TransformedTextWire = TransformedTextWire(JsonObject(emptyMap()))
  }

  @KeliverGeneratedApi
  public companion object {
    public const val TEXT: String = "t"
    public const val TO_TRANSFORMED: String = "o"
    public const val TO_ORIGINAL: String = "i"
    public const val SOURCE: String = "f"
    public const val AHEAD: String = "a"

    /** A hole's forms: the inserted character as typed, in upper case, in lower case. */
    public const val AS_TYPED: Int = 0
    public const val UPPER: Int = 1
    public const val LOWER: Int = 2

    public const val DIGIT: Int = 0
    public const val LETTER: Int = 1
    public const val OTHER: Int = 2

    /** The kind of [c], for an entry with holes: a digit, a letter, or neither. */
    public fun kindOf(c: Char): Int = when {
      c.isDigit() -> DIGIT
      c.isLetter() -> LETTER
      else -> OTHER
    }

    /** The wire of [result] for [source] (null: for the widget's `value`), with the [ahead] entries. */
    public fun of(result: JsonObject, ahead: List<JsonElement>, source: String? = null): TransformedTextWire = TransformedTextWire(
      JsonObject(
        buildMap {
          putAll(result)
          source?.let { put(SOURCE, JsonPrimitive(it)) }
          if (ahead.isNotEmpty()) put(AHEAD, JsonArray(ahead))
        },
      ),
    )

    /** One result: [text] (a string, or an annotated string's wire) and its two mappings, a value per offset. */
    public fun result(text: JsonElement, toTransformed: IntArray, toOriginal: IntArray): JsonObject = JsonObject(
      buildMap {
        put(TEXT, text)
        breaks(toTransformed)?.let { put(TO_TRANSFORMED, it) }
        breaks(toOriginal)?.let { put(TO_ORIGINAL, it) }
      },
    )

    /** A result sent ahead; [holes] are flat triples, null when it is for [insert] alone. */
    public fun entry(at: Int, delete: Int, insert: String, result: JsonObject, holes: List<Int>?): JsonArray = JsonArray(
      buildList {
        add(JsonPrimitive(at))
        add(JsonPrimitive(delete))
        add(JsonPrimitive(insert))
        add(result)
        if (holes != null) add(JsonArray(holes.map { JsonPrimitive(it) }))
      },
    )

    /** [values] as breaks, or null when each is its own offset. */
    public fun breaks(values: IntArray): JsonArray? {
      val breaks = mutableListOf<JsonElement>()
      var shift = 0
      for (offset in values.indices) {
        if (values[offset] == offset + shift) continue
        shift = values[offset] - offset
        breaks += JsonPrimitive(offset)
        breaks += JsonPrimitive(values[offset])
      }
      return if (breaks.isEmpty()) null else JsonArray(breaks)
    }

    /**
     * The values of [breaks] for the offsets 0 to [last], each kept from 0 to [max] and never below the one before it: a text field asks
     * for the places of a selection's two ends and measures between them, so an offset outside the text, or two that cross, would throw
     * there. Throws when [breaks] is not a list of whole numbers.
     */
    public fun offsets(breaks: JsonElement?, last: Int, max: Int): IntArray {
      val pairs = breaks?.jsonArray?.map { it.jsonPrimitive.int }.orEmpty()
      val values = IntArray(last + 1)
      var next = 0
      var shift = 0L
      var floor = 0
      for (offset in 0..last) {
        while (next + 1 < pairs.size && pairs[next] <= offset) {
          shift = pairs[next + 1].toLong() - pairs[next]
          next += 2
        }
        floor = (offset + shift).coerceIn(floor.toLong(), max.toLong()).toInt()
        values[offset] = floor
      }
      return values
    }
  }
}
