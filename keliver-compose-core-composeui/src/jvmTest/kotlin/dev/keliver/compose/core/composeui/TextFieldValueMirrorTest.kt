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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.text.TextRange as ComposeTextRange
import androidx.compose.ui.text.input.TextFieldValue as ComposeValue
import androidx.compose.ui.text.input.getSelectedText as composeGetSelectedText
import androidx.compose.ui.text.input.getTextAfterSelection as composeGetTextAfterSelection
import androidx.compose.ui.text.input.getTextBeforeSelection as composeGetTextBeforeSelection
import dev.keliver.calls.composeui.GeneratedReplay
import dev.keliver.compose.ui.text.AnnotatedString
import dev.keliver.compose.ui.text.TextRange
import dev.keliver.compose.ui.text.input.TextFieldValue
import dev.keliver.compose.ui.text.input.getSelectedText
import dev.keliver.compose.ui.text.input.getTextAfterSelection
import dev.keliver.compose.ui.text.input.getTextBeforeSelection
import dev.keliver.compose.ui.text.input.textFieldValueWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlinx.serialization.json.Json

/**
 * Design §45.2, item 6: the guest's `TextFieldValue` against Compose's own, member by member, over a table of texts and selections
 * (a cursor, a range, a reversed one, one outside the text, with and without a composing region), and its wire through the host's
 * real replay.
 */
@OptIn(KeliverGeneratedApi::class)
class TextFieldValueMirrorTest {
  private val texts = listOf("", "a", "hello world")
  private val selections = listOf(0 to 0, 2 to 2, 1 to 4, 4 to 1, 0 to 11, 3 to 99, 99 to 99)
  private val compositions = listOf<Pair<Int, Int>?>(null, 0 to 1, 2 to 5)

  private fun forEachCase(block: (String, Pair<Int, Int>, Pair<Int, Int>?, ComposeValue, TextFieldValue) -> Unit) {
    for (text in texts) {
      for (sel in selections) {
        for (comp in compositions) {
          val real = ComposeValue(text, ComposeTextRange(sel.first, sel.second), comp?.let { ComposeTextRange(it.first, it.second) })
          val guest = TextFieldValue(text, TextRange(sel.first, sel.second), comp?.let { TextRange(it.first, it.second) })
          block(text, sel, comp, real, guest)
        }
      }
    }
  }

  private fun ComposeTextRange.pair() = start to end
  private fun TextRange.pair() = start to end

  @Test fun theFieldsAreComposes() {
    var cases = 0
    forEachCase { text, sel, comp, real, guest ->
      val at = "'$text' selection $sel composition $comp"
      assertEquals(real.text, guest.text, at)
      assertEquals(real.annotatedString.text, guest.annotatedString.text, at)
      assertEquals(real.selection.pair(), guest.selection.pair(), "$at: the selection kept inside the text")
      assertEquals(real.composition?.pair(), guest.composition?.pair(), at)
      assertEquals(real.toString(), guest.toString(), "$at: toString")
      cases++
    }
    assertEquals(texts.size * selections.size * compositions.size, cases)
  }

  @Test fun theSelectedTextAndItsSiblingsAreComposes() {
    forEachCase { text, sel, _, real, guest ->
      val at = "'$text' selection $sel"
      assertEquals(real.composeGetSelectedText().text, guest.getSelectedText().text, "$at: getSelectedText")
      for (max in listOf(0, 1, 3, 100)) {
        assertEquals(real.composeGetTextBeforeSelection(max).text, guest.getTextBeforeSelection(max).text, "$at: before $max")
        assertEquals(real.composeGetTextAfterSelection(max).text, guest.getTextAfterSelection(max).text, "$at: after $max")
      }
    }
  }

  @Test fun copyAndEqualityAreComposes() {
    forEachCase { text, sel, comp, real, guest ->
      val at = "'$text' selection $sel composition $comp"
      // copy keeps the field it does not name, and takes the new selection inside the new text.
      assertEquals(
        real.copy(text = "xy").let { Triple(it.text, it.selection.pair(), it.composition?.pair()) },
        guest.copy(text = "xy").let { Triple(it.text, it.selection.pair(), it.composition?.pair()) },
        "$at: copy(text)",
      )
      assertEquals(real.copy(selection = ComposeTextRange(1)).selection.pair(), guest.copy(selection = TextRange(1)).selection.pair(), "$at: copy(selection)")
      assertEquals<Any?>(real.copy(composition = null).composition, guest.copy(composition = null).composition, "$at: copy(composition = null)")
      assertEquals(real.copy(annotatedString = androidx.compose.ui.text.AnnotatedString("q")).text, guest.copy(annotatedString = AnnotatedString("q")).text, at)
      // equality: the same fields are equal, one field apart is not, the same on both sides.
      assertEquals(
        real == ComposeValue(text, ComposeTextRange(sel.first, sel.second), comp?.let { ComposeTextRange(it.first, it.second) }),
        guest == TextFieldValue(text, TextRange(sel.first, sel.second), comp?.let { TextRange(it.first, it.second) }),
        "$at: equals itself",
      )
      assertEquals(real == real.copy(text = real.text + "!"), guest == guest.copy(text = guest.text + "!"), "$at: equals another text")
      assertEquals(real.hashCode() == real.copy().hashCode(), guest.hashCode() == guest.copy().hashCode(), "$at: hashCode of a copy")
    }
    assertNotEquals(TextFieldValue("a", TextRange(0)), TextFieldValue("a", TextRange(1)))
    assertNotEquals(TextFieldValue("a", TextRange(1), TextRange(0, 1)), TextFieldValue("a", TextRange(1)))
  }

  @Test fun theDefaultsAreComposes() {
    assertEquals(ComposeValue().selection.pair(), TextFieldValue().selection.pair())
    assertEquals(ComposeValue("abc").toString(), TextFieldValue("abc").toString())
    assertEquals(null, TextFieldValue("abc").composition)
  }

  @Test fun theSaverRoundTripsAsComposesDoes() {
    val scope = SaverScope { true }
    val realSaver = ComposeValue.Saver
    val real = ComposeValue("hello", ComposeTextRange(1, 3), ComposeTextRange(0, 2))
    val guest = TextFieldValue("hello", TextRange(1, 3), TextRange(0, 2))
    val realBack = with(realSaver) { restore(with(realSaver) { scope.save(real) }!!) }!!
    val guestBack = with(TextFieldValue.Saver) { restore(with(TextFieldValue.Saver) { scope.save(guest) }!!) }!!
    assertEquals(realBack.text, guestBack.text)
    assertEquals(realBack.selection.pair(), guestBack.selection.pair())
    // Compose's Saver drops the composing region too.
    assertEquals(realBack.composition?.pair(), guestBack.composition?.pair())
  }

  @Test fun itCrossesAsCalls647And530And531AndTheHostBuildsComposes() {
    forEachCase { text, sel, comp, real, guest ->
      val at = "'$text' selection $sel composition $comp"
      val json = Json.parseToJsonElement(textFieldValueWire(guest).toString())
      val replayed = GeneratedReplay.replay(json) as ComposeValue
      assertEquals(real.text, replayed.text, at)
      assertEquals(real.selection.pair(), replayed.selection.pair(), "$at: the selection the host built")
      assertEquals(real.composition?.pair(), replayed.composition?.pair(), at)
    }
    assertEquals(
      """{"call":647,"args":{"text":"abc","selection":{"call":530,"args":{"index":2}}}}""",
      textFieldValueWire(TextFieldValue("abc", TextRange(2))).toString(),
    )
    assertEquals(
      """{"call":647,"args":{"text":"abcdef","selection":{"call":531,"args":{"start":1,"end":4}},"composition":{"call":531,"args":{"start":0,"end":2}}}}""",
      textFieldValueWire(TextFieldValue("abcdef", TextRange(1, 4), TextRange(0, 2))).toString(),
    )
  }

  @Test fun aValueWithAnnotationsIsRefusedLoudlyOnTheWire() {
    val styled = AnnotatedString("x", dev.keliver.compose.ui.text.SpanStyle())
    assertEquals("x", TextFieldValue(styled).text)
    assertFailsWith<IllegalArgumentException> { textFieldValueWire(TextFieldValue(styled)) }
  }
}
