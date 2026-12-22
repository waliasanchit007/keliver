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

/** A colour is never allowed to differ by more than this, whatever the table says: a different colour is a different colour. */
const val INK_CEILING = 40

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
        pixelsPct = bound(c[5])?.toDouble(),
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
  fun check(name: String, measured: Double, bound: Double?, equal: Double, unit: String) {
    if (bound == null) {
      if (measured > equal) out += "$name %.2f$unit is not bounded by the row and is above the equal threshold %.2f$unit".format(measured, equal)
    } else {
      if (measured > bound) out += "$name %.2f$unit passes its bound %.2f$unit".format(measured, bound)
      if (bound > 2 * measured + 2) out += "$name's bound %.2f$unit is loose for what it measures, %.2f$unit (tighten it)".format(bound, measured)
      if (measured <= equal) out += "$name is equal now (%.2f$unit) but the row bounds it: remove the bound".format(measured)
    }
  }
  check("size", size.toDouble(), row.sizeDp?.toDouble(), EQUAL_SIZE_DP.toDouble(), "dp")
  check("move", move.toDouble(), row.moveDp?.toDouble(), EQUAL_MOVE_DP.toDouble(), "dp")
  check("ink", ink.toDouble(), row.ink?.toDouble(), INK_EQUAL.toDouble(), "")
  check("pixels", pix, row.pixelsPct, EQUAL_PIXELS_PCT, "%")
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
