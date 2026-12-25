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
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * U76 (docs/COMPOSE_GENERATOR_DESIGN.md §45.2): a `TextFieldValue` as it crosses, for the text fields' `value: TextFieldValue` and
 * `onValueChange: (TextFieldValue) -> Unit` overloads, in both directions: the guest's value goes to the host as the `value`
 * property, and the host's value comes back as the event's argument.
 *
 * `[text, selectionStart, selectionEnd, compositionStart, compositionEnd]`, an array like [FloatRangeWire], so a field could be
 * appended after the freeze. A selection is the two ends as Compose's `TextRange` holds them (start may be greater than end: the
 * direction of a drag); a missing composing region is `-1, -1`. Plain text only: annotations do not cross.
 *
 * There is no Compose or guest class here: the guest converts with `textFieldValue(wire)` and `textFieldValueToWire(value)` (core-compose),
 * the host with `toCompose()` and `toWire()` (core-composeui).
 */
@Immutable
@Serializable(with = TextFieldValueWire.Codec::class)
public class TextFieldValueWire(
  public val text: String,
  public val selectionStart: Int,
  public val selectionEnd: Int,
  public val compositionStart: Int = NO_COMPOSITION,
  public val compositionEnd: Int = NO_COMPOSITION,
) {
  /** Whether an input method's composing region is set. */
  public val hasComposition: Boolean get() = compositionStart >= 0

  override fun equals(other: Any?): Boolean = other is TextFieldValueWire && other.text == text &&
    other.selectionStart == selectionStart && other.selectionEnd == selectionEnd &&
    other.compositionStart == compositionStart && other.compositionEnd == compositionEnd

  override fun hashCode(): Int {
    var h = text.hashCode()
    h = 31 * h + selectionStart
    h = 31 * h + selectionEnd
    h = 31 * h + compositionStart
    h = 31 * h + compositionEnd
    return h
  }

  override fun toString(): String = "TextFieldValueWire('$text', sel=$selectionStart..$selectionEnd, comp=$compositionStart..$compositionEnd)"

  @KeliverGeneratedApi
  public object Codec : JsonCodec<TextFieldValueWire>("dev.keliver.compose.wire.TextFieldValueWire") {
    override fun harmless(): TextFieldValueWire = TextFieldValueWire("", 0, 0)
    override fun toJson(value: TextFieldValueWire): JsonElement = JsonArray(
      listOf(
        JsonPrimitive(value.text),
        JsonPrimitive(value.selectionStart),
        JsonPrimitive(value.selectionEnd),
        JsonPrimitive(value.compositionStart),
        JsonPrimitive(value.compositionEnd),
      ),
    )

    override fun fromJson(json: JsonElement): TextFieldValueWire {
      val a = json.jsonArray
      return TextFieldValueWire(
        text = a[0].jsonPrimitive.content,
        selectionStart = a[1].jsonPrimitive.int,
        selectionEnd = a[2].jsonPrimitive.int,
        compositionStart = a[3].jsonPrimitive.int,
        compositionEnd = a[4].jsonPrimitive.int,
      )
    }
  }

  public companion object {
    /** The composing region's ends when there is none. */
    public const val NO_COMPOSITION: Int = -1
  }
}
