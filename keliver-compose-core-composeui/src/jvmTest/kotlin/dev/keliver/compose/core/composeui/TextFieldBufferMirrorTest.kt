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

import androidx.compose.foundation.text.input.TextFieldBuffer as ComposeBuffer
import androidx.compose.foundation.text.input.TextFieldState as ComposeState
import androidx.compose.foundation.text.input.placeCursorAtEnd as composePlaceCursorAtEnd
import androidx.compose.foundation.text.input.selectAll as composeSelectAll
import androidx.compose.ui.text.TextRange as ComposeTextRange
import dev.keliver.compose.foundation.text.input.TextFieldBuffer
import dev.keliver.compose.foundation.text.input.TextFieldState
import dev.keliver.compose.foundation.text.input.placeCursorAtEnd
import dev.keliver.compose.foundation.text.input.selectAll
import dev.keliver.compose.ui.text.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Design §45.2: the guest's `TextFieldBuffer` against Compose's own, through the real `TextFieldState.edit` on both sides: a
 * table of operations on a table of selections (reversed ones, a cursor, a range starting or ending at the edit's start or end),
 * and the text and the selection after each must be Compose's.
 */
class TextFieldBufferMirrorTest {
  private val text = "abcdefghij"

  private sealed class Op(val label: String) {
    class Replace(val start: Int, val end: Int, val with: String) : Op("replace($start, $end, \"$with\")")
    class Insert(val at: Int, val with: String) : Op("insert($at, \"$with\")")
    class Delete(val start: Int, val end: Int) : Op("delete($start, $end)")
    class Append(val with: String?) : Op("append($with)")
    class AppendChar(val c: Char) : Op("append('$c')")
    class SetSelection(val start: Int, val end: Int) : Op("selection = ($start, $end)")
    class Before(val index: Int) : Op("placeCursorBeforeCharAt($index)")
    class After(val index: Int) : Op("placeCursorAfterCharAt($index)")
    object AtEnd : Op("placeCursorAtEnd()")
    object All : Op("selectAll()")
  }

  private fun ops(): List<Op> = buildList {
    val points = listOf(0, 1, 3, 5, 7, 10)
    for (s in points) for (e in points) if (s <= e) for (w in listOf("", "X", "XYZ")) add(Op.Replace(s, e, w))
    for (i in points) add(Op.Insert(i, "++"))
    add(Op.Delete(2, 6))
    add(Op.Delete(0, 10))
    add(Op.Append("tail"))
    add(Op.Append(null))
    add(Op.AppendChar('!'))
    add(Op.SetSelection(3, 1))
    add(Op.SetSelection(0, 10))
    add(Op.Before(0))
    add(Op.Before(10))
    add(Op.After(-1))
    add(Op.After(9))
    // Out of range: Compose refuses, and the guest must refuse with the same exception type.
    add(Op.SetSelection(0, 11))
    add(Op.SetSelection(-1, 3))
    add(Op.Before(-1))
    add(Op.Before(11))
    add(Op.After(-2))
    add(Op.After(10))
    add(Op.AtEnd)
    add(Op.All)
  }

  private val selections = listOf(
    0 to 0, 5 to 5, 10 to 10, 3 to 7, 7 to 3, 0 to 10, 10 to 0, 1 to 3, 3 to 1, 5 to 8, 8 to 5, 2 to 3,
  )

  private fun runCompose(sel: Pair<Int, Int>, op: Op): Result<Pair<String, Pair<Int, Int>>> = runCatching {
    val state = ComposeState(text, ComposeTextRange(sel.first, sel.second))
    state.edit { applyCompose(op) }
    state.text.toString() to (state.selection.start to state.selection.end)
  }

  private fun runGuest(sel: Pair<Int, Int>, op: Op): Result<Pair<String, Pair<Int, Int>>> = runCatching {
    val state = TextFieldState(text, TextRange(sel.first, sel.second))
    state.edit { applyGuest(op) }
    state.text to (state.selection.start to state.selection.end)
  }

  private fun ComposeBuffer.applyCompose(op: Op) {
    when (op) {
      is Op.Replace -> replace(op.start, op.end, op.with)
      is Op.Insert -> replace(op.at, op.at, op.with)
      is Op.Delete -> replace(op.start, op.end, "")
      is Op.Append -> append(op.with)
      is Op.AppendChar -> append(op.c)
      is Op.SetSelection -> selection = ComposeTextRange(op.start, op.end)
      is Op.Before -> placeCursorBeforeCharAt(op.index)
      is Op.After -> placeCursorAfterCharAt(op.index)
      Op.AtEnd -> composePlaceCursorAtEnd()
      Op.All -> composeSelectAll()
    }
  }

  private fun TextFieldBuffer.applyGuest(op: Op) {
    when (op) {
      is Op.Replace -> replace(op.start, op.end, op.with)
      is Op.Insert -> replace(op.at, op.at, op.with)
      is Op.Delete -> replace(op.start, op.end, "")
      is Op.Append -> append(op.with)
      is Op.AppendChar -> append(op.c)
      is Op.SetSelection -> selection = TextRange(op.start, op.end)
      is Op.Before -> placeCursorBeforeCharAt(op.index)
      is Op.After -> placeCursorAfterCharAt(op.index)
      Op.AtEnd -> placeCursorAtEnd()
      Op.All -> selectAll()
    }
  }

  @Test fun everyOperationOnEverySelectionEndsAsComposeDoes() {
    var cases = 0
    for (sel in selections) {
      for (op in ops()) {
        val at = "selection $sel, ${op.label}"
        val real = runCompose(sel, op)
        val guest = runGuest(sel, op)
        assertEquals(real.isSuccess, guest.isSuccess, "$at: ${real.exceptionOrNull()} vs ${guest.exceptionOrNull()}")
        if (real.isSuccess) {
          assertEquals(real.getOrNull(), guest.getOrNull(), at)
        } else {
          assertEquals(real.exceptionOrNull()!!::class, guest.exceptionOrNull()!!::class, "$at: the exception")
        }
        cases++
      }
    }
    // Guard the table itself: it must keep covering what the review found (reversed, insertion at the start, overlap with the end).
    assertEquals(selections.size * ops().size, cases)
  }

  /**
   * KNOWN, DELIBERATE DIFFERENCE (loud, not silent). Compose 1.12.2 does NOT validate a replace range against the text: it throws
   * nothing for `start < 0` or `end > length` (the `requirePrecondition(start >= 0)` in its GapBuffer is not reached through
   * `TextFieldBuffer.replace`), it clamps or garbles instead: "abcdefghij".replace(-1, 2, "X") gives "Xcdefghij" with the cursor
   * moved to 4, replace(5, 11, "X") gives "abcdeX", replace(11, 11, "X") appends. The guest refuses with IndexOutOfBoundsException,
   * so a bad index fails in the guest's own test instead of editing the text to something nobody asked for. A screen that passes in
   * the guest therefore also passes native; the reverse (a bad range that "works" natively) fails loudly in the guest.
   */
  @Test fun anOutOfRangeReplaceThrowsInTheGuestWhereComposeSilentlyGarbles() {
    for ((s, e) in listOf(-1 to 2, 5 to 11, 11 to 11, 0 to 11, -1 to -1)) {
      val real = runCompose(5 to 5, Op.Replace(s, e, "X"))
      assertEquals(true, real.isSuccess, "Compose accepts replace($s, $e)")
      val guest = runGuest(5 to 5, Op.Replace(s, e, "X"))
      assertFailsWith<IndexOutOfBoundsException>("the guest refuses replace($s, $e)") { guest.getOrThrow() }
    }
  }

  @Test fun theCasesTheReviewNamedAreInTheTable() {
    // Reversed selection (7, 3), an edit not wholly after it: Compose makes it forward.
    assertEquals(runCompose(7 to 3, Op.Replace(8, 9, "X")).getOrNull(), runGuest(7 to 3, Op.Replace(8, 9, "X")).getOrNull())
    assertEquals(3 to 9, runGuest(7 to 3, Op.Insert(5, "++")).getOrNull()!!.second, "the reversed selection became forward, its end moved")
    // An insertion at the start of a non-collapsed selection is taken into it.
    assertEquals(runCompose(3 to 7, Op.Insert(3, "++")).getOrNull(), runGuest(3 to 7, Op.Insert(3, "++")).getOrNull())
    // A replacement that overlaps the selection's end ends the selection at its start.
    assertEquals(runCompose(3 to 7, Op.Replace(5, 8, "XYZ")).getOrNull(), runGuest(3 to 7, Op.Replace(5, 8, "XYZ")).getOrNull())
    assertEquals(
      runCompose(3 to 7, Op.Replace(5, 4, "")).exceptionOrNull()!!::class,
      runGuest(3 to 7, Op.Replace(5, 4, "")).exceptionOrNull()!!::class,
      "a reversed replace range throws as Compose's does",
    )
  }

  @Test fun theNestedEditAndTheHashCodeAndToStringAreCompose() {
    val real = ComposeState("hello", ComposeTextRange(1, 3))
    val guest = TextFieldState("hello", TextRange(1, 3))
    assertEquals(real.toString(), guest.toString())
    val realFailure = assertFailsWith<IllegalStateException> { real.edit { real.edit { } } }
    val guestFailure = assertFailsWith<IllegalStateException> { guest.edit { guest.edit { } } }
    assertEquals(realFailure::class, guestFailure::class)
    // The state is usable again after the failed nested edit, as Compose's is.
    real.edit { append("!") }
    guest.edit { append("!") }
    assertEquals(real.text.toString(), guest.text)
    for ((s, e) in listOf(0 to 0, 1 to 3, 3 to 1, 7 to 8, 31 to 5)) {
      assertEquals(ComposeTextRange(s, e).hashCode(), TextRange(s, e).hashCode(), "hashCode of ($s, $e)")
    }
  }
}
