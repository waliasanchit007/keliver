/*
 * Copyright (C) 2027 Keliver contributors.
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
package dev.keliver.compose.perframe

import dev.keliver.compose.wire.PerFrameComponent
import kotlin.math.abs

/*
 * Design §37.8: the straight pieces of a component, read from the values of one pass over the recognition's points ([OnePass]).
 *
 * [recogniseFloat] fits the ladder's points first and halves its way to each corner over the bits of a `Float` (25 to 30 runs), then
 * asks the points between; where those disagree it looks closer and does it all again. Here all the points are there from the start.
 * Where a piece ends is found by halving over the POINTS, which runs nothing; a corner is where the two lines meet, and is then
 * checked beside that place. A component this does not explain gets null, and [recogniseFloat] decides it as before: its form, or its
 * refusal with its message.
 *
 * What a form is accepted on is what [recogniseFloat] accepts one on, or more: the tolerance of rule (4) at every point of the ladder,
 * of the gaps and of the usual range, at two points in the gap on each side of a corner, and no jump at a corner.
 */

/** The points of a pass in ascending order, each once. */
internal class SortedPoints(asked: List<Float>, r: ProbeRange) {
  /** Where the n-th point in ascending order is in the pass. */
  val order: IntArray = asked.indices.sortedBy { asked[it] }.let { sorted ->
    sorted.filterIndexed { n, i -> n == 0 || asked[sorted[n - 1]] != asked[i] }.toIntArray()
  }
  val xs: FloatArray = FloatArray(order.size) { asked[order[it]] }
  val usualStart: Float = r.usualStart
  val usualEnd: Float = r.usualEnd
}

/**
 * Finds the form of component after component of one lambda. [ask] runs it at an input that is not one of the pass's points and gives
 * every component's value there.
 */
internal class PieceFinder(private val points: SortedPoints, pass: Array<FloatArray>, private val ask: (Float) -> FloatArray) {
  /** The points, the block's values there, and the component's: the pass's, and those that [closer] added. */
  private var xs = points.xs
  private var n = xs.size
  private var rows: Array<FloatArray> = Array(n) { pass[points.order[it]] }
  private var ys = FloatArray(n)

  /** The points of the usual range: the first, and the one after the last. */
  private var usualFrom = 0
  private var usualTo = 0

  /** The components found so far, and what was asked about their corners: a component with an equal one's values has its form too. */
  private val found = ArrayList<Pair<Int, PerFrameComponent>>()
  private val beyond = ArrayList<FloatArray>()

  /** A store into it rounds a number to a `Float`, on Kotlin/JS too ([fr] does it through the bits, which is dearer). */
  private val rounded = FloatArray(1)

  private var pieces = 0

  /** Piece i has the points from[i] until from[i + 1]. */
  private val from = IntArray(MAX_CORNERS + 2)
  private val slope = FloatArray(MAX_CORNERS + 1)
  private val intercept = FloatArray(MAX_CORNERS + 1)
  private val flat = BooleanArray(MAX_CORNERS + 1)
  private val cut = FloatArray(MAX_CORNERS + 1)

  /** The points between which the last attempt failed for want of others; [thinTo] 0: more points would not help. */
  private var thinFrom = 0
  private var thinTo = 0

  init {
    countUsual()
  }

  private fun countUsual() {
    usualFrom = 0
    while (usualFrom < n && xs[usualFrom] < points.usualStart) usualFrom++
    usualTo = usualFrom
    while (usualTo < n && xs[usualTo] <= points.usualEnd) usualTo++
  }

  /** The form of component [k], or null when [recogniseFloat] has to decide it. May throw [NotBindable], as [ask] does. */
  fun find(k: Int): PerFrameComponent? {
    if (!load(k)) return null
    var i = 0
    // 0 and -0 are equal, and not the same input passed through.
    while (i < n && ys[i] == xs[i] && (ys[i] != 0f || 1f / ys[i] > 0f)) i++
    if (i == n) return PerFrameComponent.PassThrough
    for ((j, form) in found) if (sameAs(j, k)) return form
    for (look in 1..LOOKS) {
      thinTo = 0
      val form = if (ProbePhases.phase("pieces:split") { split() }) ProbePhases.phase("pieces:fit") { fitted() } else null
      if (form != null) {
        ProbePhases.phase("pieces:corners") {
          for (c in 1 until pieces) {
            if (flat[c - 1] || flat[c]) form.cuts[c - 1] = endOfFlat(c, k)
            if (!corner(form, c, k)) return null
          }
        }
        found += k to form
        return form
      }
      if (thinTo == 0 || look == LOOKS) return null
      closer()
      if (!load(k)) return null
    }
    return null
  }

  private fun load(k: Int): Boolean {
    for (i in 0 until n) {
      val y = rows[i][k]
      if (!y.isFinite()) return false
      ys[i] = y
    }
    return true
  }

  /** The points from [a] to [b] are too few: [find] asks for more in the gaps between them and in the one beside each. */
  private fun thin(a: Int, b: Int): Boolean {
    thinFrom = maxOf(a - 1, 0)
    thinTo = minOf(b + 1, n - 1, thinFrom + MOST_GAPS)
    return false
  }

  /** Two more points in each of those gaps, for this component and the ones after it. */
  private fun closer() {
    val moreXs = FloatArray(n + 2 * (thinTo - thinFrom))
    val moreRows = ArrayList<FloatArray>(moreXs.size)
    for (i in 0 until n) {
      moreXs[moreRows.size] = xs[i]
      moreRows += rows[i]
      if (i < thinFrom || i >= thinTo) continue
      for (f in GAP_FRACTIONS) {
        val x = fr(xs[i] + (xs[i + 1].toDouble() - xs[i]) * f)
        if (x <= moreXs[moreRows.size - 1] || x >= xs[i + 1]) continue
        moreXs[moreRows.size] = x
        moreRows += ask(x)
      }
    }
    n = moreRows.size
    xs = moreXs
    rows = moreRows.toTypedArray()
    ys = FloatArray(n)
    countUsual()
  }

  /** The form with these pieces, or null when it does not give the lambda's value at every point. */
  private fun fitted(): PerFrameComponent.Lines? {
    // The coefficients that are best in the usual range may be an ULP too far off at its thousandfold: then the best for the whole piece.
    for (usual in booleanArrayOf(true, false)) {
      for (i in 0 until pieces) if (!fit(i, usual)) return null
      for (i in 1 until pieces) {
        if (!meet(i)) {
          thin(from[i] - 1, from[i])
          return null
        }
      }
      val form = PerFrameComponent.Lines(
        cuts = FloatArray(pieces - 1) { cut[it + 1] },
        slopes = FloatArray(pieces) { slope[it] },
        intercepts = FloatArray(pieces) { intercept[it] },
        constant = BooleanArray(pieces) { flat[it] },
        rounded = false,
      )
      val miss = firstMiss(form)
      if (miss < 0) return form
      thin(maxOf(miss - 1, 0), miss + 1)
    }
    return null
  }

  /** Whether component [k] has component [j]'s value wherever [j] was asked: then all that was found out about [j] is true of it. */
  private fun sameAs(j: Int, k: Int): Boolean {
    for (i in 0 until n) if (rows[i][j] != ys[i]) return false
    return beyond.all { it[j] == it[k] }
  }

  /** The first point of each piece. False: more pieces than a form may have, or one too short to be told from a curve. */
  private fun split(): Boolean {
    pieces = 0
    var i = 0
    while (i < n) {
      if (pieces > MAX_CORNERS) return false
      if (n - i < 3) return thin(i, n - 1)
      from[pieces] = i
      var same = i + 1
      while (same < n && ys[same] == ys[i]) same++
      // Close to zero `1f - x * 0.00002f` has one value at many points: a line goes on past them, and a clamp's end does not.
      val end = if (same - i < PLATEAU) endOfLine(i) else same
      flat[pieces] = same - i >= 3 && end < same + 3
      i = if (flat[pieces]) same else end
      if (i - from[pieces] < 3) return thin(from[pieces], i)
      pieces++
    }
    from[pieces] = n
    return true
  }

  /** The point after the last that is on one line with the one at [i]. */
  private fun endOfLine(i: Int): Int {
    if (onLine(i, n - 1)) return n
    var on = i + 1
    var off = n - 1
    while (off - on > 1) {
      val m = (on + off) ushr 1
      if (onLine(i, m)) on = m else off = m
    }
    return on + 1
  }

  /**
   * Whether the point halfway between the points at [a] and [b], and the one after [a], are on their line, to what the rounding allows.
   * Only a guess at where a piece ends: every point is checked against the form afterwards.
   */
  private fun onLine(a: Int, b: Int): Boolean = onLine(a, b, (a + b) ushr 1) && onLine(a, b, a + 1)

  private fun onLine(a: Int, b: Int, m: Int): Boolean {
    val near = if (abs(xs[a]) <= abs(xs[b])) a else b
    val far = a + b - near
    val nx = xs[near].toDouble()
    val ny = ys[near].toDouble()
    val span = xs[far].toDouble() - nx
    val s = (ys[far].toDouble() - ny) / span
    val d = xs[m].toDouble() - nx
    val term = maxOf(abs(s * xs[m]), abs(ny - s * nx), abs(ys[m].toDouble()))
    val carried = abs(ys[far].toDouble() * d / span) + abs(ny)
    return abs(ys[m] - (ny + s * d)) <= (2 * TOLERANCE_ULPS * term + carried) * RELATIVE_ULP
  }

  /** The line of piece [i]: through its point nearest zero and the one farthest from that, to the `Float`s that give most values exactly. */
  private fun fit(i: Int, usual: Boolean): Boolean {
    val a = from[i]
    val b = from[i + 1] - 1
    if (flat[i]) {
      slope[i] = 0f
      intercept[i] = ys[a]
      return true
    }
    var near = a
    if (xs[b] <= 0f) {
      near = b
    } else if (xs[a] < 0f) {
      for (j in a + 1..b) if (abs(xs[j]) < abs(xs[near])) near = j
    } else if (a > 0 && xs[a - 1] == 0f) {
      // `abs(x)`: zero is the end of the piece before, and as much the start of this one. Its value is the intercept, exactly.
      val s = (ys[b].toDouble() - ys[a]) / (xs[b].toDouble() - xs[a])
      if (abs(ys[a] - s * xs[a] - ys[a - 1]) <= 2 * TOLERANCE_ULPS * RELATIVE_ULP * maxOf(abs(ys[a]), abs(ys[a - 1]))) near = a - 1
    }
    val nx = xs[near].toDouble()
    val far = if (nx - xs[a] >= xs[b] - nx) a else b
    val s = (ys[far].toDouble() - ys[near]) / (xs[far].toDouble() - nx)
    if (!s.isFinite()) return false
    snap(i, s, ys[near] - s * nx, known = xs[near] == 0f, usual)
    return true
  }

  private val at = IntArray(SCORED)
  private val products = FloatArray(SCORED)

  /**
   * Of the slopes within two steps of [s], each with the intercept [b] and, unless that is [known] (it is the lambda's value at zero),
   * with the three that suit it best, the pair that gives most of the lambda's values bit for bit in the host's arithmetic; then the one
   * with the smallest error. Where none gives half of them (the lambda's own arithmetic rounds on the way) the error alone decides. It is
   * a preference among forms that are all within the tolerance, so it is judged by [SCORED] points: those of the usual range when the
   * piece has enough of them.
   */
  private fun snap(i: Int, s: Double, b: Double, known: Boolean, usual: Boolean) {
    var lo = maxOf(from[i], usualFrom)
    var hi = minOf(from[i + 1], usualTo)
    if (!usual || hi - lo < SCORED / 2) {
      lo = from[i]
      hi = from[i + 1]
    }
    val count = minOf(SCORED, hi - lo)
    for (j in 0 until count) at[j] = lo + j * (hi - lo) / count
    var bestMisses = count + 1
    var bestError = 0.0
    var first = true
    val s0 = key(fr(s))
    for (ds in STEPS) {
      val cs = fromKey(s0 + ds)
      // With this slope the intercepts that the values ask for lie between these two.
      var least = Double.MAX_VALUE
      var most = -Double.MAX_VALUE
      for (j in 0 until count) {
        products[j] = cs * xs[at[j]]
        val rest = ys[at[j]].toDouble() - products[j]
        if (rest < least) least = rest
        if (rest > most) most = rest
      }
      rounded[0] = ((least + most) / 2).toFloat()
      val b0 = key(rounded[0])
      for (db in (if (known) 2 else -1)..2) {
        val cb = if (db == 2) fr(b) else fromKey(b0 + db)
        var misses = 0
        var error = 0.0
        for (j in 0 until count) {
          rounded[0] = products[j] + cb
          val y = ys[at[j]]
          if (rounded[0] != y) {
            misses++
            if (misses > bestMisses) break
            val e = abs(rounded[0].toDouble() - y)
            if (e > error) error = e
          }
        }
        if (misses < bestMisses && misses * 2 > count) misses = minOf(count, bestMisses)
        if (misses < bestMisses || (misses == bestMisses && error < bestError)) {
          bestMisses = misses
          bestError = error
          slope[i] = cs
          intercept[i] = cb
          if (misses == 0) {
            if (first) SnapStats.earlyExits++ else SnapStats.searches++
            return
          }
        }
        first = false
      }
    }
    SnapStats.searches++
  }

  /** The corner between piece [i] and the one before it: where their lines meet, which has to be between their points. */
  private fun meet(i: Int): Boolean {
    val ds = slope[i - 1].toDouble() - slope[i]
    val x = (intercept[i].toDouble() - intercept[i - 1]) / ds
    if (!x.isFinite()) return false
    val left = xs[from[i] - 1].toDouble()
    val right = xs[from[i]].toDouble()
    val slack = reach(i, x)
    if (x < left - 4 * slack || x > right + 4 * slack) return false
    // A corner on a point is on one side of it or the other by a rounding. Farther out a line went on past the corner by a few points
    // that are within the guess's tolerance. Not -0.
    cut[i] = fr((if (x < left - slack || x > right + slack) x else x.coerceIn(left, right)) + 0.0)
    if (i > 1 && cut[i] <= cut[i - 1]) return false
    // The point is of the piece the host takes for it.
    while (from[i] > from[i - 1] + 1 && xs[from[i] - 1] >= cut[i]) from[i]--
    while (from[i] < from[i + 1] - 1 && xs[from[i]] < cut[i]) from[i]++
    return true
  }

  /**
   * The cut of corner [i], one side of which is flat, moved into the flat side until the lambda has its value there too: a clamp's bound
   * is exact, and the lines meet to a few floats only. Mostly the lambda has it at the first float asked.
   */
  private fun endOfFlat(i: Int, k: Int): Float {
    val right = flat[i]
    val value = if (right) intercept[i] else intercept[i - 1]
    val way = if (right) 1L else -1L
    // The flat side's own point nearest the corner.
    val known = key(if (right) xs[from[i]] else xs[from[i] - 1]) * way
    // Counted into the flat side; the flat side's first float is the cut itself on the right and the one before it on the left.
    var at = minOf(if (right) key(cut[i]) else -key(cut[i]) + 1, known)
    var off = Long.MIN_VALUE
    var step = 1L
    while (at < known && valueAt(fromKey(at * way))[k] != value) {
      off = at
      at = minOf(at + step, known)
      step *= 4
    }
    while (off != Long.MIN_VALUE && at - off > 1) {
      val m = off + (at - off) / 2
      if (valueAt(fromKey(m * way))[k] == value) at = m else off = m
    }
    cut[i] = if (right) fromKey(at) else fromKey(-at + 1)
    return cut[i]
  }

  /** How far from the corner at [x] the two lines beside it are the tolerance apart. */
  private fun reach(i: Int, x: Double): Double {
    val term = maxOf(maxOf(abs(slope[i - 1] * x), abs(intercept[i - 1].toDouble())), maxOf(abs(slope[i] * x), abs(intercept[i].toDouble())))
    return TOLERANCE_ULPS * ulpOf(term) / abs(slope[i - 1].toDouble() - slope[i])
  }

  /** The first point at which the form does not give the lambda's value, or -1. */
  private fun firstMiss(form: PerFrameComponent.Lines): Int {
    for (i in 0 until pieces) {
      val c = intercept[i]
      if (flat[i]) {
        for (j in from[i] until from[i + 1]) if (ys[j] != c && !within(form, xs[j], ys[j])) return j
        continue
      }
      val s = slope[i].toDouble()
      for (j in from[i] until from[i + 1]) {
        // The host rounds the product and the sum, by half an ULP each. So what is within 3 of the 4 ULPs before that is within them
        // after it, and an ULP is never less than the number times 2^-24: most points need no more than this.
        val p = s * xs[j]
        if (abs(p + c - ys[j]) <= 3 * RELATIVE_ULP * maxOf(abs(p), abs(c.toDouble()))) continue
        if (!within(form, xs[j], ys[j])) return j
      }
    }
    return -1
  }

  /**
   * Whether the lambda bends at the form's corner [i] and nowhere else between the two points beside it.
   *
   * It is on the left line at the point on the left and on the right line at the one on the right, so it changes over somewhere between.
   * Where the two lines are the tolerance apart, on each side of the corner, it is on the line that the form has there: so it changes
   * over between those two places, where the lines are no farther apart than the tolerance, and a jump is no larger. That is what halving
   * down to two neighbouring floats shows, in two runs. The corner itself and two points in what is left of the gap on each side are
   * checked as every other point is.
   */
  private fun corner(form: PerFrameComponent.Lines, i: Int, k: Int): Boolean {
    val left = xs[from[i] - 1]
    val c = cut[i]
    // At a corner that is a point itself both lines give its value: the next point is the first that tells.
    val right = if (xs[from[i]] > c) {
      xs[from[i]]
    } else if (from[i] + 1 < from[i + 1]) {
      xs[from[i] + 1]
    } else {
      return false
    }
    // The lines have to meet here, which is what the two runs below rest on. [endOfFlat] moves a cut by a few floats only where they do;
    // where the lambda jumps beside the place they meet, it moves it to the jump, and a jump is [recogniseFloat]'s to judge.
    val onLeft = slope[i - 1].toDouble() * c
    val onRight = slope[i].toDouble() * c
    val term = maxOf(maxOf(abs(onLeft), abs(intercept[i - 1].toDouble())), maxOf(abs(onRight), abs(intercept[i].toDouble())))
    if (abs(onLeft + intercept[i - 1] - (onRight + intercept[i])) > 2 * TOLERANCE_ULPS * ulpOf(term)) return false
    // Under the smallest step the steps between values no longer shrink with the value, and a corner at zero moves by many of them.
    val d = maxOf(reach(i, c.toDouble()), SMALLEST_STEP)
    val r = after(c, d)
    if (r < right && !onSide(form, i, r, k, onRight = true)) return false
    val l = before(c, d)
    if (l > left && !onSide(form, i, l, k, onRight = false)) return false
    if (c > left && c < right && !within(form, c, valueAt(c)[k])) return false
    // An earlier component that bends here too, a rounding away, has asked for the two points on each side.
    val near = shared.firstOrNull { it > left && it < right && abs(it.toDouble() - c) <= (right.toDouble() - left) / 1024 } ?: c.also { shared += it }
    for (f in GAP_FRACTIONS) {
      if (!checkedAt(form, near + (right.toDouble() - near) * f, k)) return false
      if (!checkedAt(form, left + (near.toDouble() - left) * f, k)) return false
    }
    return true
  }

  private fun after(c: Float, d: Double): Float = fr(c + d).let { if (it > c) it else fromKey(key(c) + 1) }

  private fun before(c: Float, d: Double): Float = fr(c - d).let { if (it < c) it else fromKey(key(c) - 1) }

  private fun onSide(form: PerFrameComponent.Lines, i: Int, x: Float, k: Int, onRight: Boolean): Boolean {
    val y = valueAt(x)[k]
    val offLeft = abs(slope[i - 1].toDouble() * x + intercept[i - 1] - y)
    val offRight = abs(slope[i].toDouble() * x + intercept[i] - y)
    return (if (onRight) offRight <= offLeft else offLeft <= offRight) && within(form, x, y)
  }

  private fun checkedAt(form: PerFrameComponent.Lines, x: Double, k: Int): Boolean {
    val f = fr(x)
    return within(form, f, valueAt(f)[k])
  }

  /** The corners whose gaps have been asked. */
  private val shared = ArrayList<Float>()

  private val askedXs = ArrayList<Float>()

  /** The lambda at [x], kept: setters often bend at the same place. */
  private fun valueAt(x: Float): FloatArray {
    for (j in askedXs.indices) if (askedXs[j] == x) return beyond[j]
    val values = ask(x)
    askedXs += x
    beyond += values
    return values
  }

  private companion object {
    /** An ULP of a number is between the number times this and twice that. */
    const val RELATIVE_ULP = 5.9604644775390625e-8

    const val SMALLEST_STEP = 1e-30

    /** How often a component is tried, with more points each time, and in how many gaps at once they are asked for. */
    const val LOOKS = 6
    const val MOST_GAPS = 6

    /** So many points with one value are a flat piece, whatever comes after them. */
    const val PLATEAU = 40

    /** How many points choose between neighbouring coefficients. */
    const val SCORED = 24
    val STEPS = intArrayOf(0, -1, 1, -2, 2)
  }
}
