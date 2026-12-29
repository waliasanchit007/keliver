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
package dev.keliver.compose.wire

/**
 * What a lazy container's guest tells the host about ALL its items, run-length encoded (docs/COMPOSE_GENERATOR_DESIGN.md §56): which
 * items stick (`content.sticky`), which items outside the window are composed too (`content.pinned`), and how many cells each takes
 * (`content.spans`).
 *
 * The text is runs separated by commas, each `value` or `value*count`; the empty text is no runs. Two readings:
 * - **spans**: a value per item, in order: the cells it takes, 0 for the whole line. Items after the last run take one cell.
 * - **positions** (sticky, pinned): the gaps between ascending item indexes, the first counted from 0. `3,10*2` is 3, 13, 23.
 *
 * A reader never throws: text it cannot read (a newer guest's grammar) is null, and the host reports that and does without.
 *
 * @form lazy-runs v1
 */
@KeliverGeneratedApi
public class LazyRuns private constructor(
  /** The index after each run's last value. */
  private val ends: IntArray,
  private val values: IntArray,
) {
  /** How many values the runs hold. */
  public val size: Int get() = if (ends.isEmpty()) 0 else ends.last()

  /** How many runs hold them: what the text's length grows with. */
  public val runs: Int get() = ends.size

  /** The value at [index], or [orElse] outside the runs. */
  public fun valueAt(index: Int, orElse: Int): Int {
    if (index < 0 || index >= size) return orElse
    var lo = 0
    var hi = ends.size - 1
    while (lo < hi) {
      val mid = (lo + hi) ushr 1
      if (ends[mid] > index) hi = mid else lo = mid + 1
    }
    return values[lo]
  }

  /** Builds a text, one value (or run of one value) at a time. */
  @KeliverGeneratedApi
  public class Writer {
    private val text = StringBuilder()
    private var value = 0
    private var count = 0

    public fun add(value: Int, count: Int = 1) {
      if (count <= 0) return
      if (this.count > 0 && this.value == value) {
        this.count += count
      } else {
        flush()
        this.value = value
        this.count = count
      }
    }

    private fun flush() {
      if (count == 0) return
      if (text.isNotEmpty()) text.append(',')
      text.append(value)
      if (count > 1) text.append('*').append(count)
      count = 0
    }

    /** The text, without a last run of [implied] (what a reader takes for the items after the runs). */
    public fun build(implied: Int? = null): String {
      if (count > 0 && value == implied) count = 0
      flush()
      return text.toString()
    }
  }

  @KeliverGeneratedApi
  public companion object {
    public val None: LazyRuns = LazyRuns(IntArray(0), IntArray(0))

    /** A whole line, in spans. */
    public const val FULL_LINE: Int = 0

    /** The most positions a reader expands: a list with more sticky headers than this is not one a guest wrote. */
    public const val MAX_POSITIONS: Int = 1_000_000

    /** The runs of [text], or null when it is not this form. */
    public fun read(text: String): LazyRuns? {
      if (text.isEmpty()) return None
      val parts = text.split(',')
      val ends = IntArray(parts.size)
      val values = IntArray(parts.size)
      var end = 0
      for ((i, part) in parts.withIndex()) {
        val star = part.indexOf('*')
        val value = number(if (star < 0) part else part.substring(0, star)) ?: return null
        val count = if (star < 0) 1 else number(part.substring(star + 1)) ?: return null
        if (count < 1 || end > Int.MAX_VALUE - count) return null
        end += count
        ends[i] = end
        values[i] = value
      }
      return LazyRuns(ends, values)
    }

    /** Digits only: `toIntOrNull` alone would take a sign. */
    private fun number(text: String): Int? = text.toIntOrNull()?.takeIf { text[0] in '0'..'9' }

    /** The text of [positions], which ascend. */
    public fun positionsText(positions: IntArray): String {
      if (positions.isEmpty()) return ""
      val out = Writer()
      var last = 0
      for (p in positions) {
        out.add(p - last)
        last = p
      }
      return out.build()
    }

    /**
     * The most sticky headers a host reads: each is a key, a lambda and an interval of its own at every rebuild of the list's content,
     * so a few bytes such as `0,1*999999` must not make a million of them. An honest list has far fewer headers than this; past it
     * the first ones stick and the rest scroll as plain items ([readFirstPositions]).
     */
    public const val MAX_STICKY_POSITIONS: Int = 10_000

    /** The ascending positions of [text], or null when it is not this form, does not ascend or holds more than [MAX_POSITIONS]. */
    public fun readPositions(text: String): IntArray? = readPositions(text, MAX_POSITIONS)

    /**
     * The ascending positions of [text], or null when it is not this form, does not ascend or holds more than [limit] (at most
     * [MAX_POSITIONS]). Every refusal is decided on the runs, before a position is expanded.
     */
    public fun readPositions(text: String, limit: Int): IntArray? {
      val runs = read(text) ?: return null
      if (runs.size > minOf(limit, MAX_POSITIONS)) return null
      return expand(runs, runs.size)
    }

    /**
     * The first [limit] ascending positions of [text] (at most [MAX_POSITIONS]), or null when it is not this form or does not
     * ascend; [cut] is called when it holds more. Only the positions kept are expanded, so a few bytes cost no more than [limit].
     */
    public fun readFirstPositions(text: String, limit: Int, cut: () -> Unit): IntArray? {
      val runs = read(text) ?: return null
      val kept = minOf(runs.size, limit, MAX_POSITIONS)
      val out = expand(runs, kept) ?: return null
      if (kept < runs.size) cut()
      return out
    }

    /** The first [kept] positions of [runs], or null when the runs do not ascend or pass the last index. */
    private fun expand(runs: LazyRuns, kept: Int): IntArray? {
      var start = 0
      var reach = 0L
      for (r in runs.ends.indices) {
        val gap = runs.values[r]
        val count = runs.ends[r] - start
        // After the first position, a gap of 0 repeats a position: it does not ascend.
        if (gap == 0 && (start > 0 || count > 1)) return null
        reach += gap.toLong() * count
        if (reach > Int.MAX_VALUE) return null
        start = runs.ends[r]
      }
      val out = IntArray(kept)
      var n = 0
      var last = 0
      for (r in runs.ends.indices) {
        val gap = runs.values[r]
        val until = minOf(runs.ends[r], kept)
        while (n < until) {
          if (n > 0 && gap == 0 || last > Int.MAX_VALUE - gap) return null
          last += gap
          out[n++] = last
        }
      }
      return out
    }
  }
}
