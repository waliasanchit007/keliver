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
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * U76 (design §45.2): the chat case. The guest's own change (a clear on send, a formatter, a rejected character) made while the
 * user typed on is applied together with that typing. The guest here is a queue of events handled one at a time, its frames a queue
 * the host reads later (so it is as slow as the test likes), and the frame clock is manual: nothing here reads a clock.
 */
class ReconciledMergeTest {
  private object Send

  /**
   * [rule] is what the guest's `onValueChange` sets the value to; [Send] is its keyboard action, which records and clears the value.
   * A guest's frame carries its value and answered count. Frames may be coalesced on the way (the host draws only the newest),
   * except one that carries a clear: see [aClearTheHostNeverSawIsOverwritten] for that limit.
   */
  private class Sim(private val rule: (String) -> String, private val values: Boolean = false) {
    private val frames = ArrayDeque<() -> Unit>()
    private val uplink = ArrayDeque<Any>()
    private val downlink = ArrayDeque<Frame>()
    private class Frame(val value: String, val answered: Int, val cleared: Boolean)

    var guest = ""
      private set
    private var answered = 0
    val messages = mutableListOf<String>()
    private var shownValue = ""
    private var shownAnswered = 0
    private val box: ReconciledText = if (values) {
      ReconciledText(TextFieldValue(""), 0) { frames += it }
    } else {
      ReconciledText("", 0) { frames += it }
    }

    val local: TextFieldValue
      get() = if (values) {
        box.currentValue(TextFieldValue(shownValue, TextRange(shownValue.length)), shownAnswered) { uplink += it.text }
      } else {
        box.current(shownValue, shownAnswered) { uplink += it }
      }

    val text get() = local.text

    fun change(new: TextFieldValue) {
      local
      box.onValueChange(new)
    }

    fun type(c: String) {
      val t = text
      change(TextFieldValue(t + c, TextRange(t.length + c.length)))
    }

    /** What the generated renderer does: what is held goes first, then the action. */
    fun send() {
      local
      box.flushHeld()
      uplink += Send
    }

    /** The guest handles one event, then draws a frame (unless [draw] is false: it was still busy). */
    fun guestStep(draw: Boolean = true) {
      val e = uplink.removeFirstOrNull() ?: return
      var cleared = false
      if (e is String) {
        answered++
        guest = rule(e)
      } else {
        messages += guest
        guest = ""
        cleared = true
      }
      if (draw || cleared || uplink.isEmpty()) downlink += Frame(guest, answered, cleared)
    }

    fun hostStep(coalesce: Int = 0) {
      var skip = coalesce
      while (skip-- > 0 && downlink.size > 1 && !downlink.first().cleared) downlink.removeFirst()
      val f = downlink.removeFirstOrNull() ?: return
      shownValue = f.value
      shownAnswered = f.answered
      local
    }

    fun frame() {
      local
      val now = frames.toList()
      frames.clear()
      now.forEach { it() }
    }

    val idle get() = uplink.isEmpty() && downlink.isEmpty() && frames.isEmpty()

    fun drain() {
      var n = 0
      while (!idle) {
        guestStep()
        hostStep()
        frame()
        check(n++ < 10_000) { "does not settle: uplink ${uplink.size}, downlink ${downlink.size}" }
      }
      local
    }

    /** Everything the guest has to do, then every frame it drew, one at a time. */
    fun guestAll() {
      while (uplink.isNotEmpty()) guestStep()
    }

    /** One event handled and its frame drawn and seen, for each event queued now. */
    fun answerEach() = repeat(uplink.size) {
      guestStep()
      hostStep()
      frame()
    }

    fun hostFrameAll() {
      while (downlink.isNotEmpty()) hostStep()
    }
  }

  private val echo: (String) -> String = { it }

  private fun Sim.typeAll(s: String) = s.forEach { type(it.toString()) }

  @Test fun typeSendAndTypeOnAtOnce() {
    for (values in listOf(false, true)) {
      val s = Sim(echo, values)
      s.typeAll("hello")
      s.send()
      s.typeAll("you")
      // The guest is 300 ms away: nothing has come back yet.
      assertEquals("helloyou", s.text)
      // Its answers arrive one event at a time, as the network delivers them.
      repeat(8) {
        s.guestStep()
        s.hostStep()
        s.frame()
        assertTrue(s.text == "you" || it < 5, "the sent text came back: ${s.text} at $it")
      }
      s.drain()
      assertEquals("you", s.text, "values=$values")
      assertEquals("you", s.guest)
      assertEquals(listOf("hello"), s.messages)
      assertEquals(TextRange(3), s.local.selection, "the caret is after the user's own typing")
    }
  }

  @Test fun aPasteAfterSendStays() {
    val s = Sim(echo)
    s.typeAll("hello")
    s.send()
    s.change(TextFieldValue("helloworld wide", TextRange(15)))
    s.drain()
    assertEquals("world wide", s.text)
    assertEquals("world wide", s.guest)
    assertEquals(listOf("hello"), s.messages)
  }

  @Test fun aPhoneSpaceWhileTheNextDigitIsTyped() {
    val spaced: (String) -> String = { it.filter(Char::isDigit).chunked(5).joinToString(" ") }
    val s = Sim(spaced)
    s.typeAll("98765")
    repeat(5) { s.guestStep() }
    s.typeAll("4")
    s.hostFrameAll()
    s.typeAll("3")
    s.drain()
    assertEquals("98765 43", s.text)
    assertEquals("98765 43", s.guest)
  }

  @Test fun aFormatterTypedFasterThanItAnswers() {
    val spaced: (String) -> String = { it.filter(Char::isDigit).chunked(4).joinToString(" ") }
    for (lag in 0..3) {
      val s = Sim(spaced)
      "4111111111111111".forEach {
        s.type(it.toString())
        if (s.guest.length % (lag + 1) == 0) {
          s.guestStep()
          s.hostStep()
        }
      }
      s.drain()
      assertEquals("4111 1111 1111 1111", s.text, "lag $lag")
      assertEquals(s.text, s.guest)
    }
  }

  @Test fun aRejectingFilterEndsAsItsAnswerAllows() {
    val digits: (String) -> String = { it.filter(Char::isDigit) }
    for (frameEvery in listOf(true, false)) {
      val s = Sim(digits)
      s.typeAll("12a3")
      if (frameEvery) {
        repeat(3) {
          s.guestStep()
          s.hostStep()
          s.frame()
        }
      }
      s.drain()
      assertEquals("123", s.text, "frameEvery=$frameEvery")
      assertEquals("123", s.guest)
    }
  }

  /** A guest that refuses a whole value and keeps its old one: the refused character goes, the next one stays. */
  @Test fun aGuestThatKeepsItsOldValueOverARefusedCharacter() {
    var last = ""
    val s = Sim({ v -> if (v.all(Char::isDigit)) v.also { last = it } else last })
    s.typeAll("12a3")
    repeat(3) {
      s.guestStep()
      s.hostStep()
      s.frame()
    }
    s.drain()
    assertEquals("123", s.text)
    assertEquals("123", s.guest)
  }

  @Test fun aLateEchoOfAnEarlierTextIsNotTheGuestsChange() {
    val s = ReconciledText("")
    val sent = mutableListOf<String>()
    s.current("", 0) { sent += it }
    for (t in listOf("a", "ab", "abc")) s.onValueChange(TextFieldValue(t, TextRange(t.length)))
    // A guest that applies the value a frame late: at its second event it shows the first.
    assertEquals("abc", s.current("a", 2) { sent += it }.text)
    assertEquals(listOf("a", "ab", "abc"), sent)
  }

  @Test fun aClearWhileAHindiWordIsComposing() {
    val s = Sim(echo, values = true)
    s.typeAll("hello")
    s.send()
    s.change(TextFieldValue("helloन", TextRange(6), TextRange(5, 6)))
    s.change(TextFieldValue("helloनम", TextRange(7), TextRange(5, 7)))
    repeat(6) { s.guestStep() }
    s.hostFrameAll()
    s.frame()
    assertEquals("नम", s.text)
    assertEquals(TextRange(0, 2), s.local.composition, "the composing region moved with the user's text")
    assertEquals(TextRange(2), s.local.selection)
    s.drain()
    assertEquals("नम", s.text)
    assertEquals("नम", s.guest)
  }

  @Test fun anOverlapIsTheUsers() {
    assertNull(mergeTextChanges("hello", "", TextFieldValue("heXllo", TextRange(3))))
    assertNull(mergeTextChanges("ab", "AB", TextFieldValue("abc", TextRange(3))), "a rewrite beside the typing")
    val merged = assertNotNull(mergeTextChanges("12a", "12", TextFieldValue("12a3", TextRange(4))))
    assertEquals("123", merged.text)
    assertEquals(TextRange(3), merged.selection)
    // A letter typed into a run of itself is where the caret says.
    assertEquals("Xaaaa", assertNotNull(mergeTextChanges("aaa", "Xaaa", TextFieldValue("aaaa", TextRange(1)))).text)
  }

  @Test fun aSurrogatePairIsNotSplit() {
    val grin = "\uD83D\uDE00"
    val wink = "\uD83D\uDE09"
    val merged = assertNotNull(mergeTextChanges("hi $grin", "hi ", TextFieldValue("hi $grin$wink", TextRange(7))))
    assertEquals("hi $wink", merged.text)
  }

  /**
   * The limit (design §45.2): the guest clears on Send and handles the keystrokes typed since before it draws, so the clear is
   * never drawn: each of those events sets the value back and the sent text returns. Only a wire change could tell the host.
   */
  @Test fun aClearTheHostNeverSawIsOverwritten() {
    val s = Sim(echo)
    s.typeAll("hello")
    s.guestAll()
    s.hostFrameAll()
    s.send()
    s.typeAll("you")
    repeat(3) { s.guestStep(draw = false) }
    s.guestStep(draw = false)
    s.drain()
    // The frame with the clear is drawn by this Sim's guest (cleared frames always are); a real one that handled the Send and the
    // keys in one go would draw only the last.
    assertEquals("you", s.text)
  }

  /** Thousands of interleavings of typing, Send and the guest's and host's turns: no character lost or doubled. */
  @Test fun randomInterleavingsOfAChatNeverLoseOrDoubleACharacter() {
    repeat(4000) { seed ->
      val r = Random(seed)
      val values = seed % 2 == 0
      val s = Sim(echo, values)
      val typed = StringBuilder()
      var next = 0
      var sendAllowed = true
      val log = mutableListOf<String>()
      repeat(80) {
        when (r.nextInt(10)) {
          0, 1, 2 -> {
            val c = ('a' + (next++ % 26)).toString() + if (r.nextBoolean()) "" else ('A' + (next++ % 26)).toString()
            typed.append(c)
            s.type(c)
            log += "type $c"
          }
          3 -> if (sendAllowed) {
            s.send()
            sendAllowed = false
            log += "send"
          }
          4, 5, 6 -> s.guestStep(draw = r.nextInt(3) > 0).also { log += "guest" }
          7, 8 -> s.hostStep(coalesce = r.nextInt(3)).also { log += "host" }
          else -> s.frame().also { log += "frame" }
        }
        // A second Send before the first one's correction has reached the guest sends the old text again (a stated limit).
        if (s.idle) sendAllowed = true
      }
      s.drain()
      assertEquals(typed.toString(), s.messages.joinToString("") + s.text, "seed $seed values=$values $log")
      assertEquals(s.text, s.guest, "seed $seed values=$values $log")
    }
  }

  @Test fun randomInterleavingsOfAFormatterAndAFilterEndEqualAndComplete() {
    val rules = listOf<Pair<String, (String) -> String>>(
      "filter" to { it.filter(Char::isDigit) },
      "spacer" to { it.filter(Char::isDigit).chunked(3).joinToString(" ") },
    )
    for ((name, rule) in rules) {
      repeat(3000) { seed ->
        val r = Random(seed)
        val values = seed % 2 == 0
        val s = Sim(rule, values)
        val digits = StringBuilder()
        var next = 0
        repeat(50) {
          when (r.nextInt(9)) {
            0, 1, 2 -> {
              if (r.nextInt(5) == 0) {
                s.type("x")
              } else {
                val d = (next++ % 10).toString()
                digits.append(d)
                s.type(d)
              }
            }
            3, 4, 5 -> s.guestStep(draw = r.nextInt(3) > 0)
            6, 7 -> s.hostStep(coalesce = r.nextInt(3))
            else -> s.frame()
          }
        }
        s.drain()
        assertEquals(digits.toString(), s.text.filter(Char::isDigit), "$name seed $seed values=$values")
        assertEquals(s.text, s.guest, "$name seed $seed values=$values")
        assertEquals(rule(s.text), s.text, "$name seed $seed values=$values")
      }
    }
  }
}
