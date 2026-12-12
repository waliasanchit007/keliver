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
import dev.keliver.compose.ui.unit.TextUnit

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): the guest mirror of `androidx.compose.ui.text.Placeholder`, the size and
 * vertical alignment text layout reserves for an inline content entry (`InlineTextContent(Placeholder(…)) { … }`). Its
 * [width] and [height] are `TextUnit`s (`sp` or `em`, as Compose requires), and cross as the inline entry's properties.
 */
@Immutable
public class Placeholder(
  public val width: TextUnit,
  public val height: TextUnit,
  public val placeholderVerticalAlign: PlaceholderVerticalAlign,
) {
  // Compose's own checks (RichTextTest.aPlaceholderNeedsASize compares them with Compose's), so a bad size fails in the guest.
  init {
    require(width != TextUnit.Unspecified) { "width cannot be TextUnit.Unspecified" }
    require(height != TextUnit.Unspecified) { "height cannot be TextUnit.Unspecified" }
  }

  public fun copy(
    width: TextUnit = this.width,
    height: TextUnit = this.height,
    placeholderVerticalAlign: PlaceholderVerticalAlign = this.placeholderVerticalAlign,
  ): Placeholder = Placeholder(width, height, placeholderVerticalAlign)

  override fun equals(other: Any?): Boolean = other is Placeholder &&
    other.width == width &&
    other.height == height &&
    other.placeholderVerticalAlign == placeholderVerticalAlign

  override fun hashCode(): Int = 31 * (31 * width.hashCode() + height.hashCode()) + placeholderVerticalAlign.hashCode()
  override fun toString(): String = "Placeholder(width=$width, height=$height, placeholderVerticalAlign=$placeholderVerticalAlign)"
}

/**
 * Compose's `PlaceholderVerticalAlign`. [value] is Compose's own number for each (1 `AboveBaseline` … 7 `TextCenter`),
 * which is what crosses; a host that does not know a number draws `AboveBaseline`.
 */
@Immutable
public class PlaceholderVerticalAlign private constructor(public val value: Int) {
  override fun equals(other: Any?): Boolean = other is PlaceholderVerticalAlign && other.value == value
  override fun hashCode(): Int = value
  override fun toString(): String = when (value) {
    1 -> "AboveBaseline"
    2 -> "Top"
    3 -> "Bottom"
    4 -> "Center"
    5 -> "TextTop"
    6 -> "TextBottom"
    7 -> "TextCenter"
    else -> "Invalid"
  }

  public companion object {
    public val AboveBaseline: PlaceholderVerticalAlign = PlaceholderVerticalAlign(1)
    public val Top: PlaceholderVerticalAlign = PlaceholderVerticalAlign(2)
    public val Bottom: PlaceholderVerticalAlign = PlaceholderVerticalAlign(3)
    public val Center: PlaceholderVerticalAlign = PlaceholderVerticalAlign(4)
    public val TextTop: PlaceholderVerticalAlign = PlaceholderVerticalAlign(5)
    public val TextBottom: PlaceholderVerticalAlign = PlaceholderVerticalAlign(6)
    public val TextCenter: PlaceholderVerticalAlign = PlaceholderVerticalAlign(7)
  }
}
