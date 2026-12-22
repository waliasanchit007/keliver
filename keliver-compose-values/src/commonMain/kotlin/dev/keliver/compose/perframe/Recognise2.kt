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
package dev.keliver.compose.perframe

import dev.keliver.compose.wire.PerFrameComponent
import kotlin.math.abs

/*
 * MS4-51b remainder (docs/COMPOSE_GENERATOR_DESIGN.md §37.4): the recognition of a lambda of TWO host values, `F(x, y)`.
 *
 * The form stays separable in each input, because the host evaluates one component per frame from two numbers and the grammar
 * (`PerFrameComponent.Sum`, `Prod`, `OfSecond`) names the shapes:
 *   - a constant, or a function of `x` alone (the lambda ignores `y`), or of `y` alone;
 *   - a SUM  `f(x) + g(y)`  (`p + q`, `lerp(a, b, p) + 0.5f * q`);
 *   - a PRODUCT `f(x) * g(y)`  (`p * fill`, `(1f - p) * q`, `p.coerceIn(0f, 1f) * q`),
 * with each part one of the one-input forms (a pass-through, a constant, up to 4 corners).
 *
 * How, by slices: at a base point (bx, by) the slice `F(x, by)` and the slice `F(bx, y)` are each recognised as a ONE-input
 * form (`recogniseFloat`, steps 3-7 of the note), and the candidates are built from the two FITTED forms by exact scaling
 * (product) or shifting (sum): the split of a constant between the parts is free, so each shape is tried with the normalisations
 * that make a part the input itself (`g(by) = by` or `f(bx) = bx`) and the raw one. Scaling the fitted coefficients, not the
 * probed values, keeps the one-input tolerance (4 ULPs of the largest term): subtracting a rounded `x + 1f` would put one
 * ULP of 1 into a part that is `x`. A candidate stands only if it matches the lambda on a 7 x 7 grid of OFF-AXIS points
 * (irrational fractions of both usual ranges and points beyond them), which is what separates `p * q` from `p * q + p`. A
 * base where one slice is constant is tried again at another base (a product at `by = 0` has two constant slices).
 */

internal class RecognisedTwo(val component: PerFrameComponent, val calls: Int)

/** Fractions of an input's usual span (from its start): inside, and beyond both ends (clipped to the domain). */
private val GRID_FRACTIONS = doubleArrayOf(-0.37, 0.07, 0.31830988618, 0.5, 0.61803398875, 0.93, 1.77)

internal fun gridOf(r: ProbeRange): List<Float> {
  val span = r.usualEnd.toDouble() - r.usualStart
  val width = if (span > 0.0) span else 1.0
  return GRID_FRACTIONS.map { f -> fr(r.usualStart + width * f).coerceIn(r.lo, r.hi) }.distinct()
}

/** 25 values over [r]'s usual span and beyond it (from 0.3 of the span before the start to 1.5 after the end), inside its domain. */
internal fun denseOf(r: ProbeRange): List<Float> {
  val span = r.usualEnd.toDouble() - r.usualStart
  val width = if (span > 0.0) span else 1.0
  return List(25) { i -> fr(r.usualStart + width * (-0.3 + 1.8 * (i + 0.37) / 25.0)).coerceIn(r.lo, r.hi) }.distinct()
}

/** The bases a recognition tries, in order: the values at rest, the origin where both domains hold it, an interior point. */
private fun basesOf(rx: ProbeRange, ry: ProbeRange, restX: Float, restY: Float): List<Pair<Float, Float>> {
  val list = ArrayList<Pair<Float, Float>>()
  list += restX to restY
  if (0f >= rx.lo && 0f <= rx.hi && 0f >= ry.lo && 0f <= ry.hi) list += 0f to 0f
  val gx = fr(rx.usualStart + (rx.usualEnd.toDouble() - rx.usualStart).takeIf { it > 0.0 }.let { it ?: 1.0 } * 0.41421356237)
  val gy = fr(ry.usualStart + (ry.usualEnd.toDouble() - ry.usualStart).takeIf { it > 0.0 }.let { it ?: 1.0 } * 0.57735026919)
  list += gx.coerceIn(rx.lo, rx.hi) to gy.coerceIn(ry.lo, ry.hi)
  return list.distinct()
}

/**
 * The form of [at0] over two inputs ([rx] and [ry] their ranges, [restX] and [restY] their values at rest): see the file's
 * note. Throws [NotBindable] for what is not a sum, a product or a shifted product (kind [NotBindable.Kind.NOT_SEPARABLE]) or a curve.
 */
internal fun recogniseTwo(
  at0: (Float, Float) -> Float,
  rx: ProbeRange,
  ry: ProbeRange,
  restX: Float,
  restY: Float,
  rounded: Boolean = false,
): RecognisedTwo {
  var calls = 0
  val memo = PointMemo<Float>()
  fun at(x: Float, y: Float): Float = memo.getOrPut(x, y) {
    calls++
    at0(x, y)
  }
  val xs = gridOf(rx)
  val ys = gridOf(ry)

  // A rounded lambda is validated on a DENSE set (25 x 25 over the usual range and beyond it), not the 7 x 7 grid: a shifted product's
  // offset k is fitted from noisy Ints, and a k off by hundredths only shows where the exact value is that close to a half.
  val dx = if (rounded) denseOf(rx) else xs
  val dy = if (rounded) denseOf(ry) else ys

  fun termOf(cand: PerFrameComponent, x: Float, y: Float, v: Float, host: Float): Double = when (cand) {
    is PerFrameComponent.Sum -> maxOf(abs(cand.a.eval(x).toDouble()), abs(cand.b.eval(y).toDouble()), abs(v.toDouble()))
    is PerFrameComponent.OfSecond -> maxOf(term1(cand.inner, y), abs(v.toDouble()))
    is PerFrameComponent.Prod -> maxOf(abs(host.toDouble()), abs(v.toDouble()))
    is PerFrameComponent.ShiftedProd -> maxOf(
      abs(cand.k.toDouble()),
      abs(cand.m.toDouble() * cand.a.eval(x) * cand.b.eval(y)),
      abs(v.toDouble()),
    )
    else -> maxOf(term1(cand, x), abs(v.toDouble()))
  }

  // The lambda's value at each grid point, asked once (MS4-51b §37.5): the passes below went through the memo for every point of every
  // candidate (a hash of two floats each), and a dense set is 625 points. A point is asked only when a pass reaches it, as before.
  val gridValue = Array(dx.size) { FloatArray(dy.size) }
  val gridKnown = Array(dx.size) { BooleanArray(dy.size) }
  fun gridAt(i: Int, j: Int): Float {
    if (!gridKnown[i][j]) {
      gridValue[i][j] = at(dx[i], dy[j])
      gridKnown[i][j] = true
    }
    return gridValue[i][j]
  }

  /** How far [cand]'s exact value is outside the rounding cell of the lambda's Int [v] at (x, y), up to the fit's error (0: inside). */
  fun excessAt(cand: PerFrameComponent, x: Float, y: Float, v: Float): Double {
    val host = cand.eval2(x, y)
    val off = abs(host.toDouble() - v) - 0.5
    // Inside the cell: the allowance is never negative, so the excess is 0 whatever it is (the common case; no ULP is computed).
    if (off <= 0.0) return 0.0
    return maxOf(0.0, off - ROUNDED_ULPS * ulpOf(termOf(cand, x, y, v, host)))
  }

  fun violation(cand: PerFrameComponent): Double {
    var sum = 0.0
    for (i in dx.indices) for (j in dy.indices) sum += excessAt(cand, dx[i], dy[j], gridAt(i, j))
    return sum
  }

  /** How many of the dense points the candidate's rounded value misses by a whole Int (`roundToInt()` as the host takes it). */
  fun intMisses(cand: PerFrameComponent): Int {
    var n = 0
    for (i in dx.indices) for (j in dy.indices) if (abs(cand.eval2(dx[i], dy[j]).toDouble() - gridAt(i, j)) > 0.5) n++
    return n
  }

  fun close(cand: PerFrameComponent, x: Float, y: Float, v: Float): Boolean {
    val host = cand.eval2(x, y)
    if (!rounded && host.toRawBits() == fr(v).toRawBits()) return true
    // A rounded lambda's value is an Int: the candidate's exact value must lie in that Int's rounding cell, up to the fit's error.
    if (rounded) return excessAt(cand, x, y, v) == 0.0
    val term = termOf(cand, x, y, v, host)
    return abs(host.toDouble() - v) <= GRID_ULPS * ulpOf(term)
  }

  fun validates(cand: PerFrameComponent): Boolean {
    for (i in dx.indices) for (j in dy.indices) if (!close(cand, dx[i], dy[j], gridAt(i, j))) return false
    return true
  }

  // The simplest valid candidate over the bases (the rest values first, then the origin and an interior point): a sum recognised at
  // the origin has no noise from a rounded `c`, a product at the values at rest is the exact one. A candidate of score 0 (two
  // pass-throughs, constants) cannot be bettered, so the search ends there.
  var best: PerFrameComponent? = null
  var bestScore = Double.POSITIVE_INFINITY
  var bestMisses = Int.MAX_VALUE
  var firstError: NotBindable? = null
  for ((index, base) in basesOf(rx, ry, restX, restY).withIndex()) {
    val (bx, by) = base
    if (bestScore <= 0.0 && bestMisses == 0) break
    try {
      val c = at(bx, by)
      // A read the guest cannot observe: the same inputs twice (the memo above would hide it).
      calls++
      val again = at0(bx, by)
      if (fr(again).toRawBits() != fr(c).toRawBits()) {
        throw NotBindable("it gave ${fr(c)} and then ${fr(again)} for the same inputs", NotBindable.Kind.UNOBSERVABLE)
      }
      // A rounded lambda's slices are rounded lines; the candidates are made from the lines UNROUNDED, and the winner is wrapped.
      val a = unround(if (rounded) recogniseRounded({ x -> at(x, by) }, rx).component else recogniseFloat({ x -> at(x, by) }, rx).component)
      val b = unround(if (rounded) recogniseRounded({ y -> at(bx, y) }, ry).component else recogniseFloat({ y -> at(bx, y) }, ry).component)
      val aConst = a is PerFrameComponent.Constant
      val bConst = b is PerFrameComponent.Constant
      val candidates = ArrayList<PerFrameComponent>()
      when {
        aConst && bConst -> candidates += PerFrameComponent.Constant(fr(c))
        bConst -> candidates += a
        aConst -> candidates += PerFrameComponent.OfSecond(b)
        else -> {
          // A rounded value at the base is off by up to a half: the fitted slice (a line through the steps) is the better estimate.
          val cd = if (rounded) a.eval(bx).toDouble() else c.toDouble()
          // Sums: f = a - s, g = b - (c - s); the shifts that make a part the input itself, and none.
          for (s in listOf(by.toDouble(), cd - bx, 0.0).distinct()) {
            candidates += PerFrameComponent.Sum(shifted(a, -s), shifted(b, s - cd))
          }
          // Products: f = a / m, g = b * m / c, with m the value g takes at the base if it is the input itself (`by`), or the
          // value that makes f the input itself (`c / bx`), or 1.
          if (cd != 0.0 && cd.isFinite()) {
            val ms = ArrayList<Double>()
            if (by != 0f) ms += by.toDouble()
            if (bx != 0f) ms += cd / bx
            ms += 1.0
            for (m in ms.distinct()) candidates += PerFrameComponent.Prod(scaled(a, 1.0 / m), scaled(b, m / cd))
          }
        }
      }
      var valid = ProbePhases.phase("two:grid") { candidates.filter { validates(it) } }
      // A shifted or scaled product `k + m * f(x) * g(y)` (`1f - p * q`, `0.2f + 0.5f * p * q`, `p * q + p + q`): only when
      // neither plain shape stands, so every form recognised before this one keeps its spelling.
      if (valid.isEmpty() && !aConst && !bConst) {
        val shiftedCandidates = ProbePhases.phase("two:k") {
          shiftedProducts(::at, xs, ys, bx, by, if (rounded) a.eval(bx) else c, a, b, rounded, if (rounded) ::violation else null)
        }
        valid = ProbePhases.phase("two:grid") { shiftedCandidates.filter { validates(it) } }
      }
      // A rounded lambda: the candidate that misses the fewest Ints on the dense set wins over the simplest one (a coarse k that only
      // just stays inside the cells is not better than the exact one); ties, and every Float lambda, go to the simplest.
      ProbePhases.phase("two:pick") {
        // Each candidate's misses are counted once (a pass over the dense set), not on every comparison.
        val missesOf = if (rounded) valid.map { intMisses(it) } else emptyList()
        val index = if (rounded) valid.indices.minWithOrNull(compareBy({ missesOf[it] }, { score(valid[it]) })) else valid.indices.minByOrNull { score(valid[it]) }
        index?.let { i ->
          val c = valid[i]
          // A rounded lambda compares (Int misses, score) together across bases: a simpler candidate from a later base must not
          // replace one that misses fewer Ints (review of #523, verify round).
          val misses = if (rounded) missesOf[i] else 0
          if (misses < bestMisses || (misses == bestMisses && score(c) < bestScore)) {
            best = c
            bestScore = score(c)
            bestMisses = misses
          }
        }
      }
    } catch (e: NotBindable) {
      // A curve or a jump at THIS base may be the base's (a product's slice at zero): the next base decides. Anything else is the lambda's.
      if (e.kind != NotBindable.Kind.NOT_LINEAR && e.kind != NotBindable.Kind.JUMP) throw e
      // The error to report is the one at the values at rest (the first base): a later base's slices say less about the lambda.
      if (index == 0) firstError = e
    }
  }
  best?.let { return RecognisedTwo(if (rounded) roundedOf(it) else it, calls) }
  throw firstError ?: NotBindable(
    "it is not a sum, a product or a shifted product (`k + m * p * q`) of one function of each (it mixes the two, e.g. `max(p, q)` or `lerp(p, q, r)`)",
    NotBindable.Kind.NOT_SEPARABLE,
  )
}

/**
 * The candidates `k + m * (u(x) * v(y))` for a lambda whose slices at (bx, by) are the fitted [a] (in x) and [b] (in y), `c` the
 * value at the base. With `F = k + U(x) V(y)` the shifted values are rank one, so for any off-axis point (x1, y1)
 * `(F(x1,y1) - k)(c - k) = (F(x1,by) - k)(F(bx,y1) - k)`: the `k²` terms cancel and k is linear in four values,
 * `k = (P Q - R c) / (P + Q - R - c)`. The slices minus k, by exact shifting of the fitted coefficients, are `U(x) V(by)` and
 * `U(bx) V(y)`; the parts are those divided by a normaliser (so that a part is the input itself when it can be) and `m` carries the
 * rest. A pure sum or a lambda that ignores a part has a zero denominator and is not here.
 */
private fun shiftedProducts(
  at: (Float, Float) -> Float,
  xs: List<Float>,
  ys: List<Float>,
  bx: Float,
  by: Float,
  c: Float,
  a: PerFrameComponent,
  b: PerFrameComponent,
  roundedValues: Boolean = false,
  /** For a rounded lambda: how far a candidate is from the lambda's Ints on a dense set (0: inside every rounding cell). */
  violation: ((PerFrameComponent) -> Double)? = null,
): List<PerFrameComponent> {
  val ks = LinkedHashSet<Float>()
  var tried = 0
  val estimates = ArrayList<Double>()
  for ((i, j) in listOf(2 to 4, 5 to 1, 3 to 5, 1 to 3)) {
    val x1 = xs.getOrNull(i) ?: continue
    val y1 = ys.getOrNull(j) ?: continue
    if (x1 == bx || y1 == by) continue
    // A rounded lambda's slices are the fitted lines (exact to the fit); only the off-axis value carries the rounding.
    val p = if (roundedValues) a.eval(x1).toDouble() else at(x1, by).toDouble()
    val q = if (roundedValues) b.eval(y1).toDouble() else at(bx, y1).toDouble()
    val r = at(x1, y1).toDouble()
    val cd = c.toDouble()
    val den = p + q - r - cd
    val scale = maxOf(abs(p), abs(q), abs(r), abs(cd))
    if (!(abs(den) > 1e-4 * scale)) continue
    val k = (p * q - r * cd) / den
    if (!k.isFinite()) continue
    if (roundedValues) {
      estimates += k
      continue
    }
    // The spelling a person wrote first: k to six significant digits when that is within 16 ULPs of the estimate.
    val rounded = fr(roundSignificant(k, 6))
    if (abs(rounded.toDouble() - k) <= 16 * ulpOf(maxOf(abs(k), 1e-30))) ks += rounded
    ks += fr(k)
    if (++tried >= 3) break
  }
  fun buildFor(k: Float): List<PerFrameComponent> {
    val out = ArrayList<PerFrameComponent>()
    val kd = k.toDouble()
    val d = c.toDouble() - kd
    if (d == 0.0 || !d.isFinite()) return out
    val ua = shifted(a, -kd)
    val ub = shifted(b, -kd)
    // F - k = ua(x) * ub(y) / d = m * (pa(x) * pb(y)): the normalisers make the parts the inputs where the slices are lines
    // through the origin, and m is then the rest; m = 1 and m = -1 are tried as well (`1f - p * q`, `p * q + p + q`).
    val sa = lineSlope(ua)
    val sb = lineSlope(ub)
    val ms = ArrayList<Double>()
    if (sa != null && sb != null) {
      val ratio = sa * sb / d
      // A ratio of one up to the rounding of its parts is one (`1f - p * q`: m = -1, so the host's `1 + -1 * (p * q)` is native's).
      ms += if (abs(abs(ratio) - 1.0) <= 4 * ulpOf(1.0)) {
        if (ratio < 0) -1.0 else 1.0
      } else {
        // The scale a person wrote (`0.7f`): six significant digits when within 16 ULPs of the fitted ratio.
        val rounded = roundSignificant(ratio, 6)
        if (abs(rounded - ratio) <= 16 * ulpOf(abs(ratio))) rounded else ratio
      }
    }
    ms += 1.0
    ms += -1.0
    val ns = ArrayList<Double>()
    if (sa != null) ns += sa
    ns += 1.0
    for (m in ms.distinct()) {
      if (m == 0.0 || !m.isFinite()) continue
      for (n in ns.distinct()) {
        val pa = scaled(ua, 1.0 / n)
        val pb = scaled(ub, n / (d * m))
        // k = 0 and m = 1 is the plain product, spelled as one.
        out += if (k == 0f && fr(m) == 1f) PerFrameComponent.Prod(pa, pb) else PerFrameComponent.ShiftedProd(k, fr(m), pa, pb)
      }
    }
    return out
  }
  if (roundedValues && estimates.isNotEmpty() && violation != null) {
    // Each estimate carries up to half an Int of noise, so the median is only a start: k is REFINED against a dense set of the lambda's
    // own values (the violation of the Int's rounding cell, summed), in steps that shrink by 5 from a twentieth of k, and the spellings
    // a person would write (whole, then 1, 2, 3 decimals) are tried beside it. The caller keeps what validates on the dense set.
    val median = estimates.sorted()[estimates.size / 2]
    // MS4-51b §37.5: `buildFor` makes several candidates for one k (a few normalisations); the cost was the best of them, so every
    // cost was several passes over the dense set. The normalisation that is best at the median is kept for the refinement (the
    // candidates are the same shape at every k: only the shift changes), and every shape is still built and validated for the winning k.
    val atMedian = buildFor(fr(median))
    val shape = atMedian.indices.minByOrNull { violation(atMedian[it]) } ?: 0
    fun cost(k: Double): Double {
      val built = buildFor(fr(k))
      return if (atMedian.isNotEmpty() && built.size == atMedian.size) violation(built[shape]) else built.minOfOrNull { violation(it) } ?: Double.POSITIVE_INFINITY
    }

    var best = median
    var bestCost = cost(median)
    var step = maxOf(abs(median) * 0.05, 1.0)
    var round = 0
    // Stops at the first k inside every rounding cell (cost 0) or after 6 rounds: each cost is a pass over the dense set.
    while (bestCost > 0.0 && round++ < 6) {
      for (cand in listOf(best - step, best + step)) {
        val cc = cost(cand)
        if (cc < bestCost) {
          best = cand
          bestCost = cc
        }
      }
      step /= 5.0
    }
    ks += fr(best)
    for (decimals in 0..3) {
      val scale = listOf(1.0, 10.0, 100.0, 1000.0)[decimals]
      ks += fr(kotlin.math.round(best * scale) / scale)
    }
  }
  return ks.flatMap { buildFor(it) }
}

/** A rounded one-input fit as the plain line it was fitted as (the two-input candidates are built unrounded and wrapped at the end). */
private fun unround(c: PerFrameComponent): PerFrameComponent =
  if (c is PerFrameComponent.Lines && c.rounded) PerFrameComponent.Lines(c.cuts, c.slopes, c.intercepts, c.constant, false) else c

/** The winner of a rounded recognition as an Int component: a two-input form is wrapped, a one-input line is the rounded line. */
private fun roundedOf(c: PerFrameComponent): PerFrameComponent = when (c) {
  is PerFrameComponent.Sum, is PerFrameComponent.Prod, is PerFrameComponent.ShiftedProd -> PerFrameComponent.Rounded(c)
  is PerFrameComponent.OfSecond -> PerFrameComponent.OfSecond(roundedOf(c.inner))
  is PerFrameComponent.Lines -> PerFrameComponent.Lines(c.cuts, c.slopes, c.intercepts, c.constant, true)
  else -> c
}

/** The slope of a fitted part that is `s * x` (one piece through the origin), or null. */
private fun lineSlope(c: PerFrameComponent): Double? = when {
  c === PerFrameComponent.PassThrough -> 1.0
  c is PerFrameComponent.Lines && !c.rounded && c.slopes.size == 1 && !c.constant[0] && c.intercepts[0] == 0f && c.slopes[0] != 0f -> c.slopes[0].toDouble()
  else -> null
}

private fun roundSignificant(v: Double, digits: Int): Double {
  if (v == 0.0 || !v.isFinite()) return v
  var scale = 1.0
  var e = 0
  var t = abs(v)
  while (t >= 10.0) {
    t /= 10.0
    e++
  }
  while (t < 1.0) {
    t *= 10.0
    e--
  }
  repeat(digits - 1) { scale *= 10.0 }
  val mant = kotlin.math.round(t * scale) / scale
  var f = 1.0
  if (e >= 0) repeat(e) { f *= 10.0 } else repeat(-e) { f /= 10.0 }
  return (if (v < 0) -mant else mant) * f
}

/** Tolerance for the off-axis grid: the one-input tolerance (4 ULPs of the largest term) for each of the two parts. */
private const val GRID_ULPS: Double = 8.0

/** The fit's own error for a rounded value (a line through steps found by bisection), on top of the half an Int rounds by. */
private const val ROUNDED_ULPS: Double = 64.0

private fun term1(c: PerFrameComponent, x: Float): Double = when (c) {
  is PerFrameComponent.Constant -> abs(c.value.toDouble())
  PerFrameComponent.PassThrough -> abs(x.toDouble())
  is PerFrameComponent.Lines -> {
    var i = 0
    while (i < c.cuts.size && x >= c.cuts[i]) i++
    if (c.constant[i]) abs(c.intercepts[i].toDouble()) else maxOf(abs(c.slopes[i].toDouble() * x), abs(c.intercepts[i].toDouble()))
  }
  else -> abs(c.eval2(x, x).toDouble())
}

/** How simple a form is, for choosing between the normalisations that all match: fewer pieces, fewer intercepts. */
internal fun score(c: PerFrameComponent): Double = when (c) {
  is PerFrameComponent.Constant, PerFrameComponent.PassThrough -> 0.0
  is PerFrameComponent.Lines -> c.slopes.size + 0.5 * c.intercepts.indices.count { c.intercepts[it] != 0f }
  is PerFrameComponent.OfSecond -> score(c.inner) + 0.1
  is PerFrameComponent.OfThird -> score(c.inner) + 0.1
  is PerFrameComponent.On -> score(c.inner) + 0.1
  is PerFrameComponent.Rounded -> score(c.inner)
  is PerFrameComponent.Sum -> score(c.a) + score(c.b)
  is PerFrameComponent.Prod -> score(c.a) + score(c.b)
  is PerFrameComponent.ShiftedProd ->
    score(c.a) + score(c.b) + (if (c.k != 0f) 0.5 else 0.0) + (if (abs(c.m) != 1f) 0.5 else 0.0)
}

/** [c] plus the constant [s]: exact on the fitted coefficients (every piece's intercept). */
internal fun shifted(c: PerFrameComponent, s: Double): PerFrameComponent = when {
  s == 0.0 -> c
  c is PerFrameComponent.Constant -> PerFrameComponent.Constant(fr(c.value + s))
  c === PerFrameComponent.PassThrough -> canon(PerFrameComponent.Lines(FloatArray(0), floatArrayOf(1f), floatArrayOf(fr(s)), BooleanArray(1), false))
  c is PerFrameComponent.Lines -> canon(
    PerFrameComponent.Lines(c.cuts, c.slopes, FloatArray(c.intercepts.size) { fr(c.intercepts[it] + s) }, c.constant, c.rounded),
  )
  else -> c
}

/** [c] times the constant [m]: exact on the fitted coefficients (slopes and intercepts). */
internal fun scaled(c: PerFrameComponent, m: Double): PerFrameComponent = when {
  m == 1.0 -> c
  c is PerFrameComponent.Constant -> PerFrameComponent.Constant(fr(c.value * m))
  c === PerFrameComponent.PassThrough -> canon(PerFrameComponent.Lines(FloatArray(0), floatArrayOf(fr(m)), floatArrayOf(0f), BooleanArray(1), false))
  c is PerFrameComponent.Lines -> canon(
    PerFrameComponent.Lines(
      c.cuts,
      FloatArray(c.slopes.size) { fr(c.slopes[it] * m) },
      FloatArray(c.intercepts.size) { fr(c.intercepts[it] * m) },
      c.constant,
      c.rounded,
    ),
  )
  else -> c
}

/**
 * The simplest spelling of a fitted line: one piece `1x + 0` is the input itself (a scaling by a ratio that is one up to the
 * rounding of its parts leaves a slope a ULP or two from 1, which is snapped; a clamp's slope is not).
 */
private fun canon(l: PerFrameComponent.Lines): PerFrameComponent {
  if (l.rounded) return l
  // Every sloped piece within 2 ULPs of ±1 is ±1 (what a ratio of a part to itself, rounded twice, comes out as).
  val slopes = FloatArray(l.slopes.size) { i ->
    val s = l.slopes[i]
    when {
      l.constant[i] -> s
      abs(s.toDouble() - 1.0) <= 2 * ulpOf(1.0) -> 1f
      abs(s.toDouble() + 1.0) <= 2 * ulpOf(1.0) -> -1f
      else -> s
    }
  }
  if (slopes.size == 1 && !l.constant[0] && slopes[0] == 1f && l.intercepts[0] == 0f) return PerFrameComponent.PassThrough
  return PerFrameComponent.Lines(l.cuts, slopes, l.intercepts, l.constant, false)
}
