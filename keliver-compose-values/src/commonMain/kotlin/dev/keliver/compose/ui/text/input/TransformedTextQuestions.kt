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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.ui.text.input

import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import dev.keliver.compose.wire.TransformedTextWire
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Asks an app's own [VisualTransformation] what the host will need (docs/COMPOSE_GENERATOR_DESIGN.md §58): the result for the field's text,
 * as Compose asks (once per text and transformation), and ahead of the user the results for the texts one or two keystrokes away. One per
 * text field; pure but for what it remembers of the last question.
 *
 * What is asked ahead, around the caret: one and two more characters of the kind before the caret (a digit after a digit), one and two
 * deleted. An insertion is asked with two different samples: where the two results differ, the inserted characters are, so the one entry
 * holds for all characters of the kind. If they differ otherwise (a check digit's colour, a rounded amount) nothing is sent for it.
 */
@KeliverGeneratedApi
public class TransformedTextQuestions {
  private class Answer(val text: AnnotatedString, val toTransformed: IntArray, val toOriginal: IntArray) {
    /** The same text up to its characters, with the same offsets. */
    fun hasShapeOf(other: Answer) = text.length == other.text.length &&
      text.annotations == other.text.annotations &&
      toTransformed.contentEquals(other.toTransformed) &&
      toOriginal.contentEquals(other.toOriginal)
  }

  private var text: AnnotatedString? = null
  private var transformation: VisualTransformation? = null
  private var place: Place? = null
  private var start = 0
  private var end = 0
  private var askedAhead = false
  private var exact: JsonObject? = null
  private var wire: TransformedTextWire? = null

  /** How many times an author's `filter` ran (for tests and measurements). */
  public var asked: Int = 0
    private set

  /**
   * The wire for [text] under [transformation]. [selectionStart] and [selectionEnd] are the field's caret or selection; -1 when the guest
   * does not know it (a `String` field): then it is where this text and the last one differ. [ahead]: whether to ask about the next texts too.
   * [invalid] is told of an offset outside the text, in Compose's words; when it returns, the offset is clamped.
   */
  public fun wire(
    text: AnnotatedString,
    selectionStart: Int,
    selectionEnd: Int,
    transformation: VisualTransformation,
    ahead: Boolean,
    place: Place?,
    invalid: (String) -> Unit,
  ): TransformedTextWire {
    val last = this.text
    val (from, to) = when {
      selectionStart >= 0 -> minOf(selectionStart, selectionEnd) to maxOf(selectionStart, selectionEnd)
      last?.text == text.text -> start to end
      else -> caretAfter(last?.text, text.text).let { it to it }
    }
    val sameResult = exact != null && last == text && this.transformation == transformation && this.place === place
    val current = wire
    if (sameResult && current != null && askedAhead == ahead && start == from && end == to) return current

    val result = exact.takeIf { sameResult } ?: answer(transformation, text, invalid).toWire(place)
    val next = TransformedTextWire.of(result, if (ahead) ahead(transformation, text, from, to, place) else emptyList())
    this.text = text
    this.transformation = transformation
    this.place = place
    start = from
    end = to
    askedAhead = ahead
    exact = result
    return next.also { wire = it }
  }

  private fun answer(transformation: VisualTransformation, text: AnnotatedString, invalid: (String) -> Unit): Answer {
    asked++
    val result = transformation.filter(text)
    val shown = result.text
    val mapping = result.offsetMapping
    val toTransformed = IntArray(text.length + 1) { offset ->
      val value = mapping.originalToTransformed(offset)
      if (value !in 0..shown.length) invalid(outside("originalToTransformed", offset, value, "transformed", shown.length))
      value.coerceIn(0, shown.length)
    }
    val toOriginal = IntArray(shown.length + 1) { offset ->
      val value = mapping.transformedToOriginal(offset)
      if (value !in 0..text.length) invalid(outside("transformedToOriginal", offset, value, "original", text.length))
      value.coerceIn(0, text.length)
    }
    return Answer(shown, toTransformed, toOriginal)
  }

  /** Compose's own message for it. */
  private fun outside(function: String, offset: Int, value: Int, text: String, length: Int) =
    "OffsetMapping.$function returned invalid mapping: $offset -> $value is not in range of $text text [0, $length]"

  private fun Answer.toWire(place: Place?): JsonObject {
    val shown: JsonElement = if (text.hasAnnotations()) text.toWire(mutableListOf(), place).json else JsonPrimitive(text.text)
    return TransformedTextWire.result(shown, toTransformed, toOriginal)
  }

  /** The answer for a text nobody typed: null when the author's code throws for it or its mapping is wrong. */
  private fun guess(transformation: VisualTransformation, text: AnnotatedString): Answer? = try {
    answer(transformation, text) { throw IllegalStateException(it) }
  } catch (_: Throwable) {
    null
  }

  private fun ahead(transformation: VisualTransformation, text: AnnotatedString, start: Int, end: Int, place: Place?): List<JsonElement> {
    if (text.length > LONGEST) return emptyList()
    val entries = mutableListOf<JsonElement?>()
    if (text.length == 0) {
      for (kind in SAMPLES.indices) entries += insertion(transformation, text, 0, 0, kind, 1, place)
    } else {
      val kind = TransformedTextWire.kindOf(text[maxOf(start - 1, 0)])
      entries += insertion(transformation, text, start, end, kind, 1, place)
      if (kind != TransformedTextWire.OTHER) entries += insertion(transformation, text, start, end, kind, 2, place)
    }
    if (start < end) {
      entries += deletion(transformation, text, start, end, place)
    } else if (start > 0) {
      val one = text.text.characterBefore(start)
      entries += deletion(transformation, text, one, start, place)
      if (one > 0) entries += deletion(transformation, text, text.text.characterBefore(one), start, place)
    }
    return entries.filterNotNull()
  }

  private fun deletion(transformation: VisualTransformation, text: AnnotatedString, start: Int, end: Int, place: Place?): JsonArray? {
    val result = guess(transformation, text.replaced(start, end, "")) ?: return null
    return TransformedTextWire.entry(start, end - start, "", result.toWire(place), holes = null)
  }

  private fun insertion(
    transformation: VisualTransformation,
    text: AnnotatedString,
    start: Int,
    end: Int,
    kind: Int,
    count: Int,
    place: Place?,
  ): JsonArray? {
    val (one, other) = SAMPLES[kind].map { it.take(count) }
    val result = guess(transformation, text.replaced(start, end, one)) ?: return null
    val check = guess(transformation, text.replaced(start, end, other)) ?: return null
    if (!result.hasShapeOf(check)) return null
    val holes = mutableListOf<Int>()
    for (k in 0 until result.text.length) {
      val a = result.text[k]
      val b = check.text[k]
      if (a == b) continue
      val (j, form) = holeOf(a, b, one, other) ?: return null
      holes += k
      holes += j
      holes += form
    }
    return TransformedTextWire.entry(start, end - start, one, result.toWire(place), holes)
  }

  /** Which of the inserted characters the two results show here, and in which form. */
  private fun holeOf(a: Char, b: Char, one: String, other: String): Pair<Int, Int>? {
    for (j in one.indices) {
      if (a == one[j] && b == other[j]) return j to TransformedTextWire.AS_TYPED
      if (a == one[j].uppercaseChar() && b == other[j].uppercaseChar()) return j to TransformedTextWire.UPPER
      if (a == one[j].lowercaseChar() && b == other[j].lowercaseChar()) return j to TransformedTextWire.LOWER
    }
    return null
  }

  private companion object {
    /** No results are sent ahead for a longer text: each holds all of it. */
    private const val LONGEST = 100

    /** Two samples per kind ([TransformedTextWire.kindOf]), different in every place. */
    val SAMPLES = listOf(listOf("56", "78"), listOf("ab", "cd"), listOf(".", "-"))

    fun AnnotatedString.replaced(start: Int, end: Int, insert: String): AnnotatedString =
      subSequence(0, start) + AnnotatedString(insert) + subSequence(end, length)

    /** Where the character before [offset] starts: a backspace deletes both halves of a surrogate pair. */
    fun String.characterBefore(offset: Int): Int =
      if (offset > 1 && this[offset - 1].isLowSurrogate() && this[offset - 2].isHighSurrogate()) offset - 2 else offset - 1

    /**
     * The caret after an edit that made [now] of [before]: the end of what differs. Typing and deleting at the end leave it at the end,
     * also when the characters repeat (`11` to `111`), and so does a first text.
     */
    fun caretAfter(before: String?, now: String): Int {
      if (before == null || now.startsWith(before) || before.startsWith(now)) return now.length
      val shorter = minOf(before.length, now.length)
      var common = 0
      while (common < shorter && before[before.length - 1 - common] == now[now.length - 1 - common]) common++
      return now.length - common
    }
  }
}
