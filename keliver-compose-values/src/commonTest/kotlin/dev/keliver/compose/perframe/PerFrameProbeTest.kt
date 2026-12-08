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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.perframe

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.animation.core.AnimatedReadLog
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.ColorReadHandle
import dev.keliver.compose.animation.core.DpReadHandle
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.CompiledPerFrameForm
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameComponent
import dev.keliver.compose.wire.PerFrameForm
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-51b: the product's probe (docs/PER_FRAME_LAMBDAS.md §3.1), on every target of keliver-compose-values: the JVM and
 * Kotlin/Native, where a `Float` is a `Float`, and Kotlin/JS (Node), where a guest's `Float` arithmetic is in doubles
 * (the stop rule's first measurement; QuickJS itself is not run here). The input is a REAL animated reference (the
 * `State` an `animate*AsState` returns, with its read hook), not the spike's stand-in.
 *
 * Each recognised form is decoded from its JSON as a host decodes it and measured against the lambda's own arithmetic at
 * a dense sweep, log-uniform inputs out to ±2^24 and the floats around each corner: within 4 ULPs of the largest term
 * (rule (4)), bitwise at clamp bounds; a rounded form equal, or one off only within the tolerance of a half.
 */
class PerFrameProbeTest {
  private fun anim(target: Float, label: String? = null): LoggedState<Float> {
    val h = FloatReadHandle()
    h.ref = AnimatedRef(h.id, null, label = label)
    return LoggedState(target, h)
  }

  private fun compile(form: PerFrameForm): CompiledPerFrameForm = form.compile()

  private class Measured(val maxUlps: Double, val inputs: Int, val notBitwise: Int)

  /** The host's evaluation of [form] against [f] (the lambda's arithmetic, as a function of the input). */
  private fun measure(form: CompiledPerFrameForm, usual: ClosedFloatingPointRange<Float>, f: (Float) -> Float): Measured {
    val xs = ArrayList<Float>()
    for (i in 0..2000) xs += fr(usual.start + (usual.endInclusive - usual.start) * i / 2000f)
    val random = Random(51)
    repeat(2000) { xs += fr((if (random.nextBoolean()) 1 else -1) * 2.0.pow(random.nextDouble(-20.0, 24.0))) }
    (form.components[0] as? PerFrameComponent.Lines)?.cuts?.forEach { c -> for (d in -16..16) xs += fromKey(key(c) + d) }
    var max = 0.0
    var notBitwise = 0
    for (x in xs) {
      val compose = fr(f(x))
      val host = form.eval(0, x)
      if (host.toRawBits() == compose.toRawBits()) continue
      notBitwise++
      val c = form.components[0]
      // A pass-through or a constant is bitwise or nothing.
      assertTrue(c is PerFrameComponent.Lines, "$c differs at $x: $host against $compose")
      val term = maxOf(largest(c, x), abs(compose.toDouble()))
      // Next to a located corner the host and the lambda may disagree about the side by a few floats.
      val nearCut = c.cuts.any { abs(key(it) - key(x)) <= 16 }
      val e = abs(host.toDouble() - compose.toDouble()) / ulpOf(term)
      if (!nearCut) max = maxOf(max, e)
    }
    return Measured(max, xs.size, notBitwise)
  }

  private fun largest(c: PerFrameComponent.Lines, x: Float): Double {
    var i = 0
    while (i < c.cuts.size && x >= c.cuts[i]) i++
    return if (c.constant[i]) abs(c.intercepts[i].toDouble()) else maxOf(abs(c.slopes[i].toDouble() * x), abs(c.intercepts[i].toDouble()))
  }

  private fun assertWithin(form: CompiledPerFrameForm, usual: ClosedFloatingPointRange<Float>, name: String, f: (Float) -> Float) {
    val m = measure(form, usual, f)
    println("MS4-51b probe | $name | ${form.components[0]} | ${PerFrameProbeStats.lastCalls} calls | max ${m.maxUlps} ULPs over ${m.inputs} inputs | ${m.notBitwise} not bitwise")
    assertTrue(m.maxUlps <= TOLERANCE_ULPS, "$name: ${m.maxUlps} ULPs")
  }

  @Test fun aPlainReadIsAPassThroughAndCarriesItsReference() {
    val a = anim(0.8f, label = "fade")
    val form = compile(perFrameFloat("LinearProgressIndicator(progress = { … })") { a.value })
    assertEquals(PerFrameComponent.PassThrough, form.components.single())
    assertEquals(a.handle.id, form.input!!.ref.id)
    assertEquals("fade", form.input!!.ref.label)
    // On Kotlin/JS the literal 0.8f is the double 0.8; what crosses is the real Float.
    assertEquals(fr(0.8f), form.input!!.target)
    assertEquals(fr(0.8f), fr(form.fallback.single()))
  }

  @Test fun aProbeAppendsNothingToTheReadLog() {
    val a = anim(0.3f)
    perFrameFloat("p") { (1f - a.value).coerceIn(0f, 1f) }
    assertEquals(0, AnimatedReadLog.size, "probes and the fallback are not reads a stub consumes")
  }

  @Test fun anInvertedClampedProgressIsExactAtItsBounds() {
    val a = anim(0f)
    val form = compile(perFrameFloat("p") { (1f - a.value).coerceIn(0f, 1f) })
    val c = form.components.single() as PerFrameComponent.Lines
    assertEquals(3, c.slopes.size, "$c")
    assertEquals(1f, c.intercepts[0])
    assertEquals(0f, c.intercepts[2])
    // The line itself is exact, not a ULP off: the bisection leaves its outermost probes one float inside the corners,
    // where the fitted slope is -0.99999997 (PerFrameTest's ring differed by a pixel on 2 of 31 frames before the snap).
    assertEquals(-1f, c.slopes[1], "$c")
    assertEquals(1f, c.intercepts[1], "$c")
    val m = measure(form, 0f..1f) { (1f - it).coerceIn(0f, 1f) }
    assertEquals(0, m.notBitwise, "every input bitwise: $c")
    assertWithin(form, 0f..1f, "(1f - p).coerceIn(0f, 1f)") { (1f - it).coerceIn(0f, 1f) }
  }

  @Test fun anInterceptTheFarProbesCannotHoldComesFromTheProbeAtZero() {
    val a = anim(0f)
    val form = compile(perFrameFloat("p") { a.value + 0.25f })
    val c = form.components.single() as PerFrameComponent.Lines
    assertEquals(1f, c.slopes.single())
    assertEquals(0.25f, c.intercepts.single())
    assertWithin(form, 0f..1f, "p + 0.25f") { it + 0.25f }
  }

  @Test fun aLerpIsWithinTheTolerance() {
    val a = anim(0f)
    val form = compile(perFrameFloat("p") { (1f - a.value) * 0.2f + a.value * 0.9f })
    assertWithin(form, 0f..1f, "lerp(0.2f, 0.9f, p)") { (1f - it) * 0.2f + it * 0.9f }
  }

  @Test fun aClampOnlyTheLadderFindsIsFound() {
    val a = anim(0f)
    val form = compile(perFrameFloat("p") { (a.value * 1000f).coerceIn(-3000f, 3000f) })
    val c = form.components.single() as PerFrameComponent.Lines
    assertEquals(-3000f, c.intercepts.first())
    assertEquals(3000f, c.intercepts.last())
    assertWithin(form, -4f..4f, "(p * 1000f).coerceIn(-3000f, 3000f)") { (it * 1000f).coerceIn(-3000f, 3000f) }
  }

  @Test fun absPagerAndFourCornersAreRecognisedAndFiveAreRefused() {
    val a = anim(0f)
    assertWithin(compile(perFrameFloat("p") { abs(a.value) }), -1f..1f, "abs(p)") { abs(it) }
    val pager = compile(
      perFrameFloat("p") {
        val f = 1f - abs(a.value).coerceIn(0f, 1f)
        (1f - f) * 0.5f + f * 1f
      },
    )
    assertEquals(4, (pager.components.single() as PerFrameComponent.Lines).slopes.size)
    assertWithin(pager, -2f..2f, "pager lerp(.5, 1, 1 - abs(p).coerceIn(0, 1))") {
      val f = 1f - abs(it).coerceIn(0f, 1f)
      (1f - f) * 0.5f + f * 1f
    }
    val four = compile(perFrameFloat("p") { abs(a.value).coerceIn(0.2f, 0.8f) })
    assertEquals(5, (four.components.single() as PerFrameComponent.Lines).slopes.size)
    assertWithin(four, -1f..1f, "abs(p).coerceIn(.2f, .8f)") { abs(it).coerceIn(0.2f, 0.8f) }
    val e = assertFailsWith<PerFrameLambdaException> {
      perFrameFloat("p") {
        val x = a.value
        abs(x - 2f) + abs(x - 1f) + abs(x) + abs(x + 1f) + abs(x + 2f)
      }
    }
    assertTrue("more than 4 corners" in e.message!!, e.message)
  }

  @Test fun aDpInputProbesInDp() {
    val h = DpReadHandle()
    val d = LoggedState(Dp(24f), h)
    val form = compile(perFrameFloat("p") { d.value.value / 48f })
    assertEquals(PerFrameForm.INPUT_DP, form.input!!.type)
    assertEquals(24f, form.input!!.target)
    assertEquals(0.5f, form.fallback.single())
    assertWithin(form, 0f..1000f, "dp / 48") { it / 48f }
  }

  @Test fun guestStateReadInsideIsSeenByTheCallersObserverAndAChangeGivesTheNewForm() {
    val a = anim(0f)
    val scale = mutableStateOf(2f)
    val reads = mutableSetOf<Any>()
    val first = Snapshot.observe(readObserver = { reads += it }) { compile(perFrameFloat("p") { a.value * scale.value }) }
    assertTrue(reads.any { it === scale }, "the caller's read observer saw the guest state the lambda read (rule (2))")
    assertEquals(2f, (first.components.single() as PerFrameComponent.Lines).slopes.single())
    scale.value = 3f
    val second = compile(perFrameFloat("p") { a.value * scale.value })
    assertEquals(3f, (second.components.single() as PerFrameComponent.Lines).slopes.single())
  }

  @Test fun noInputIsAConstant() {
    val offset = mutableStateOf(12)
    val form = compile(perFrameIntOffset("Modifier.offset { … }") { IntOffset(offset.value, offset.value) })
    assertNull(form.input)
    assertEquals(listOf(12f, 12f), form.components.map { (it as PerFrameComponent.Constant).value })
  }

  @Test fun aRoundedOffsetFollowsItsStepsWithinTheTolerance() {
    val a = anim(0f)
    for ((slope, intercept) in listOf(37.3f to 0f, 0.5f to 3.3f, 1f to 0f, 3f to -7.7f, -120f to 24.4f)) {
      val form = compile(perFrameIntOffset("Modifier.offset { … }") { IntOffset((a.value * slope + intercept).roundToInt(), 7) })
      assertEquals(PerFrameForm.CTOR_INT_OFFSET, form.ctor)
      assertEquals(7f, (form.components[1] as PerFrameComponent.Constant).value)
      val line = form.components[0] as PerFrameComponent.Lines
      assertTrue(line.rounded)
      var differing = 0
      val xs = (0..4000).map { fr(-1000f + 2000f * it / 4000f) } + (0..2000).map { fr(it / 2000f) }
      for (x in xs) {
        val compose = (x * slope + intercept).roundToInt().toFloat()
        val host = form.eval(0, x)
        if (host == compose) continue
        differing++
        assertEquals(1f, abs(host - compose), "slope $slope at $x")
        val e = line.slopes[0].toDouble() * x + line.intercepts[0]
        val term = maxOf(abs(line.slopes[0].toDouble() * x), abs(line.intercepts[0].toDouble()))
        assertTrue(abs(abs(e - floor(e)) - 0.5) <= TOLERANCE_ULPS * ulpOf(term), "slope $slope at $x: one off away from a half")
      }
      println("MS4-51b probe | IntOffset((p * $slope + $intercept).roundToInt(), 7) | $line | ${PerFrameProbeStats.lastCalls} calls | $differing of ${xs.size} one off, near a half")
    }
  }

  @Test fun aRoundedClampIsRefused() {
    val a = anim(0f)
    val e = assertFailsWith<PerFrameLambdaException> {
      perFrameIntOffset("Modifier.offset { … }") { IntOffset((a.value * 100f).coerceIn(0f, 50f).roundToInt(), 0) }
    }
    assertTrue("rounded" in e.message!!, e.message)
  }

  // ---- The refusals, each with its message (docs/PER_FRAME_LAMBDAS.md §7). ----

  @Test fun aCurveIsRefused() {
    val a = anim(0f, label = "fill")
    val e = assertFailsWith<PerFrameLambdaException> { perFrameFloat("LinearProgressIndicator(progress = { … })") { a.value * a.value } }
    val m = e.message!!
    assertTrue(m.startsWith("Keliver: `LinearProgressIndicator(progress = { … })` reads the animated value 'fill' (animateFloatAsState), but"), m)
    assertTrue("not a form the host can evaluate each frame" in m && "easing spec" in m, m)
  }

  @Test fun aJumpIsRefused() {
    val a = anim(0f)
    val e = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { if (a.value < 0.3f) 0f else a.value } }
    assertTrue("jumps" in e.message!! && "a branch (`if`)" in e.message!!, e.message)
  }

  @Test fun twoInputsAreRefusedAtRestAndWhenTheSecondIsReadOnlyAtSomeInputs() {
    val a = anim(0.2f, label = "a")
    val b = anim(0.9f, label = "b")
    val atRest = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { a.value * b.value } }
    assertTrue("two host values" in atRest.message!!, atRest.message)
    val later = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { if (a.value < 0.5f) a.value else b.value } }
    assertTrue("the second only at some inputs" in later.message!!, later.message)
    // A `try` around the second read cannot hide it: the probe's flag records it.
    val hidden = assertFailsWith<PerFrameLambdaException> {
      perFrameFloat("p") {
        val x = a.value
        if (x < 0.5f) {
          x
        } else {
          try {
            b.value
          } catch (e: Throwable) {
            x
          }
        }
      }
    }
    assertTrue("two host values" in hidden.message!!, hidden.message)
  }

  @Test fun aPlainVarIsRefused() {
    val a = anim(0f)
    var calls = 0
    var t = 0f
    val e = assertFailsWith<PerFrameLambdaException> {
      perFrameFloat("p") {
        if (++calls == 3) t = 0.5f
        a.value + t
      }
    }
    assertTrue("cannot observe" in e.message!!, e.message)
  }

  @Test fun aStateWriteIsRefused() {
    val a = anim(0f)
    val counter = mutableStateOf(0)
    val e = assertFailsWith<PerFrameLambdaException> {
      perFrameFloat("p") {
        counter.value++
        a.value
      }
    }
    assertTrue("writes guest state" in e.message!!, e.message)
  }

  @Test fun anAnimatedColourIsRefused() {
    val c = LoggedState(Color.Red, ColorReadHandle())
    val e = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { if (c.value == Color.Red) 1f else 0f } }
    assertTrue("animateColorAsState" in e.message!!, e.message)
  }

  @Test fun aThrowInsideTheDomainIsRefused() {
    val a = anim(0f)
    val e = assertFailsWith<PerFrameLambdaException> {
      perFrameFloat("p") {
        val x = a.value
        require(abs(x) <= 100f) { "out of range" }
        x
      }
    }
    assertTrue("throws at input" in e.message!!, e.message)
  }
}
