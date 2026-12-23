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
 * A text edit moves the selection by Compose's own rule (`adjustTextRange`, ported line by line), and the exceptions are Compose's
 * (an `IllegalArgumentException` for a selection or a cursor index out of range). The guest does not run Compose's change tracker.
 */
public class TextFieldBuffer internal constructor(
  /** The text before this edit. */
  public val originalText: CharSequence,
  /** The selection before this edit. */
  public val originalSelection: TextRange,
) : Appendable {
  private val text = StringBuilder(originalText)

  private var selectionInChars: TextRange = originalSelection.coerceIn(0, originalText.length)

  /** The number of characters now. */
  public val length: Int get() = text.length

  /** The selection: the cursor when it is collapsed. As Compose's, a range outside `0..length` throws [IllegalArgumentException]. */
  public var selection: TextRange
    get() = selectionInChars
    set(value) {
      val valid = TextRange(0, length)
      require(value in valid) { "Expected $value to be in $valid" }
      selectionInChars = value
    }

  /** Whether the selection is a range (not a cursor). */
  public val hasSelection: Boolean get() = !selection.collapsed

  /** The character at [index]. */
  public fun charAt(index: Int): Char = text[index]

  /** The text now, as a read-only view. */
  public fun asCharSequence(): CharSequence = text

  /** Replaces [start] until [end] with [text]. */
  public fun replace(start: Int, end: Int, text: CharSequence) {
    replace(start, end, text, 0, text.length)
  }

  // Compose's five-argument replace is internal too (a screen calls the three-argument one).
  internal fun replace(start: Int, end: Int, text: CharSequence, textStart: Int, textEnd: Int) {
    require(start <= end) { "Expected start=$start <= end=$end" }
    require(textStart <= textEnd) { "Expected textStart=$textStart <= textEnd=$textEnd" }
    replaceRange(start, end, text.subSequence(textStart, textEnd).toString())
  }

  /** Adds [text] at the end; `null` adds nothing, as Compose's. */
  override fun append(text: CharSequence?): Appendable = apply {
    if (text != null) replaceRange(length, length, text.toString())
  }

  /** Adds [char] at the end. */
  override fun append(char: Char): Appendable = apply {
    replaceRange(length, length, char.toString())
  }

  /** Adds [text] from [start] until [end] at the end; `null` adds nothing. */
  override fun append(text: CharSequence?, start: Int, end: Int): Appendable = apply {
    if (text != null) replaceRange(length, length, text.subSequence(start, end).toString())
  }

  /** Puts the cursor before the character at [index], `0..length`; anything else throws [IllegalArgumentException], as Compose's. */
  public fun placeCursorBeforeCharAt(index: Int) {
    require(index in 0 until length + 1) { "Expected $index to be in [0, ${length + 1})" }
    selectionInChars = TextRange(index)
  }

  /** Puts the cursor after the character at [index], `-1 until length`; anything else throws [IllegalArgumentException], as Compose's. */
  public fun placeCursorAfterCharAt(index: Int) {
    require(index in -1 until length) { "Expected $index to be in [-1, $length)" }
    selectionInChars = TextRange((index + 1).coerceAtMost(length))
  }

  /** Brings back the text and the selection this edit started from. */
  public fun revertAllChanges() {
    text.clear()
    text.append(originalText)
    selectionInChars = originalSelection.coerceIn(0, length)
  }

  override fun toString(): String = text.toString()

  internal val resultText: String get() = text.toString()

  internal val changedText: Boolean get() = !contentEquals(originalText)

  private fun contentEquals(other: CharSequence): Boolean = text.length == other.length && text.toString() == other.toString()

  private fun replaceRange(start: Int, end: Int, replacement: String) {
    // Compose 1.12.2 does not check this range at all (it clamps or garbles); the guest refuses, loudly (design §45.2).
    if (start < 0 || end > length) throw IndexOutOfBoundsException("Expected start=$start and end=$end in [0, $length]")
    text.deleteRange(start, end)
    text.insert(start, replacement)
    selectionInChars = adjustTextRange(selectionInChars, start, end, replacement.length)
  }
}

/**
 * Given [originalRange], calculates its new placement in the buffer after a region starting from [replaceStart] (inclusive) ending at
 * [replaceEnd] (exclusive) is deleted and [insertedTextLength] number of characters are inserted at [replaceStart].
 *
 * Ported from Compose's `androidx.compose.foundation.text.input.TextFieldBuffer.kt` (foundation 1.12.2), `adjustTextRange`, line by
 * line, so the guest moves a selection as Compose does (a reversed one included).
 * Copyright 2022 The Android Open Source Project. Licensed under the Apache License, Version 2.0; see the license at the top of this file.
 */
internal fun adjustTextRange(
  originalRange: TextRange,
  replaceStart: Int,
  replaceEnd: Int,
  insertedTextLength: Int,
): TextRange {
  var selStart = originalRange.min
  var selEnd = originalRange.max

  if (selEnd < replaceStart) {
    // The entire originalRange is before the insertion point: no adjustment.
    return originalRange
  }

  if (selStart <= replaceStart && replaceEnd <= selEnd) {
    // The insertion is entirely inside the originalRange, move the end only.
    val diff = insertedTextLength - (replaceEnd - replaceStart)
    // Preserve "cursorness".
    if (selStart == selEnd) {
      selStart += diff
    }
    selEnd += diff
  } else if (selStart > replaceStart && selEnd < replaceEnd) {
    // originalRange is entirely inside replacement, move it to the end.
    selStart = replaceStart + insertedTextLength
    selEnd = replaceStart + insertedTextLength
  } else if (selStart >= replaceEnd) {
    // The entire originalRange is after the insertion, so shift everything forward.
    val diff = insertedTextLength - (replaceEnd - replaceStart)
    selStart += diff
    selEnd += diff
  } else if (replaceStart < selStart) {
    // Insertion is around start of originalRange, truncate start of originalRange.
    selStart = replaceStart + insertedTextLength
    selEnd += insertedTextLength - (replaceEnd - replaceStart)
  } else {
    // Insertion is around end of originalRange, truncate end of originalRange.
    selEnd = replaceStart
  }
  // Should not validate.
  return TextRange(selStart, selEnd)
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
