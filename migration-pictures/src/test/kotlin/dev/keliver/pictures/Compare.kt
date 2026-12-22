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
package dev.keliver.pictures

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import java.awt.image.BufferedImage
import java.io.File
import kotlin.math.abs
import kotlin.math.max

/** A colour channel difference at or below this is the rasteriser's rounding, not a different colour. */
const val INK_EQUAL = 8
private const val PIXEL_TOLERANCE = 24

/** What one pair measured: the numbers the table's bounds are about. */
class Measured(
  val id: String,
  val legacy: Reading,
  val converted: Reading,
  /** A dialog has a window of its own, which the window's picture does not hold: only its semantics are compared. */
  val dialog: Boolean = false,
) {
  /** The texts in the order the screen shows them (the tree's order), compared as strings. */
  val textsEqual = legacy.texts.map { it.text } == converted.texts.map { it.text }
  val clickCountsEqual = legacy.clickables.size == converted.clickables.size

  /** What a screen reader says of an icon or an image, in order: a description that is lost or changed is a regression. */
  val descriptionsEqual = legacy.descriptions == converted.descriptions

  /** How far the size of the whole content differs, in dp: the larger of the width's and the height's. */
  val sizeDelta: Float = max(abs(legacy.size.width - converted.size.width), abs(legacy.size.height - converted.size.height))

  /**
   * How far any text or clickable moved, in dp: the largest edge difference of a text or clickable with its counterpart
   * (the nth of the same kind). Only meaningful when the counts are equal; otherwise it is reported as infinite.
   */
  val maxMove: Float = if (!textsEqual || !clickCountsEqual) {
    Float.POSITIVE_INFINITY
  } else {
    (
      legacy.texts.zip(converted.texts).map { (a, b) -> a.bounds.maxEdgeDelta(b.bounds) } +
        legacy.clickables.zip(converted.clickables).map { (a, b) -> a.maxEdgeDelta(b) } +
        listOf(0f)
      ).max()
  }

  /** Every text drawn in the same ink, and on the same ground (the picture's colours, read where the text is). */
  val inkDelta: Int = if (!textsEqual) {
    Int.MAX_VALUE
  } else {
    legacy.texts.zip(converted.texts).maxOfOrNull { (a, b) -> max(dist(a.ink, b.ink), dist(a.ground, b.ground)) } ?: 0
  }
  val coloursEqual: Boolean get() = inkDelta <= INK_EQUAL

  /** The share of the window's pixels that differ visibly, in per cent. */
  val pixelPct: Double = if (dialog) 0.0 else pixelDifference(legacy.image, converted.image)

  /** Where the visible differences are in the window (null: none). */
  val diffBox: Box4? = if (dialog) null else differenceBox(legacy.image, converted.image)

  fun line() = "%-24s diff %s size %s -> %s  d=%.1f  move=%s  ink=%d  clicks=%d/%d  pixels=%.2f%%  texts=%d".format(
    id,
    diffBox ?: "-",
    legacy.size,
    converted.size,
    sizeDelta,
    if (maxMove.isInfinite()) "n/a" else "%.1f".format(maxMove),
    inkDelta,
    legacy.clickables.size,
    converted.clickables.size,
    pixelPct,
    legacy.texts.size,
  )
}

fun pixelDifference(a: BufferedImage, b: BufferedImage): Double {
  require(a.width == b.width && a.height == b.height) { "pictures of different sizes" }
  var n = 0
  for (y in 0 until a.height) for (x in 0 until a.width) if (dist(a.getRGB(x, y), b.getRGB(x, y)) > PIXEL_TOLERANCE) n++
  return n * 100.0 / (a.width * a.height)
}

/** Where the differing pixels are: the box around them, or null when the pictures agree. */
fun differenceBox(a: BufferedImage, b: BufferedImage): Box4? {
  var x0 = Int.MAX_VALUE
  var y0 = Int.MAX_VALUE
  var x1 = -1
  var y1 = -1
  for (y in 0 until a.height) {
    for (x in 0 until a.width) {
      if (dist(a.getRGB(x, y), b.getRGB(x, y)) > PIXEL_TOLERANCE) {
        if (x < x0) x0 = x
        if (y < y0) y0 = y
        if (x > x1) x1 = x
        if (y > y1) y1 = y
      }
    }
  }
  return if (x1 < 0) null else Box4(x0.toFloat(), y0.toFloat(), x1 + 1f, y1 + 1f)
}

@OptIn(ExperimentalTestApi::class)
private fun draw(isLegacy: Boolean, inColumn: Boolean, dialog: Boolean, direct: Boolean, content: @Composable () -> Unit): Reading {
  var reading: Reading? = null
  runComposeUiTest {
    var guest: GeneratedGuest? = null
    setContent {
      Window {
        if (!isLegacy && direct) {
          // The converted side calls a host-side function (a recipe's real body): no guest, no protocol; Compose UI draws it.
          if (inColumn) androidx.compose.foundation.layout.Column { content() } else content()
        } else if (isLegacy) {
          LegacyHost {
            if (inColumn) dev.keliver.layout.compose.Column { content() } else content()
          }
        } else {
          val g = androidx.compose.runtime.remember {
            GeneratedGuest {
              if (inColumn) dev.keliver.compose.foundation.layout.Column { content() } else content()
            }
          }
          guest = g
          g.root.Render(null)
        }
      }
    }
    reading = read(dialog)
    guest?.close()
  }
  return reading!!
}

/** Draws both sides of [pair] and measures them; the pictures go to `<out>/<id>.legacy.png` and `.converted.png`. */
fun measure(pair: PairOf, out: File? = null): Measured =
  measure(pair.id, pair.legacy, pair.converted, pair.inColumn, pair.dialog, out, pair.direct)

fun measure(
  id: String,
  legacy: @Composable () -> Unit,
  converted: @Composable () -> Unit,
  inColumn: Boolean,
  dialog: Boolean,
  out: File? = null,
  direct: Boolean = false,
): Measured {
  val l = try {
    draw(true, inColumn, dialog, false, legacy)
  } catch (t: Throwable) {
    throw IllegalStateException("the legacy side of $id: ${t.message?.take(160)}", t)
  }
  val c = try {
    draw(false, inColumn, dialog, direct, converted)
  } catch (t: Throwable) {
    throw IllegalStateException("the converted side of $id: ${t.message?.take(160)}", t)
  }
  if (out != null) {
    write(out, "$id.legacy", l.image)
    write(out, "$id.converted", c.image)
  }
  return Measured(id, l, c, dialog)
}
