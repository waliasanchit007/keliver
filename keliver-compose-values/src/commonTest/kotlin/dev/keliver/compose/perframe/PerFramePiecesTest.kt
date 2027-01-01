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
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Design §37.8: the forms [PieceFinder] reads from one pass of a layer block, against the block itself over the whole range, and what it
 * leaves to [recogniseFloat].
 */
class PerFramePiecesTest {
  private class Finds(val forms: List<PerFrameComponent?>, val runs: Int)

  private fun find(r: ProbeRange, size: Int, block: (Float) -> FloatArray): Finds {
    var runs = 0
    val counted: (Float) -> FloatArray = { x ->
      runs++
      block(x)
    }
    val pass = assertNotNull(componentsOf(size, r, counted))
    val finder = PieceFinder(r.sortedPoints, pass.rows, counted)
    return Finds(List(size) { pass.constants[it] ?: finder.find(it) }, runs)
  }

  /** The largest distance of [form] from [f], in ULPs of the largest term, over the usual range, the domain and around each corner. */
  private fun worst(form: PerFrameComponent, r: ProbeRange, f: (Float) -> Float): Double {
    val xs = ArrayList<Float>()
    for (i in 0..3000) xs += fr(r.usualStart + (r.usualEnd.toDouble() - r.usualStart) * i / 3000)
    val random = Random(51)
    repeat(1500) { xs += fr((if (random.nextBoolean()) 1 else -1) * 2.0.pow(random.nextDouble(-20.0, 24.0))) }
    val lines = form as? PerFrameComponent.Lines
    lines?.cuts?.forEach { c -> for (d in -40L..40L) xs += fromKey(key(c) + d) }
    return xs.filter { it >= r.lo && it <= r.hi }.maxOf { x ->
      val lambda = fr(f(x))
      val host = form.eval(x)
      // Around a corner at zero the values are the smallest there are, where a step is no ULP of them.
      if (abs(host.toDouble() - lambda) < 1e-30) {
        0.0
      } else {
        var i = 0
        while (lines != null && i < lines.cuts.size && x >= lines.cuts[i]) i++
        val term = if (lines == null) 0.0 else maxOf(abs(lines.slopes[i].toDouble() * x), abs(lines.intercepts[i].toDouble()))
        abs(host.toDouble() - lambda) / ulpOf(maxOf(term, abs(lambda.toDouble())))
      }
    }
  }

  private fun strip(index: Int, step: Float, drop: Float): (Float) -> FloatArray = { offset ->
    val slots = (offset / step + index).coerceIn(-1.6f, 1.6f)
    floatArrayOf(offset + index * step, abs(slots) * drop, 1f - abs(slots) * 0.01f, 1f - abs(slots) * 0.01f, slots * 4f)
  }

  @Test fun nineCardsOnOneDragAtFourDensities() {
    var most = 0
    for (density in listOf(1f, 2f, 2.625f, 3f)) {
      val step = 170f * density
      for (index in 0..8) {
        val block = strip(index, step, 14f * density)
        // What an AnchoredDraggableState's offset is probed over before its anchors are known, and with them.
        for (r in listOf(ProbeRange(0f, 1000f), ProbeRange(-8 * step, 0f))) {
          val finds = find(r, 5, block)
          most = maxOf(most, finds.runs - r.passPoints.size)
          finds.forms.forEachIndexed { k, form ->
            val at = "density $density, card $index, component $k, over ${r.usualStart}..${r.usualEnd}"
            assertNotNull(form, "$at: left to the full recognition")
            // The first card's place is the offset itself.
            if (index == 0 && k == 0) {
              assertTrue(form is PerFrameComponent.PassThrough, "$at: $form")
            } else {
              assertEquals(listOf(0, 3, 3, 3, 2)[k], (form as PerFrameComponent.Lines).cuts.size, "$at: $form")
            }
            val worst = worst(form, r) { x -> block(x)[k] }
            assertTrue(worst <= TOLERANCE_ULPS, "$at: $worst ULPs, $form")
          }
        }
      }
    }
    // Three corners of three setters. Halving to each took 25 to 30 runs, and this block more than 600 in all.
    assertTrue(most <= 60, "$most runs besides the pass")
  }

  @Test fun theFormsAnAppWrites() {
    val r = ProbeRange(0f, 1f)
    val shapes: List<(Float) -> Float> = listOf(
      { x -> x },
      { x -> 1f - x },
      { x -> 0.8f + 0.2f * x },
      { x -> (1f - x) * 24f },
      { x -> x * 120f - 37.3f },
      { x -> (x * 2f).coerceIn(0.25f, 0.75f) },
      { x -> abs(x - 0.3f) * 90f },
      { x -> ((x - 0.2f) / 0.3f).coerceIn(0f, 1f) },
      { x -> (x * 3f - 1f).coerceAtLeast(0f) },
      { x -> 1f - 0.5f * abs(1f + x / 840f).coerceIn(0f, 1f) },
      { x -> abs(x / 312f) * 6000f },
      { x -> abs(x) },
    )
    val finds = find(r, shapes.size) { x -> FloatArray(shapes.size) { shapes[it](x) } }
    shapes.forEachIndexed { k, f ->
      val form = assertNotNull(finds.forms[k], "shape $k is left to the full recognition")
      val worst = worst(form, r, f)
      assertTrue(worst <= TOLERANCE_ULPS, "shape $k: $worst ULPs, $form")
    }
    assertTrue(finds.forms[0] is PerFrameComponent.PassThrough)
  }

  /** As exact as before: over the values an input really has, no fewer of the form's values are the lambda's bit for bit. */
  @Test fun theCoefficientsAreAsGoodAsTheFullRecognitionsAre() {
    val r = ProbeRange(0f, 1f)
    val random = Random(7)
    var found = 0
    var full = 0
    repeat(60) {
      val a = random.nextFloat() * 3f - 1.5f
      val b = random.nextFloat() * 40f
      val f: (Float) -> Float = { x -> floatArrayOf((1f - x) * b + a)[0] }
      val form = assertNotNull(find(r, 1) { x -> floatArrayOf(f(x)) }.forms[0])
      val before = recogniseFloat(f, r).component
      for (i in 0..500) {
        val x = fr(i / 500f)
        if (form.eval(x) == fr(f(x))) found++
        if (before.eval(x) == fr(f(x))) full++
      }
    }
    assertTrue(found >= full * 0.98, "$found of 30060 values exact, $full before")
  }

  // What a check that went away might have caught. Each of these is wrong for one form, by more than the tolerance, somewhere.
  @Test fun aLambdaWithoutAFormIsNotGivenOne() {
    val r = ProbeRange(0f, 1f)
    val wrong: Map<String, (Float) -> Float> = mapOf(
      "a curve" to { x -> sin(x) },
      "a parabola" to { x -> x * x },
      "a jump" to { x -> if (x < 0.37f) 0f else 1f },
      "a jump on a line" to { x -> if (x < 0.37f) x else x + 0.001f },
      "a jump of a few ULPs where two lines nearly meet" to { x -> if (x < 0.3333f) 1f else 1f + (x - 0.3333233f) * 3f },
      "a jump back from a clamp" to { x -> if (x < 0.3711f) 1f else 1f + (x - 0.37112f) * 3f },
      "a jump to a clamp" to { x -> if (x < 0.6297f) 1f + (x - 0.62968f) * 3f else 1f },
      "a small jump back from a clamp" to { x -> if (x < 0.7123f) 2f else 2f + (x - 0.712301f) * 40f },
      "a jump back at a corner" to { x -> if (x < 0.5f) x else 1.0001f - x },
      "a jump at zero" to { x -> if (x < 0f) -x + 0.001f else x },
      "five corners" to { x -> abs(abs(abs(x - 0.5f) - 0.2f) - 0.1f) },
      "steps" to { x -> kotlin.math.floor(x * 10f) },
      "not finite" to { x -> 1f / (x - 0.5f) },
    )
    val given = ArrayList<String>()
    for ((name, f) in wrong) {
      val form = find(r, 1) { x -> floatArrayOf(f(x)) }.forms[0]
      if (form != null) assertTrue(worst(form, r, f) <= TOLERANCE_ULPS, "$name got $form")
      if (form != null && name != "five corners") given += "$name: $form"
    }
    assertEquals(emptyList(), given)
  }

  @Test fun anEqualSetterIsNotSoughtTwice() {
    val r = ProbeRange(0f, 1000f)
    val one = find(r, 1) { x -> floatArrayOf(strip(2, 340f, 28f)(x)[2]) }.runs
    val two = find(r, 2) { x -> strip(2, 340f, 28f)(x).let { floatArrayOf(it[2], it[3]) } }
    assertEquals(one, two.runs)
    assertTrue(two.forms[0] === two.forms[1])
    // Equal at every point of the pass, but not where a corner is: that is another form.
    val c = 0.37f
    val other = find(ProbeRange(0f, 1f), 2) { x -> floatArrayOf(abs(x - c), abs(x - c) + if (abs(x - c) < 0.0005f) 0.01f else 0f) }
    assertNotNull(other.forms[0])
    assertNull(other.forms[1])
  }
}
