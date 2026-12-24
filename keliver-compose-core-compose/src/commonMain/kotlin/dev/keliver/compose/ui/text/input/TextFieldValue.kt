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
package dev.keliver.compose.ui.text.input

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import dev.keliver.calls.runtime.CallRecord
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.TextRange
import dev.keliver.compose.ui.text.coerceIn
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * `androidx.compose.ui.text.input.TextFieldValue` (docs/COMPOSE_GENERATOR_DESIGN.md §45.2, review item 6): the text, the selection and
 * the composing region of a text field, Compose's public API, written once here for the guest: a readable [text], [annotatedString],
 * [selection] and [composition], [copy], `equals`, `toString`, [getSelectedText] and its two siblings, and [Saver].
 *
 * It replaces the call-record class of the same name (readable fields were not possible there: its `text` was a stub). It crosses as
 * the calls the host already replays, 647 (`TextFieldValue(text, selection, composition)`) and 530 and 531 for the ranges
 * ([textFieldValueWire]): no wire and no lock change.
 *
 * Still different from Compose: (a) an [annotatedString] with annotations (spans, links) is readable here but does not cross (the
 * wire's 646 takes the text only: the guest's one `AnnotatedString` crosses as call 495 and annotated text is refused, §45.5; [textFieldValueWire] refuses it, loudly), and [Saver]
 * saves the text and the selection only. (b) The text fields that take a `TextFieldValue` (`BasicTextField`, `TextField`,
 * `OutlinedTextField`, U76) send it as `TextFieldValueWire` ([textFieldValueToWire], [textFieldValue]), not as the calls above.
 */
@Immutable
public class TextFieldValue(
  /** The text, with its annotations. */
  public val annotatedString: AnnotatedString,
  selection: TextRange = TextRange.Zero,
  composition: TextRange? = null,
) {
  public constructor(
    text: String = "",
    selection: TextRange = TextRange.Zero,
    composition: TextRange? = null,
  ) : this(AnnotatedString(text), selection, composition)

  /** The selection, kept inside the text as Compose does. */
  public val selection: TextRange = selection.coerceIn(0, annotatedString.length)

  /** The composing region (an input method's, not yet committed text), kept inside the text as Compose does, or null. */
  public val composition: TextRange? = composition?.coerceIn(0, annotatedString.length)

  /** The text, without annotations. */
  public val text: String get() = annotatedString.text

  /** A copy with the fields named replaced. */
  public fun copy(
    annotatedString: AnnotatedString = this.annotatedString,
    selection: TextRange = this.selection,
    composition: TextRange? = this.composition,
  ): TextFieldValue = TextFieldValue(annotatedString, selection, composition)

  /** A copy with the plain [text]. */
  public fun copy(
    text: String,
    selection: TextRange = this.selection,
    composition: TextRange? = this.composition,
  ): TextFieldValue = TextFieldValue(AnnotatedString(text), selection, composition)

  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is TextFieldValue) return false
    return selection == other.selection && composition == other.composition && annotatedString == other.annotatedString
  }

  override fun hashCode(): Int {
    var result = annotatedString.hashCode()
    result = 31 * result + selection.hashCode()
    result = 31 * result + (composition?.hashCode() ?: 0)
    return result
  }

  override fun toString(): String = "TextFieldValue(text='$annotatedString', selection=$selection, composition=$composition)"

  public companion object {
    /** As Compose's `TextFieldValue.Saver`: the text and the selection (the annotations are not saved here). */
    public val Saver: Saver<TextFieldValue, Any> = listSaver<TextFieldValue, Any>(
      save = { listOf(it.text, it.selection.start, it.selection.end) },
      restore = { TextFieldValue(it[0] as String, TextRange(it[1] as Int, it[2] as Int)) },
    )
  }
}

/** The selected part of the text (an extension, as Compose's). */
public fun TextFieldValue.getSelectedText(): AnnotatedString = annotatedString.subSequence(selection.min, selection.max)

/** At most [maxChars] characters of text before the selection (an extension, as Compose's). */
public fun TextFieldValue.getTextBeforeSelection(maxChars: Int): AnnotatedString =
  annotatedString.subSequence(maxOf(0, selection.min - maxChars), selection.min)

/** At most [maxChars] characters of text after the selection (an extension, as Compose's). */
public fun TextFieldValue.getTextAfterSelection(maxChars: Int): AnnotatedString =
  annotatedString.subSequence(selection.max, minOf(selection.max + maxChars, text.length))

/**
 * The call the host replays for [value]: 647 with the text and the two ranges (530 for a cursor, 531 for a range; the host builds
 * `TextRange(index)` and `TextRange(start, end)`), as the generated producer did. A value with annotations is refused: its
 * annotated string has no wire here (call 646 takes the text only; see §45.5).
 */
@KeliverGeneratedApi
public fun textFieldValueWire(value: TextFieldValue): JsonElement {
  require(!value.annotatedString.hasAnnotations()) {
    "Keliver: a TextFieldValue with annotations (spans, links) cannot cross to the host yet: it carries plain text only"
  }
  return CallRecord(
    TEXT_FIELD_VALUE_TEXT_CALL,
    buildJsonObject {
      put("text", JsonPrimitive(value.text))
      put("selection", rangeWire(value.selection))
      value.composition?.let { put("composition", rangeWire(it)) }
    },
  ).toJson()
}

private fun rangeWire(range: TextRange): JsonElement =
  if (range.collapsed) {
    CallRecord(TEXT_RANGE_INDEX_CALL, buildJsonObject { put("index", JsonPrimitive(range.start)) }).toJson()
  } else {
    CallRecord(
      TEXT_RANGE_CALL,
      buildJsonObject {
        put("start", JsonPrimitive(range.start))
        put("end", JsonPrimitive(range.end))
      },
    ).toJson()
  }

// The values lock's tags (append-only; pinned by TextFieldValueMirrorTest, which replays them through the host's own replay).
private const val TEXT_RANGE_INDEX_CALL = 530
private const val TEXT_RANGE_CALL = 531
private const val TEXT_FIELD_VALUE_TEXT_CALL = 647

private const val ANNOTATED_VALUE =
  "Keliver: a TextFieldValue with annotations (spans, links) cannot cross to the host yet: a text field's value is plain text"

/**
 * The wire of [value] as a text field's `value` property (U76): the text and the two ranges. Annotations (spans, links) cannot
 * cross: a debug host (one that declares `keliver.animationAudit@1`) throws, any other reports it once (the guest's
 * console, which the host's schema-mismatch listener reads) and sends the plain text.
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@KeliverGeneratedApi
@Composable
public fun textFieldValueToWire(value: TextFieldValue): dev.keliver.compose.wire.TextFieldValueWire {
  if (value.annotatedString.hasAnnotations()) {
    require(KeliverHostFeatures.ANIMATION_AUDIT_1 !in LocalHostFeatures.current) { ANNOTATED_VALUE }
    AnimationMismatches.report("$ANNOTATED_VALUE; it is sent without them")
  }
  val c = value.composition
  return dev.keliver.compose.wire.TextFieldValueWire(
    value.text,
    value.selection.start,
    value.selection.end,
    c?.start ?: dev.keliver.compose.wire.TextFieldValueWire.NO_COMPOSITION,
    c?.end ?: dev.keliver.compose.wire.TextFieldValueWire.NO_COMPOSITION,
  )
}

/** The guest's [TextFieldValue] for a value the host reported (a text field's `onValueChange` argument). */
@KeliverGeneratedApi
public fun textFieldValue(wire: dev.keliver.compose.wire.TextFieldValueWire): TextFieldValue = TextFieldValue(
  wire.text,
  TextRange(wire.selectionStart, wire.selectionEnd),
  if (wire.hasComposition) TextRange(wire.compositionStart, wire.compositionEnd) else null,
)
