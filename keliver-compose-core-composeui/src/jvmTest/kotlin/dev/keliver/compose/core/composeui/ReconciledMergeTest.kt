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

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * U76 (design §45.2): the chat case. The guest's own change (a clear on send, a formatter, a rejected character) made while the
 * user typed on, step by step: what the field shows on the way, the caret, the composing region, the events sent. The random sessions are
 * [TextFieldOracleTest]'s.
 */
class ReconciledMergeTest {
  private val echo = GuestApp("echo") { _, new -> new }

  private fun FieldRun.type(s: String) = s.forEach { act(Act.Type(it.toString())) }

  @Test fun typeSendAndTypeOnAtOnce() {
    for (values in listOf(false, true)) {
      val s = DelayedRun(echo, values)
      s.type("hello")
      s.act(Act.Send(keyboard = true))
      s.type("you")
      // The guest is 300 ms away: nothing has come back yet.
      assertEquals("helloyou", s.shown.text)
      repeat(8) {
        s.turn()
        assertEquals(if (it < 5) "helloyou" else "you", s.shown.text, "after $it: the sent text leaves once and does not come back")
        assertEquals(8, s.sent, "the merged text waits for the last answer")
      }
      s.drain()
      assertEquals("you", s.shown.text, "values=$values")
      assertEquals("you", s.guest)
      assertEquals(listOf("hello"), s.messages)
      assertEquals(9, s.sent, "one correction")
      assertEquals(TextRange(3), s.shown.selection, "the caret is after the user's own typing")
    }
  }

  @Test fun aSendWithNothingTypedAfterItSendsNothingMore() {
    for (values in listOf(false, true)) {
      val s = DelayedRun(echo, values)
      s.type("hello")
      s.act(Act.Send(keyboard = true))
      s.drain()
      assertEquals("", s.shown.text)
      assertEquals(5, s.sent)
    }
  }

  @Test fun aPasteAfterSendStays() {
    val s = DelayedRun(echo, values = false)
    s.type("hello")
    s.act(Act.Send(keyboard = true))
    s.act(Act.Type("world wide"))
    s.drain()
    assertEquals("world wide", s.shown.text)
    assertEquals("world wide", s.guest)
    assertEquals(listOf("hello"), s.messages)
  }

  @Test fun aFormatterTypedFasterThanItAnswers() {
    val spaced = GuestApp("spaced") { _, new -> new.filter(Char::isDigit).chunked(4).joinToString(" ") }
    for (lag in 0..3) {
      val s = DelayedRun(spaced, values = false)
      "4111111111111111".forEachIndexed { i, c ->
        s.type(c.toString())
        if (i % (lag + 1) == 0) s.turn()
      }
      s.drain()
      assertEquals("4111 1111 1111 1111", s.shown.text, "lag $lag")
      assertEquals(s.shown.text, s.guest)
    }
  }

  @Test fun aRejectingFilterEndsAsItsAnswerAllows() {
    val digits = GuestApp("digits") { _, new -> new.filter(Char::isDigit) }
    for (frameEvery in listOf(true, false)) {
      val s = DelayedRun(digits, values = false)
      s.type("12a3")
      if (!frameEvery) repeat(3) { s.guestStep(draw = false) }
      s.drain()
      assertEquals("123", s.shown.text, "frameEvery=$frameEvery")
      assertEquals("123", s.guest)
    }
  }

  /** A guest that refuses a whole value and keeps its old one: the refused character goes, the next one stays. */
  @Test fun aGuestThatKeepsItsOldValueOverARefusedCharacter() {
    val refuses = GuestApp("refuses") { old, new -> if (new.all(Char::isDigit)) new else old }
    for (values in listOf(false, true)) {
      val s = DelayedRun(refuses, values)
      s.type("12a3")
      s.drain()
      assertEquals("123", s.shown.text)
      assertEquals("123", s.guest)
    }
  }

  @Test fun aLateEchoOfAnEarlierTextIsNotTheGuestsChange() {
    val s = ReconciledText("", 0, framesAtOnce())
    val sent = mutableListOf<String>()
    s.current("", 0) { sent += it }
    for (t in listOf("a", "ab", "abc")) s.onValueChange(TextFieldValue(t, TextRange(t.length)))
    // A guest that applies the value a frame late: at its second event it shows the first.
    assertEquals("abc", s.current("a", 2) { sent += it }.text)
    assertEquals(listOf("a", "ab", "abc"), sent)
  }

  @Test fun aClearWhileAHindiWordIsComposing() {
    val s = DelayedRun(echo, values = true)
    s.type("hello")
    s.act(Act.Send(keyboard = true))
    s.act(Act.Compose("\u0928"))
    s.act(Act.Compose("\u0928\u092E"))
    repeat(6) { s.turn() }
    assertEquals("\u0928\u092E", s.shown.text)
    assertEquals(TextRange(0, 2), s.shown.composition, "the composing region moved with the user's text")
    assertEquals(TextRange(2), s.shown.selection)
    s.drain()
    assertEquals("\u0928\u092E", s.shown.text)
    assertEquals("\u0928\u092E", s.guest)
  }

  @Test fun aSurrogatePairIsNotSplit() {
    val grin = "\uD83D\uDE00"
    val wink = "\uD83D\uDE09"
    val s = DelayedRun(echo, values = false)
    s.act(Act.Type("hi $grin"))
    s.turn()
    s.act(Act.Set("hi "))
    s.act(Act.Type(wink))
    s.drain()
    assertEquals("hi $wink", s.shown.text)
  }

  /**
   * U87, the host's half only: given a clear that is drawn before the keystrokes behind it are handled, the field puts the two together.
   * The simulator does the holding here. That a real guest holds them is `GuestEventsTest`'s (keliver-nav-testing) and `EventQueueTest`'s.
   */
  @Test fun aClearDrawnBeforeTheKeystrokesBehindItIsMergedWithThem() {
    for (values in listOf(false, true)) {
      for (keyboard in listOf(false, true)) {
        val s = DelayedRun(echo, values)
        s.type("hello")
        s.drain()
        s.act(Act.Send(keyboard))
        s.type("you")
        s.guestStallHolding()
        s.drain()
        assertEquals(listOf("hello"), s.messages)
        assertEquals("you", s.shown.text, "values=$values keyboard=$keyboard")
        assertEquals("you", s.guest)
      }
    }
  }

  /**
   * The same without that runtime (a bundle built with 0.5.0): the guest clears on Send and handles the keystrokes typed since before
   * it draws, so the clear is never drawn: each of those events sets the value back, what the guest draws is an echo, and the sent
   * text is back.
   */
  @Test fun aClearNeverDrawnBringsTheSentTextBack() {
    val s = DelayedRun(echo, values = false)
    s.type("hello")
    s.drain()
    s.act(Act.Send(keyboard = true))
    s.type("you")
    s.guestStall()
    s.drain()
    assertEquals(listOf("hello"), s.messages)
    assertEquals("helloyou", s.shown.text)
    assertTrue(s.guest == s.shown.text)
  }
}
