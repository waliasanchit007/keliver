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
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

/*
 * MS4-51b: the recognition of a per-frame lambda's form from its values at probe inputs (docs/PER_FRAME_LAMBDAS.md
 * §3.1, steps 3–7), ported from MS4-51a's spike (PerFrameProbeSpikeTest) to common code. It sees a function of one
 * `Float`; the hooks and the snapshot observer that make that function out of the guest's lambda are PerFrameProbe.kt's.
 *
 * Kotlin/JS keeps a `Float` as an unrounded double, so every probe input and every coefficient written to the wire is
 * rounded to a real `Float` here ([fr]); results are compared by their `Float` bits, which rounds them too.
 */

/** Rule (4)'s tolerance: 4 `Float` ULPs of the largest term. */
internal const val TOLERANCE_ULPS: Double = 4.0

/** At most 4 corners (5 pieces). */
internal const val MAX_CORNERS: Int = 4

/** Why a lambda has no form the host can evaluate; the stub turns it into the developer's message. */
internal class NotBindable(val detail: String, val kind: Kind) : Exception(detail) {
  enum class Kind { NOT_LINEAR, JUMP, TWO_INPUTS, NOT_SEPARABLE, UNOBSERVABLE, WRITES, THROWS, NOT_FINITE, COLOUR }
}

/** Rounds to a real `Float` (on Kotlin/JS a `Float` is an unrounded double until its bits are taken). */
internal fun fr(d: Double): Float = Float.fromBits(d.toFloat().toRawBits())

internal fun fr(f: Float): Float = Float.fromBits(f.toRawBits())

/** One `Float` ULP of [v]'s magnitude. */
internal fun ulpOf(v: Double): Double {
  // The distance to the next `Float`, read from the exponent bits (MS4-51b §37.5): the same value as `next - f` (a power of two),
  // with two conversions of a `Float` instead of five, which is what this costs on Kotlin/JS. The largest finite `Float`'s
  // successor is infinite, as before.
  val bits = abs(v).toFloat().toRawBits()
  val exponent = (bits ushr 23) and 0xff
  if (exponent == 0xff || bits == 0x7f7fffff) return Double.POSITIVE_INFINITY
  return Float.fromBits(if (exponent > 23) (exponent - 23) shl 23 else 1 shl (maxOf(exponent, 1) - 1)).toDouble()
}

/** Floats in order as integers, so bisection can halve the distance in representable steps. */
internal fun key(f: Float): Long {
  val b = f.toRawBits()
  return if (b >= 0) b.toLong() else -(b and 0x7fffffff).toLong()
}

internal fun fromKey(k: Long): Float = if (k >= 0) Float.fromBits(k.toInt()) else Float.fromBits((-k).toInt() or Int.MIN_VALUE)

private class Pt(val x: Float, val y: Float) {
  override fun toString() = "($x, $y)"
}

private fun Pt.sameBits(o: Pt) = y.toRawBits() == o.y.toRawBits()

private fun constantRun(run: List<Pt>) = run.size >= 2 && run.all { it.sameBits(run[0]) }

/**
 * The domain an input is probed over: its usual range, and its domain [lo]..[hi] (by default ±[limit]; never beyond
 * ±2^24). A remote field's domain may be one-sided (`progress`: 0..1, design §37.1); the ladder never leaves it.
 */
internal class ProbeRange(val usualStart: Float, val usualEnd: Float, val limit: Float = TWO_24, lo: Float = -limit, hi: Float = limit) {
  val lo: Float = maxOf(lo, -TWO_24)
  val hi: Float = minOf(hi, TWO_24)
  val middle: Float get() = fr((usualStart + usualEnd) / 2f)

  /** Whether [o] has the same points. */
  fun sameAs(o: ProbeRange): Boolean = usualStart == o.usualStart && usualEnd == o.usualEnd && lo == o.lo && hi == o.hi

  /** The range as [FormMemo]'s keys have it, made once. */
  val text: String by lazy(LazyThreadSafetyMode.NONE) { "|${usualStart.toRawBits()},${usualEnd.toRawBits()},${lo.toRawBits()},${hi.toRawBits()}" }

  /** The ladder of this range, made once (a probe recognises a range's input once per component and per slice: design §37.5). */
  val ladderPoints: List<Float> by lazy(LazyThreadSafetyMode.NONE) { ladder(this) }

  /** The checks between the ladder's points, for a form without corners (made once, as the ladder is). */
  val gapPoints: List<Float> by lazy(LazyThreadSafetyMode.NONE) { gapPoints(ladderPoints) }

  /** What [componentsOf] asks, in its order. */
  val passPoints: List<Float> by lazy(LazyThreadSafetyMode.NONE) {
    val xs = ArrayList<Float>()
    xs += middle
    xs += ladderPoints
    // The recognition's repeat of its first input.
    xs += middle
    xs += gapPoints
    xs += usualValidation(this)
    xs
  }

  /** [passPoints] as an array: a list's element costs a call and a check of its bounds on Kotlin/JS. */
  val passXs: FloatArray by lazy(LazyThreadSafetyMode.NONE) { passPoints.toFloatArray() }

  /** [passPoints] in ascending order. */
  val sortedPoints: SortedPoints by lazy(LazyThreadSafetyMode.NONE) { SortedPoints(passPoints, this) }
}

/** Two points in every gap of [xs], which are in order. */
private fun gapPoints(xs: List<Float>): List<Float> {
  val out = ArrayList<Float>(2 * xs.size)
  for (j in 0 until xs.size - 1) for (frac in GAP_FRACTIONS) out += fr(xs[j] + (xs[j + 1].toDouble() - xs[j]) * frac)
  return out
}

internal val TWO_24: Float = 2f.pow(24)

/** The smallest normal `Float`, 2^-126. */
private const val SMALLEST_NORMAL = 1.1754943508222875E-38

/** Rule (1): the usual range, then powers of two out to the domain's bounds (±2^24 at most), and the bounds themselves. */
private fun ladder(r: ProbeRange): List<Float> {
  val xs = ArrayList<Float>()
  xs += 0f
  for (i in 0..8) xs += fr(r.usualStart + (r.usualEnd - r.usualStart) * i / 8f)
  for (k in -8..24) {
    val p = 2f.pow(k)
    xs += p
    xs += -p
  }
  xs += r.lo
  xs += r.hi
  return xs.filter { it >= r.lo && it <= r.hi }.distinct().sorted()
}

/** A piece of a fitted form. */
private class Segment(val from: Float, val slope: Float, val intercept: Float, val constant: Boolean) {
  fun eval(x: Float): Float = if (constant) intercept else slope * x + intercept
  override fun toString() = if (constant) "[$from: $intercept]" else "[$from: ${slope}x + $intercept]"
}

/** The fitted form as [PerFrameComponent]s evaluate it (the host's arithmetic, so the checks here are the host's). */
private fun Segment.asLines(all: List<Segment>, rounded: Boolean): PerFrameComponent.Lines = PerFrameComponent.Lines(
  cuts = FloatArray(all.size - 1) { all[it + 1].from },
  slopes = FloatArray(all.size) { if (all[it].constant) 0f else all[it].slope },
  intercepts = FloatArray(all.size) { all[it].intercept },
  constant = BooleanArray(all.size) { all[it].constant },
  rounded = rounded,
)

private fun linesOf(segments: List<Segment>, rounded: Boolean = false): PerFrameComponent.Lines = segments[0].asLines(segments, rounded)

private fun largestTerm(form: PerFrameComponent, x: Float): Double = when (form) {
  is PerFrameComponent.Constant -> abs(form.value.toDouble())
  PerFrameComponent.PassThrough -> abs(x.toDouble())
  is PerFrameComponent.Lines -> {
    var i = 0
    while (i < form.cuts.size && x >= form.cuts[i]) i++
    if (form.constant[i]) abs(form.intercepts[i].toDouble()) else maxOf(abs(form.slopes[i].toDouble() * x), abs(form.intercepts[i].toDouble()))
  }
  else -> error("a component over two inputs has no one-input term (Recognise2.kt measures those)")
}

/** The host's error at [x] against the lambda's [y], in ULPs of the largest term (rule (4)'s unit). */
private fun ulps(form: PerFrameComponent, x: Float, y: Float): Double {
  val host = form.eval(x)
  if (host.toRawBits() == fr(y).toRawBits()) return 0.0
  if (form !is PerFrameComponent.Lines) return Double.POSITIVE_INFINITY // bitwise or nothing
  return abs(host.toDouble() - y.toDouble()) / ulpOf(maxOf(largestTerm(form, x), abs(y.toDouble())))
}

internal fun within(form: PerFrameComponent, x: Float, y: Float): Boolean = ulps(form, x, y) <= TOLERANCE_ULPS

/**
 * Whether [q] continues [run]'s line. A constant run continues only with the same float (a clamp's bound is exact).
 * Otherwise the line goes through the run's point nearest zero and the point farthest from it, and the tolerance adds
 * what those two points' own rounding carries along the line.
 */
private fun fits(run: List<Pt>, q: Pt, memo: FitMemo): Boolean {
  if (run.size < 2) return true
  if (constantRun(run)) return q.sameBits(run[0])
  // The same arithmetic as ever, without the allocations (MS4-51b §37.5): `run + q`, two scans with lambdas, and three ULPs per point
  // made this the second-largest cost of a probe on Kotlin/JS (the work was quadratic in the probes, each step re-checking every point).
  // The first of equal candidates wins (`minBy`, `maxBy`), the two ULPs that do not depend on the point are taken once.
  var near = run[0]
  for (i in 1 until run.size) if (abs(run[i].x) < abs(near.x)) near = run[i]
  if (abs(q.x) < abs(near.x)) near = q
  var far = run[0]
  var farDistance = abs(far.x.toDouble() - near.x)
  for (i in 1 until run.size) {
    val d = abs(run[i].x.toDouble() - near.x)
    if (d > farDistance) {
      far = run[i]
      farDistance = d
    }
  }
  if (abs(q.x.toDouble() - near.x) > farDistance) {
    far = q
    farDistance = abs(q.x.toDouble() - near.x)
  }
  val s = (far.y.toDouble() - near.y) / (far.x.toDouble() - near.x)
  val b = near.y - s * near.x
  val farHalfUlp = 0.5 * ulpOf(far.y.toDouble())
  val nearHalfUlp = 0.5 * ulpOf(near.y.toDouble())
  val span = abs(far.x.toDouble() - near.x)
  fun ok(pt: Pt): Boolean {
    val line = near.y + s * (pt.x.toDouble() - near.x)
    val carried = farHalfUlp * abs(pt.x.toDouble() - near.x) / span + nearHalfUlp
    return abs(pt.y - line) <= TOLERANCE_ULPS * ulpOf(maxOf(abs(s * pt.x), abs(b), abs(pt.y.toDouble()))) + carried
  }
  if (!ok(q)) return false
  // The line is the same as the one the points of this run were last checked against (same nearest and farthest point): they stand
  // and only the new ones are checked. The ladder moves away from zero, so after its first few points this is most of the calls.
  val from = if (memo.run === run && memo.near === near && memo.far === far) memo.verified else 0
  for (i in from until run.size) if (!ok(run[i])) return false
  memo.run = run
  memo.near = near
  memo.far = far
  memo.verified = run.size
  return true
}

/** The points of a run already checked against one fitted line (identified by the points it goes through), see [fits]. */
private class FitMemo {
  var run: List<Pt>? = null
  var near: Pt? = null
  var far: Pt? = null
  var verified = 0
}

/** Splits the probes into runs on one line each, locating each corner by bisection on the bits (step 5). */
private fun segment(at: (Float) -> Float, pts: List<Pt>): List<List<Pt>> {
  val runs = mutableListOf<List<Pt>>()
  var run = mutableListOf(pts[0])
  val fitMemo = FitMemo()
  var i = 1
  while (i < pts.size) {
    val q = pts[i]
    if (fits(run, q, fitMemo)) {
      run.add(q)
      i++
      continue
    }
    val next = pts.getOrNull(i + 1)
    val rightConstant = next != null && next.sameBits(q)
    val leftConstant = constantRun(run)
    val onLeft: (Pt) -> Boolean = when {
      leftConstant -> { m -> m.sameBits(run[0]) }
      rightConstant -> { m -> !m.sameBits(q) }
      else -> { m -> fits(run, m, fitMemo) }
    }
    var lo = run.last()
    var hi = q
    while (key(hi.x) - key(lo.x) > 1) {
      val mx = fromKey((key(lo.x) + key(hi.x)) / 2)
      val m = Pt(mx, at(mx))
      if (onLeft(m)) lo = m else hi = m
    }
    // Continuity: across adjacent floats a corner moves the value by a slope times one step; a branch jumps.
    val leftSlope = if (run.size >= 2) abs((run.last().y.toDouble() - run.first().y) / (run.last().x.toDouble() - run.first().x)) else 0.0
    val rightSlope = if (q.x != hi.x) abs((q.y.toDouble() - hi.y) / (q.x.toDouble() - hi.x)) else 0.0
    val step = hi.x.toDouble() - lo.x
    // Under the smallest normal float the steps between values no longer shrink with the value, so a corner through zero
    // (`abs(x / 312f) * 6f`) moves by many of them: not a jump, whatever the lambda's own rounding adds.
    val allowed = 2 * maxOf(leftSlope, rightSlope) * step + TOLERANCE_ULPS * ulpOf(maxOf(abs(lo.y.toDouble()), abs(hi.y.toDouble()))) + SMALLEST_NORMAL
    if (abs(hi.y.toDouble() - lo.y) > allowed) {
      throw NotBindable("it jumps from ${fr(lo.y)} to ${fr(hi.y)} at input ≈ ${hi.x}", NotBindable.Kind.JUMP)
    }
    if (lo.x != run.last().x && (leftConstant || rightConstant)) run.add(lo)
    runs += run
    if (runs.size > MAX_CORNERS) {
      throw NotBindable("it has more than $MAX_CORNERS corners (the fifth near input ${hi.x})", NotBindable.Kind.NOT_LINEAR)
    }
    run = mutableListOf(hi)
    if (hi.x == q.x) i++
  }
  runs += run
  return runs
}

/**
 * The `Float` slope and intercept within [SNAP_ULPS] of the fitted ([s], [b]) that reproduce the most of [run]'s probes
 * bitwise, in the host's arithmetic (a `Float` multiply, then a `Float` add); ties go to the most matches at the
 * validation's check points inside the segment ([checks], already evaluated), then to the smaller largest error, then
 * to the fit itself (the maintainer's ruling 2026-12-09, note §3.1). Next to a corner the bisection leaves a segment's outermost probes one float inside it, so the
 * fitted slope of `1f - p` is -0.99999997, which rounds to a neighbour of -1: the host's value is then a ULP off at
 * some inputs, and a progress ring's arc end moves a pixel on those frames. An exact form comes out exact; a form that
 * no candidate reproduces keeps the fit. No lambda calls.
 */
private fun snap(run: List<Pt>, s: Double, b: Double, checks: List<Pt>): Pair<Float, Float> {
  fun around(v: Double): List<Float> {
    val k = key(fr(v))
    return listOf(fr(v)) + (1..SNAP_ULPS).flatMap { d -> listOf(fromKey(k - d), fromKey(k + d)) }
  }
  fun hits(points: List<Pt>, cs: Float, cb: Float): Int = points.count { p -> fr(fr(cs * p.x) + cb).toRawBits() == fr(p.y).toRawBits() }
  var best = fr(s) to fr(b)
  // Early exit (MS4-51b remainder): when the unsnapped fit already reproduces every probe and every check point bit for
  // bit, no candidate can beat it (the search keeps the first of equals, and the fit is its first candidate), so the 24
  // others, each checked against every point in emulated `Float`, are skipped. Same result, a fraction of the time.
  if (hits(run, best.first, best.second) == run.size && hits(checks, best.first, best.second) == checks.size) {
    SnapStats.earlyExits++
    return best
  }
  SnapStats.searches++
  var bestHits = -1
  var bestCheckHits = -1
  var bestError = Double.NaN
  // The same search with each rounding done once (MS4-51b §37.5): the product `fr(cs * x)` depends on the slope candidate alone
  // (5 of them, not 25), the probes' `Float` values are rounded once, and one pass over the run gives its hits and its error. On
  // Kotlin/JS a `Float` is rounded by hand (`fr`), and this search was the largest single cost of a probe.
  val ys = FloatArray(run.size) { fr(run[it].y) }
  val cys = FloatArray(checks.size) { fr(checks[it].y) }
  val products = FloatArray(run.size)
  val checkProducts = FloatArray(checks.size)
  for (cs in around(s)) {
    for (i in run.indices) products[i] = fr(cs * run[i].x)
    for (i in checks.indices) checkProducts[i] = fr(cs * checks[i].x)
    for (cb in around(b)) {
      var runHits = 0
      for (i in run.indices) if (fr(products[i] + cb).toRawBits() == ys[i].toRawBits()) runHits++
      // Fewer run hits than the best so far: it cannot be better whatever its check hits and error are (the order of the
      // comparison below is run hits, then check hits, then the error), so those are not computed.
      if (runHits < bestHits) continue
      var checkHits = 0
      for (i in checks.indices) if (fr(checkProducts[i] + cb).toRawBits() == cys[i].toRawBits()) checkHits++
      val better = when {
        runHits != bestHits -> true
        checkHits != bestCheckHits -> checkHits > bestCheckHits
        // A tie on both: the smaller largest error wins (each is computed only here, and the best's once, when first needed).
        else -> {
          if (bestError.isNaN()) bestError = errorOf(run, ys, best.first, best.second)
          errorOf(run, ys, cs, cb) < bestError
        }
      }
      if (better) {
        best = cs to cb
        bestHits = runHits
        bestCheckHits = checkHits
        bestError = Double.NaN // not computed until a tie needs it
      }
    }
  }
  return best
}

/** The largest distance of the line `cs * x + cb` (in the host's `Float` arithmetic) from [ys] over [run]'s probes. */
private fun errorOf(run: List<Pt>, ys: FloatArray, cs: Float, cb: Float): Double {
  var error = 0.0
  for (i in run.indices) error = maxOf(error, abs(fr(fr(cs * run[i].x) + cb).toDouble() - ys[i]))
  return error
}

private const val SNAP_ULPS = 2

/** How the snap ended, for tests: segments whose fit was already exact (the early exit) and segments that searched. */
internal object SnapStats {
  var earlyExits = 0
  var searches = 0
}

/**
 * Step 5's fit: the slope from each segment's outermost probes, the intercept from the probe at 0 (rule (4)). [closer]
 * ([lookCloser]): the slope from that anchor to the outermost probe farther from it. A probe a hair past a corner still fits the run
 * within the tolerance; as an outermost probe it would turn the whole line.
 */
private fun fit(runs: List<List<Pt>>, r: ProbeRange, checks: List<Pt> = emptyList(), closer: Boolean = false): List<Segment> {
  val middle = r.middle
  val segments = runs.mapIndexed { idx, run ->
    val from = if (idx == 0) Float.NEGATIVE_INFINITY else run.first().x
    if (run.all { it.sameBits(run[0]) }) {
      Segment(from, 0f, fr(run[0].y), constant = true)
    } else {
      val a = run.first()
      val b = run.last()
      val anchor = run.firstOrNull { it.x == 0f } ?: run.minBy { abs(it.x - middle) }
      val end = if (abs(a.x.toDouble() - anchor.x) >= abs(b.x.toDouble() - anchor.x)) a else b
      val s = if (closer) (end.y.toDouble() - anchor.y) / (end.x.toDouble() - anchor.x) else (b.y.toDouble() - a.y) / (b.x.toDouble() - a.x)
      val inside = checks.filter { it.x > a.x && it.x < b.x }
      val (slope, intercept) = ProbePhases.phase("snap") { snap(run, s, anchor.y - s * anchor.x, inside) }
      Segment(from, slope, intercept, constant = false)
    }
  }
  // A corner between two SLOPED segments is placed where the two fitted lines meet (the bisection is only as sharp as
  // the tolerance there); next to a constant segment the bisection is exact.
  return segments.mapIndexed { idx, s ->
    val prev = segments.getOrNull(idx - 1)
    if (prev != null && !prev.constant && !s.constant && prev.slope != s.slope) {
      val x = (s.intercept.toDouble() - prev.intercept) / (prev.slope.toDouble() - s.slope)
      val bracket = runs[idx].first().x.toDouble()
      val width = abs(runs[idx].first().x.toDouble() - runs[idx - 1].last().x)
      val reach = 2 * TOLERANCE_ULPS * ulpOf(maxOf(abs(s.slope.toDouble() * bracket), abs(s.intercept.toDouble()))) / abs(prev.slope.toDouble() - s.slope)
      if (x.isFinite() && abs(x - bracket) <= reach + 2 * width) Segment(fr(x), s.slope, s.intercept, false) else s
    } else {
      s
    }
  }
}

/** Irrational fractions of a gap, so a validation probe is never on a round number a branch would pick. */
internal val GAP_FRACTIONS = doubleArrayOf(0.31830988618, 0.61803398875)

/** Sixteen irrational fractions of the usual range (step 7). */
internal fun usualValidation(r: ProbeRange): List<Float> =
  (0 until 16).map { k -> fr(r.usualStart + (r.usualEnd.toDouble() - r.usualStart) * ((k + 0.41421356237) / 16.0)) }

/** The result of a recognition: the component, and how many calls of the lambda it took. */
internal class Recognised(val component: PerFrameComponent, val calls: Int)

/**
 * Steps 3–7 for a `Float` output: ladder, repeat, the special forms (pass-through, constant), the corners, the fit and
 * the off-ladder validation. [at] is the lambda at an input (it throws [NotBindable] for a probe the hooks refused).
 *
 * [closer] only for a lambda of ONE input: what [lookCloser] finds lies between the ladder's points, where neither the grid that
 * tells a sum of two inputs from their product nor `FormMemo`'s points for two and three inputs look, so a slice of those that needs
 * it stays refused.
 */
internal fun recogniseFloat(at0: (Float) -> Float, r: ProbeRange, closer: Boolean = false): Recognised {
  var calls = 0
  val at: (Float) -> Float = { x ->
    calls++
    at0(x)
  }
  val x0 = r.middle
  val pts = ProbePhases.phase("ladder") {
    at(x0).let { first ->
      val pts = r.ladderPoints.map { Pt(it, at(it)) }
      val again = at(x0)
      if (fr(again).toRawBits() != fr(first).toRawBits()) {
        throw NotBindable("it gave ${fr(first)} and then ${fr(again)} for the same input", NotBindable.Kind.UNOBSERVABLE)
      }
      pts
    }
  }
  pts.firstOrNull { !it.y.isFinite() }?.let { throw NotBindable("it is not finite at input ${it.x}", NotBindable.Kind.NOT_FINITE) }
  val runs = when {
    pts.all { fr(it.y).toRawBits() == it.x.toRawBits() } -> null
    pts.all { it.sameBits(pts[0]) } -> null
    else -> ProbePhases.phase("corners") { segment(at, pts) }
  }
  val unsnapped: PerFrameComponent = when {
    runs != null -> ProbePhases.phase("fit") { linesOf(fit(runs, r)) }
    pts.all { fr(it.y).toRawBits() == it.x.toRawBits() } -> PerFrameComponent.PassThrough
    else -> PerFrameComponent.Constant(fr(pts[0].y))
  }
  val cuts = (unsnapped as? PerFrameComponent.Lines)?.cuts?.toList().orEmpty()
  val checkXs = ArrayList<Float>(if (cuts.isEmpty()) r.gapPoints else gapPoints((r.ladderPoints + cuts).distinct().sorted()))
  checkXs += usualValidation(r)
  // The check points' values are computed once: the snap breaks its ties on them (the maintainer's ruling, 2026-12-09),
  // and the fitted form is then validated against the same values.
  val checks = ProbePhases.phase("validate") { checkXs.map { Pt(it, at(it)) } }
  val form = if (runs != null) ProbePhases.phase("fit") { linesOf(fit(runs, r, checks)) } else unsnapped
  val misses = ProbePhases.phase("validate") { checks.filter { !within(form, it.x, it.y) } }
  if (misses.isEmpty()) return Recognised(form, calls)
  if (closer) ProbePhases.phase("closer") { lookCloser(at, r, pts + checks, misses) }?.let { return Recognised(it, calls) }
  val x = misses[0].x
  throw NotBindable("it curves between the probes (at input $x it gives ${fr(misses[0].y)}, a straight line through its neighbours ${form.eval(x)})", NotBindable.Kind.NOT_LINEAR)
}

/** How many times [lookCloser] halves (about) the gaps that a check missed. */
private const val CLOSER_LOOKS = 4

/**
 * The second look at a lambda whose first form [misses] some checks: two corners lie between two probes (the ladder is coarse
 * beyond the usual range: a carousel's card that bends at -2184 and at -2683, both between -4096 and -2048). Every value known so
 * far ([known]) becomes a probe, and each miss's neighbourhood gets new checks, until a form holds at all of them. A form that the
 * first look accepts never comes here, so what it gives is unchanged. Null when no form holds: a curve, which has ever more corners
 * the closer one looks.
 */
private fun lookCloser(at: (Float) -> Float, r: ProbeRange, known: List<Pt>, misses: List<Pt>): PerFrameComponent? {
  var pts = known.distinctBy { it.x }.sortedBy { it.x }
  var around = misses
  repeat(CLOSER_LOOKS) {
    if (pts.any { !it.y.isFinite() }) return null
    val runs = try {
      segment(at, pts)
    } catch (e: NotBindable) {
      return null
    }
    val rough = linesOf(fit(runs, r, closer = true))
    // New checks: in the gaps beside each miss, and in the gaps beside each corner (the probes at the corner's own bracket included).
    val xs = (pts.map { it.x } + rough.cuts.toList()).distinct().sorted()
    val near = (around.map { it.x } + rough.cuts.toList()).toSet()
    val checkXs = ArrayList<Float>()
    for (j in 0 until xs.size - 1) {
      if (xs[j] in near || xs[j + 1] in near) for (frac in GAP_FRACTIONS) checkXs += fr(xs[j] + (xs[j + 1].toDouble() - xs[j]) * frac)
    }
    val checks = checkXs.map { Pt(it, at(it)) }
    val form = linesOf(fit(runs, r, checks, closer = true))
    val missed = (pts + checks).filter { !within(form, it.x, it.y) }
    if (missed.isEmpty()) return form
    around = missed
    pts = (pts + checks).distinctBy { it.x }.sortedBy { it.x }
  }
  return null
}

/**
 * The points [recogniseFloat] asks a constant at: the ladder, the checks in every gap, the usual points and the middle. A form with
 * corners is asked around its [cuts] as well.
 */
internal fun recognitionPoints(r: ProbeRange, cuts: List<Float> = emptyList()): List<Float> {
  val out = ArrayList<Float>(r.ladderPoints)
  out += if (cuts.isEmpty()) r.gapPoints else gapPoints((r.ladderPoints + cuts).distinct().sorted())
  out += usualValidation(r)
  out += r.middle
  return out.distinctBy { it.toRawBits() }
}

/**
 * Of [size] components that come together ([at], a layer block's setters at an input), those with one value at every point
 * [recogniseFloat] would ask them at: it answers `Constant` for exactly these, so it need not be run for them (design §37.7). Null
 * where it has to be run for all: a refused input is its to report.
 */
internal fun componentsOf(size: Int, r: ProbeRange, at: (Float) -> FloatArray): OnePass? {
  val xs = r.passXs
  val repeat = r.ladderPoints.size + 1
  val constants = arrayOfNulls<PerFrameComponent.Constant>(size)
  // The components with one value so far are the first [same] of these: the loop below runs at each of a few hundred points.
  val candidates = IntArray(size) { it }
  var same = size
  try {
    val first = at(xs[0])
    val rows = Array(xs.size) { first }
    for (i in xs.indices) {
      val values = if (i == 0) first else at(xs[i])
      rows[i] = values
      // The repeat of the first input: what differs there is the recognition's to refuse.
      if (i == repeat) {
        for (k in 0 until size) if (values[k].toRawBits() != first[k].toRawBits()) return null
      }
      var j = 0
      while (j < same) {
        val k = candidates[j]
        val v = values[k]
        // 0 and -0 are two values to the recognition, and equal to `==`: it decides a zero with a sign.
        if (v == first[k] && (v != 0f || 1f / v > 0f)) j++ else candidates[j] = candidates[--same]
      }
    }
    for (j in 0 until same) {
      val k = candidates[j]
      if (first[k].isFinite()) constants[k] = PerFrameComponent.Constant(fr(first[k]))
    }
    return OnePass(xs, rows, constants)
  } catch (e: NotBindable) {
    return null
  }
}

/** What one run of a block at each of the recognition's points gave: the [constants], and the values for the components that are none. */
internal class OnePass(private val xs: FloatArray, val rows: Array<FloatArray>, val constants: Array<PerFrameComponent.Constant?>) {
  private var next = 0

  /** Another component is recognised: it asks from the first point again. */
  fun start() {
    next = 0
  }

  /**
   * The values at [x], or null for an input that is not one of the points (a corner's bisection). [recogniseFloat] asks in this order,
   * so most are the next one: no hash of a `Float`'s bits, which is what a lookup costs on Kotlin/JS.
   */
  fun at(x: Float): FloatArray? {
    if (x == 0f && 1f / x < 0f) return null
    for (i in next until xs.size) {
      if (xs[i] == x) {
        next = i + 1
        return rows[i]
      }
    }
    return null
  }
}

/**
 * Steps 3–7 for an `Int` output (an `IntOffset` component): a constant, or ONE rounded line (`roundToInt()` of an affine
 * form), fitted from its steps (step 6) and validated with rule (4): equal, or one off only where the exact value is
 * within the tolerance of a half. A rounded form with a clamp or a corner is not in version 1's grammar.
 */
internal fun recogniseRounded(at0: (Float) -> Float, r: ProbeRange): Recognised {
  var calls = 0
  val at: (Float) -> Float = { x ->
    calls++
    at0(x)
  }
  val x0 = r.middle
  val pts = ProbePhases.phase("ladder") {
    val first = at(x0)
    val pts = r.ladderPoints.map { Pt(it, at(it)) }
    val again = at(x0)
    if (again != first) throw NotBindable("it gave ${first.toInt()} and then ${again.toInt()} for the same input", NotBindable.Kind.UNOBSERVABLE)
    pts
  }
  if (pts.all { it.y == pts[0].y }) return Recognised(PerFrameComponent.Constant(pts[0].y), calls)
  val found = ProbePhases.phase("steps") { recogniseRoundedSteps(at, r, pts) }
  return Recognised(found, calls)
}

private fun recogniseRoundedSteps(at: (Float) -> Float, r: ProbeRange, pts: List<Pt>): PerFrameComponent {
  // The far step: as far out as the values stay well inside an Int and a Float still separates the steps.
  var far = minOf(2f.pow(20), r.hi)
  while (far > 1f && abs(at(far)) > 2f.pow(22)) far /= 2f
  val r0 = at(0f)
  val rf = at(far)
  if (rf == r0) throw NotBindable("its rounded value does not change between 0 and $far", NotBindable.Kind.NOT_LINEAR)
  val up = rf > r0
  fun reached(v: Float, target: Float) = if (up) v >= target else v <= target
  fun firstStep(target: Float): Float {
    var lo = 0f
    var hi = far
    while (key(hi) - key(lo) > 1) {
      val m = fromKey((key(lo) + key(hi)) / 2)
      if (reached(at(m), target)) hi = m else lo = m
    }
    return hi
  }
  val near = firstStep(if (up) r0 + 1 else r0 - 1)
  val farStep = firstStep(rf)
  val halfNear = r0 + if (up) 0.5 else -0.5
  val halfFar = rf + if (up) -0.5 else 0.5
  val slope = (halfFar - halfNear) / (farStep.toDouble() - near)
  val line = PerFrameComponent.Lines(FloatArray(0), floatArrayOf(fr(slope)), floatArrayOf(fr(halfNear - slope * near)), BooleanArray(1), rounded = true)
  val xs = pts.map { it.x }
  val checks = ArrayList<Float>(xs)
  for (j in 0 until xs.size - 1) for (frac in GAP_FRACTIONS) checks += fr(xs[j] + (xs[j + 1].toDouble() - xs[j]) * frac)
  checks += usualValidation(r)
  for (x in checks) {
    val y = at(x)
    val host = line.eval(x)
    if (host == y) continue
    val exact = line.slopes[0].toDouble() * x + line.intercepts[0]
    val term = maxOf(abs(line.slopes[0].toDouble() * x), abs(line.intercepts[0].toDouble()))
    val nearHalf = abs(abs(exact - floor(exact)) - 0.5) <= TOLERANCE_ULPS * ulpOf(term)
    val ok = abs(host - y) <= TOLERANCE_ULPS * ulpOf(term) || (abs(host - y) == 1f && nearHalf)
    if (!ok) {
      throw NotBindable(
        "its rounded value is not one rounded straight line (at input $x it gives ${y.roundToInt()}, the line through its steps ${host.roundToInt()}); " +
          "a rounded value with a clamp or a corner is not in this version",
        NotBindable.Kind.NOT_LINEAR,
      )
    }
  }
  return line
}
