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
package dev.keliver.compose.foundation.text.input

import dev.keliver.compose.ui.text.TextRange
import dev.keliver.compose.ui.text.coerceIn

/**
 * The guest's `androidx.compose.foundation.text.input.TextFieldBuffer`, the receiver of `TextFieldState.edit { }`
 * (docs/COMPOSE_GENERATOR_DESIGN.md §45.2): the text and the selection, edited in the guest and sent to the host as one change
 * when the block returns. It has what a screen uses to move or set the selection (`selection`, `hasSelection`, `selectAll`,
 * `placeCursorBeforeCharAt`, `placeCursorAfterCharAt`, and the extensions `placeCursorAtEnd` and `selectAll`; Compose's `selectCharsIn` is internal, so a screen sets `selection`)
 * and the plain text edits (`replace`, `append`, the extensions `insert` and `delete`, `revertAllChanges`, `charAt`, `length`, `asCharSequence`, `originalText`, `originalSelection`).
 *
 * Not mirrored (they are MS4-15's): `changes` and the tracked ranges, `selectCodepointsIn`, `placeCursorBeforeCodepointAt`.
 * **A difference from Compose:** a text edit moves the selection by one rule (an end at or after the replaced range's end shifts by
 * the change, one inside it goes to the end of the new text, one before it stays); Compose's own rule for a selection that overlaps
 * the replaced range differs in some cases, and the guest does not run its change tracker.
 */
public class TextFieldBuffer internal constructor(
  /** The text before this edit. */
  public val originalText: CharSequence,
  /** The selection before this edit. */
  public val originalSelection: TextRange,
) {
  private val text = StringBuilder(originalText)

  private var cursorStart: Int = originalSelection.start.coerceIn(0, originalText.length)
  private var cursorEnd: Int = originalSelection.end.coerceIn(0, originalText.length)

  /** The number of characters now. */
  public val length: Int get() = text.length

  /** The selection: the cursor when it is collapsed. Setting it clamps it to the text. */
  public var selection: TextRange
    get() = TextRange(cursorStart, cursorEnd)
    set(value) {
      val clamped = value.coerceIn(0, text.length)
      cursorStart = clamped.start
      cursorEnd = clamped.end
    }

  /** Whether the selection is a range (not a cursor). */
  public val hasSelection: Boolean get() = cursorStart != cursorEnd

  /** The character at [index]. */
  public fun charAt(index: Int): Char = text[index]

  /** The text now, as a read-only view. */
  public fun asCharSequence(): CharSequence = text

  /** Replaces [start] until [end] with [text]. */
  public fun replace(start: Int, end: Int, text: CharSequence) {
    replaceRange(start, end, text.toString())
  }

  /** Replaces [start] until [end] with [text] from [textStart] until [textEnd]. */
  public fun replace(start: Int, end: Int, text: CharSequence, textStart: Int, textEnd: Int) {
    replaceRange(start, end, text.subSequence(textStart, textEnd).toString())
  }

  /** Adds [text] at the end. */
  public fun append(text: CharSequence?) {
    replaceRange(length, length, (text ?: "null").toString())
  }

  /** Adds [char] at the end. */
  public fun append(char: Char) {
    replaceRange(length, length, char.toString())
  }

  /** Adds [text] from [start] until [end] at the end. */
  public fun append(text: CharSequence?, start: Int, end: Int) {
    replaceRange(length, length, (text ?: "null").subSequence(start, end).toString())
  }

  /** Puts the cursor before the character at [index]. */
  public fun placeCursorBeforeCharAt(index: Int) {
    checkIndex(index)
    cursorStart = index
    cursorEnd = index
  }

  /** Puts the cursor after the character at [index]. */
  public fun placeCursorAfterCharAt(index: Int) {
    checkIndex(index)
    cursorStart = index + 1
    cursorEnd = index + 1
  }

  /** Brings back the text and the selection this edit started from. */
  public fun revertAllChanges() {
    text.clear()
    text.append(originalText)
    selection = originalSelection
  }

  override fun toString(): String = text.toString()

  internal val resultText: String get() = text.toString()

  internal val changedText: Boolean get() = !contentEquals(originalText)

  private fun contentEquals(other: CharSequence): Boolean = text.length == other.length && text.toString() == other.toString()

  private fun checkIndex(index: Int) {
    if (index < 0 || index >= length) throw IndexOutOfBoundsException("Index ($index) is out of bounds [0, $length)")
  }

  private fun replaceRange(start: Int, end: Int, replacement: String) {
    if (start > end) throw IllegalArgumentException("Expected start=$start <= end=$end")
    if (start < 0 || end > length) throw IndexOutOfBoundsException("Expected start=$start and end=$end in [0, $length]")
    text.deleteRange(start, end)
    text.insert(start, replacement)
    val delta = replacement.length - (end - start)
    cursorStart = moved(cursorStart, start, end, replacement.length, delta)
    cursorEnd = moved(cursorEnd, start, end, replacement.length, delta)
  }

  private fun moved(offset: Int, start: Int, end: Int, replacementLength: Int, delta: Int): Int = when {
    offset >= end -> offset + delta
    offset <= start -> offset
    else -> start + replacementLength
  }
}

/** Puts the cursor after the last character (an extension, as Compose's: `import androidx.compose.foundation.text.input.placeCursorAtEnd`). */
public fun TextFieldBuffer.placeCursorAtEnd() {
  selection = TextRange(length)
}

/** Selects the whole text (an extension, as Compose's). */
public fun TextFieldBuffer.selectAll() {
  selection = TextRange(0, length)
}

/** Inserts [text] at [index] (an extension, as Compose's: `import androidx.compose.foundation.text.input.insert`). */
public fun TextFieldBuffer.insert(index: Int, text: String) {
  replace(index, index, text)
}

/** Deletes [start] until [end] (an extension, as Compose's). */
public fun TextFieldBuffer.delete(start: Int, end: Int) {
  replace(start, end, "")
}
