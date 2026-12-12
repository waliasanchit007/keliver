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
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.ColorReadHandle
import dev.keliver.compose.animation.core.DpReadHandle
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.remote.RemoteObject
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
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive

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
  // The error tests below are a debug build's (they throw); `anUnrecognisedFormInAReleaseBuildDrawsItsValueAtRest` sets false.
  @BeforeTest fun debugBuild() {
    PerFrameProbes.strictOverride = true
  }

  @AfterTest fun followTheHost() {
    PerFrameProbes.strictOverride = null
    PerFrameProbes.pending.clear()
    AnimationMismatches.sink = { println("keliver-compose: $it") }
    AnimationMismatches.reset()
  }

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

  /**
   * The snap (the maintainer's ruling 2026-12-09, note §3.1): an affine form the host can compute with one `Float` multiply
   * and one add comes out with exactly those coefficients, so it is bit for bit at every input of the dense sweep (4000+
   * inputs to ±2^24). `lerp` is two products, which no single line reproduces in `Float`: within the tolerance only.
   *
   * On Kotlin/JS (the guest's own platform under QuickJS) `Float` arithmetic is `Double` arithmetic: the lambda's
   * `p * 0.3f + 0.1f` rounds once, the host's `Float` multiply and add twice, so they may differ by an ULP (U57). There the
   * check is the tolerance, and the forms with exact products (`1f - p`, `p * 120f + 8f`) stay bitwise.
   */
  @Test fun affineFormsAreBitForBitAtEveryInputAndLerpIsWithinTheTolerance() {
    val big = listOf(16_777_216f).first()
    val floatArithmetic = big + 1f == big
    val a = anim(0f)
    val exact = listOf<Pair<String, (Float) -> Float>>(
      "1f - p" to { p -> 1f - p },
      "p * 120f + 8f" to { p -> p * 120f + 8f },
      "p * 0.3f + 0.1f" to { p -> p * 0.3f + 0.1f },
      "p * -2.5f + 1000f" to { p -> p * -2.5f + 1000f },
    )
    for ((name, f) in exact) {
      val form = compile(perFrameFloat("p") { f(a.value) })
      val m = measure(form, 0f..1f, f)
      println("MS4-51b snap | $name | ${form.components[0]} | ${m.inputs} inputs | ${m.notBitwise} not bitwise | Float arithmetic $floatArithmetic")
      if (floatArithmetic || name == "1f - p" || name == "p * 120f + 8f") {
        assertEquals(0, m.notBitwise, "$name: ${form.components[0]}")
      } else {
        assertTrue(m.maxUlps <= TOLERANCE_ULPS, "$name: ${m.maxUlps} ULPs")
      }
    }
    val lerp: (Float) -> Float = { p -> (1f - p) * 0.5f + p * 1.25f }
    assertWithin(compile(perFrameFloat("p") { lerp(a.value) }), 0f..1f, "lerp(0.5f, 1.25f, p)", lerp)
  }

  /** A release build (the maintainer's ruling 2026-12-09): the value at rest as a constant form, and one report. */
  @Test fun anUnrecognisedFormInAReleaseBuildDrawsItsValueAtRestAndReportsOnce() {
    PerFrameProbes.strictOverride = false
    val reports = mutableListOf<String>()
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    val a = anim(0.5f, label = "fill")
    val form = compile(perFrameFloat("LinearProgressIndicator(progress = { … })") { a.value * a.value })
    assertNull(form.input, "a constant form")
    assertEquals(0.25f, (form.components.single() as PerFrameComponent.Constant).value)
    assertEquals(0.25f, form.fallback.single())
    perFrameFloat("LinearProgressIndicator(progress = { … })") { a.value * a.value }
    assertEquals(1, reports.size, reports.toString())
    assertTrue("is not a form the host can evaluate" in reports[0] && "Drawn at its value at rest" in reports[0], reports[0])
  }

  /** The maintainer's ruling 2026-12-09: a remote object's field is refused now (allowing it later stays compatible). */
  @Test fun aLambdaReadingARemoteObjectsFieldIsRefusedWithItsMessage() {
    val a = anim(0f)
    val remote = RemoteObject("r", 1, name = "SwipeToDismissBoxState")
    val e = assertFailsWith<PerFrameLambdaException> {
      perFrameFloat("LinearProgressIndicator(progress = { … })") {
        remote.read(1)
        a.value
      }
    }
    assertTrue("`SwipeToDismissBoxState`" in e.message!! && "not in this version" in e.message!!, e.message)
    assertTrue("free of side effects" in e.message!!, "every message says the lambda runs many times: ${e.message}")
  }

  private fun collectReports(): MutableList<String> {
    val reports = mutableListOf<String>()
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    return reports
  }

  /**
   * The verify review of #422 (maintainer's ruling: fix it): the build is the host's for EVERY refusal, not only a lambda
   * that reads an animated value. No override here: the stub's `debug` decides. A remote-field-only lambda throws its own
   * message in a debug host, and draws its value at rest with one report in a release host.
   */
  @Test fun aRemoteFieldOnlyLambdaFollowsTheHostsBuild() {
    PerFrameProbes.strictOverride = null
    val remote = RemoteObject("r", 1, name = "SwipeToDismissBoxState").apply { seed(1, JsonPrimitive(0.25f)) }
    val lambda = { remote.read(1)!!.jsonPrimitive.float }
    val e = assertFailsWith<PerFrameLambdaException> { perFrameFloat("LinearProgressIndicator(progress = { … })", lambda, debug = true) }
    assertTrue("`SwipeToDismissBoxState`" in e.message!! && "not in this version" in e.message!!, e.message)
    val reports = collectReports()
    val form = compile(perFrameFloat("LinearProgressIndicator(progress = { … })", lambda, debug = false))
    assertEquals(null, form.input)
    assertEquals(0.25f, (form.components.single() as PerFrameComponent.Constant).value)
    assertEquals(1, reports.count { "`SwipeToDismissBoxState`" in it && "Drawn at its value at rest" in it }, reports.toString())
  }

  /** An unobservable read (a plain counter, no animated value): the same, thrown in a debug host, reported in a release one. */
  @Test fun anUnobservableLambdaFollowsTheHostsBuild() {
    PerFrameProbes.strictOverride = null
    var n = 0
    val lambda = { n++.toFloat() }
    val e = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p", lambda, debug = true) }
    assertTrue("cannot observe" in e.message!!, e.message)
    val reports = collectReports()
    assertEquals(null, compile(perFrameFloat("p", lambda, debug = false)).input)
    assertEquals(1, reports.count { "cannot observe" in it && "Drawn at its value at rest" in it }, reports.toString())
  }

  /** Where the build is not known (a modifier): the refusal waits, and the next widget stub settles it with its host's. */
  @Test fun aRefusalWhoseBuildIsNotKnownWaitsForTheNextStub() {
    PerFrameProbes.strictOverride = null
    var n = 0
    perFrameIntOffset("Modifier.offset { … }", { IntOffset(n++, 0) })
    assertTrue(perFrameRefusalsPending())
    val e = assertFailsWith<PerFrameLambdaException> { settlePerFrameRefusals(debug = true) }
    assertTrue(e.message!!.startsWith("Keliver: `Modifier.offset { … }`") && "cannot observe" in e.message!!, e.message)
    assertFalse(perFrameRefusalsPending(), "settled once")
    val reports = collectReports()
    perFrameIntOffset("Modifier.offset { … }", { IntOffset(n++, 0) })
    settlePerFrameRefusals(debug = false)
    assertEquals(1, reports.count { "`Modifier.offset { … }`" in it && "Drawn at its value at rest" in it }, reports.toString())
    assertFalse(perFrameRefusalsPending())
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
