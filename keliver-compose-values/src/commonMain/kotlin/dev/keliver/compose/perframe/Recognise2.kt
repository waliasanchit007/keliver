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

private fun gridOf(r: ProbeRange): List<Float> {
  val span = r.usualEnd.toDouble() - r.usualStart
  val width = if (span > 0.0) span else 1.0
  return GRID_FRACTIONS.map { f -> fr(r.usualStart + width * f).coerceIn(r.lo, r.hi) }.distinct()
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
 * note. Throws [NotBindable] for what is neither a sum nor a product (kind [NotBindable.Kind.NOT_SEPARABLE]) or a curve.
 */
internal fun recogniseTwo(at0: (Float, Float) -> Float, rx: ProbeRange, ry: ProbeRange, restX: Float, restY: Float): RecognisedTwo {
  var calls = 0
  val memo = HashMap<Long, Float>()
  fun at(x: Float, y: Float): Float {
    val key = (x.toRawBits().toLong() shl 32) xor (y.toRawBits().toLong() and 0xffffffffL)
    return memo.getOrPut(key) {
      calls++
      at0(x, y)
    }
  }
  val xs = gridOf(rx)
  val ys = gridOf(ry)

  fun close(cand: PerFrameComponent, x: Float, y: Float): Boolean {
    val v = at(x, y)
    val host = cand.eval2(x, y)
    if (host.toRawBits() == fr(v).toRawBits()) return true
    val term = when (cand) {
      is PerFrameComponent.Sum -> maxOf(abs(cand.a.eval(x).toDouble()), abs(cand.b.eval(y).toDouble()), abs(v.toDouble()))
      is PerFrameComponent.OfSecond -> maxOf(term1(cand.inner, y), abs(v.toDouble()))
      is PerFrameComponent.Prod -> maxOf(abs(host.toDouble()), abs(v.toDouble()))
      else -> maxOf(term1(cand, x), abs(v.toDouble()))
    }
    return abs(host.toDouble() - v) <= GRID_ULPS * ulpOf(term)
  }

  fun validates(cand: PerFrameComponent): Boolean = xs.all { x -> ys.all { y -> close(cand, x, y) } }

  // The simplest valid candidate over the bases (the rest values first, then the origin and an interior point): a sum recognised at
  // the origin has no noise from a rounded `c`, a product at the values at rest is the exact one. A candidate of score 0 (two
  // pass-throughs, constants) cannot be bettered, so the search ends there.
  var best: PerFrameComponent? = null
  var bestScore = Double.POSITIVE_INFINITY
  var firstError: NotBindable? = null
  for ((index, base) in basesOf(rx, ry, restX, restY).withIndex()) {
    val (bx, by) = base
    if (bestScore <= 0.0) break
    try {
      val c = at(bx, by)
      // A read the guest cannot observe: the same inputs twice (the memo above would hide it).
      calls++
      val again = at0(bx, by)
      if (fr(again).toRawBits() != fr(c).toRawBits()) {
        throw NotBindable("it gave ${fr(c)} and then ${fr(again)} for the same inputs", NotBindable.Kind.UNOBSERVABLE)
      }
      val a = recogniseFloat({ x -> at(x, by) }, rx).component
      val b = recogniseFloat({ y -> at(bx, y) }, ry).component
      val aConst = a is PerFrameComponent.Constant
      val bConst = b is PerFrameComponent.Constant
      val candidates = ArrayList<PerFrameComponent>()
      when {
        aConst && bConst -> candidates += PerFrameComponent.Constant(fr(c))
        bConst -> candidates += a
        aConst -> candidates += PerFrameComponent.OfSecond(b)
        else -> {
          val cd = c.toDouble()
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
      candidates.filter { validates(it) }.minByOrNull { score(it) }?.let { c ->
        if (score(c) < bestScore) {
          best = c
          bestScore = score(c)
        }
      }
    } catch (e: NotBindable) {
      // A curve or a jump at THIS base may be the base's (a product's slice at zero): the next base decides. Anything else is the lambda's.
      if (e.kind != NotBindable.Kind.NOT_LINEAR && e.kind != NotBindable.Kind.JUMP) throw e
      // The error to report is the one at the values at rest (the first base): a later base's slices say less about the lambda.
      if (index == 0) firstError = e
    }
  }
  best?.let { return RecognisedTwo(it, calls) }
  throw firstError ?: NotBindable(
    "it is neither a sum nor a product of one function of each (it mixes the two, e.g. `p * q + p` or `lerp(p, q, r)`)",
    NotBindable.Kind.NOT_SEPARABLE,
  )
}

/** Tolerance for the off-axis grid: the one-input tolerance (4 ULPs of the largest term) for each of the two parts. */
private const val GRID_ULPS: Double = 8.0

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
private fun score(c: PerFrameComponent): Double = when (c) {
  is PerFrameComponent.Constant, PerFrameComponent.PassThrough -> 0.0
  is PerFrameComponent.Lines -> c.slopes.size + 0.5 * c.intercepts.indices.count { c.intercepts[it] != 0f }
  is PerFrameComponent.OfSecond -> score(c.inner) + 0.1
  is PerFrameComponent.Sum -> score(c.a) + score(c.b)
  is PerFrameComponent.Prod -> score(c.a) + score(c.b)
}

/** [c] plus the constant [s]: exact on the fitted coefficients (every piece's intercept). */
private fun shifted(c: PerFrameComponent, s: Double): PerFrameComponent = when {
  s == 0.0 -> c
  c is PerFrameComponent.Constant -> PerFrameComponent.Constant(fr(c.value + s))
  c === PerFrameComponent.PassThrough -> canon(PerFrameComponent.Lines(FloatArray(0), floatArrayOf(1f), floatArrayOf(fr(s)), BooleanArray(1), false))
  c is PerFrameComponent.Lines -> canon(
    PerFrameComponent.Lines(c.cuts, c.slopes, FloatArray(c.intercepts.size) { fr(c.intercepts[it] + s) }, c.constant, c.rounded),
  )
  else -> c
}

/** [c] times the constant [m]: exact on the fitted coefficients (slopes and intercepts). */
private fun scaled(c: PerFrameComponent, m: Double): PerFrameComponent = when {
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
