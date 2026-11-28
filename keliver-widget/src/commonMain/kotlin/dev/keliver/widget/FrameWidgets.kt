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
package dev.keliver.widget

/**
 * Denotes the two interfaces a host widget implements for NF5's cached first frame
 * ([ScrollOrigin], [TextLines]). They are written for the recorder (A3c) and the widgets that
 * implement them (A4a), and their shape may change until those land, so they are not stable across
 * versions.
 *
 * @suppress
 */
@RequiresOptIn("The cached-frame widget hooks are internal to NF5 and not stable across versions")
public annotation class KeliverFrameWidgetApi

/**
 * A scrolling host widget says whether it is at its origin (docs/SHOW_BEFORE_COMPUTE.md 2.3,
 * condition 5): a lazy list or grid at its first item with offset 0, a scrolling column or row at
 * offset 0, a pager at its first page with no offset. It reads this from the widget's own state, so
 * a position the guest restored counts too.
 *
 * The recorder asks it on the UI thread at the `ready` edge. A widget whose tag the schema marks
 * `@Scrolls` and that does not implement this interface blocks the recording (it fails closed).
 */
@KeliverFrameWidgetApi
public interface ScrollOrigin {
  public val atOrigin: Boolean
}

/** One laid-out line of a text: how wide it came out and how many characters it holds. */
@KeliverFrameWidgetApi
public class TextLine(
  /** The line's laid-out width in pixels (`getLineRight(i) - getLineLeft(i)`). */
  public val widthPx: Float,
  /** The line's character count (`getLineEnd(i) - getLineStart(i)`). */
  public val characterCount: Int,
  /**
   * How many placeholder characters this line needs (5.2): the count the widget measured in the
   * text's own style that fills 0.95 of [widthPx], never more than [characterCount]. The recorder has
   * no text measurer, so the widget reports it.
   */
  public val placeholderChars: Int,
) {
  override fun equals(other: Any?): Boolean = other is TextLine && other.widthPx == widthPx &&
    other.characterCount == characterCount && other.placeholderChars == placeholderChars

  override fun hashCode(): Int = 31 * (31 * widthPx.hashCode() + characterCount) + placeholderChars

  override fun toString(): String =
    "TextLine(widthPx=$widthPx, characterCount=$characterCount, placeholderChars=$placeholderChars)"
}

/**
 * A text-bearing host widget says how each of its text properties laid out (docs/SHOW_BEFORE_COMPUTE.md
 * 5.2), so a `Shell` placeholder has the same lines and the swap does not move what is below it.
 * Host widgets read it from `onTextLayout`.
 *
 * The recorder asks it on the UI thread after the layout pass that follows the `ready` edge
 * (`FrameRecorder.laidOut`), never before. A widget that has text to replace and does not implement
 * this interface, or that returns null, or too few strings, blocks the recording (it fails closed).
 */
@KeliverFrameWidgetApi
public interface TextLines {
  /**
   * The lines of each string inside [propertyTag]'s value, in document order (a plain string is one
   * entry; a structured value lists its strings in the order they appear in the value's JSON). Null
   * when the widget has not laid the property out.
   */
  public fun lines(propertyTag: Int): List<List<TextLine>>?
}

/**
 * The placeholder text of a `Shell` frame (5.2), in one place so that the fold that writes it and the
 * widget that measures how much of it fits a line (`TextLine.placeholderChars`) agree: groups of four
 * figure spaces joined by a space. A line is exactly the length asked for, and never ends in the
 * joining space (a trailing space would be trimmed, and the count would not hold).
 */
@KeliverFrameWidgetApi
public object PlaceholderText {
  /** The figure space (the code point 0x2007), as wide as a digit and not collapsed. Spelled as a number. */
  public val FigureSpace: Char = 0x2007.toChar()

  /** One placeholder line of [length] characters; empty for 0. */
  public fun line(length: Int): String {
    if (length <= 0) return ""
    val builder = StringBuilder(length)
    for (i in 0 until length) {
      // Every fifth character joins two groups, except at the end of a line.
      builder.append(if (i % 5 == 4 && i != length - 1) ' ' else FigureSpace)
    }
    return builder.toString()
  }
}
