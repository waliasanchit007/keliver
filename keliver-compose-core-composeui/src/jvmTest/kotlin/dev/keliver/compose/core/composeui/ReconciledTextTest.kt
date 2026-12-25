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
import kotlin.test.assertNull

/**
 * MS4-17 (H1, N1): the reconciliation of a `String` field's host text with the guest's value and its count of handled
 * events (`answered`), without a composition.
 */
class ReconciledTextTest {
  private val sent = mutableListOf<String>()
  private fun field(initial: String = "") = ReconciledText(initial, 0, framesAtOnce()).also { it.current(initial, 0) { text -> sent += text } }

  private fun ReconciledText.type(text: String, caret: Int = text.length, composition: TextRange? = null) =
    onValueChange(TextFieldValue(text, TextRange(caret), composition))

  private fun ReconciledText.show(guest: String, answered: Int) = current(guest, answered) { }

  @Test fun twoKeystrokesBeforeTheGuestAnswersAreBothKept() {
    val f = field()
    f.type("a")
    f.type("ab")
    assertEquals(listOf("a", "ab"), sent)
    // The guest has not answered: its value is still "".
    assertEquals("ab", f.show("", 0).text)
    // The answers arrive in order: the local value stays.
    assertEquals("ab", f.show("a", 1).text)
    assertEquals("ab", f.show("ab", 2).text)
    assertEquals(0, f.unanswered(2))
  }

  @Test fun anEchoKeepsTheCompositionAndTheSelection() {
    val f = field()
    f.type("ab", caret = 2, composition = TextRange(0, 2))
    val echoed = f.show("ab", 1)
    assertEquals(TextRange(0, 2), echoed.composition, "the IME's composing region survives the echo")
    assertEquals(TextRange(2), echoed.selection)
  }

  @Test fun anOldAnswerDoesNotUndoANewerKeystroke() {
    val f = field()
    f.type("a")
    f.type("ab")
    f.type("abc")
    assertEquals("abc", f.show("a", 1).text)
    assertEquals(2, f.unanswered(1))
  }

  @Test fun aDigitsFilterThatKeepsItsValueReverts() {
    val f = field("12")
    f.type("12a")
    // The handler ran (answered 1) and kept "12": the guest's value did not change, and the host adopts it.
    assertEquals("12", f.show("12", 1).text)
  }

  @Test fun aLengthCapAtTheLimitReverts() {
    val f = field("abcde")
    f.type("abcdef")
    assertEquals("abcde", f.show("abcde", 1).text)
  }

  @Test fun aHandlerThatDoesNothingKeepsTheFieldEmpty() {
    val f = field("")
    f.type("a")
    assertEquals("", f.show("", 1).text)
  }

  @Test fun anUppercaseGuestWithAKeystrokeBetweenAnswersEndsWithABC() {
    val f = field()
    f.type("a")
    f.type("ab")
    // The answer to the first event arrives: older than the last one sent, so the local text stays (no flicker).
    assertEquals("ab", f.show("A", 1).text)
    f.type("abc")
    assertEquals("abc", f.show("AB", 2).text)
    val last = f.show("ABC", 3)
    assertEquals("ABC", last.text)
    assertEquals(TextRange(3), last.selection, "caret at the end")
  }

  @Test fun aResetAfterAnEventsThatNetToTheSameTextIsAdopted() {
    val f = field()
    f.type("a")
    f.type("")
    f.type("a")
    // The guest handled all three in one frame and ended on "a".
    assertEquals("a", f.show("a", 3).text)
    // Then a Send resets it: no event, a new value.
    val cleared = f.show("", 3)
    assertEquals("", cleared.text)
    assertEquals(TextRange(0), cleared.selection)
    assertNull(cleared.composition)
  }

  @Test fun aSelectionOnlyChangeStaysOnTheHost() {
    val f = field("abc")
    f.onValueChange(TextFieldValue("abc", TextRange(1)))
    assertEquals(emptyList(), sent)
    assertEquals(TextRange(1), f.show("abc", 0).selection)
  }

  @Test fun aGuestChangeClampsASelectionThatIsNotAtTheEnd() {
    val f = field("hello")
    f.onValueChange(TextFieldValue("hello", TextRange(1, 4)))
    val adopted = f.show("hi", 0)
    assertEquals("hi", adopted.text)
    assertEquals(TextRange(1, 2), adopted.selection)
  }

  /** Review R1: a field made anew over a guest widget that already answered 7 events counts from 7. */
  @Test fun aFieldMadeAnewOverAGuestThatAlreadyAnsweredKeepsTheFirstKeystroke() {
    val f = ReconciledText("hello", initialAnswered = 7, framesAtOnce())
    f.current("hello", 7) { text -> sent += text }
    f.type("hellox")
    assertEquals(listOf("hellox"), sent)
    assertEquals("hellox", f.show("hello", 7).text)
    // The guest answers the keystroke: 8 handled.
    assertEquals("hellox", f.show("hellox", 8).text)
  }

  /** §58: a field that reports its text only (`SearchBarDefaults.InputField`): the caret is found from the edit. */
  @Test fun theCaretIsBehindTheEdit() {
    assertEquals(3, caretAfterEdit("", "abc"), "typed into an empty field")
    assertEquals(2, caretAfterEdit("ac", "abc"), "in the middle")
    assertEquals(1, caretAfterEdit("abc", "ac"), "deleted")
    assertEquals(3, caretAfterEdit("aa", "aaa"), "a repeated letter: the last place")
    assertEquals(0, caretAfterEdit("abc", ""), "cleared")
    assertEquals(5, caretAfterEdit("a one", "a by one"), "a word pasted")
    assertEquals(3, caretAfterEdit("abc", "abc"), "nothing changed")
  }

  @Test fun textAloneIsReconciledAsAWholeValueIs() {
    val f = field()
    f.onTextChange("a")
    f.onTextChange("ab")
    assertEquals(listOf("a", "ab"), sent)
    assertEquals("ab", f.show("a", 1).text)
    // The owner writes capitals.
    assertEquals("AB", f.show("AB", 2).text)
  }

  @Test fun aRecompositionWithTheOldGuestValueChangesNothingWhileAnEventIsUnanswered() {
    val f = field()
    f.type("a")
    assertEquals("a", f.show("", 0).text)
    assertEquals("a", f.show("", 0).text)
  }
}
