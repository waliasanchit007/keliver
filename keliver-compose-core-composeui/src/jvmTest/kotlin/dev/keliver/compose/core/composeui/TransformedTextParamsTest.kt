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
      TransformedTextWire.of(garbageResult(), entries) to word(6)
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
          // Before the answers for the next texts are there, a text of the mask's character alone says nothing of a mask.
          if (text.any { it !in "*xX" }) assertHidden(alone[index].filter(AnnotatedString(now)).text.text, with, now)
        }
      }
    }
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
