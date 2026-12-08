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
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): an `AnnotatedString` as it crosses, as a widget's own parameter
 * (`Text(AnnotatedString)`). The text and its annotations, with a link's listener left in the guest: a link crosses
 * as a LINK ID, and the host's `Text` sends the tapped link's id back as the widget's event (`textEvent`).
 *
 * Wire (a JSON array, frozen at 0.5.0, pinned by `AnnotatedStringWireTest`'s golden text):
 * `[text, [annotation, …]]`, each annotation an array whose first element names its kind and whose ranges are UTF-16
 * offsets into `text` (`start` inclusive, `end` exclusive):
 *
 * - `["s", start, end, <SpanStyle record>]`: a span style; the record is the G1 call record the guest's `SpanStyle` is.
 * - `["p", start, end, <ParagraphStyle record>]`
 * - `["u", start, end, url, <TextLinkStyles record> | null, linkId]`: `LinkAnnotation.Url`. `linkId` is -1 when the guest
 *   gave no listener (Compose then opens the URL with the platform's `UriHandler`), else the id the host sends back.
 * - `["c", start, end, tag, <TextLinkStyles record> | null, linkId]`: `LinkAnnotation.Clickable`; `linkId` is -1 for a
 *   null listener (a tap does nothing, as in Compose).
 * - `["a", start, end, tag, annotation]`: a string annotation (`pushStringAnnotation`; `appendInlineContent` is one, with
 *   Compose's inline-content tag).
 *
 * A host skips (and reports once) an annotation kind it does not know, so a newer guest's string draws without it.
 * New kinds append; no existing kind's array changes (a field may be appended to one: readers ignore elements past those
 * they know).
 */
@Immutable
@Serializable(with = AnnotatedStringWire.Codec::class)
public class AnnotatedStringWire(public val json: JsonElement) {
  override fun equals(other: Any?): Boolean = other is AnnotatedStringWire && other.json == json
  override fun hashCode(): Int = json.hashCode()
  override fun toString(): String = "AnnotatedStringWire($json)"

  public object Codec : JsonCodec<AnnotatedStringWire>("dev.keliver.compose.wire.AnnotatedStringWire") {
    override fun toJson(value: AnnotatedStringWire): JsonElement = value.json
    override fun fromJson(json: JsonElement): AnnotatedStringWire = AnnotatedStringWire(json)
  }

  public companion object {
    public const val SPAN: String = "s"
    public const val PARAGRAPH: String = "p"
    public const val URL: String = "u"
    public const val CLICKABLE: String = "c"
    public const val STRING: String = "a"

    /** The wire of [text] with [annotations] (each built with the helpers below). */
    public fun of(text: String, annotations: List<JsonElement>): AnnotatedStringWire =
      AnnotatedStringWire(JsonArray(listOf(JsonPrimitive(text), JsonArray(annotations))))

    public fun styled(kind: String, start: Int, end: Int, record: JsonElement): JsonElement =
      JsonArray(listOf(JsonPrimitive(kind), JsonPrimitive(start), JsonPrimitive(end), record))

    public fun link(kind: String, start: Int, end: Int, target: String, styles: JsonElement?, linkId: Int): JsonElement =
      JsonArray(listOf(JsonPrimitive(kind), JsonPrimitive(start), JsonPrimitive(end), JsonPrimitive(target), styles ?: JsonNull, JsonPrimitive(linkId)))

    public fun string(start: Int, end: Int, tag: String, annotation: String): JsonElement =
      JsonArray(listOf(JsonPrimitive(STRING), JsonPrimitive(start), JsonPrimitive(end), JsonPrimitive(tag), JsonPrimitive(annotation)))
  }
}
