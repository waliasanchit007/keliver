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

/** What the guest asks an author's `filter`, how often, and what of the answers it sends (design §59). */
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
    val upper = drawn { it.uppercase() }
    assertEquals(listOf("1-0+a: XA [1,0,1]", "1-0+aB: XAB [1,0,1,2,1,1]", "0-1+:  for this text"), TransformedTextQuestions().ask("x", upper).ahead())
    val stars = drawn { "*".repeat(it.length) }
    assertEquals(listOf("1-0+5: ** []", "1-0+56: *** []", "0-1+:  for this text"), TransformedTextQuestions().ask("7", stars).ahead())
    // Hidden or not by its case, and the one sign of a word: the samples show it, so nothing is sent.
    val capitals = drawn { it.replace(Regex("[A-Z]"), "*") }
    assertEquals(listOf("0-1+:  for this text"), TransformedTextQuestions().ask("x", capitals).ahead())
    val words = drawn { it.replace(Regex("\\w"), "*") }
    assertEquals(listOf("1-0+5: .* []", "0-1+:  for this text"), TransformedTextQuestions().ask(".", words).ahead())
  }

  /** After a separator comes a digit: hidden, it is masked at once; shown, it is right at once (the first decimal, whose separators differ). */
  @Test fun afterASignADigitIsAskedToo() {
    val digits = drawn { it.replace(Regex("\\d"), "•") }
    assertEquals(
      listOf("4-0+.: •••-. [4,0,0]", "4-0+5: •••-• []", "3-1+: ••• for this text", "2-2+: •• for this text"),
      TransformedTextQuestions().ask("123-", digits).ahead(),
    )
    assertEquals("3-0+5: 12.5 [3,0,0]", TransformedTextQuestions().ask("12.", Groups(9)).ahead()[1])
  }

  /** A filter that hides `9` and shows `5` and `7`, the samples: each digit is asked by itself, and two at once are not. */
  @Test fun ofAFilterThatHidesSomeDigitsEachIsAsked() {
    val nines = drawn { it.replace('9', '•') }
    val each = { at: Int, before: String -> "1234567890".map { "$at-0+$it: $before${if (it == '9') '•' else it} for this text" } }
    assertEquals(listOf("0-1+:  for this text") + each(1, "4"), TransformedTextQuestions().ask("4", nines).ahead())
    assertEquals(listOf("0-0+a: a [0,0,0]", "0-0+.: . [0,0,0]") + each(0, ""), TransformedTextQuestions().ask("", nines).ahead())
    assertEquals("hidden", visible("4", nines))
    // There are too many letters to ask for each: nothing is sent, and a new one is not drawn until the answer.
    val vowels = drawn { it.replace(Regex("[aeiou]"), "•") }
    assertEquals(listOf("0-1+:  for this text"), TransformedTextQuestions().ask("j", vowels).ahead())
    // Hidden by its place, not by what it is: two samples say it all.
    val last = drawn { "•".repeat(maxOf(it.length - 4, 0)) + it.takeLast(4) }
    assertEquals(listOf("1-0+5: 45 [1,0,0]", "1-0+56: 456 [1,0,0,2,1,0]", "0-1+:  for this text"), TransformedTextQuestions().ask("4", last).ahead())
  }

  /** A filter that gives a character for each. */
  private fun drawn(filter: (String) -> String) = VisualTransformation { TransformedText(AnnotatedString(filter(it.text)), OffsetMapping.Identity) }

  /** What is said to be visible, `[kinds, length, drawn, form]`, for [text]. */
  private fun visible(text: String, transformation: VisualTransformation): String =
    TransformedTextQuestions().ask(text, transformation).json.jsonObject[TransformedTextWire.VISIBLE]?.toString() ?: "hidden"

  /** The host draws an unforeseen character as typed only where this says so: for a filter that hides nothing, everywhere. */
  @Test fun aFilterThatHidesNothingIsSaidToShowAllItIsGiven() {
    for (text in listOf("", "4", "4242", "John, 12/25", "4".repeat(200))) assertEquals("[[7,-1,-1,0]]", visible(text, Groups(4)), text)
    assertEquals("[[7,-1,-1,1]]", visible("Name", drawn { it.uppercase() }))
    // Google's card number takes sixteen characters, a phone number ten: the ones after them are not shown.
    val first = { count: Int ->
      VisualTransformation { text ->
        TransformedText(
          AnnotatedString(text.text.take(count)),
          object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = minOf(offset, count)
            override fun transformedToOriginal(offset: Int) = offset
          },
        )
      }
    }
    assertEquals("[[7,-1,16,0]]", visible("424", first(16)))
    assertEquals("[[7,-1,10,0]]", visible("", first(10)))
  }

  /** A filter that reads a number throws for the mixed text, or leaves half of it out: what it does with numbers is asked instead. */
  @Test fun aFilterForNumbersIsSaidToShowNumbers() {
    fun amount(read: (String) -> Unit) = drawn { it.also { text -> if (text != "") read(text) } }
    assertEquals("[[5,16,-1,0]]", visible("12", amount { it.toDouble() }))
    assertEquals("[[1,16,-1,0]]", visible("12", amount { it.toLong() }))
    assertEquals("[[1,10,-1,0]]", visible("12", amount { it.toInt() }))
    assertEquals("[[1,8,-1,0]]", visible("12", amount { require(it.length <= 8) }))
    assertEquals("hidden", visible("12", amount { require(it.length < 5) }))
    val digitsOnly = VisualTransformation { text ->
      val places = text.text.runningFold(0) { kept, c -> if (c.isDigit()) kept + 1 else kept }
      TransformedText(
        AnnotatedString(text.text.filter { it.isDigit() }),
        object : OffsetMapping {
          override fun originalToTransformed(offset: Int) = places[offset]
          override fun transformedToOriginal(offset: Int) = places.indexOf(offset)
        },
      )
    }
    assertEquals("[[1,16,-1,0]]", visible("12", digitsOnly))
  }

  /** One hidden character, in the field's text, a text near it or a probe, and nothing is said to be visible. */
  @Test fun aFilterThatHidesACharacterIsSaidToShowNothing() {
    val digits = Regex("\\d")
    val masks = mapOf<String, (String) -> String>(
      "stars" to { "*".repeat(it.length) },
      "digits" to { it.replace(digits, "•") },
      "the last four visible" to { "•".repeat(maxOf(it.length - 4, 0)) + it.takeLast(4) },
      "the first three visible" to { it.take(3) + "•".repeat(maxOf(it.length - 3, 0)) },
      "the last one visible" to { "•".repeat(maxOf(it.length - 1, 0)) + it.takeLast(1) },
      "a complete card number" to { if (it.length == 16) "•".repeat(16) else it },
      "a complete identity number" to { if (it.length == 12) "•".repeat(8) + it.takeLast(4) else it },
      "a complete telephone number" to { if (it.length == 10) "•".repeat(10) else it },
      "digits alone" to { if (it.all(Char::isDigit)) it.replace(digits, "0") else it },
    )
    for ((name, mask) in masks) {
      for (text in listOf("", "1", "12-", "ab", "1234")) assertEquals("hidden", visible(text, drawn(mask)), "$name, '$text'")
    }
    // Only for five characters and more: no probe is that short, the texts near the field's are.
    val five = drawn { if (it.length == 5) "•".repeat(5) else it }
    assertEquals(listOf("[[7,-1,-1,0]]", "hidden", "hidden", "hidden", "[[7,-1,-1,0]]"), listOf("12", "123", "1234", "12345", "12345678").map { visible(it, five) })
    // An address hides behind its sign; digits alone it shows.
    val address = drawn { text -> text.mapIndexed { i, c -> if (i in 1 until text.indexOf('@')) '•' else c }.joinToString("") }
    assertEquals("[[1,16,-1,0]]", visible("j", address))
    assertEquals("hidden", visible("jane@x.com", address))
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

  private fun TransformedTextQuestions.cost(ask: TransformedTextQuestions.() -> Unit): Int {
    val before = asked
    ask()
    return asked - before
  }

  /** How often the author's `filter` runs: once to open, seven times per keystroke and four more for a new one, never for an unchanged field. */
  @Test fun theFilterRunsAFewTimesPerKeystroke() {
    val questions = TransformedTextQuestions()
    val groups = Groups(4)
    assertEquals(1, questions.cost { ask("4242", groups, ahead = false) }, "opened")
    assertEquals(6 + 4, questions.cost { ask("4242", groups) }, "the next texts, and what it hides")
    assertEquals(0, questions.cost { ask("4242", groups) }, "nothing changed")
    assertEquals(7, questions.cost { ask("42424", groups) }, "a keystroke")
    assertEquals(7 + 4, questions.cost { ask("4242", Groups(4)) }, "a keystroke, and a new object that may do otherwise")
    assertEquals(1 + 4, questions.cost { ask("4".repeat(101), groups) }, "a long text is not guessed: each guess holds all of it")
    assertEquals(1, questions.cost { ask("4".repeat(102), groups) }, "typed on")
    val short = drawn { text -> text.also { require(it.length <= 8) } }
    assertEquals(7 + 6, questions.cost { ask("4242", short) }, "one that takes short texts only")
    val nines = drawn { it.replace('9', '•') }
    assertEquals(13 + 4, questions.cost { ask("42424", nines) }, "the most: one that hides some digits")
    assertEquals(13, questions.cost { ask("4242", nines) }, "a keystroke in it")
  }

  /** `visualTransformation = VisualTransformation { … }` without `remember`: a new object at every recomposition, also when nothing changed. */
  @Test fun aNewLambdaThatDoesTheSameIsAskedFiveTimesAndSendsNothing() {
    val questions = TransformedTextQuestions()
    val sent = questions.ask("4242", Groups(4))
    assertEquals(5, questions.cost { assertSame(sent, ask("4242", Groups(4))) })
    assertEquals(5, questions.cost { assertSame(sent, ask("4242", Groups(4))) })
    assertNotSame(sent, questions.ask("4242", Groups(2)), "it shows this text otherwise")
    // The text is shown as before (there is none), and what is typed next is not: the button "hide" of a password.
    val shown = questions.ask("", drawn { it })
    val hidden = questions.ask("", drawn { "•".repeat(it.length) })
    assertNotSame(shown, hidden)
    assertEquals("0-0+5: • []", hidden.ahead().first())
    assertNull(hidden.json.jsonObject[TransformedTextWire.VISIBLE])
    // One that throws for every probe says nothing: asked anew.
    fun strict(mask: String?) = drawn { text -> text.also { require(it.length < 4) }.map { mask ?: it }.joinToString("") }
    questions.ask("", strict(null))
    assertEquals("0-0+5: • []", questions.ask("", strict("•")).ahead().first())
  }

  /** `OffsetMapping.Identity` is not asked for each offset; an app's own mapping is. */
  @Test fun theIdentityMappingIsNotAsked() {
    val wire = TransformedTextQuestions().ask("ab", drawn { it })
    assertNull(wire.json.jsonObject[TransformedTextWire.TO_TRANSFORMED])
    assertNull(wire.json.jsonObject[TransformedTextWire.TO_ORIGINAL])
    // For a result of another length it is a wrong mapping, and told, as in Compose.
    val told = mutableListOf<String>()
    TransformedTextQuestions().wire(AnnotatedString("ab"), -1, -1, drawn { "a" }, ahead = false, place = null) { told += it }
    assertEquals(listOf("OffsetMapping.originalToTransformed returned invalid mapping: 2 -> 2 is not in range of transformed text [0, 1]"), told)
  }

  /** The size of what a keystroke sends for a full card number. */
  @Test fun theWireOfACardNumberIsSmall() {
    val size = TransformedTextQuestions().ask("424242424242424", Groups(4)).json.toString().length
    println("§59 the wire of a card number of 15 digits: $size characters")
    assertTrue(size in 200..600, "$size")
  }
}
