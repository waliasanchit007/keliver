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

import kotlin.math.max

/** Within this a measurement is "equal": the rasteriser's rounding, not a difference. */
const val EQUAL_SIZE_DP = 0.5f
const val EQUAL_MOVE_DP = 0.5f
const val EQUAL_PIXELS_PCT = 0.02

/**
 * A colour is never allowed to differ by more than this, whatever the table says: a different colour is a different colour.
 * It is the one difference the document names (`text-colour-in-container`, Material 3's `onSurface` against black: 32 of 255)
 * plus the same 4 steps of margin every bound has; every other pair is held to [INK_EQUAL].
 */
const val INK_CEILING = 36

/**
 * What `text-colour-in-container` differs by where a glyph's darkest pixel is fully covered. A pixel that is only partly
 * covered (a font with thin stems) shows less, never more, so the ink bound is judged against this and not against
 * what one font happened to measure.
 */
const val INK_FULL_COVERAGE = 32

/** The slack every bound may have over what the pair measures: 4 dp or 10 %, whichever is more (see [problems]). */
const val SLACK_DP = 4.0
const val SLACK_REL = 0.10

/** A table cell for the pixel share that says "not gated": the number depends on the font's glyph area (the tsv says why). */
const val PIXELS_FREE = "*"

/**
 * One row of `known-differences.tsv`: a pair whose picture is NOT equal to the legacy one, the named differences of
 * `docs/MIGRATION_TOOL.md` it shows, and the bound on each measurement (null: that measurement must be equal).
 */
class KnownRow(
  val pair: String,
  val ids: List<String>,
  val sizeDp: Float?,
  val moveDp: Float?,
  val ink: Int?,
  val pixelsPct: Double?,
  /** The pixel share is not gated (`*`): it is the glyphs' own area, which a font changes. */
  val pixelsFree: Boolean = false,
)

object KnownTable {
  fun parse(text: String): Map<String, KnownRow> {
    val rows = LinkedHashMap<String, KnownRow>()
    text.lineSequence().map { it.trimEnd() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEach { line ->
      val c = line.split('\t')
      require(c.size == 6) { "known-differences.tsv: six tab-separated columns (pair, ids, size, move, ink, pixels), got ${c.size}: $line" }
      fun bound(s: String) = if (s == "-") null else s
      val row = KnownRow(
        pair = c[0],
        ids = c[1].split(',').map { it.trim() }.filter { it.isNotEmpty() },
        sizeDp = bound(c[2])?.toFloat(),
        moveDp = bound(c[3])?.toFloat(),
        ink = bound(c[4])?.toInt(),
        pixelsPct = bound(c[5])?.takeIf { it != PIXELS_FREE }?.toDouble(),
        pixelsFree = c[5] == PIXELS_FREE,
      )
      require(row.ids.isNotEmpty()) { "a row names at least one known difference: $line" }
      require(rows.put(row.pair, row) == null) { "the pair is listed twice: ${row.pair}" }
    }
    return rows
  }
}

/**
 * What is wrong with a pair, as sentences; empty when the pair is what the table says it is.
 * - A text that changed, moved in the order, or a clickable that appeared or went never passes, whatever the table says.
 * - A pair not in the table must be equal within the rounding thresholds (a difference the document does not name fails).
 * - A pair in the table must show a difference (a named one that is gone fails), and no measurement may pass its bound; a
 *   measurement the row does not bound must be equal; a bound is no looser than twice the measurement plus a little.
 */
fun problems(m: Measured, row: KnownRow?): List<String> {
  val out = mutableListOf<String>()
  if (!m.textsEqual) {
    out += "the texts differ: legacy ${m.legacy.texts.map { it.text }} against converted ${m.converted.texts.map { it.text }}"
    return out
  }
  if (!m.clickCountsEqual) out += "the clickables differ: ${m.legacy.clickables.size} against ${m.converted.clickables.size}"
  if (!m.descriptionsEqual) out += "the content descriptions differ: legacy ${m.legacy.descriptions} against converted ${m.converted.descriptions}"
  if (m.inkDelta > INK_CEILING) out += "a text's colour changed by ${m.inkDelta} (never more than $INK_CEILING)"
  val size = m.sizeDelta
  val move = m.maxMove
  val ink = m.inkDelta
  val pix = m.pixelPct
  val differs = size > EQUAL_SIZE_DP || move > EQUAL_MOVE_DP || ink > INK_EQUAL || pix > EQUAL_PIXELS_PCT
  if (row == null) {
    if (differs) {
      out += "an unexpected difference, which the table and the document do not name: " +
        "size %.1f dp, move %.1f dp, ink %d, pixels %.2f%% (diff box %s)".format(size, move, ink, pix, m.diffBox ?: "-")
    }
    return out
  }
  if (!differs) out += "the named difference ${row.ids} is gone (the pair is equal): remove its row and its id's use"
  // A font changes the width of every text, so a difference that is "the window's width minus the legacy content's"
  // moves with it: the slack of those measurements includes a fifth of the legacy content's widest extent.
  val fontExtent = (m.legacy.texts.map { it.bounds.width } + m.legacy.size.width).max().toDouble()
  fun check(name: String, measured: Double, bound: Double?, equal: Double, unit: String, slack: Double, basis: Double = measured) {
    if (bound == null) {
      if (measured > equal) out += "$name %.2f$unit is not bounded by the row and is above the equal threshold %.2f$unit".format(measured, equal)
    } else {
      if (measured > bound) out += "$name %.2f$unit passes its bound %.2f$unit".format(measured, bound)
      // The bound is at most the measurement plus its slack: a move or a resize that grows a little must fail.
      if (bound > max(measured, basis) + slack) {
        out += "$name's bound %.2f$unit is loose for what it measures, %.2f$unit (at most %.2f$unit: tighten it)".format(bound, measured, max(measured, basis) + slack)
      }
      if (measured <= equal) out += "$name is equal now (%.2f$unit) but the row bounds it: remove the bound".format(measured)
    }
  }
  fun dpSlack(x: Double) = maxOf(SLACK_DP, SLACK_REL * x, 0.2 * fontExtent)
  check("size", size.toDouble(), row.sizeDp?.toDouble(), EQUAL_SIZE_DP.toDouble(), "dp", dpSlack(size.toDouble()))
  check("move", move.toDouble(), row.moveDp?.toDouble(), EQUAL_MOVE_DP.toDouble(), "dp", dpSlack(move.toDouble()))
  check("ink", ink.toDouble(), row.ink?.toDouble(), INK_EQUAL.toDouble(), "", maxOf(SLACK_DP, SLACK_REL * ink), basis = INK_FULL_COVERAGE.toDouble())
  if (!row.pixelsFree) check("pixels", pix, row.pixelsPct, EQUAL_PIXELS_PCT, "%", maxOf(0.25, 0.25 * pix))
  return out
}

/** The suggested row for a measured pair (what `-Pkeliver.pictures.out` prints, for a person to name and check). */
fun suggestion(m: Measured): String {
  fun up(x: Double) = Math.ceil(x * 1.25 + 0.5).let { if (it < 1) 1.0 else it }
  val size = if (m.sizeDelta > EQUAL_SIZE_DP) up(m.sizeDelta.toDouble()).toString() else "-"
  val move = if (m.maxMove > EQUAL_MOVE_DP) up(m.maxMove.toDouble()).toString() else "-"
  val ink = if (m.inkDelta > INK_EQUAL) (max(m.inkDelta + 4, 8)).toString() else "-"
  val pix = if (m.pixelPct > EQUAL_PIXELS_PCT) (Math.ceil(m.pixelPct * 1.25 * 10 + 1) / 10).toString() else "-"
  return "${m.id}\t<id>\t$size\t$move\t$ink\t$pix"
}
