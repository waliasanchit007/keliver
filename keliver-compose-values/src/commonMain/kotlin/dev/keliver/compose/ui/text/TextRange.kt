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
package dev.keliver.compose.ui.text

import androidx.compose.runtime.Immutable

/**
 * `androidx.compose.ui.text.TextRange` (docs/COMPOSE_GENERATOR_DESIGN.md §45.2): a selection or a range of characters, [start] to
 * [end], reversed when the end is before the start. Compose's public API, written once here: [start], [end], [min], [max],
 * [length], [collapsed], [reversed], [contains], [intersects], [coerceIn] (an extension, as Compose's), [substring] and
 * [Zero], and the two factories `TextRange(index)` and `TextRange(start, end)`.
 *
 * Compose packs the two offsets into a `Long` inside a value class. This is a class over two `Int`s: `Long` arithmetic is
 * emulated in the guest's JavaScript engine and a range is read for every keystroke. Everything a screen writes
 * (`TextRange(1, 3)`, `range.start`, `==`, `toString()`, a `when` on it) is the same; an `@JvmInline` or a `Long`
 * reflection on it is not.
 *
 * It is the one `TextRange` of the guest: it crosses to the host as the two numbers of a [dev.keliver.compose.foundation.text.input.TextFieldState]'s
 * selection, and as calls 530 and 531 wherever a call record takes a range (`AnnotatedString.subSequence`, `TextFieldValue`).
 */
@Immutable
public class TextRange private constructor(
  /** Where the range starts: after [end] when [reversed], the cursor's own side for a selection the user dragged backwards. */
  public val start: Int,
  /** Where the range ends (where the cursor is). */
  public val end: Int,
  @Suppress("UNUSED_PARAMETER") private val marker: Unit,
) {
  /** The lesser of [start] and [end]. */
  public val min: Int get() = if (start > end) end else start

  /** The greater of [start] and [end]. */
  public val max: Int get() = if (start > end) start else end

  /** True when [start] equals [end]: a cursor. */
  public val collapsed: Boolean get() = start == end

  /** True when [start] is after [end]. */
  public val reversed: Boolean get() = start > end

  /** The number of characters: [max] minus [min]. */
  public val length: Int get() = max - min

  /** Whether [other] is inside this range (its ends included). */
  public operator fun contains(other: TextRange): Boolean = min <= other.min && other.max <= max

  /** Whether [offset] is in this range: [min] included, [max] not. */
  public operator fun contains(offset: Int): Boolean = offset >= min && offset < max

  /** Whether the two ranges share at least one character offset (touching is not sharing). */
  public fun intersects(other: TextRange): Boolean = min < other.max && other.min < max

  override fun equals(other: Any?): Boolean = other is TextRange && start == other.start && end == other.end

  // Compose's is the hash of the packed Long (start in the high word, end in the low one): start xor end. The same, so a
  // HashSet or HashMap of ranges iterates in Compose's order.
  override fun hashCode(): Int = start xor end

  override fun toString(): String = "TextRange($start, $end)"

  public companion object {
    /** `TextRange(0)`. */
    public val Zero: TextRange = TextRange(0, 0, Unit)

    internal fun of(start: Int, end: Int): TextRange {
      require(start >= 0 && end >= 0) { "start and end cannot be negative. [start: $start, end: $end]" }
      return TextRange(start, end, Unit)
    }
  }
}

/** A collapsed range at [index], the position of a cursor. */
public fun TextRange(index: Int): TextRange = TextRange.of(index, index)

/** The range from [start] to [end] (a reversed one when [end] is before [start]). Neither may be negative. */
public fun TextRange(start: Int, end: Int): TextRange = TextRange.of(start, end)

/** This range with both ends coerced into `[minimumValue, maximumValue]`, the order kept. */
public fun TextRange.coerceIn(minimumValue: Int, maximumValue: Int): TextRange {
  val newStart = start.coerceIn(minimumValue, maximumValue)
  val newEnd = end.coerceIn(minimumValue, maximumValue)
  return if (newStart != start || newEnd != end) TextRange(newStart, newEnd) else this
}

/** The characters of [range] (`substring(range.min, range.max)`). */
public fun CharSequence.substring(range: TextRange): String = this.subSequence(range.min, range.max).toString()
