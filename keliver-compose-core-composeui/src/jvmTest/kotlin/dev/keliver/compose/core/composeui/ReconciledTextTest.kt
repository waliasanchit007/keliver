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

/** MS4-17 (H1): the reconciliation of a `String` field's host text with the guest's value, without a composition. */
class ReconciledTextTest {
  private val sent = mutableListOf<String>()
  private fun field(initial: String = "") = ReconciledText(initial).also { it.current(initial) { text -> sent += text } }

  private fun ReconciledText.type(text: String, caret: Int = text.length, composition: TextRange? = null) =
    onValueChange(TextFieldValue(text, TextRange(caret), composition))

  @Test fun twoKeystrokesBeforeTheGuestAnswersAreBothKept() {
    val f = field()
    f.type("a")
    f.type("ab")
    assertEquals(listOf("a", "ab"), sent)
    // The guest has not answered: its value is still "": the field keeps what was typed.
    assertEquals("ab", f.current("") { }.text)
    // The echoes arrive in order: the local value stays.
    assertEquals("ab", f.current("a") { }.text)
    assertEquals("ab", f.current("ab") { }.text)
    assertEquals(emptyList(), f.pendingTexts)
  }

  @Test fun anEchoKeepsTheCompositionAndTheSelection() {
    val f = field()
    f.type("ab", caret = 2, composition = TextRange(0, 2))
    val echoed = f.current("ab") { }
    assertEquals(TextRange(0, 2), echoed.composition, "the IME's composing region survives the echo")
    assertEquals(TextRange(2), echoed.selection)
  }

  @Test fun anOldEchoDoesNotUndoANewerKeystroke() {
    val f = field()
    f.type("a")
    f.type("ab")
    f.type("abc")
    assertEquals("abc", f.current("a") { }.text)
    assertEquals(listOf("ab", "abc"), f.pendingTexts)
  }

  @Test fun aGuestThatUppercasesEndsWithTheCaretAtTheEnd() {
    val f = field()
    f.type("a")
    f.type("ab")
    // The guest's answers: "A" (not a pending text: its own change), then "AB".
    val a = f.current("A") { }
    assertEquals("A", a.text)
    assertEquals(TextRange(1), a.selection)
    val ab = f.current("AB") { }
    assertEquals("AB", ab.text)
    assertEquals(TextRange(2), ab.selection, "caret at the end")
    assertEquals(emptyList(), f.pendingTexts)
  }

  @Test fun aGuestResetClearsTheField() {
    val f = field("x")
    f.type("xa")
    assertEquals("xa", f.current("x") { }.text)
    val cleared = f.current("") { }
    assertEquals("", cleared.text)
    assertEquals(TextRange(0), cleared.selection)
    assertNull(cleared.composition)
    assertEquals(emptyList(), f.pendingTexts)
  }

  @Test fun aSelectionOnlyChangeStaysOnTheHost() {
    val f = field("abc")
    f.onValueChange(TextFieldValue("abc", TextRange(1)))
    assertEquals(emptyList(), sent)
    assertEquals(TextRange(1), f.current("abc") { }.selection)
  }

  @Test fun aGuestChangeClampsASelectionThatIsNotAtTheEnd() {
    val f = field("hello")
    f.onValueChange(TextFieldValue("hello", TextRange(1, 4)))
    val adopted = f.current("hi") { }
    assertEquals("hi", adopted.text)
    assertEquals(TextRange(1, 2), adopted.selection)
  }

  @Test fun aRecompositionWithTheOldGuestValueChangesNothing() {
    val f = field()
    f.type("a")
    assertEquals("a", f.current("") { }.text)
    assertEquals("a", f.current("") { }.text)
    assertEquals(listOf("a"), f.pendingTexts)
  }
}
