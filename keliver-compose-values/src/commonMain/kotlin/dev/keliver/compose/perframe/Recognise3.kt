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
 * MS4-51b remainder (docs/COMPOSE_GENERATOR_DESIGN.md §37.4 (D)): the recognition of a lambda or a layer setter of THREE host values.
 *
 * What real code does with three values (Google's `TransformableSample`: `translationX = -offset.x * scale; scaleX = scale;
 * rotationZ = rotation`; the pager and the swipe panels): a block reads three values, and EACH SETTER follows one or two of them.
 * So the recogniser first finds which inputs a component depends on (it varies each input alone around an interior point), and:
 *   - none: a constant;  one: that input's one-input form (`y` and `z` name the second and third);
 *   - two: `recogniseTwo` over that pair with the third held at rest (`{"on":[i,j],"c":…}` when the pair is not the first two);
 *   - three: the sum `(f(x) + g(y)) + h(z)` or the product `(f(x) * g(y)) * h(z)` of one form of each (`sum3`, `prod3`),
 *     built from the three slices at a base point by exact scaling or shifting, as the two-input forms are, and validated on a
 *     5 x 5 x 5 grid of OFF-AXIS points.
 * A shifted product of THREE values, an outer function of a sum, and `IntOffset` over three values are not in the grammar.
 */

private fun thin(g: List<Float>): List<Float> = if (g.size == 7) listOf(g[1], g[2], g[4], g[5], g[6]) else g

/**
 * The form of [at0] over three inputs ([r] their ranges, [rest] their values at rest). Throws [NotBindable] for what is neither a
 * sum nor a product of one function of each when it depends on all three.
 */
internal fun recogniseThree(at0: (Float, Float, Float) -> Float, r: List<ProbeRange>, rest: List<Float>): RecognisedTwo {
  var calls = 0
  val memo = HashMap<Triple<Int, Int, Int>, Float>()
  fun at(x: Float, y: Float, z: Float): Float = memo.getOrPut(Triple(x.toRawBits(), y.toRawBits(), z.toRawBits())) {
    calls++
    at0(x, y, z)
  }
  fun place(i: Int, v: Float, base: List<Float>): Triple<Float, Float, Float> = Triple(
    if (i == 0) v else base[0],
    if (i == 1) v else base[1],
    if (i == 2) v else base[2],
  )

  fun atP(t: Triple<Float, Float, Float>) = at(t.first, t.second, t.third)
  val grids = r.map { gridOf(it) }
  // Dependence: vary each input alone around an interior point (a product that is zero at rest still varies there).
  val interior = List(3) { i ->
    val span = r[i].usualEnd.toDouble() - r[i].usualStart
    fr(r[i].usualStart + (if (span > 0.0) span else 1.0) * (0.41421356237 + 0.1 * i)).coerceIn(r[i].lo, r[i].hi)
  }
  val center = atP(Triple(interior[0], interior[1], interior[2]))
  val deps = (0..2).filter { i -> grids[i].any { g -> atP(place(i, g, interior)).toRawBits() != center.toRawBits() } }
  when (deps.size) {
    0 -> {
      val c = at(rest[0], rest[1], rest[2])
      calls++
      val again = at0(rest[0], rest[1], rest[2])
      if (fr(again).toRawBits() != fr(c).toRawBits()) {
        throw NotBindable("it gave ${fr(c)} and then ${fr(again)} for the same inputs", NotBindable.Kind.UNOBSERVABLE)
      }
      return RecognisedTwo(PerFrameComponent.Constant(fr(c)), calls)
    }
    1 -> {
      val i = deps[0]
      val one = recogniseFloat({ v -> atP(place(i, v, rest)) }, r[i]).component
      val wrapped = when (i) {
        0 -> one
        1 -> PerFrameComponent.OfSecond(one)
        else -> PerFrameComponent.OfThird(one)
      }
      return RecognisedTwo(wrapped, calls)
    }
    2 -> {
      val (i, j) = deps
      val two = recogniseTwo({ x, y -> atP(place(j, y, place(i, x, rest).toList())) }, r[i], r[j], rest[i], rest[j])
      val c = two.component
      return when {
        i == 0 && j == 1 -> RecognisedTwo(c, calls)
        c is PerFrameComponent.Sum || c is PerFrameComponent.Prod || c is PerFrameComponent.ShiftedProd -> RecognisedTwo(PerFrameComponent.On(i, j, c), calls)
        else -> throw NotBindable("it follows inputs $i and $j in a way that is neither a sum nor a product of one function of each", NotBindable.Kind.NOT_SEPARABLE)
      }
    }
  }

  val xs = thin(grids[0])
  val ys = thin(grids[1])
  val zs = thin(grids[2])

  fun close(cand: PerFrameComponent, x: Float, y: Float, z: Float): Boolean {
    val v = at(x, y, z)
    val host = cand.eval3(x, y, z)
    if (host.toRawBits() == fr(v).toRawBits()) return true
    val term = when (cand) {
      is PerFrameComponent.Sum3 -> maxOf(abs(cand.a.eval(x).toDouble()), abs(cand.b.eval(y).toDouble()), abs(cand.c.eval(z).toDouble()), abs(v.toDouble()))
      else -> maxOf(abs(host.toDouble()), abs(v.toDouble()))
    }
    return abs(host.toDouble() - v) <= THREE_ULPS * ulpOf(term)
  }

  fun validates(cand: PerFrameComponent): Boolean = xs.all { x -> ys.all { y -> zs.all { z -> close(cand, x, y, z) } } }

  // Bases: the values at rest, then an interior point (a product that is zero at rest has constant slices there), then the origin.
  val bases = ArrayList<List<Float>>()
  bases += rest
  bases += interior
  if ((0..2).all { 0f >= r[it].lo && 0f <= r[it].hi }) bases += listOf(0f, 0f, 0f)
  var best: PerFrameComponent? = null
  var bestScore = Double.POSITIVE_INFINITY
  var firstError: NotBindable? = null
  for ((index, base) in bases.distinct().withIndex()) {
    if (bestScore <= 0.0) break
    try {
      val (bx, by, bz) = base
      val c = at(bx, by, bz)
      val a = recogniseFloat({ v -> at(v, by, bz) }, r[0]).component
      val b = recogniseFloat({ v -> at(bx, v, bz) }, r[1]).component
      val d = recogniseFloat({ v -> at(bx, by, v) }, r[2]).component
      if (a is PerFrameComponent.Constant || b is PerFrameComponent.Constant || d is PerFrameComponent.Constant) continue
      val cd = c.toDouble()
      val candidates = ArrayList<PerFrameComponent>()
      // Sums: f = a - s, g = b - t, h = d - (2c - s - t): the shifts that make parts the inputs themselves, and none.
      for ((s, t) in listOf(cd - bx to cd - by, 0.0 to 0.0, cd - bx to 0.0, 0.0 to cd - by).distinct()) {
        candidates += PerFrameComponent.Sum3(shifted(a, -s), shifted(b, -t), shifted(d, -(2 * cd - s - t)))
      }
      // Products: f = a / m1, g = b / m2, h = d * m1 * m2 / c^2.
      if (cd != 0.0 && cd.isFinite()) {
        val ms = ArrayList<Pair<Double, Double>>()
        if (by != 0f && bz != 0f && bx != 0f) ms += (by.toDouble() * bz) to (bx.toDouble() * bz)
        if (bx != 0f && by != 0f) ms += (cd / bx) to (cd / by)
        ms += 1.0 to 1.0
        for ((m1, m2) in ms.distinct()) {
          candidates += PerFrameComponent.Prod3(scaled(a, 1.0 / m1), scaled(b, 1.0 / m2), scaled(d, m1 * m2 / (cd * cd)))
        }
      }
      candidates.filter { validates(it) }.minByOrNull { score3(it) }?.let {
        if (score3(it) < bestScore) {
          best = it
          bestScore = score3(it)
        }
      }
    } catch (e: NotBindable) {
      if (e.kind != NotBindable.Kind.NOT_LINEAR && e.kind != NotBindable.Kind.JUMP) throw e
      if (index == 0) firstError = e
    }
  }
  best?.let { return RecognisedTwo(it, calls) }
  throw firstError ?: NotBindable(
    "it follows all three of them, but it is neither a sum nor a product of one function of each",
    NotBindable.Kind.NOT_SEPARABLE,
  )
}

private fun score3(c: PerFrameComponent): Double = score(c)

/** Tolerance for the three-input grid: the two-input one (8 ULPs of the largest term), for one more operation. */
private const val THREE_ULPS: Double = 12.0
