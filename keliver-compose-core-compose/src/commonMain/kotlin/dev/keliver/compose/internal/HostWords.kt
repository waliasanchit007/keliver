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
package dev.keliver.compose.internal

import dev.keliver.calls.compose.ui.geometry.Offset
import dev.keliver.calls.compose.ui.geometry.Rect
import dev.keliver.compose.ui.layout.LayoutCoordinates
import dev.keliver.compose.ui.unit.IntSize

/**
 * MS4-46 (K11): the guest's decoders for the host values a modifier's event carries
 * ([ModifierWordsEventElement]). The host sends a value as payload words, each a non-negative 31-bit Int,
 * before the event's handle. Each decoder takes every word that arrived and returns null when there are
 * too few (the element then does not call the guest's lambda); words beyond its own are a newer host's
 * and are ignored.
 *
 * The layouts, which the host's `HostWords` writes:
 * - `Boolean`: one word, 0 or 1;
 * - `IntSize`: two words, the width and the height (never negative);
 * - `LayoutCoordinates`: twenty words: the size (two), the position in the root, the window and the
 *   parent (two floats each), the bounds in the root, the window and the parent (four floats each:
 *   left, top, right, bottom). A float is its bits shifted right by one ([float]).
 */
public object HostWords {
  /** The number of words a `LayoutCoordinates` snapshot takes. */
  public const val LAYOUT_COORDINATES_WORDS: Int = 20

  public fun boolean(words: IntArray): Boolean? = if (words.isEmpty()) null else words[0] != 0

  public fun intSize(words: IntArray): IntSize? = if (words.size < 2) null else IntSize(words[0], words[1])

  public fun layoutCoordinates(words: IntArray): LayoutCoordinates? {
    if (words.size < LAYOUT_COORDINATES_WORDS) return null
    fun offset(at: Int) = Offset(float(words[at]), float(words[at + 1]))
    fun rect(at: Int) = Rect(float(words[at]), float(words[at + 1]), float(words[at + 2]), float(words[at + 3]))
    return LayoutCoordinates(
      size = IntSize(words[0], words[1]),
      rootPosition = offset(2),
      windowPosition = offset(4),
      parentPosition = offset(6),
      rootBounds = rect(8),
      windowBounds = rect(12),
      parentBounds = rect(16),
    )
  }

  /**
   * A float from its word: the host sends the float's bits shifted right by one (so the word is never
   * negative, and a negative word stays free to mark a payload), which drops the lowest mantissa bit.
   */
  public fun float(word: Int): Float = Float.fromBits(word shl 1)
}
