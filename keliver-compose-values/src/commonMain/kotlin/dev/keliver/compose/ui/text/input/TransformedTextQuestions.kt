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
 * Asks an app's own [VisualTransformation] what the host will need (docs/COMPOSE_GENERATOR_DESIGN.md §59): the result for the field's text,
 * as Compose asks (once per text and transformation), and ahead of the user the results for the texts one or two keystrokes away. One per
 * text field; pure but for what it remembers of the last question.
 *
 * What is asked ahead, around the caret: one and two more characters of the kind before the caret (a digit after a digit; after a sign, one
 * sign and one digit), one and two deleted. An insertion is asked with two different samples: where the two results differ, the inserted
 * characters are, so the one entry holds for all characters of the kind. If they differ otherwise (a check digit's colour, a rounded amount)
 * nothing is sent for it. Of a filter that hides some digits and shows others, each of the ten is asked by itself.
 *
 * For every other text (a paste, an edit in the middle) the host draws a new character as typed only where it is told that nothing is hidden
 * ([Visible]). To find out, the filter is asked for four or more texts nobody typed ([probe]), once per transformation, and all that it
 * answered for this field is checked: one hidden character, and nothing is said to be visible.
 */
@KeliverGeneratedApi
public class TransformedTextQuestions {
  private class Answer(val source: String, val text: AnnotatedString, val toTransformed: IntArray, val toOriginal: IntArray) {
    /** The same text up to its characters, with the same offsets. */
    fun hasShapeOf(other: Answer) = text.length == other.text.length &&
      text.annotations == other.text.annotations &&
      toTransformed.contentEquals(other.toTransformed) &&
      toOriginal.contentEquals(other.toOriginal)

    fun sameAs(other: Answer) = text == other.text && hasShapeOf(other)

    /** What stands for the original character at [offset], with a separator before or after it. */
    private fun placeOf(offset: Int): String =
      text.text.substring(toTransformed[offset], maxOf(toTransformed[offset], toTransformed[offset + 1]))

    /** Something else stands where the character should be. (One that is left out hides nothing the host could show.) */
    private fun hides(offset: Int): Boolean {
      val place = placeOf(offset)
      return place.isNotBlank() && TransformedTextWire.FORMS.none { TransformedTextWire.drawnIn(source[offset], it) in place }
    }

    fun hidesOne(): Boolean = source.indices.any(::hides)

    /** The kinds with a character that is hidden wherever it stands and another that never is. One that is both is hidden by its place. */
    fun unevenKinds(): Set<Int> = source.indices.groupBy { TransformedTextWire.kindOf(source[it]) }.filterValues { places ->
      places.groupBy({ source[it] }, ::hides).values.map { it.distinct().singleOrNull() ?: return@filterValues false }.distinct().size == 2
    }.keys

    /** How many of the first characters are shown in [form], when all after them are left out; -1 when one is hidden or shown otherwise. */
    fun shownIn(form: Int): Int {
      val drawn = source.indices.firstOrNull { TransformedTextWire.drawnIn(source[it], form) !in placeOf(it) } ?: return source.length
      return if ((drawn until source.length).all { placeOf(it).isBlank() }) drawn else -1
    }
  }

  /** [TransformedTextWire.VISIBLE]: of texts of [kinds] with at most [length] characters, the first [drawn] are shown in [form], the others left out. */
  private class Visible(val kinds: Int, val length: Int, val drawn: Int, val form: Int) {
    /** Whether [answer] is as this says, or for a text this says nothing of. */
    fun agreesWith(answer: Answer): Boolean {
      val source = answer.source
      if (length >= 0 && source.length > length || source.any { kinds and (1 shl TransformedTextWire.kindOf(it)) == 0 }) return true
      return answer.shownIn(form) == if (drawn < 0) source.length else minOf(source.length, drawn)
    }
  }

  private var text: AnnotatedString? = null
  private var transformation: VisualTransformation? = null
  private var place: Place? = null
  private var start = 0
  private var end = 0
  private var askedAhead = false
  private var exact: Answer? = null
  private var wire: TransformedTextWire? = null

  /** The transformation [visible] was found for, and what it gave for each probe (null: it threw). */
  private var probed: VisualTransformation? = null
  private var probes: Map<String, Answer?> = emptyMap()
  private var visible: List<Visible> = emptyList()

  /** The kinds of which the filter hides some characters and shows others, whatever their place ([Answer.unevenKinds]): two samples do not speak for the rest. */
  private var uneven: Set<Int> = emptySet()

  /** What the author's code gave for the texts near the field's, since the last question. */
  private val near = mutableListOf<Answer>()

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
    val before = exact
    val current = wire
    val sameQuestion = current != null && last == text && this.place === place && askedAhead == ahead && start == from && end == to
    val sameFilter = this.transformation == transformation
    if (sameQuestion && sameFilter) return current

    val result = before?.takeIf { sameFilter && last == text && this.place === place } ?: answer(transformation, text, invalid)
    val sameAnswers = if (ahead) probe(transformation) else true
    this.transformation = transformation
    exact = result
    // A lambda that is not remembered is a new object each time the screen recomposes. When it does as the last one did, nothing more is asked.
    if (sameQuestion && sameAnswers && before != null && result.sameAs(before)) return current

    near.clear()
    near += result
    val entries = if (ahead) ahead(transformation, text, from, to, place) else emptyList()
    this.text = text
    this.place = place
    start = from
    end = to
    askedAhead = ahead
    return TransformedTextWire.of(result.toWire(place), entries, if (ahead) visibleNear() else emptyList()).also { wire = it }
  }

  /** [visible], less what an answer for this field contradicts. */
  private fun visibleNear(): List<JsonElement> {
    if (near.any { it.hidesOne() }) return emptyList()
    return visible.filter { claim -> near.all(claim::agreesWith) }.map { TransformedTextWire.visible(it.kinds, it.length, it.drawn, it.form) }
  }

  /**
   * Finds [visible] when [transformation] is not the one it was found for. Whether every probe was answered as before, and at least one by
   * a result: then the filter is taken to do what the last one did.
   *
   * The mixed text decides for all texts. A filter that takes digits only (an amount read as a number) throws for it or leaves half of it
   * out; then the longest of sixteen, twelve, ten and eight digits that it takes decides for the texts that are no longer, and one with a
   * point in it for those with signs. A filter that hides something in the mixed text hides, so what it does with signs is not asked.
   * Sixteen, twelve and ten digits are asked in any case: a card, an identity and a telephone number, and a filter may hide a complete one
   * only.
   */
  private fun probe(transformation: VisualTransformation): Boolean {
    if (probed == transformation) return true
    val before = probes
    val answers = mutableMapOf<String, Answer?>()
    fun ask(text: String): Answer? = guess(transformation, AnnotatedString(text)).also { answers[text] = it }

    fun found(): List<Visible> {
      val mixed = ask(MIXED)
      val digits = ask(DIGITS)
      val numbers = listOfNotNull(digits, ask(DIGITS.take(12)), ask(DIGITS.take(10)))
      uneven = (mixed ?: numbers.firstOrNull())?.unevenKinds().orEmpty()
      if (numbers.any { it.hidesOne() }) return emptyList()
      mixed?.shows(kinds = ALL, length = -1)?.takeIf { numbers.all(it::agreesWith) }?.let { return listOf(it) }
      val number = numbers.firstOrNull() ?: ask(DIGITS.take(SHORT))
      val ofDigits = number?.shows(kinds = 1 shl TransformedTextWire.DIGIT, length = number.source.length)?.takeIf { numbers.all(it::agreesWith) }
        ?: return emptyList()
      if (mixed?.hidesOne() == true) return listOf(ofDigits)
      val decimal = ask(if (digits == null) SHORT_DECIMAL else DECIMAL)
      val signs = (1 shl TransformedTextWire.DIGIT) or (1 shl TransformedTextWire.OTHER)
      val ofNumbers = decimal?.shows(kinds = signs, length = decimal.source.length)
      return listOf(ofNumbers?.takeIf { it.agreesWith(number) } ?: ofDigits)
    }
    visible = found()
    probed = transformation
    probes = answers
    return answers.keys == before.keys &&
      answers.values.any { it != null } &&
      answers.all { (text, answer) -> before[text].let { if (it == null || answer == null) it == answer else it.sameAs(answer) } }
  }

  /** What this answer, for a probe, says of all texts of [kinds] up to [length]; null when it hides a character. */
  private fun Answer.shows(kinds: Int, length: Int): Visible? {
    for (form in TransformedTextWire.FORMS) {
      val drawn = shownIn(form)
      if (drawn >= 0) return Visible(kinds, length, if (drawn == source.length) -1 else drawn, form)
    }
    return null
  }

  private fun answer(transformation: VisualTransformation, text: AnnotatedString, invalid: (String) -> Unit): Answer {
    asked++
    val result = transformation.filter(text)
    val shown = result.text
    val mapping = result.offsetMapping
    if (mapping === OffsetMapping.Identity && shown.length == text.length) {
      val same = IntArray(text.length + 1) { it }
      return Answer(text.text, shown, same, same)
    }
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
    return Answer(text.text, shown, toTransformed, toOriginal)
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
      // After a sign (a separator, a decimal point) a digit is as likely as another one.
      if (kind == TransformedTextWire.OTHER) {
        entries += insertion(transformation, text, start, end, TransformedTextWire.DIGIT, 1, place)
      } else {
        entries += insertion(transformation, text, start, end, kind, 2, place)
      }
    }
    if (start < end) {
      entries += exactly(transformation, text, start, end, "", place)
    } else if (start > 0) {
      val one = text.text.characterBefore(start)
      entries += exactly(transformation, text, one, start, "", place)
      if (one > 0) entries += exactly(transformation, text, text.text.characterBefore(one), start, "", place)
    }
    if (TransformedTextWire.DIGIT in uneven && (text.length == 0 || TransformedTextWire.kindOf(text[maxOf(start - 1, 0)]) != TransformedTextWire.LETTER)) {
      for (digit in DIGITS.take(10)) entries += exactly(transformation, text, start, end, digit.toString(), place)
    }
    return entries.filterNotNull()
  }

  /** The result for this one text: nothing is said of other characters. */
  private fun exactly(transformation: VisualTransformation, text: AnnotatedString, start: Int, end: Int, insert: String, place: Place?): JsonArray? {
    val result = guess(transformation, text.replaced(start, end, insert))?.also { near += it } ?: return null
    return TransformedTextWire.entry(start, end - start, insert, result.toWire(place), holes = null)
  }

  /** The result for one or two characters of [kind], whichever they are; null when the two samples do not say it, or the filter hides some of the kind only. */
  private fun insertion(
    transformation: VisualTransformation,
    text: AnnotatedString,
    start: Int,
    end: Int,
    kind: Int,
    count: Int,
    place: Place?,
  ): JsonArray? {
    if (kind in uneven) return null
    val (one, other) = SAMPLES[kind].map { it.take(count) }
    val result = guess(transformation, text.replaced(start, end, one))?.also { near += it } ?: return null
    val check = guess(transformation, text.replaced(start, end, other))?.also { near += it } ?: return null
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

    /**
     * Two samples per kind ([TransformedTextWire.kindOf]), different in every place: also in what an author may tell apart, a letter's case
     * and the one sign (`_`) that a regular expression counts as part of a word.
     */
    val SAMPLES = listOf(listOf("56", "78"), listOf("aB", "Cd"), listOf(".", "_"))

    private const val ALL = (1 shl TransformedTextWire.DIGIT) or (1 shl TransformedTextWire.LETTER) or (1 shl TransformedTextWire.OTHER)

    /** The probe for all texts: two scripts, both cases, digits alone and in a row, signs, an emoji, an address, a password after its name. */
    private const val MIXED = "+\u04161\uD83D\uDE42\u00E9- jane.Doe+b@example.com, \u041F\u0430\u0440\u043E\u043B\u044C: 1234567890123456/Ab_7"

    /** The probes in digits: as long as a card number, and what a filter that takes less gets (one that reads an `Int`: ten). */
    private const val DIGITS = "1234567890123456"
    private const val SHORT = 8
    private const val DECIMAL = "1234567890123.45"
    private const val SHORT_DECIMAL = "1234567.89"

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
