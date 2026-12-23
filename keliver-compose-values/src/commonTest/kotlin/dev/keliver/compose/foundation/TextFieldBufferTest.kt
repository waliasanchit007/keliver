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
package dev.keliver.compose.foundation

import dev.keliver.compose.foundation.text.input.TextFieldBuffer
import dev.keliver.compose.foundation.text.input.TextFieldState
import dev.keliver.compose.foundation.text.input.delete
import dev.keliver.compose.foundation.text.input.insert
import dev.keliver.compose.foundation.text.input.placeCursorAtEnd
import dev.keliver.compose.foundation.text.input.selectAll
import dev.keliver.compose.ui.text.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Design §45.2: the guest's `TextFieldBuffer` (the receiver of `edit { }`) and the guest state's `TextRange` selection. */
class TextFieldBufferTest {
  private fun buffer(text: String, selection: TextRange = TextRange(text.length)) = TextFieldBuffer(text, selection)

  @Test fun theSelectionStartsAsTheStatesAndAnOutOfRangeOneIsRefused() {
    val b = buffer("hello", TextRange(1, 3))
    assertEquals(TextRange(1, 3), b.selection)
    assertTrue(b.hasSelection)
    assertFailsWith<IllegalArgumentException> { b.selection = TextRange(2, 99) }
    assertEquals(TextRange(1, 3), b.selection, "a refused selection changes nothing")
    b.placeCursorAtEnd()
    assertEquals(TextRange(5), b.selection)
    assertFalse(b.hasSelection)
    b.placeCursorBeforeCharAt(1)
    assertEquals(TextRange(1), b.selection)
    b.placeCursorAfterCharAt(1)
    assertEquals(TextRange(2), b.selection)
    b.selectAll()
    assertEquals(TextRange(0, 5), b.selection)
    b.selection = TextRange(4, 1)
    assertEquals(TextRange(4, 1), b.selection, "the direction is kept")
    b.placeCursorBeforeCharAt(5)
    assertEquals(TextRange(5), b.selection, "before the end is the end")
    b.placeCursorAfterCharAt(-1)
    assertEquals(TextRange(0), b.selection, "after -1 is the start")
    b.placeCursorAfterCharAt(4)
    assertEquals(TextRange(5), b.selection)
    assertFailsWith<IllegalArgumentException> { b.placeCursorBeforeCharAt(6) }
    assertFailsWith<IllegalArgumentException> { b.placeCursorBeforeCharAt(-1) }
    assertFailsWith<IllegalArgumentException> { b.placeCursorAfterCharAt(5) }
    assertFailsWith<IllegalArgumentException> { b.placeCursorAfterCharAt(-2) }
  }

  @Test fun appendTakesNullAsNothingAndChains() {
    val b = buffer("ab")
    b.append(null as CharSequence?)
    b.append(null as CharSequence?, 0, 1)
    assertEquals("ab", b.toString())
    val chained: Appendable = b.append("c").append('d').append("xyz", 1, 2)
    assertEquals("abcdy", b.toString())
    assertEquals(b, chained)
    chained.appendLine("!")
    assertEquals("abcdy!\n", b.toString())
  }

  @Test fun textEditsMoveTheSelection() {
    val b = buffer("hello", TextRange(5))
    b.append(" world")
    assertEquals("hello world", b.toString())
    assertEquals(TextRange(11), b.selection, "typing at the cursor moves it")
    b.insert(0, ">> ")
    assertEquals(TextRange(14), b.selection, "an insert before the cursor shifts it")
    b.delete(0, 3)
    assertEquals("hello world", b.toString())
    assertEquals(TextRange(11), b.selection)
    b.selection = TextRange(2, 4)
    b.replace(6, 11, "there")
    assertEquals(TextRange(2, 4), b.selection, "an edit after the selection leaves it")
    b.replace(0, 5, "yo")
    assertEquals("yo there", b.toString())
    assertEquals(TextRange(2), b.selection, "an end inside the replaced range goes to the end of the new text")
    assertEquals(8, b.length)
  }

  @Test fun revertBringsBackTheOriginal() {
    val b = buffer("abc", TextRange(1))
    b.replace(0, 3, "xyz!")
    b.revertAllChanges()
    assertEquals("abc", b.toString())
    assertEquals(TextRange(1), b.selection)
    assertEquals("abc", b.originalText)
    assertEquals(TextRange(1), b.originalSelection)
  }

  private fun editWithEarlyReturn(state: TextFieldState): String {
    state.edit {
      append("!")
      return "returned"
    }
    return "not reached"
  }

  @Test fun editIsInlineAndRefusesANestedEdit() {
    val s = TextFieldState("hi", TextRange(1))
    assertEquals("TextFieldState(selection=TextRange(1, 1), text=\"hi\")", s.toString())
    assertEquals("returned", editWithEarlyReturn(s), "a non-local return compiles, as in Compose")
    assertFailsWith<IllegalStateException> { s.edit { s.edit { append("x") } } }
    s.edit { append("?") }
    assertEquals("hi?", s.text, "the state is usable after a refused nested edit")
  }

  @Test fun theStatesSelectionIsATextRange() {
    assertEquals(TextRange(3), TextFieldState("abc").selection)
    assertEquals(TextRange(1, 2), TextFieldState("abc", TextRange(1, 2)).selection)
  }
}
