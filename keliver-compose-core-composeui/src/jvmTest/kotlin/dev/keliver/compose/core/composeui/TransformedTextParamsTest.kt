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
@file:OptIn(ExperimentalTestApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.VisualTransformation
import dev.keliver.compose.core.composeui.formatted.guest.CardNumber as GuestCardNumber
import dev.keliver.compose.core.composeui.formatted.guest.DateDigits as GuestDateDigits
import dev.keliver.compose.core.composeui.formatted.native.CardNumber as NativeCardNumber
import dev.keliver.compose.core.composeui.formatted.native.DateDigits as NativeDateDigits
import dev.keliver.compose.ui.text.AnnotatedString as GuestAnnotatedString
import dev.keliver.compose.ui.text.input.OffsetMapping as GuestOffsetMapping
import dev.keliver.compose.ui.text.input.TransformedText as GuestTransformedText
import dev.keliver.compose.ui.text.input.TransformedTextQuestions
import dev.keliver.compose.ui.text.input.VisualTransformation as GuestVisualTransformation
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.TransformedTextWire
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The host's side of an app's own `VisualTransformation` (design §59): what [rememberHostVisualTransformation] answers for any text and any wire. */
class TransformedTextParamsTest {
  private val reports = mutableListOf<String>()
  private val sink = GeneratedMismatches.sink

  @BeforeTest fun capture() {
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    GeneratedMismatches.sink = sink
    GeneratedMismatches.reset()
  }

  private fun host(wires: List<Pair<TransformedTextWire, String>>): List<VisualTransformation> {
    val made = mutableListOf<VisualTransformation>()
    runComposeUiTest {
      setContent {
        made.clear()
        for ((wire, text) in wires) made += rememberHostVisualTransformation(wire, text)
      }
      waitForIdle()
    }
    return made
  }

  private fun host(json: String, text: String): VisualTransformation = host(listOf(Json.decodeFromString(TransformedTextWire.Codec, json) to text)).single()

  private fun asked(transformation: GuestVisualTransformation, text: String): TransformedTextWire {
    val wire = TransformedTextQuestions().wire(GuestAnnotatedString(text), text.length, text.length, transformation, ahead = true, place = null) { error(it) }
    return Json.decodeFromString(TransformedTextWire.Codec, Json.encodeToString(TransformedTextWire.Codec, wire))
  }

  private fun assertSame(native: VisualTransformation, here: VisualTransformation, text: String) {
    val expected = native.filter(AnnotatedString(text))
    val actual = here.filter(AnnotatedString(text))
    assertEquals(expected.text, actual.text, "'$text'")
    for (offset in 0..text.length) {
      assertEquals(expected.offsetMapping.originalToTransformed(offset), actual.offsetMapping.originalToTransformed(offset), "'$text' to transformed at $offset")
    }
    for (offset in 0..expected.text.length) {
      assertEquals(expected.offsetMapping.transformedToOriginal(offset), actual.offsetMapping.transformedToOriginal(offset), "'$text' to original at $offset")
    }
  }

  /** For the guest's text and for one and two digits more or fewer, the host draws, and maps every offset, as Compose does with the author's class. */
  @Test fun theLikelyNextTextsAreExactInTextStyleAndEveryOffset() {
    val typed = "2512202612345678"
    val cases = buildList<Triple<VisualTransformation, GuestVisualTransformation, String>> {
      for (length in 0..typed.length) add(Triple(NativeCardNumber(), GuestCardNumber(), typed.take(length)))
      for (length in 0..8) add(Triple(NativeDateDigits, GuestDateDigits, typed.take(length)))
    }
    val hosts = host(cases.map { (_, guest, text) -> asked(guest, text) to text })
    for ((case, here) in cases.zip(hosts)) {
      val (native, _, text) = case
      assertSame(native, here, text)
      for (digit in '0'..'9') {
        assertSame(native, here, text + digit)
        if (text.isNotEmpty()) assertSame(native, here, text + digit + '7')
      }
      if (text.isNotEmpty()) assertSame(native, here, text.dropLast(1))
      if (text.length > 1) assertSame(native, here, text.dropLast(2))
    }
    assertEquals(emptyList(), reports)
  }

  /** Compose measures between two mapped offsets, and throws for one outside its text: whatever a guest sends, every answer is inside and never falls. */
  private fun assertUsable(transformation: VisualTransformation, text: String) {
    val shown = transformation.filter(AnnotatedString(text))
    for ((last, max, map) in listOf(
      Triple(text.length, shown.text.length, shown.offsetMapping::originalToTransformed),
      Triple(shown.text.length, text.length, shown.offsetMapping::transformedToOriginal),
    )) {
      var before = 0
      for (offset in 0..last) {
        val value = map(offset)
        assertTrue(value in before..max, "'$text' -> '${shown.text.text}': $offset -> $value, after $before, of $max")
        before = value
      }
    }
    for (range in shown.text.spanStyles) assertTrue(range.start in 0..range.end && range.end <= shown.text.length, "$range")
  }

  private val random = Random(58)

  private fun word(longest: Int) = String(CharArray(random.nextInt(longest + 1)) { "aZ1 -*é9"[random.nextInt(8)] })

  private fun numbers(count: Int) = JsonArray(List(random.nextInt(count)) { JsonPrimitive(random.nextInt(-3, 14)) })

  private fun garbageResult(): JsonObject {
    val word = word(9)
    val text = if (random.nextBoolean()) {
      JsonPrimitive(word)
    } else {
      val start = random.nextInt(word.length + 1)
      Json.parseToJsonElement("""["$word",[["s",$start,${random.nextInt(start, word.length + 1)},{"fontSize":"14sp"}]]]""")
    }
    return JsonObject(mapOf(TransformedTextWire.TEXT to text, TransformedTextWire.TO_TRANSFORMED to numbers(8), TransformedTextWire.TO_ORIGINAL to numbers(8)))
  }

  @Test fun noMappingAGuestSendsAndNoEditMakesTheFieldThrow() {
    val wires = List(400) {
      val entries = List(random.nextInt(4)) {
        JsonArray(
          listOf(JsonPrimitive(random.nextInt(-1, 6)), JsonPrimitive(random.nextInt(0, 4)), JsonPrimitive(word(2)), garbageResult()) +
            if (random.nextBoolean()) listOf(numbers(7)) else emptyList(),
        )
      }
      val visible = List(random.nextInt(3)) { TransformedTextWire.visible(random.nextInt(8), random.nextInt(-1, 9), random.nextInt(-2, 9), random.nextInt(4)) }
      TransformedTextWire.of(garbageResult(), entries, visible) to word(6)
    }
    for ((transformation, wire) in host(wires).zip(wires)) {
      assertUsable(transformation, wire.second)
      repeat(25) {
        val text = wire.second
        val start = random.nextInt(text.length + 1)
        val end = random.nextInt(start, text.length + 1)
        assertUsable(transformation, text.replaceRange(start, end, word(3)))
      }
      repeat(5) { assertUsable(transformation, word(12)) }
    }
  }

  /** What cannot be read may have been a mask: the characters are hidden, and the report does not hold them. */
  @Test fun aResultThatCannotBeReadHidesTheCharacters() {
    for (json in listOf("3", "null", "[]", "{}", """{"t":[]}""", """{"t":["abc"]}""", """{"t":{"x":1}}""", """{"t":"abc","o":"no"}""", """{"t":"abc","i":[1,"x"]}""")) {
      val transformation = host(json, "secret")
      assertEquals("\u2022".repeat(6), transformation.filter(AnnotatedString("secret")).text.text, json)
      assertEquals("\u2022".repeat(8), transformation.filter(AnnotatedString("secret12")).text.text, json)
    }
    assertTrue(reports.isNotEmpty() && reports.none { "secret" in it || "abc" in it }, reports.toString())
  }

  /** A newer guest: a key, an element or a hole's form this host does not know. The entry it cannot use is left out, the rest is drawn. */
  @Test fun aNewerGuestsResultIsDrawnWithoutWhatIsNotKnown() {
    val transformation = host(
      """{"t":"(ab)","o":[0,1],"i":[0,0,2,1,4,2],"new":[1],"a":[[2,0,"c",{"t":"(ab-c)","o":[0,1],"i":[0,0]},[4,0,9]],[2,0,"d",{"t":"(ab d)","o":[0,1],"i":[0,0],"new":2},[4,0,1],"new"],[0]]}""",
      "ab",
    )
    assertEquals("(ab)", transformation.filter(AnnotatedString("ab")).text.text)
    assertEquals("(ab X)", transformation.filter(AnnotatedString("abx")).text.text, "the second entry, in upper case")
    assertEquals(1, reports.size, reports.toString())
  }

  /** Between a keystroke and the answer an edit no result was sent for is carried over: [text] is what is shown for `4242424`. */
  @Test fun anEditWithNoResultIsCarriedOver() {
    val here = host(listOf(asked(GuestCardNumber(), "4242424") to "4242424")).single()
    fun shown(text: String) = here.filter(AnnotatedString(text)).text.text
    // In the middle: the characters move, the separator stays with its neighbour until the answer.
    assertEquals("42942 424", shown("42942424"))
    assertEquals("422 424", shown("422424"))
    // Cleared and typed anew: nothing of the old text is left.
    assertEquals("9", shown("9"))
    assertEquals("", shown(""))
    // Pasted at the end: grouped as far as a result was sent ahead, two digits.
    assertEquals("4242 4245 6781234", shown("424242456781234"))
  }

  /**
   * A mask of the app's own, and an edit it was not asked about (a paste, or typing in the middle): no character of the user's is drawn, also where the text itself
   * holds the mask's character, which looks as if it were shown.
   */
  @Test fun aMaskNeverShowsAnUnforeseenEdit() {
    fun mask(with: String) = GuestVisualTransformation { text ->
      GuestTransformedText(
        GuestAnnotatedString(with.repeat(text.length)),
        object : GuestOffsetMapping {
          override fun originalToTransformed(offset: Int) = offset * with.length
          override fun transformedToOriginal(offset: Int) = offset / with.length
        },
      )
    }
    for (with in listOf("*", "X", "\uD83D\uDD12")) {
      val texts = listOf("*", "**", "a*", "*a", "ab*cd", "x", "ax", "X*x", "a")
      val asked = host(texts.map { asked(mask(with), it) to it })
      val alone = host(texts.map { TransformedTextQuestions().wire(GuestAnnotatedString(it), it.length, it.length, mask(with), ahead = false, place = null) { error(it) } to it })
      for ((index, text) in texts.withIndex()) {
        for (at in 0..text.length) {
          val now = text.replaceRange(at, at, "s3cR")
          assertHidden(asked[index].filter(AnnotatedString(now)).text.text, with, now)
          // The guest has not sent the results for the next texts yet, and may never.
          assertHidden(alone[index].filter(AnnotatedString(now)).text.text, with, now)
        }
      }
    }
  }

  private fun drawn(filter: (String) -> String) = GuestVisualTransformation { GuestTransformedText(GuestAnnotatedString(filter(it.text)), GuestOffsetMapping.Identity) }

  /**
   * Filters that hide some characters only, by kind, by place or by length: whatever is typed or pasted, and wherever, the host shows no new
   * character that Compose would not. (The inserted characters are in none of the texts.)
   */
  @Test fun whatComposeWouldHideIsNotShownBeforeTheAnswer() {
    val masks = mapOf<String, (String) -> String>(
      "digits" to { it.replace(Regex("\\d"), "•") },
      "letters" to { it.replace(Regex("[a-zA-Z]"), "*") },
      "signs" to { it.replace(Regex("[^a-zA-Z0-9]"), "?") },
      "capitals" to { it.replace(Regex("[A-Z]"), "*") },
      "nines" to { it.replace('9', '•') },
      "a complete identity number" to { if (it.length == 12) "•".repeat(12) else it },
      "the last four visible" to { "•".repeat(maxOf(it.length - 4, 0)) + it.takeLast(4) },
      "the first three visible" to { it.take(3) + "•".repeat(maxOf(it.length - 3, 0)) },
      "the last one visible" to { "•".repeat(maxOf(it.length - 1, 0)) + it.takeLast(1) },
      "an address" to { text -> text.mapIndexed { i, c -> if (i in 1 until text.indexOf('@')) '•' else c }.joinToString("") },
    )
    val texts = listOf("", "1", "123-", "ab", "1234", "j", "j@x.com", "a1-b2", "4242424242424242")
    val inserts = listOf("9", "98", "Z", "Zq", "#", "9#Z", "98765", "Zq#98", "9876598765987659")
    for ((name, mask) in masks) {
      val asked = host(texts.map { asked(drawn(mask), it) to it })
      val alone = host(texts.map { TransformedTextQuestions().wire(GuestAnnotatedString(it), it.length, it.length, drawn(mask), ahead = false, place = null) { error(it) } to it })
      for ((index, text) in texts.withIndex()) {
        for (at in 0..text.length) {
          for (insert in inserts) {
            val now = text.replaceRange(at, at, insert)
            val native = mask(now)
            for (here in listOf(asked, alone)) {
              val shown = here[index].filter(AnnotatedString(now)).text.text
              assertTrue(insert.none { it in shown && it !in native }, "$name: '$text', then '$now' is drawn as '$shown', in Compose as '$native'")
            }
          }
        }
      }
    }
  }

  /** What the guest says is visible holds for the kinds, the length and the number of characters it names, and nothing else is shown as typed. */
  @Test fun aNewCharacterIsShownOnlyWhereTheGuestSaysNothingIsHidden() {
    fun shown(visible: String, now: String) = host("""{"t":"ab","v":$visible}""", "ab").filter(AnnotatedString(now)).text.text
    assertEquals("ab1-c", shown("[[7,-1,-1,0]]", "ab1-c"))
    assertEquals("abC", shown("[[7,-1,-1,1]]", "abc"))
    assertEquals("abcd", shown("[[7,-1,4,0]]", "abcdef"))
    assertEquals("abc", shown("[[2,4,-1,0]]", "abc"))
    assertEquals("ab", shown("[[2,4,-1,0]]", "abcde"), "too long")
    assertEquals("ab", shown("[[2,4,-1,0]]", "ab1"), "a digit")
    assertEquals("ab1", shown("[[2,4,-1,0],[3,4,-1,0]]", "ab1"))
    // Left out, or not to be read whole (a newer guest may have narrowed it).
    for (visible in listOf("null", "3", "[]", "[7]", "[[7]]", "[[7,-1,-1]]", "[[7,-1,-1,0,2]]", "[[7,-1,-1,3]]", """[[7,-1,-1,"x"]]""", """[{"k":7}]""")) {
      assertEquals("ab", shown(visible, "abc"), visible)
    }
    assertEquals(emptyList(), reports)
  }

  /**
   * A character that is not drawn is still in the text: a tap at the end, or the End key, puts the caret after it, or the next one would be typed
   * before it, and stay there. The start stays the start.
   */
  @Test fun theEndIsTheEndOfTheTextWhileACharacterIsNotDrawn() {
    val shows = drawn { it }
    val numbers = drawn { text -> text.also { require(it.all(Char::isDigit)) } }
    val cases = listOf(
      drawn { it.replace(Regex("\\d"), "•") } to listOf("", "1", "123-", "a1-b2"),
      drawn { "•".repeat(maxOf(it.length - 4, 0)) + it.takeLast(4) } to listOf("", "12", "123456"),
      shows to listOf("", "123-", "word"),
      numbers to listOf("", "123"),
      GuestCardNumber() to listOf("", "4242", "42424"),
      // One that leaves letters out.
      GuestVisualTransformation { text ->
        val places = text.text.indices.filter { text.text[it].isDigit() }
        GuestTransformedText(
          GuestAnnotatedString(text.text.filter(Char::isDigit)),
          object : GuestOffsetMapping {
            override fun originalToTransformed(offset: Int) = places.count { it < offset }
            override fun transformedToOriginal(offset: Int) = if (offset == places.size) {
              text.text.length
            } else if (offset == 0) {
              0
            } else {
              places[offset]
            }
          },
        )
      } to listOf("ab", "1a2b", "12abc"),
    ).flatMap { (filter, texts) -> texts.map { filter to it } }
    val asked = host(cases.map { (filter, text) -> asked(filter, text) to text })
    val alone = host(cases.map { (filter, text) -> TransformedTextQuestions().wire(GuestAnnotatedString(text), text.length, text.length, filter, ahead = false, place = null) { error(it) } to text })
    var undrawn = 0
    for ((index, case) in cases.withIndex()) {
      val text = case.second
      for (start in 0..text.length) {
        for (end in start..text.length) {
          for (insert in listOf("", "4", "45", "x", "98765432109876543")) {
            val now = text.replaceRange(start, end, insert)
            for (here in listOf(asked[index], alone[index])) {
              assertUsable(here, now)
              val shown = here.filter(AnnotatedString(now))
              if (shown.text.length < now.length) undrawn++
              assertEquals(now.length, shown.offsetMapping.transformedToOriginal(shown.text.length), "'$text', then '$now' is drawn as '${shown.text}'")
              if (shown.text.isNotEmpty()) assertEquals(0, shown.offsetMapping.transformedToOriginal(0), "'$text', then '$now' is drawn as '${shown.text}'")
            }
          }
        }
      }
    }
    assertTrue(undrawn > 100, "$undrawn")
  }

  /** The order of the results sent ahead counts: one for `9` alone before the one for all digits (a guest whose filter hides that one). */
  @Test fun theFirstResultSentAheadThatFitsIsTheOneShown() {
    val nine = """[1,0,"9",{"t":"1•"}]"""
    val digit = """[1,0,"5",{"t":"15"},[1,0,0]]"""
    fun shown(first: String, second: String, now: String) = host("""{"t":"1","a":[$first,$second]}""", "1").filter(AnnotatedString(now)).text.text
    assertEquals("1•", shown(nine, digit, "19"))
    assertEquals("17", shown(nine, digit, "17"))
    assertEquals("19", shown(digit, nine, "19"))
  }

  /** The host reads 64 results sent ahead, and as many statements of what is visible: a wire cannot make a keystroke cost more. */
  @Test fun aHostReadsNoMoreThanTheDocumentedNumber() {
    val entries = (0 until 100).joinToString(",") { """[1,0,"$it",{"t":"shown $it"}]""" }
    val here = host("""{"t":"a","a":[$entries]}""", "a")
    assertEquals("shown 63", here.filter(AnnotatedString("a63")).text.text)
    assertEquals("a", here.filter(AnnotatedString("a64")).text.text)
    val visible = List(64) { "[1,0,-1,0]" } + "[7,-1,-1,0]"
    assertEquals("a", host("""{"t":"a","v":$visible}""", "a").filter(AnnotatedString("ab")).text.text)
    assertEquals("ab", host("""{"t":"a","v":${visible.drop(1)}}""", "a").filter(AnnotatedString("ab")).text.text)
  }

  private fun assertHidden(shown: String, mask: String, now: String) =
    assertEquals("", shown.replace(mask, ""), "'$now' with the mask '$mask' is drawn as '$shown'")

  /** A style stays on the characters it was on: grey for what is not typed. */
  @Test fun aStyleIsCarriedWithItsCharacters() {
    val here = host(listOf(asked(GuestDateDigits, "2512") to "2512")).single()
    val shown = here.filter(AnnotatedString("92512")).text
    assertEquals("925/12/YYYY", shown.text)
    assertEquals(listOf(AnnotatedString.Range(SpanStyle(color = Color.Gray), 6, 11)), shown.spanStyles)
  }
}
