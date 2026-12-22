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
 * MS4-51b remainder (docs/COMPOSE_GENERATOR_DESIGN.md §37.4 (D)): the recognition of a layer setter or lambda in a block that reads
 * THREE host values.
 *
 * What real code does with three values (Google's `TransformableSample`: `translationX = -offset.x * scale; scaleX = scale;
 * rotationZ = rotation`): a block reads several host values, and EACH SETTER follows one or two of them. So the recogniser first finds
 * which inputs a component seems to depend on (it varies each input alone around two interior points), and:
 *   - none: a constant;  one: that input's one-input form (`y` and `z` name the second and third);
 *   - two: `recogniseTwo` over that pair with the third held at rest (`{"on":[i,j],"c":…}` when the pair is not the first two);
 *   - three: refused (there is no sample of a setter that mixes all three, so no form for it: it would freeze speculative API).
 * Whatever the answer, it is then CHECKED against the lambda on a 5 x 5 x 5 grid of off-axis points where ALL THREE inputs vary: an
 * input the dependence test missed (`scale * (rot - 1f).coerceAtLeast(0f)` does not move with `scale` where `rot < 1`) fails the check
 * and the component is refused, never drawn wrong.
 */

internal fun thin(g: List<Float>): List<Float> = if (g.size == 7) listOf(g[1], g[2], g[4], g[5], g[6]) else g

/**
 * The form of [at0] over three inputs ([r] their ranges, [rest] their values at rest). Throws [NotBindable] when it follows all three,
 * or when the form found does not match the lambda over the grid of all three inputs.
 */
internal fun recogniseThree(at0: (Float, Float, Float) -> Float, r: List<ProbeRange>, rest: List<Float>): RecognisedTwo {
  var calls = 0
  val memo = PointMemo<Float>()
  fun at(x: Float, y: Float, z: Float): Float = memo.getOrPut(x, y, z) {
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

  // Dependence: vary each input alone around interior points (a product that is zero at rest still varies there). Two bases, so a
  // clamp that is flat around one of them is seen from the other; whatever is still missed is caught by the check below.
  fun interiorAt(f: Double) = List(3) { i ->
    val span = r[i].usualEnd.toDouble() - r[i].usualStart
    fr(r[i].usualStart + (if (span > 0.0) span else 1.0) * (f + 0.1 * i)).coerceIn(r[i].lo, r[i].hi)
  }
  val bases = listOf(interiorAt(0.41421356237), interiorAt(0.86), rest)
  val deps = ProbePhases.phase("three:deps") {
    (0..2).filter { i ->
      bases.any { base ->
        val center = atP(Triple(base[0], base[1], base[2]))
        grids[i].any { g -> atP(place(i, g, base)).toRawBits() != center.toRawBits() }
      }
    }
  }
  val found: PerFrameComponent = when (deps.size) {
    0 -> {
      val c = at(rest[0], rest[1], rest[2])
      calls++
      val again = at0(rest[0], rest[1], rest[2])
      if (fr(again).toRawBits() != fr(c).toRawBits()) {
        throw NotBindable("it gave ${fr(c)} and then ${fr(again)} for the same inputs", NotBindable.Kind.UNOBSERVABLE)
      }
      PerFrameComponent.Constant(fr(c))
    }
    1 -> {
      val i = deps[0]
      val one = recogniseFloat({ v -> atP(place(i, v, rest)) }, r[i]).component
      when (i) {
        0 -> one
        1 -> PerFrameComponent.OfSecond(one)
        else -> PerFrameComponent.OfThird(one)
      }
    }
    2 -> {
      val (i, j) = deps
      val c = recogniseTwo({ x, y -> atP(place(j, y, place(i, x, rest).toList())) }, r[i], r[j], rest[i], rest[j]).component
      when {
        i == 0 && j == 1 -> c
        c is PerFrameComponent.Sum || c is PerFrameComponent.Prod || c is PerFrameComponent.ShiftedProd -> PerFrameComponent.On(i, j, c)
        else -> throw NotBindable("it follows inputs $i and $j in a way that is neither a sum nor a product of one function of each", NotBindable.Kind.NOT_SEPARABLE)
      }
    }
    else -> throw NotBindable(
      "it follows all three of them in one value; the host evaluates a value of one or two host values (a setter of a block may follow one or two of its three)",
      NotBindable.Kind.NOT_SEPARABLE,
    )
  }

  // The check: the form against the lambda where ALL THREE inputs vary (and not only along the lines the fit used).
  val xs = thin(grids[0])
  val ys = thin(grids[1])
  val zs = thin(grids[2])
  ProbePhases.phase("three:check") {
    for (x in xs) {
      for (y in ys) {
        for (z in zs) {
          val v = at(x, y, z)
          val host = found.eval3(x, y, z)
          if (host.toRawBits() == fr(v).toRawBits()) continue
          val term = maxOf(abs(host.toDouble()), abs(v.toDouble()), 1e-30)
          if (abs(host.toDouble() - v) > THREE_ULPS * ulpOf(term)) {
            throw NotBindable(
              "it is not a function of the host values it seems to follow alone (at inputs ($x, $y, $z) it gives ${fr(v)}, the form ${fr(host)}): it mixes " +
                "all three, or one of them only where another is in some range",
              NotBindable.Kind.NOT_SEPARABLE,
            )
          }
        }
      }
    }
  }
  return RecognisedTwo(found, calls)
}

/** Tolerance for the three-input check: the two-input one (8 ULPs of the largest term), for one more operation. */
private const val THREE_ULPS: Double = 12.0
