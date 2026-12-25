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
import dev.keliver.compose.wire.TextFieldValueWire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * U76 (design §45.2): the reconciliation of a `TextFieldValue` field's host value (text, selection, composition) with the guest's and its
 * count of handled events. The frame is a manual one (nothing here reads a clock): [frame] runs what was asked for the next frame.
 */
class ReconciledValueTest {
  private val sent = mutableListOf<TextFieldValue>()
  private val frames = ArrayDeque<(Long) -> Unit>()
  private var now = 0L

  /** The host's next frame, [after] the one before. */
  private fun frame(after: Long = FRAME) {
    now += after
    val asked = frames.toList()
    frames.clear()
    asked.forEach { it(now) }
  }

  private fun field(initial: TextFieldValue = TextFieldValue("")) =
    ReconciledText(initial, 0) { block -> frames += block }.also { it.currentValue(initial, 0) { v -> sent += v } }

  private fun ReconciledText.type(text: String, caret: Int = text.length, composition: TextRange? = null) =
    onValueChange(TextFieldValue(text, TextRange(caret), composition))

  private fun ReconciledText.show(guest: TextFieldValue, answered: Int) = currentValue(guest, answered) { v -> sent += v }

  private fun v(text: String, sel: Int = text.length, selEnd: Int = sel, comp: TextRange? = null) =
    TextFieldValue(text, TextRange(sel, selEnd), comp)

  @Test fun theWireRoundTripsTextSelectionAndComposition() {
    val a = TextFieldValue("héllo", TextRange(4, 1), TextRange(0, 2))
    assertEquals(a, a.toWire().toCompose())
    assertEquals(TextFieldValue("x", TextRange(0)), TextFieldValue("x", TextRange(0)).toWire().toCompose())
    assertNull(TextFieldValue("x").toWire().toCompose().composition)
    val json = TextFieldValueWire.Codec.toJson(a.toWire())
    assertEquals(a.toWire(), TextFieldValueWire.Codec.fromJson(json))
  }

  @Test fun fastTypingBeforeTheGuestAnswersLosesNothing() {
    val f = field()
    f.type("a")
    f.type("ab")
    f.type("abc")
    assertEquals(listOf("a", "ab", "abc"), sent.map { it.text })
    // Answers arrive late and in order; the local value never goes back.
    assertEquals("abc", f.show(v(""), 0).text)
    assertEquals("abc", f.show(v("a"), 1).text)
    assertEquals("abc", f.show(v("ab"), 2).text)
    assertEquals("abc", f.show(v("abc"), 3).text)
  }

  @Test fun anEchoKeepsTheCompositionAndTheSelection() {
    val f = field()
    f.type("ab", caret = 2, composition = TextRange(0, 2))
    val echoed = f.show(v("ab", comp = TextRange(0, 2)), 1)
    assertEquals(TextRange(0, 2), echoed.composition)
    // The guest answered with the text only (it dropped the region): still the echo of the text, but not equal to what was sent: adopted.
    val dropped = f.show(v("ab"), 1)
    assertNull(dropped.composition)
  }

  @Test fun theGuestsFormattingIsAdoptedWithItsCursor() {
    val f = field()
    f.type("98765")
    // A phone formatter answers with its text and the cursor at the end.
    val formatted = f.show(v("98765-", 6), 1)
    assertEquals("98765-", formatted.text)
    assertEquals(TextRange(6), formatted.selection)
    // The echo of that answer on the next composition changes nothing.
    assertEquals(formatted, f.show(v("98765-", 6), 1))
  }

  @Test fun aRejectedCharacterRevertsOnceTheGuestAnswered() {
    val f = field(v("12"))
    f.type("12x")
    assertEquals("12x", f.show(v("12"), 0).text)
    // Answered, and its value is still "12": late, or the character is rejected. Eight frames later nothing newer came: it is rejected.
    assertEquals("12x", f.show(v("12"), 1).text)
    repeat(7) { frame() }
    assertEquals("12x", f.show(v("12"), 1).text)
    frame()
    assertEquals("12", f.show(v("12"), 1).text)
    assertEquals(1, sent.size, "nothing to tell the guest")
  }

  /** How long a refused character stays, in milliseconds after the first frame that could count, with a frame every [every]. */
  private fun wait(every: Long, pause: Long = 0): Long {
    val f = field(v("12"))
    f.type("12x")
    f.show(v("12"), 1)
    frame(every)
    val from = now
    if (pause > 0) frame(pause)
    while (f.show(v("12"), 1).text == "12x") frame(every)
    return (now - from - pause) / 1_000_000
  }

  /** The wait is the guest's time to draw, not a number of the screen's frames. */
  @Test fun aFastScreenWaitsAsLongAsASlowOne() {
    assertEquals(116, wait(FRAME))
    assertEquals(116, wait(FRAME / 2))
    assertEquals(133, wait(FRAME * 2), "at 30 Hz a frame longer")
  }

  /** No frame comes while the app is paused, and the guest draws nothing then either: at most one long frame counts. */
  @Test fun aPauseDoesNotCount() {
    assertEquals(66, wait(FRAME, pause = 60_000_000_000), "50 of its milliseconds count")
  }

  @Test fun aRejectedCharacterRevertsSoonerWithAGuestThatDrewACharacterAtOnce() {
    val f = field(v("1"))
    f.type("12")
    f.show(v("12"), 1)
    f.type("12x")
    assertEquals("12x", f.show(v("12"), 2).text)
    frame()
    frame()
    assertEquals("12", f.show(v("12"), 2).text)
  }

  /** The field is drawn a frame after a late answer is judged: a key pressed in between is typed into what is on the screen. */
  @Test fun aKeyPressedBeforeTheAdoptedTextIsDrawnIsTypedIntoWhatIsShown() {
    val f = field()
    for (t in listOf("h", "he", "hel", "hell", "hello")) f.type(t)
    // The state behind the field lands late: at the fifth event it still shows the fourth.
    assertEquals("hello", f.show(v("hell"), 5).text)
    repeat(8) { frame() }
    // Not drawn since: the screen still says "hello".
    f.type("helloy")
    assertEquals("helloy", sent.last().text)
    // Now it lands: no second "o".
    assertEquals("helloy", f.show(v("hello"), 5).text)
    assertEquals("helloy", f.show(v("helloy"), 6).text)
    frame()
    frame()
    assertEquals("helloy", sent.last().text)
    assertEquals(6, sent.size)
  }

  @Test fun aCaretMovedBeforeAFormatIsKeptBesideItsCharacter() {
    val f = field()
    f.type("9876543")
    f.type("9876543", caret = 2)
    val formatted = f.show(v("98765-43"), 1)
    assertEquals("98765-43", formatted.text)
    assertEquals(TextRange(2), formatted.selection)
    frame()
    assertEquals(v("98765-43", 2), sent.last(), "the guest hears of it")
  }

  @Test fun aCaretMovedBeforeAFormatIsAfterASeparatorPutInThere() {
    val f = field()
    f.type("98765432")
    f.type("98765432", caret = 5)
    assertEquals(TextRange(6), f.show(v("98765-432"), 1).selection)
  }

  /** The character the caret was at is gone: the guest's own selection. */
  @Test fun aCaretMovedBeforeAFormatThatTookItsCharacterIsTheGuests() {
    val f = field()
    f.type("abcd")
    f.type("abcd", caret = 1)
    assertEquals(TextRange(3), f.show(v("xyz"), 1).selection)
  }

  /** Whatever held the text a field had before the guest cleared it: nothing does, half a second later ([TextFieldMachine], rule 10). */
  @Test fun aClearedTextIsNotKept() {
    for (values in listOf(false, true)) {
      // The guest drew all of it before the clear, all but the last letter, or nothing.
      for (drawn in listOf(6, 5, 0)) {
        val m = TextFieldMachine(TextFieldValue(""), 0, values)
        val typed = "secret"
        for (i in 1..typed.length) {
          m.edit(v(typed.take(i)))
          if (i <= drawn) m.answer(i, v(typed.take(i)))
        }
        m.flush(action = true)
        m.answer(typed.length, v(""))
        assertEquals("", m.shown.text)
        var frames = 0
        while (m.waiting || m.forgets) m.frame(++frames * FRAME)
        assertTrue(frames <= 31, "$frames frames")
        val held = stringsIn(m).filter { it.length > 1 && it in typed }
        assertEquals(emptyList(), held, "values=$values drawn=$drawn")
      }
    }
  }

  /** Every text reachable from [root], through Keliver's and Compose's objects and the collections. */
  private fun stringsIn(root: Any): Set<String> {
    val found = mutableSetOf<String>()
    val seen = java.util.IdentityHashMap<Any, Unit>()
    fun visit(o: Any?) {
      if (o == null || seen.put(o, Unit) != null) return
      when {
        o is String -> found += o
        o is Map<*, *> -> o.forEach { (k, x) -> listOf(k, x).forEach(::visit) }
        o is Iterable<*> -> o.forEach(::visit)
        o.javaClass.name.startsWith("dev.keliver") || o.javaClass.name.startsWith("androidx.") -> {
          var c: Class<*>? = o.javaClass
          while (c != null && c != Any::class.java) {
            c.declaredFields.filter { !it.type.isPrimitive && !java.lang.reflect.Modifier.isStatic(it.modifiers) }.forEach {
              it.isAccessible = true
              visit(it.get(o))
            }
            c = c.superclass
          }
        }
      }
    }
    visit(root)
    return found
  }

  @Test fun aCaretMoveBetweenAKeystrokeAndItsAnswerStays() {
    val f = field()
    f.type("abc")
    // The user moves the caret to 1 before the answer: a selection event, held for the frame.
    f.type("abc", caret = 1)
    assertTrue(f.hasPendingSelection)
    assertEquals(1, sent.size)
    val shown = f.show(v("abc"), 1)
    assertEquals(TextRange(1), shown.selection, "the echo of the keystroke does not undo the caret move")
    frame()
    assertEquals(2, sent.size)
    assertEquals(TextRange(1), sent.last().selection)
  }

  @Test fun aCaretDragIsAtMostOneMessagePerFrame() {
    val f = field(v("hello world", 0))
    for (i in 1..40) f.type("hello world", caret = i % 11)
    assertEquals(0, sent.size, "nothing is sent before the frame")
    assertEquals(1, frames.size, "one frame callback however many moves")
    frame()
    assertEquals(1, sent.size)
    assertEquals(TextRange(40 % 11), sent.single().selection)
    // The next drag, the next frame (once the guest has answered the first).
    f.show(v("hello world", 40 % 11), 1)
    f.type("hello world", caret = 3)
    f.type("hello world", caret = 4)
    frame()
    assertEquals(2, sent.size)
  }

  @Test fun aTextEventNeverWaitsBehindACaretMove() {
    val f = field(v("ab"))
    f.type("ab", caret = 0)
    assertTrue(f.hasPendingSelection)
    f.type("xab", caret = 1)
    // The keystroke went out at once, with the newest selection, and the pending move is gone with it.
    assertEquals(listOf("xab"), sent.map { it.text })
    assertEquals(TextRange(1), sent.single().selection)
    assertFalse(f.hasPendingSelection)
    frame()
    assertEquals(1, sent.size, "the frame sends nothing more")
  }

  @Test fun anImesCommitIsSentAtOnceAheadOfItsSend() {
    val f = field()
    f.type("hello", composition = TextRange(0, 5))
    // The commit: the same text and caret, no composing region. It leaves now, not on a frame, so the Send that follows is behind it.
    f.type("hello")
    assertEquals(listOf(TextRange(0, 5), null), sent.map { it.composition })
    assertFalse(f.hasPendingSelection)
  }

  @Test fun aSelectionMoveWaitsWhileTheGuestIsBehindUnlessTheFieldSendsSomethingElse() {
    val f = field()
    f.type("abc")
    f.type("abc", caret = 1)
    frame()
    assertEquals(1, sent.size, "held: the guest has not answered the keystroke")
    f.show(v("abc"), 1)
    frame()
    assertEquals(listOf(TextRange(3), TextRange(1)), sent.map { it.selection })
    // Held again, then flushed by the field's own event (a keyboard action, a focus change) or by leaving.
    f.type("abc", caret = 2)
    f.flushHeld(action = true)
    assertEquals(TextRange(2), sent.last().selection)
    assertEquals(3, sent.size)
    f.flushHeld(action = false)
    assertEquals(3, sent.size, "nothing left to send")
  }

  @Test fun aMoveBackToWhatTheGuestHasSendsNothing() {
    val f = field(v("ab", 2))
    f.type("ab", caret = 0)
    f.type("ab", caret = 2)
    frame()
    assertEquals(0, sent.size)
  }

  @Test fun theGuestSelectsAllOnFocusWhileIdle() {
    val f = field(v("hello", 5))
    val all = f.show(v("hello", 0, 5), 0)
    assertEquals(TextRange(0, 5), all.selection)
    // The user then moves the caret: kept, and the same guest value on the next composition does not undo it.
    f.type("hello", caret = 2)
    assertEquals(TextRange(2), f.show(v("hello", 0, 5), 0).selection)
    frame()
    assertEquals(TextRange(2), sent.last().selection)
  }

  @Test fun aGuestSelectionOverTheSameTextLosesToAnUnsentCaretMove() {
    val f = field(v("hello", 5))
    f.type("hello", caret = 1)
    assertEquals(TextRange(1), f.show(v("hello", 0, 5), 0).selection)
  }

  @Test fun aSlowGuestThatAnswersLateLosesAndReordersNothing() {
    val f = field()
    val typed = "hello"
    for (i in 1..typed.length) f.type(typed.take(i))
    assertEquals(typed.length, sent.size)
    assertEquals(typed.take(1), sent.first().text)
    // The guest's answers, 300 ms late, one by one (the guest's value trails): the field never shows anything shorter.
    for (n in 1..typed.length) assertEquals(typed, f.show(v(typed.take(n)), n).text)
    assertEquals(0, frames.size)
  }

  @Test fun aDeletionAndAPasteAreTextEvents() {
    val f = field(v("hello"))
    f.type("hell", caret = 4)
    f.type("hellfoobar", caret = 10)
    assertEquals(listOf("hell", "hellfoobar"), sent.map { it.text })
    assertEquals("hellfoobar", f.show(v("hell"), 1).text)
    assertEquals("hellfoobar", f.show(v("hellfoobar"), 2).text)
  }

  @Test fun aFieldBackInTheCompositionCountsFromWhatTheGuestAnswered() {
    val f = ReconciledText(v("hello"), 7) { block -> frames += block }
    f.currentValue(v("hello"), 7) { sent += it }
    f.type("hello!")
    assertEquals("hello!", f.show(v("hello"), 7).text)
    f.show(v("hello"), 8)
    repeat(8) { frame() }
    assertEquals("hello", f.show(v("hello"), 8).text, "answered the one keystroke and kept 'hello'")
  }

  @Test fun theStringFieldIsUnchanged() {
    val strings = mutableListOf<String>()
    val f = ReconciledText("", 0, framesAtOnce())
    f.current("", 0) { strings += it }
    f.onValueChange(TextFieldValue("a", TextRange(1)))
    f.onValueChange(TextFieldValue("a", TextRange(0)))
    assertEquals(listOf("a"), strings, "a String field never reports a selection move")
  }
}
