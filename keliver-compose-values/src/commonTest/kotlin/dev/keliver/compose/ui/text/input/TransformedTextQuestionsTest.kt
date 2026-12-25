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

import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.TransformedTextWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What the guest asks an author's `filter`, how often, and what of the answers it sends (design §58). */
class TransformedTextQuestionsTest {
  /** Groups of [size] with a space between them. */
  private class Groups(val size: Int) : VisualTransformation {
    val seen = mutableListOf<String>()

    override fun filter(text: AnnotatedString): TransformedText {
      seen += text.text
      val shown = text.text.chunked(size).joinToString(" ")
      return TransformedText(
        AnnotatedString(shown),
        object : OffsetMapping {
          override fun originalToTransformed(offset: Int): Int = if (offset == 0) 0 else offset + (offset - 1) / size
          override fun transformedToOriginal(offset: Int): Int = offset - offset / (size + 1)
        },
      )
    }
  }

  private fun TransformedTextQuestions.ask(
    text: String,
    transformation: VisualTransformation,
    ahead: Boolean = true,
    start: Int = -1,
    end: Int = start,
  ): TransformedTextWire = wire(AnnotatedString(text), start, end, transformation, ahead, place = null) { error(it) }

  private fun TransformedTextWire.shown() = json.jsonObject.getValue(TransformedTextWire.TEXT).jsonPrimitive.content

  /** The entries as `at-delete+insert: shown holes`. */
  private fun TransformedTextWire.ahead(): List<String> = json.jsonObject[TransformedTextWire.AHEAD]?.jsonArray.orEmpty().map { it.jsonArray }.map {
    val shown = it[3].jsonObject.getValue(TransformedTextWire.TEXT).jsonPrimitive.content
    "${it[0]}-${it[1]}+${it[2].jsonPrimitive.content}: $shown ${it.getOrNull(4) ?: "for this text"}"
  }

  @Test fun oneAndTwoKeystrokesAheadAreAskedAtTheCaret() {
    val wire = TransformedTextQuestions().ask("4242", Groups(4))
    assertEquals("4242", wire.shown())
    assertEquals(
      listOf(
        "4-0+5: 4242 5 [5,0,0]",
        "4-0+56: 4242 56 [5,0,0,6,1,0]",
        "3-1+: 424 for this text",
        "2-2+: 42 for this text",
      ),
      wire.ahead(),
    )
    // In a TextFieldValue field the caret is known, and a selection is replaced or deleted whole.
    assertEquals(
      listOf("2-0+5: 4254 2 [2,0,0]", "2-0+56: 4256 42 [2,0,0,3,1,0]", "1-1+: 442 for this text", "0-2+: 42 for this text"),
      TransformedTextQuestions().ask("4242", Groups(4), start = 2).ahead(),
    )
    assertEquals(
      listOf("1-2+5: 452 [1,0,0]", "1-2+56: 4562 [1,0,0,2,1,0]", "1-2+: 42 for this text"),
      TransformedTextQuestions().ask("4242", Groups(4), start = 3, end = 1).ahead(),
    )
  }

  /** Nothing typed yet: a digit, a letter and a sign; at the end of letters, letters. */
  @Test fun theKindAskedIsTheOneBeforeTheCaret() {
    assertEquals(listOf("0-0+5: 5 [0,0,0]", "0-0+a: a [0,0,0]", "0-0+.: . [0,0,0]"), TransformedTextQuestions().ask("", Groups(4)).ahead())
    val upper = VisualTransformation { TransformedText(AnnotatedString(it.text.uppercase()), OffsetMapping.Identity) }
    assertEquals(listOf("1-0+a: XA [1,0,1]", "1-0+ab: XAB [1,0,1,2,1,1]", "0-1+:  for this text"), TransformedTextQuestions().ask("x", upper).ahead())
    val stars = VisualTransformation { TransformedText(AnnotatedString("*".repeat(it.length)), OffsetMapping.Identity) }
    assertEquals(listOf("1-0+5: ** []", "1-0+56: *** []", "0-1+:  for this text"), TransformedTextQuestions().ask("7", stars).ahead())
  }

  /** A `String` field's guest is not told the caret: it is where the last two texts differ. */
  @Test fun theCaretOfAStringFieldIsWhereItLastChanged() {
    val questions = TransformedTextQuestions()
    questions.ask("4242", Groups(4))
    val groups = Groups(4)
    assertEquals("3-0+5: 4295 42 [3,0,0]", questions.ask("42942", groups).ahead().first())
    assertEquals("2-0+5: 4254 2 [2,0,0]", questions.ask("4242", groups).ahead().first(), "deleted")
    assertEquals("4-0+5: 1111 5 [5,0,0]", TransformedTextQuestions().also { it.ask("111", groups) }.ask("1111", groups).ahead().first(), "typed at the end")
  }

  /** Where two samples are drawn otherwise in more than their characters, a third would be too: nothing is sent for it, and the edit is carried over. */
  @Test fun aFilterThatLooksAtTheCharactersIsNotGuessed() {
    val even = VisualTransformation { text ->
      TransformedText(
        buildAnnotatedString {
          for (c in text.text) withStyle(SpanStyle(color = if (c in "57") Color.Red else Color.Black)) { append(c) }
        },
        OffsetMapping.Identity,
      )
    }
    val insertions = { wire: TransformedTextWire -> wire.json.jsonObject.getValue(TransformedTextWire.AHEAD).jsonArray.map { it.jsonArray }.filter { it[2].jsonPrimitive.content != "" } }
    // The limit: both samples have a red digit and then a black one, so this is sent, and a typed 6 is red until the guest's answer.
    assertEquals(2, insertions(TransformedTextQuestions().ask("4", even)).size)
    val sum = VisualTransformation { text ->
      val shown = text.text + " = " + text.text.sumOf { it.digitToIntOrNull() ?: 0 }
      TransformedText(
        AnnotatedString(shown),
        object : OffsetMapping {
          override fun originalToTransformed(offset: Int) = offset
          override fun transformedToOriginal(offset: Int) = minOf(offset, text.length)
        },
      )
    }
    assertEquals(emptyList(), insertions(TransformedTextQuestions().ask("4", sum)))
  }

  /** A filter may throw for a text nobody typed (a date that is no date): it is a guess, nothing is sent for it. For the field's own text it throws, as in Compose. */
  @Test fun aFilterThatThrowsForAGuessIsNotTheAppsCrash() {
    val strict = VisualTransformation {
      require(it.length <= 4)
      TransformedText(it, OffsetMapping.Identity)
    }
    assertEquals(listOf("3-1+: 111 for this text", "2-2+: 11 for this text"), TransformedTextQuestions().ask("1111", strict).ahead())
    assertFailsWith<IllegalArgumentException> { TransformedTextQuestions().ask("11111", strict) }
  }

  @Test fun aWrongMappingIsToldInComposesWordsAndNeverSentAhead() {
    val wrong = VisualTransformation {
      TransformedText(
        it,
        object : OffsetMapping {
          override fun originalToTransformed(offset: Int) = offset + 1
          override fun transformedToOriginal(offset: Int) = offset - 1
        },
      )
    }
    val told = mutableListOf<String>()
    val wire = TransformedTextQuestions().wire(AnnotatedString("ab"), -1, -1, wrong, ahead = true, place = null) { told += it }
    assertEquals(
      listOf(
        "OffsetMapping.originalToTransformed returned invalid mapping: 2 -> 3 is not in range of transformed text [0, 2]",
        "OffsetMapping.transformedToOriginal returned invalid mapping: 0 -> -1 is not in range of original text [0, 2]",
      ),
      told,
    )
    assertNull(wire.json.jsonObject[TransformedTextWire.AHEAD])
  }

  /** How often the author's `filter` runs: once to open, seven times per keystroke, never for an unchanged field. */
  @Test fun theFilterRunsAFewTimesPerKeystroke() {
    val questions = TransformedTextQuestions()
    val groups = Groups(4)
    questions.ask("4242", groups, ahead = false)
    assertEquals(1, questions.asked)
    val opened = questions.ask("4242", groups)
    assertEquals(7, questions.asked)
    assertSame(opened, questions.ask("4242", groups), "nothing changed")
    assertEquals(7, questions.asked)
    questions.ask("42424", groups)
    assertEquals(14, questions.asked)
    assertNotSame(opened, questions.ask("4242", Groups(4)), "a new object may do otherwise, as in Compose")
    assertEquals(21, questions.asked)
    questions.ask("4".repeat(101), groups)
    assertEquals(22, questions.asked, "a long text is not guessed: each guess holds all of it")
  }

  /** The size of what a keystroke sends for a full card number. */
  @Test fun theWireOfACardNumberIsSmall() {
    val size = TransformedTextQuestions().ask("424242424242424", Groups(4)).json.toString().length
    println("§58 the wire of a card number of 15 digits: $size characters")
    assertTrue(size in 200..600, "$size")
  }
}
