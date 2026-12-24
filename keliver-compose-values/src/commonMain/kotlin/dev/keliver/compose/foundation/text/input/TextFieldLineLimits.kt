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
package dev.keliver.compose.foundation.text.input

import androidx.compose.runtime.Immutable
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * The guest mirror of `androidx.compose.foundation.text.input.TextFieldLineLimits` (MS4-17d,
 * docs/COMPOSE_GENERATOR_DESIGN.md §30): a `TextFieldState` field on one line, or growing between a minimum and a
 * maximum number of lines. Written by hand: the values run does not mirror a type with nested producers.
 * Wire: `["single"]` or `["multi",min,max]` (`Int.MAX_VALUE` for no maximum).
 */
@Immutable
@Serializable(with = TextFieldLineLimitsCodec::class)
public sealed interface TextFieldLineLimits {
  /** As Compose's `TextFieldLineLimits.SingleLine`: one line that scrolls horizontally; the IME action replaces a new line. */
  public object SingleLine : TextFieldLineLimits {
    override fun toString(): String = "TextFieldLineLimits.SingleLine"
  }

  /** As Compose's `TextFieldLineLimits.MultiLine`: at least [minHeightInLines] lines tall, at most [maxHeightInLines]. */
  public class MultiLine(
    public val minHeightInLines: Int = 1,
    public val maxHeightInLines: Int = Int.MAX_VALUE,
  ) : TextFieldLineLimits {
    init {
      // Compose's own check, so a bad value fails in the guest where it is written, not on the host.
      require(minHeightInLines in 1..maxHeightInLines) {
        "Expected 1 ≤ minHeightInLines ≤ maxHeightInLines, were $minHeightInLines, $maxHeightInLines"
      }
    }

    override fun equals(other: Any?): Boolean =
      other is MultiLine && other.minHeightInLines == minHeightInLines && other.maxHeightInLines == maxHeightInLines

    override fun hashCode(): Int = 31 * minHeightInLines + maxHeightInLines
    override fun toString(): String = "TextFieldLineLimits.MultiLine(minHeightInLines=$minHeightInLines, maxHeightInLines=$maxHeightInLines)"
  }

  public companion object {
    /** As Compose's `TextFieldLineLimits.Default`: multi-line, from one line with no maximum. */
    public val Default: TextFieldLineLimits = MultiLine()
  }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object TextFieldLineLimitsCodec : JsonCodec<TextFieldLineLimits>("dev.keliver.compose.TextFieldLineLimits") {
  override fun harmless(): TextFieldLineLimits = TextFieldLineLimits.Default

  override fun toJson(value: TextFieldLineLimits): JsonElement = when (value) {
    TextFieldLineLimits.SingleLine -> JsonArray(listOf(JsonPrimitive("single")))
    is TextFieldLineLimits.MultiLine -> JsonArray(
      listOf(JsonPrimitive("multi"), JsonPrimitive(value.minHeightInLines), JsonPrimitive(value.maxHeightInLines)),
    )
  }

  override fun fromJson(json: JsonElement): TextFieldLineLimits {
    val a = json.jsonArray
    return when (val kind = a[0].jsonPrimitive.content) {
      "single" -> TextFieldLineLimits.SingleLine
      "multi" -> TextFieldLineLimits.MultiLine(a[1].jsonPrimitive.int, a[2].jsonPrimitive.int)
      else -> unknownForm("a TextFieldLineLimits kind '${kind.take(16)}'", TextFieldLineLimits.Default)
    }
  }
}
