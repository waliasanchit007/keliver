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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui.perframe

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.material3.SwipeToDismissBoxState as GuestSwipeState
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteReport
import kotlin.math.abs
import kotlin.math.pow
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive

/**
 * MS4-51a's spike (docs/PER_FRAME_LAMBDAS.md, sections 3.1, 4 and 11): JVM only, no product code. It
 * probes the lambda a guest writes for `LinearProgressIndicator(progress = { … })` over a REAL remote-object
 * field (the generated guest proxy of `SwipeToDismissBoxState`, whose `progress` getter reads
 * `RemoteObject.read(1)`; the test sets the field through the proxy's own report path, `onHostReport`),
 * recognises the form, evaluates it as the host would, and measures the error against the lambda itself.
 *
 * On the JVM the guest lambda's `Float` arithmetic is exactly what native Compose computes on the host
 * from the same input, so "the lambda at x" is "Compose's value at x". The probe runner here is the
 * spike's; MS4-51b builds the product one (with the read hooks that name the input, which this test
 * stands in for by driving the one field itself).
 */
@OptIn(ExperimentalTestApi::class)
class PerFrameProbeSpikeTest {
  private val swipe = GuestSwipeState(RemoteObject(RemoteObject.nextId(), type = 9, name = "SwipeToDismissBoxState"))

  /** The host's report of `progress` (tag 1 in the core lock), through the proxy's real path. */
  private fun setProgress(x: Float) {
    swipe.onHostReport(RemoteReport(fields = mapOf(1 to JsonPrimitive(x))))
  }

  private fun probe(lambda: () -> Float, onInput: (Float) -> Unit = {}) = Probe({ x ->
    setProgress(x)
    onInput(x)
  }, lambda)

  @Test fun thePlainReadIsAPassThrough() {
    val p = probe({ swipe.progress })
    val form = recognise(p, 0f..1f)
    assertTrue(form is PassThrough, "$form")
    record("progress = { state.progress }", form, p, measure(p, form, 0f..1f))
  }

  @Test fun anInvertedClampedProgressIsClampedAffine() {
    val p = probe({ (1f - swipe.progress).coerceIn(0f, 1f) })
    val form = recognise(p, 0f..1f) as Piecewise
    assertEquals(3, form.segments.size, "$form")
    assertEquals(1f, form.segments[0].intercept)
    assertEquals(-1f, form.segments[1].slope)
    assertEquals(0f, form.segments[2].intercept)
    val m = measure(p, form, 0f..1f)
    // Bitwise at the bounds: wherever Compose's value is a bound, the host's is the same float.
    assertEquals(0, m.boundMisses, "a clamp's bound must be returned exactly")
    record("progress = { (1f - state.progress).coerceIn(0f, 1f) }", form, p, m)
  }

  @Test fun anInterceptTheFarProbesCannotHoldComesFromTheProbeAtZero() {
    // Review-314d, M1: at ±2^24 a Float is spaced 1–2 apart, so 0.25 is lost there.
    val p = probe({ swipe.progress + 0.25f })
    val form = recognise(p, 0f..1f) as Piecewise
    assertEquals(1, form.segments.size, "$form")
    assertEquals(1f, form.segments[0].slope)
    assertEquals(0.25f, form.segments[0].intercept)
    record("progress = { state.progress + 0.25f }", form, p, measure(p, form, 0f..1f))
  }

  @Test fun aLerpInComposesOrderIsAffineWithinTheTolerance() {
    // androidx.compose.ui.util.lerp's own order of operations: (1 - fraction) * start + fraction * stop.
    val p = probe({ (1f - swipe.progress) * 0.2f + swipe.progress * 0.9f })
    val form = recognise(p, 0f..1f) as Piecewise
    assertEquals(1, form.segments.size, "$form")
    record("progress = { lerp(0.2f, 0.9f, state.progress) }", form, p, measure(p, form, 0f..1f))
  }

  @Test fun aClampOnlyTheExtremeProbesFindIsFound() {
    // An unbounded input (a drag offset in px, here the same field driven far outside 0..1) clamped at ±3000:
    // the usual range never reaches the clamp; the ladder out to ±2^24 does, and bisection places it.
    val p = probe({ (swipe.progress * 1000f).coerceIn(-3000f, 3000f) })
    val form = recognise(p, 0f..1f) as Piecewise
    assertEquals(3, form.segments.size, "$form")
    assertEquals(-3000f, form.segments[0].intercept)
    assertEquals(3000f, form.segments[2].intercept)
    val m = measure(p, form, -4f..4f)
    assertEquals(0, m.boundMisses)
    record("{ (state.progress * 1000f).coerceIn(-3000f, 3000f) }", form, p, m)
  }

  @Test fun guestStateReadInsideIsSeenAndARecordedChangeGivesTheNewForm() {
    // Rule (2): the probe runs under a snapshot read observer, so the guest state the lambda read is known;
    // a change to it re-probes, and the form follows (the row's `drag.value * anim.value` case, with the
    // remote field as the host input and `scale` as the guest's state).
    val scale = mutableStateOf(2f)
    val lambda = { swipe.progress * scale.value }
    val first = probe(lambda)
    val a = recognise(first, 0f..1f) as Piecewise
    assertTrue(first.reads.any { it === scale }, "the read observer saw the guest state")
    assertEquals(2f, a.segments.single().slope)
    scale.value = 3f
    val second = probe(lambda)
    val b = recognise(second, 0f..1f) as Piecewise
    assertEquals(3f, b.segments.single().slope)
    record("{ state.progress * scale.value } (scale 2, then 3)", b, second, measure(second, b, 0f..1f))
  }

  @Test fun aCurveIsRefusedWithItsMessage() {
    val e = assertFailsWith<NotBindable> { recognise(probe({ swipe.progress * swipe.progress }), 0f..1f) }
    assertTrue("not piecewise-linear" in e.message!!, e.message)
  }

  @Test fun aBranchThatJumpsIsRefusedWithItsMessage() {
    val e = assertFailsWith<NotBindable> { recognise(probe({ if (swipe.progress < 0.3f) 0f else swipe.progress }), 0f..1f) }
    assertTrue("jumps" in e.message!!, e.message)
  }

  @Test fun aPlainVarIsRefusedWhenItChangesBetweenProbesAndCaughtByTheDebugCheckWhenItChangesAfter() {
    // Rule (3), first case: the var changes between two probes, so the repeated probe differs.
    var t = 0f
    var calls = 0
    val e = assertFailsWith<NotBindable> {
      recognise(probe({ swipe.progress + t }) { if (++calls == 2) t = 0.5f }, 0f..1f)
    }
    assertTrue("cannot observe" in e.message!!, e.message)

    // Second case: it changes after probing. The debug-build check evaluates the guest's lambda at the input
    // the host reports and compares it with the host's value.
    var u = 0f
    val p = probe({ swipe.progress + u })
    val form = recognise(p, 0f..1f)
    u = 0.5f
    val x = 0.4f
    val guest = p.at(x)
    assertTrue(!withinTolerance(form, x, guest), "the debug check reports the guest's $guest against the host's ${form.eval(x)}")
  }

  @Test fun theHostFormDrawsComposesPixelsFrameByFrame() = runComposeUiTest {
    // The form recognised from the guest's lambda, evaluated by the host inside the real Material 3
    // LinearProgressIndicator's draw-phase lambda, beside native Compose's own lambda.
    val form = recognise(probe({ (1f - swipe.progress).coerceIn(0f, 1f) }), 0f..1f)
    var input by mutableStateOf(0f)
    setContent {
      MaterialTheme {
        Column {
          LinearProgressIndicator(progress = { (1f - input).coerceIn(0f, 1f) }, modifier = Modifier.width(240.dp).testTag("native"))
          LinearProgressIndicator(progress = { form.eval(input) }, modifier = Modifier.width(240.dp).testTag("host"))
        }
      }
    }
    var frames = 0
    for (x in listOf(-0.5f, 0f, 0.03f, 0.1f, 0.25f, 1f / 3f, 0.5f, 0.618f, 0.77f, 0.999f, 1f, 1.5f)) {
      input = x
      waitForIdle()
      val n = onNodeWithTag("native").captureToImage().toPixelMap()
      val h = onNodeWithTag("host").captureToImage().toPixelMap()
      assertEquals(n.width, h.width)
      var differing = 0
      for (py in 0 until n.height) for (px in 0 until n.width) if (n[px, py] != h[px, py]) differing++
      assertEquals(0, differing, "progress input $x: differing pixels")
      frames++
    }
    println("SPIKE pixels: $frames frames, 0 differing pixels")
  }

  @Test fun hostEvaluationCostPerFrame() {
    val form = recognise(probe({ (1f - swipe.progress).coerceIn(0f, 1f) }), 0f..1f)
    var sink = 0f
    val n = 20_000_000
    repeat(2) { for (i in 0 until n) sink += form.eval(i * 1e-7f) } // warm-up
    val t0 = System.nanoTime()
    for (i in 0 until n) sink += form.eval(i * 1e-7f)
    val ns = (System.nanoTime() - t0).toDouble() / n
    println("SPIKE host eval: %.2f ns per evaluation (JVM, clamped affine, %d evaluations; sink %f)".format(ns, n, sink))
    assertTrue(ns < 1_000.0)
  }

  // ---- The review's items (docs/PER_FRAME_LAMBDAS.md section 11): hooked reads, widenings, domains. ----

  @Test fun aSecondInputReadOnlyAtSomeProbesIsRefusedAndTheFirstDraftMisreadsIt() {
    val a = Hooked(0.2f)
    val b = Hooked(0.9f)
    val lambda = { if (a.read() < 0.5f) a.read() else b.read() }
    // The first draft: every hooked read returns the probe value, and discovery at 0 sees only `a`: the results
    // are a pass-through of `a`, and the debug check (also in probe mode) reproduces the same answer.
    val naive = hookedProbe(naive = true, lambda = lambda)
    assertTrue(recognise(naive, 0f..1f) is PassThrough, "the first draft reads it as a pass-through")
    assertEquals(
      0.9f,
      run {
        a.rest = 0.75f
        lambda()
      },
      "Compose's value at a = 0.75 is b's, not a's",
    )
    a.rest = 0.2f
    // The revision: only the chosen input answers in probe mode; any other hooked read aborts the probe.
    val e = assertFailsWith<NotBindable> { recognise(hookedProbe(lambda = lambda), 0f..1f) }
    assertTrue("second host value" in e.message!!, e.message)
    println("SPIKE two inputs, the second read only above 0.5: first draft = pass-through (misread); revised = refused: ${e.message}")
  }

  @Test fun twoInputsAtRestAreRefusedAndNoInputIsAConstant() {
    val a = Hooked(0.2f)
    val b = Hooked(0.9f)
    val e = assertFailsWith<NotBindable> { recognise(hookedProbe { a.read() * b.read() }, 0f..1f) }
    assertTrue("two host values" in e.message!!, e.message)
    val f = recognise(hookedProbe { 0.3f }, 0f..1f)
    assertTrue(f is Constant && f.c == 0.3f, "$f")
  }

  @Test fun theFastPathMissesACornerCountChangeAndTheFullLadderFindsIt() {
    val a = Hooked(0.2f)
    val pinned = mutableStateOf(false)
    val lambda = {
      val p = a.read()
      if (pinned.value) p.coerceAtMost(2000f) else p
    }
    val before = recognise(hookedProbe(lambda = lambda), 0f..1f)
    assertTrue(before is PassThrough)
    pinned.value = true
    // The first draft's fast path: refit the previous form from a handful of evaluations. It PASSES (the hole).
    val fast = hookedProbe(lambda = lambda)
    fast.discover()
    assertTrue(fastPathHolds(fast, before, 0f..1f), "the handful of evaluations all land below the limit")
    // The revision: the ladder and the validation probes always run.
    val full = hookedProbe(lambda = lambda)
    val after = recognise(full, 0f..1f) as Piecewise
    assertEquals(2, after.segments.size, "$after")
    assertEquals(2000f, after.segments[1].intercept)
    println("SPIKE fast path: ${fast.calls} calls pass the corner-free form; the full ladder (${full.recogniseCalls} calls) finds $after")
  }

  @Test fun absIsOneCorner() {
    val a = Hooked(0.2f)
    val p = hookedProbe { abs(a.read()) }
    val form = recognise(p, -1f..1f) as Piecewise
    assertEquals(2, form.segments.size, "$form")
    record("{ abs(x) }", form, p, measure(p, form, -1f..1f))
  }

  @Test fun aPagerPageTransformIsThreeCorners() {
    val a = Hooked(0.2f)
    // lerp(0.5f, 1f, 1f - abs(offset).coerceIn(0f, 1f)) in Compose's order of operations.
    val p = hookedProbe {
      val f = 1f - abs(a.read()).coerceIn(0f, 1f)
      (1f - f) * 0.5f + f * 1f
    }
    val form = recognise(p, -2f..2f) as Piecewise
    assertEquals(4, form.segments.size, "$form")
    record("pager: lerp(.5, 1, 1 - abs(x).coerceIn(0, 1))", form, p, measure(p, form, -2f..2f))
  }

  @Test fun fourCornersAreTheLimit() {
    val a = Hooked(0.2f)
    val p = hookedProbe { abs(a.read()).coerceIn(0.2f, 0.8f) }
    val form = recognise(p, -1f..1f) as Piecewise
    assertEquals(5, form.segments.size, "$form")
    record("{ abs(x).coerceIn(.2f, .8f) }", form, p, measure(p, form, -1f..1f))
  }

  @Test fun fiveCornersAreRefused() {
    val a = Hooked(0.2f)
    val e = assertFailsWith<NotBindable> {
      recognise(
        hookedProbe {
          val x = a.read()
          abs(x - 2f) + abs(x - 1f) + abs(x) + abs(x + 1f) + abs(x + 2f)
        },
        -3f..3f,
      )
    }
    assertTrue("more than $MAX_CORNERS corners" in e.message!!, e.message)
    println("SPIKE five corners: ${e.message}")
  }

  @Test fun twoCornersBetweenAdjacentProbesAreNeverSilentlyWrong() {
    // M3: coerceIn(.41f, .42f) puts both corners between two ladder points (.375 and .5).
    val a = Hooked(0.2f)
    val p = hookedProbe { a.read().coerceIn(0.41f, 0.42f) }
    val outcome = runCatching { recognise(p, 0f..1f) }
    val failure = outcome.exceptionOrNull()
    if (failure != null) {
      assertTrue(failure is NotBindable, "$failure")
      println("SPIKE two corners inside one gap: refused: ${failure.message}")
    } else {
      val form = outcome.getOrThrow()
      record("{ x.coerceIn(.41f, .42f) } (two corners in one gap)", form, p, measure(p, form, 0f..1f))
    }
  }

  @Test fun theLadderStopsAtTheFieldsDomain() {
    // L5: a lambda that validates its input throws at ±2^24 though it is fine on its real domain.
    val a = Hooked(0.2f)
    val lambda = {
      val x = a.read()
      require(abs(x) <= 100f) { "out of domain" }
      x
    }
    assertFailsWith<IllegalArgumentException> { recognise(hookedProbe(lambda = lambda), 0f..1f) }
    val form = recognise(hookedProbe(lambda = lambda), 0f..1f, limit = 100f)
    assertTrue(form is PassThrough, "$form")
  }

  @Test fun aRoundedInterceptComesFromTheSteps() {
    val a = Hooked(0.2f)
    val p = hookedProbe { Math.round(a.read() + 24.4f).toFloat() }
    p.discover()
    val form = fitRounded(p)
    p.recogniseCalls = p.calls
    val m = measureRounded(p, form, -1000f..1000f)
    recordRounded("(x + 24.4f).roundToInt()", form, p, m)
  }

  @Test fun aRoundedSlopeBelowOneAndAboveOneComeFromTheSteps() {
    val a = Hooked(0.2f)
    for ((slope, intercept) in listOf(0.5f to 3.3f, 1f to 0f, 3f to -7.7f)) {
      val p = hookedProbe { Math.round(a.read() * slope + intercept).toFloat() }
      p.discover()
      val form = fitRounded(p)
      p.recogniseCalls = p.calls
      recordRounded("(x * $slope + $intercept).roundToInt()", form, p, measureRounded(p, form, -1000f..1000f))
    }
  }

  @Test fun graphicsLayerSettersFindTheirInputByPerturbationAtSeveralHeldValues() {
    val a = Hooked(0.5f)
    val b = Hooked(0.2f)

    // The block: `val p = a; scaleX = p; scaleY = p; alpha = b; rotationZ = if (b > .5f) a else b`.
    // Setter 3 is continuous at rest (a = .5), so perturbing at rest only finds b and reads it as a clamp of b.
    fun block(): FloatArray {
      val p = a.read()
      val alpha = b.read()
      val rotation = if (b.read() > 0.5f) a.read() else b.read()
      return floatArrayOf(p, p, alpha, rotation)
    }
    val inputs = listOf(a, b)
    fun dependsOn(setter: Int, target: Hooked, helds: List<Float>): Boolean {
      val other = inputs.single { it !== target }
      val savedOther = other.rest
      val savedTarget = target.rest
      try {
        for (h in helds) {
          other.rest = h
          val seen = HashSet<Float>()
          for (v in listOf(-1000f, -1f, -0.3f, 0f, 0.1f, 0.3f, 0.6f, 0.9f, 1f, 1000f)) {
            target.rest = v
            seen += block()[setter]
          }
          if (seen.size > 1) return true
        }
        return false
      } finally {
        other.rest = savedOther
        target.rest = savedTarget
      }
    }
    val held = listOf(0.5f, 0.75f, -0.75f, 1024f)
    fun inputsOf(setter: Int) = inputs.filter { dependsOn(setter, it, held) }
    assertEquals(listOf(a), inputsOf(0))
    assertEquals(listOf(b), inputsOf(2))
    // Setter 3 at rest only: b alone (the other input held at its own rest, a = .5, b = .2).
    val restOnlyInputs = inputs.filter { t ->
      val other = inputs.single { it !== t }
      dependsOn(3, t, listOf(other.rest))
    }
    assertEquals(listOf(b), restOnlyInputs, "perturbing at rest reads the rotation as a function of b")
    val heldInputs = inputsOf(3)
    assertEquals(listOf(a, b), heldInputs, "perturbing at several held values finds both: an error")
    // Each single-input setter then probes over its own input with the other held at rest.
    for ((setter, input) in listOf(0 to a, 2 to b)) {
      val p = hookedProbe(holdOthers = true) { block()[setter] }
      p.chosen = input
      p.useHooks = false
      val form = recognise(p, -1f..1f)
      assertTrue(form is PassThrough, "setter $setter: $form")
    }
    // The second read the rest-only perturbation missed is what the form would silently ignore:
    val silent = hookedProbe(holdOthers = true) { block()[3] }
    silent.chosen = b
    silent.useHooks = false
    val form = recognise(silent, -1f..1f)
    println("SPIKE layer setter 3, perturbed at rest only: fitted $form (it ignores a)")
  }

  private fun recordRounded(name: String, form: RoundedAffine, p: Probe, m: RoundedMeasured) {
    println(
      "SPIKE $name | $form | ${p.recogniseCalls} lambda calls to recognise | ${m.differing} of ${m.inputs} differ by one, at most ${"%.3f".format(m.maxHalfUlps)} ULPs from a half",
    )
    assertTrue(m.maxHalfUlps <= TOLERANCE_ULPS, "$name: a differing frame ${m.maxHalfUlps} ULPs from a half")
  }

  private fun record(name: String, form: Form, p: Probe, m: Measured) {
    println("SPIKE $name | $form | ${p.recogniseCalls} lambda calls to recognise | max ${"%.3f".format(m.maxUlps)} ULPs of the largest term over ${m.inputs} inputs | ${m.notBitwise} not bitwise")
    assertTrue(m.maxUlps <= TOLERANCE_ULPS, "$name: ${m.maxUlps} ULPs > $TOLERANCE_ULPS")
  }
}

// ---------------------------------------------------------------------------------------------------------
// The spike's probe runner (docs/PER_FRAME_LAMBDAS.md section 3.1, steps 3–7). Not product code.

private const val TOLERANCE_ULPS = 4.0
private const val MAX_CORNERS = 4

private class NotBindable(message: String) : Exception(message)

/**
 * A stand-in for a hooked host read (an animated reference's `State` getter, `RemoteObject.read`): in probe mode
 * it records itself in the running probe's read set and, per section 3.1 step 1, returns the probe value only
 * for the chosen input; any other hooked read ABORTS the probe (or, with `holdOthers`, returns its rest value:
 * a `graphicsLayer` block's other setters). With `naive` it returns the probe value for every hooked read,
 * which is the first draft's behaviour and the review's H2 hole.
 */
private class Hooked(var rest: Float) {
  fun read(): Float {
    val p = Hooks.current ?: return rest
    p.readsNow += this
    val c = p.chosen
    return when {
      p.naive -> p.probeValue
      c == null -> rest
      c === this -> p.probeValue
      p.holdOthers -> rest
      else -> throw NotBindable("reads a second host value in probe mode (the chosen input is the only one a probe may read)")
    }
  }
}

private object Hooks {
  var current: Probe? = null
}

/** Runs the lambda at an input, under a snapshot read observer (rule (2)), counting the calls. */
private class Probe(private val setInput: (Float) -> Unit, private val lambda: () -> Float) {
  var calls = 0
  var recogniseCalls = 0
  val reads = HashSet<Any>()

  // Hooked reads (section 3.1 step 1): recorded at EVERY probe; a set unlike discovery's is an error.
  var useHooks = false
  var naive = false
  var holdOthers = false
  var chosen: Hooked? = null
  var probeValue = 0f
  val readsNow = LinkedHashSet<Hooked>()
  var expected: Set<Hooked>? = null

  fun at(x: Float): Float {
    setInput(x)
    probeValue = x
    calls++
    readsNow.clear()
    val previous = Hooks.current
    Hooks.current = this
    val y = try {
      Snapshot.observe(readObserver = { reads += it }) { lambda() }
    } finally {
      Hooks.current = previous
    }
    val e = expected
    if (e != null && !naive && !readsNow.containsAll(e)) throw NotBindable("read different host values at this probe than at discovery")
    return y
  }

  /** Step 1: one run at rest, naming the hooked inputs. None: a constant; two or more: an error. */
  fun discover(): Set<Hooked> {
    chosen = null
    expected = null
    calls++
    readsNow.clear()
    Hooks.current = this
    try {
      lambda()
    } finally {
      Hooks.current = null
    }
    val d = LinkedHashSet(readsNow)
    if (d.size > 1 && !holdOthers) throw NotBindable("reads two host values; a per-frame lambda may follow one")
    if (d.size == 1) {
      chosen = d.single()
      expected = d
    }
    return d
  }
}

private fun hookedProbe(naive: Boolean = false, holdOthers: Boolean = false, lambda: () -> Float) =
  Probe({}, lambda).also {
    it.useHooks = true
    it.naive = naive
    it.holdOthers = holdOthers
  }

private class Pt(val x: Float, val y: Float) {
  override fun toString() = "($x, $y)"
}

private sealed interface Form {
  fun eval(x: Float): Float

  /** The largest term of the evaluation at [x] (rule (4)'s unit: max(abs(a·x), abs(b))). */
  fun largestTerm(x: Float): Double
}

private object PassThrough : Form {
  override fun eval(x: Float) = x
  override fun largestTerm(x: Float) = abs(x.toDouble())
  override fun toString() = "pass-through"
}

private class Constant(val c: Float) : Form {
  override fun eval(x: Float) = c
  override fun largestTerm(x: Float) = abs(c.toDouble())
  override fun toString() = "constant $c"
}

/** One piece: `slope * x + intercept` in Float (no fused multiply-add), or a constant (a clamp's bound, exact). */
private class Segment(val from: Float, val slope: Float, val intercept: Float, val constant: Boolean) {
  fun eval(x: Float): Float = if (constant) intercept else slope * x + intercept
  override fun toString() = if (constant) "[$from: $intercept]" else "[$from: ${slope}x + $intercept]"
}

/** Continuous piecewise-linear over one input; constant tails are a clamp, applied after the middle pieces. */
private class Piecewise(val segments: List<Segment>) : Form {
  private val lo: Float?
  private val hi: Float?

  init {
    val tails = listOfNotNull(segments.first().takeIf { it.constant }, segments.last().takeIf { it.constant }).map { it.intercept }
    // The clamp applied after the middle piece is the 3-segment case (constant, slope, constant); more corners
    // are evaluated segment by segment, each constant tail or flat piece an exact value.
    val clamp = segments.size == 3 && segments.first().constant && segments.last().constant
    lo = if (clamp) tails.min() else null
    hi = if (clamp) tails.max() else null
  }

  override fun eval(x: Float): Float {
    var s = segments[0]
    for (seg in segments) if (x >= seg.from) s = seg
    val y = s.eval(x)
    return if (lo != null && hi != null) y.coerceIn(lo, hi) else y
  }

  override fun largestTerm(x: Float): Double {
    var s = segments[0]
    for (seg in segments) if (x >= seg.from) s = seg
    return if (s.constant) abs(s.intercept.toDouble()) else maxOf(abs(s.slope.toDouble() * x), abs(s.intercept.toDouble()))
  }

  override fun toString() = "piecewise ${segments.joinToString(" ")}"
}

/** Floats in order as integers, so bisection can halve the distance in representable steps. */
private fun key(f: Float): Long {
  val b = f.toRawBits()
  return if (b >= 0) b.toLong() else -(b and 0x7fffffff).toLong()
}

private fun fromKey(k: Long): Float = if (k >= 0) Float.fromBits(k.toInt()) else Float.fromBits((-k).toInt() or Int.MIN_VALUE)

private fun ulpOf(v: Double): Double = Math.ulp(abs(v).toFloat()).toDouble()

/** Rule (1): the usual range, then powers of two out to ±2^24. */
private fun ladder(usual: ClosedFloatingPointRange<Float>, limit: Float = 2f.pow(24)): List<Float> {
  val xs = sortedSetOf(0f)
  for (i in 0..8) xs += usual.start + (usual.endInclusive - usual.start) * i / 8f
  for (k in -8..24) {
    if (2f.pow(k) > limit) continue
    xs += 2f.pow(k)
    xs += -(2f.pow(k))
  }
  // The field's own domain bound (M1/L5): the ladder stops where the input does.
  if (limit < 2f.pow(24)) {
    xs += limit
    xs += -limit
  }
  return xs.filter { abs(it) <= limit }
}

private fun Pt.sameBits(o: Pt) = y.toRawBits() == o.y.toRawBits()

private fun constantRun(run: List<Pt>) = run.size >= 2 && run.all { it.sameBits(run[0]) }

/**
 * Whether [q] continues [run]'s line. A constant run continues only with the same float (a clamp's bound is
 * exact). Otherwise the line goes through the run's point nearest zero (which holds the intercept) and the
 * point farthest from it (which holds the slope), and the tolerance adds what those two points' own rounding
 * carries along the line.
 */
private fun fits(run: List<Pt>, q: Pt): Boolean {
  if (run.size < 2) return true
  if (constantRun(run)) return q.sameBits(run[0])
  val all = run + q
  val near = all.minBy { abs(it.x) }
  val far = all.maxBy { abs(it.x.toDouble() - near.x) }
  val s = (far.y.toDouble() - near.y) / (far.x.toDouble() - near.x)
  val b = near.y - s * near.x
  return all.all { pt ->
    val line = near.y + s * (pt.x.toDouble() - near.x)
    val carried = 0.5 * ulpOf(far.y.toDouble()) * abs(pt.x.toDouble() - near.x) / abs(far.x.toDouble() - near.x) + 0.5 * ulpOf(near.y.toDouble())
    abs(pt.y - line) <= TOLERANCE_ULPS * ulpOf(maxOf(abs(s * pt.x), abs(b), abs(pt.y.toDouble()))) + carried
  }
}

/** Splits the probes into runs on one line each, locating each corner by bisection (step 5). */
private fun segment(p: Probe, pts: List<Pt>): List<List<Pt>> {
  val runs = mutableListOf<List<Pt>>()
  var run = mutableListOf(pts[0])
  var i = 1
  while (i < pts.size) {
    val q = pts[i]
    if (fits(run, q)) {
      run.add(q)
      i++
      continue
    }
    val next = pts.getOrNull(i + 1)
    val rightConstant = next != null && next.sameBits(q)
    val leftConstant = constantRun(run)
    // Which side of the corner a point is on. Next to a constant side, exactly (a clamp's bound is a float the
    // lambda returns as itself); between two sloped sides, by the left line's tolerance.
    val onLeft: (Pt) -> Boolean = when {
      leftConstant -> { m -> m.sameBits(run[0]) }
      rightConstant -> { m -> !m.sameBits(q) }
      else -> { m -> fits(run, m) }
    }
    var lo = run.last()
    var hi = q
    while (key(hi.x) - key(lo.x) > 1) {
      val mx = fromKey((key(lo.x) + key(hi.x)) / 2)
      val m = Pt(mx, p.at(mx))
      if (onLeft(m)) lo = m else hi = m
    }
    // Continuity: across adjacent floats a corner moves the value by a slope times one step; a branch jumps.
    val leftSlope = if (run.size >= 2) abs((run.last().y.toDouble() - run.first().y) / (run.last().x.toDouble() - run.first().x)) else 0.0
    val rightSlope = if (q.x != hi.x) abs((q.y.toDouble() - hi.y) / (q.x.toDouble() - hi.x)) else 0.0
    val step = hi.x.toDouble() - lo.x
    val allowed = 2 * maxOf(leftSlope, rightSlope) * step + TOLERANCE_ULPS * ulpOf(maxOf(abs(lo.y.toDouble()), abs(hi.y.toDouble())))
    if (abs(hi.y.toDouble() - lo.y) > allowed) {
      throw NotBindable("jumps from ${lo.y} to ${hi.y} at input ${hi.x}: a branch (`if`). The host evaluates continuous forms; use coerceAtLeast/coerceIn, or branch on guest state")
    }
    // Next to a constant side the located float is exact and joins the run. Between two sloped sides it lies up to
    // the tolerance past the corner, on the other line, so it must not feed this run's slope (the first run
    // took .4999995 for a pager's .5 that way); the fit places that corner where the two lines meet.
    if (lo.x != run.last().x && (leftConstant || rightConstant)) run.add(lo)
    runs += run
    if (runs.size > MAX_CORNERS) {
      throw NotBindable("not piecewise-linear: more than $MAX_CORNERS corners (it curves near input ${hi.x}). The host evaluates the value itself, a straight line of it, clamped, with abs, up to $MAX_CORNERS corners")
    }
    run = mutableListOf(hi)
    if (hi.x == q.x) i++
  }
  runs += run
  return runs
}

/** Step 5's fit: the slope from each segment's outermost probes, the intercept from the probe at 0 (rule (4)). */
private fun fit(runs: List<List<Pt>>, usual: ClosedFloatingPointRange<Float>): Piecewise {
  val middle = (usual.start + usual.endInclusive) / 2f
  val segments = runs.mapIndexed { idx, run ->
    val from = if (idx == 0) Float.NEGATIVE_INFINITY else run.first().x
    if (run.all { it.sameBits(run[0]) }) {
      Segment(from, 0f, run[0].y, constant = true)
    } else {
      val a = run.first()
      val b = run.last()
      val s = (b.y.toDouble() - a.y) / (b.x.toDouble() - a.x)
      val anchor = run.firstOrNull { it.x == 0f } ?: run.minBy { abs(it.x - middle) }
      Segment(from, s.toFloat(), (anchor.y - s * anchor.x).toFloat(), constant = false)
    }
  }
  // A corner between two SLOPED segments is bisected only to within the tolerance (the wrong line still fits
  // a few ULPs past the corner: the spike's first run put a pager's corner at 5.7e-7, not 0, 4.5 ULPs off).
  // So it is placed where the two fitted lines meet. Next to a constant segment the bisection is exact.
  val placed = segments.mapIndexed { idx, s ->
    val prev = segments.getOrNull(idx - 1)
    if (prev != null && !prev.constant && !s.constant && prev.slope != s.slope) {
      val x = (s.intercept.toDouble() - prev.intercept) / (prev.slope.toDouble() - s.slope)
      val bracket = runs[idx].first().x.toDouble()
      val width = abs(runs[idx].first().x.toDouble() - runs[idx - 1].last().x)
      // The bisected corner may lie past the true one by what the tolerance admits: 2 x TOLERANCE_ULPS ULPs of the
      // largest term, divided by the slopes' difference (the lines separate that fast).
      val reach = 2 * TOLERANCE_ULPS * ulpOf(maxOf(abs(s.slope.toDouble() * bracket), abs(s.intercept.toDouble()))) / abs(prev.slope.toDouble() - s.slope)
      if (x.isFinite() && abs(x - bracket) <= reach + 2 * width) Segment(x.toFloat(), s.slope, s.intercept, false) else s
    } else {
      s
    }
  }
  return Piecewise(placed)
}

private fun withinTolerance(form: Form, x: Float, compose: Float): Boolean = ulps(form, x, compose) <= TOLERANCE_ULPS

/** The host's error at [x] against Compose's [compose], in Float ULPs of the largest term (rule (4)'s unit). */
private fun ulps(form: Form, x: Float, compose: Float): Double {
  val host = form.eval(x)
  if (host.toRawBits() == compose.toRawBits()) return 0.0
  if (form is PassThrough || form is Constant) return Double.POSITIVE_INFINITY // bitwise or nothing
  return abs(host.toDouble() - compose) / ulpOf(maxOf(form.largestTerm(x), abs(compose.toDouble())))
}

/** Steps 3–7: ladder, repeat, the special forms, the corners, the fit, the off-ladder validation. */
private fun recognise(p: Probe, usual: ClosedFloatingPointRange<Float>, limit: Float = 2f.pow(24)): Form {
  val form = recogniseForm(p, usual, limit)
  p.recogniseCalls = p.calls // the lambda calls the recognition took, before any measurement sweep
  return form
}

private fun recogniseForm(p: Probe, usual: ClosedFloatingPointRange<Float>, limit: Float): Form {
  // Step 4 (rule (3)): the first and the last evaluation of a run are at one input inside the usual range,
  // where a Float is fine-grained enough to show a change (at ±2^24 a change of 0.5 rounds away).
  val x0 = (usual.start + usual.endInclusive) / 2f
  // Step 1: discovery names the hooked inputs; every later probe records its reads against that set.
  if (p.useHooks && p.discover().isEmpty()) return Constant(p.at(x0))
  val first = p.at(x0)
  val pts = ladder(usual, limit).map { Pt(it, p.at(it)) }
  val again = p.at(x0)
  if (again.toRawBits() != first.toRawBits()) {
    throw NotBindable("gave $first and then $again for the same input: it reads something the guest cannot observe (a plain var, a clock, a random number)")
  }
  if (pts.any { !it.y.isFinite() }) throw NotBindable("is not finite at some input")
  val form: Form = when {
    pts.all { it.y.toRawBits() == it.x.toRawBits() } -> PassThrough
    pts.all { it.sameBits(pts[0]) } -> Constant(pts[0].y)
    else -> fit(segment(p, pts), usual)
  }
  // Step 7: off-ladder probes inside every gap (irrational fractions), against a branch hiding between rungs.
  val xs = (pts.map { it.x } + ((form as? Piecewise)?.segments?.map { it.from }?.filter { it.isFinite() } ?: emptyList())).distinct().sorted()
  for (j in 0 until xs.size - 1) {
    for (frac in doubleArrayOf(0.31830988618, 0.61803398875)) {
      val x = (xs[j] + (xs[j + 1].toDouble() - xs[j]) * frac).toFloat()
      val y = p.at(x)
      if (!withinTolerance(form, x, y)) {
        throw NotBindable("not piecewise-linear between inputs ${xs[j]} and ${xs[j + 1]} (at $x: $y, the form gives ${form.eval(x)})")
      }
    }
  }
  return form
}

private class Measured(val maxUlps: Double, val inputs: Int, val notBitwise: Int, val boundMisses: Int)

/** Compares the host's evaluation with the lambda (Compose's value) over a dense sweep, the extremes and the corners. */
private fun measure(p: Probe, form: Form, usual: ClosedFloatingPointRange<Float>): Measured {
  val xs = ArrayList<Float>()
  for (i in 0..2000) xs += usual.start + (usual.endInclusive - usual.start) * i / 2000f
  val random = Random(51)
  repeat(2000) { xs += ((if (random.nextBoolean()) 1 else -1) * 2.0.pow(random.nextDouble(-20.0, 24.0))).toFloat() }
  if (form is Piecewise) {
    for (seg in form.segments) {
      if (!seg.from.isFinite()) continue
      for (d in -16..16) xs += fromKey(key(seg.from) + d)
    }
  }
  var max = 0.0
  var notBitwise = 0
  var boundMisses = 0
  val bounds = (form as? Piecewise)?.segments?.filter { it.constant }?.map { it.intercept }.orEmpty()
  for (x in xs) {
    val compose = p.at(x)
    val host = form.eval(x)
    if (host.toRawBits() != compose.toRawBits()) notBitwise++
    if (bounds.any { it.toRawBits() == compose.toRawBits() } && host.toRawBits() != compose.toRawBits()) {
      // A frame where Compose returns a clamp's bound: the host must too, except within the tolerance of the corner.
      if (ulps(form, x, compose) > 0.0 && abs(host - compose) > 0f && !nearCorner(form, x)) boundMisses++
    }
    max = maxOf(max, ulps(form, x, compose))
  }
  return Measured(max, xs.size, notBitwise, boundMisses)
}

/** `(slope * x + intercept).roundToInt()`, the host's evaluation of a rounded form (an Int-typed output). */
private class RoundedAffine(val slope: Float, val intercept: Float) : Form {
  override fun eval(x: Float): Float = Math.round(slope * x + intercept).toFloat()
  override fun largestTerm(x: Float) = maxOf(abs(slope.toDouble() * x), abs(intercept.toDouble()))
  override fun toString() = "rounded ${slope}x + $intercept"
}

/**
 * Step 6: a rounded form fitted from its STEPS. The first input at which the result leaves its value at 0
 * has the exact value at a half (r0 + 1/2); the first input at which it reaches its value at a far input
 * has the exact value at that value less a half. Slope and intercept come from those two steps, located by
 * bisection on the Float bits (adjacent floats: a relative error near 2^-24 in the slope). One monotone line only.
 */
private fun fitRounded(p: Probe, xFar: Float = 2f.pow(20)): RoundedAffine {
  val r0 = p.at(0f)
  val rf = p.at(xFar)
  if (rf == r0) throw NotBindable("a rounded form that is flat or not monotone over 0..$xFar")
  val up = rf > r0
  fun reached(v: Float, target: Float) = if (up) v >= target else v <= target
  fun firstStep(target: Float): Float {
    var lo = 0f
    var hi = xFar
    while (key(hi) - key(lo) > 1) {
      val m = fromKey((key(lo) + key(hi)) / 2)
      if (reached(p.at(m), target)) hi = m else lo = m
    }
    return hi
  }
  val near = firstStep(if (up) r0 + 1 else r0 - 1)
  val far = firstStep(rf)
  val halfNear = r0 + if (up) 0.5 else -0.5
  val halfFar = rf + if (up) -0.5 else 0.5
  val slope = (halfFar - halfNear) / (far.toDouble() - near)
  return RoundedAffine(slope.toFloat(), (halfNear - slope * near).toFloat())
}

/** A rounded form's frames against the lambda: every difference is one, at an exact value near a half. */
private class RoundedMeasured(val inputs: Int, val differing: Int, val maxHalfUlps: Double)

private fun measureRounded(p: Probe, f: RoundedAffine, usual: ClosedFloatingPointRange<Float>): RoundedMeasured {
  val xs = ArrayList<Float>()
  for (i in 0..4000) xs += usual.start + (usual.endInclusive - usual.start) * i / 4000f
  val random = Random(52)
  repeat(2000) { xs += ((if (random.nextBoolean()) 1 else -1) * 2.0.pow(random.nextDouble(-10.0, 20.0))).toFloat() }
  // The frames that matter: the floats around the first 41 rounding steps either side of 0.
  for (k in -20..20) {
    val step = ((k + 0.5 - f.intercept) / f.slope).toFloat()
    if (step in usual) for (d in -8..8) xs += fromKey(key(step) + d)
  }
  var differing = 0
  var worst = 0.0
  for (x in xs) {
    val compose = p.at(x)
    val host = f.eval(x)
    if (host == compose) continue
    differing++
    assertEquals(1f, abs(host - compose), "a rounded form may differ by one only, at $x")
    val e = f.slope.toDouble() * x + f.intercept
    val halfDistance = abs(abs(e - Math.floor(e)) - 0.5)
    worst = maxOf(worst, halfDistance / ulpOf(f.largestTerm(x)))
  }
  return RoundedMeasured(xs.size, differing, worst)
}

/** M2: the re-probe fast path as the first draft had it, refitting the previous form from a handful of evaluations. */
private fun fastPathHolds(p: Probe, form: Form, usual: ClosedFloatingPointRange<Float>): Boolean {
  val corners = (form as? Piecewise)?.segments?.map { it.from }?.filter { it.isFinite() }.orEmpty()
  val xs = (0..7).map { usual.start + (usual.endInclusive - usual.start) * (it + 0.5f) / 8f } +
    corners.flatMap { listOf(fromKey(key(it) - 1), fromKey(key(it) + 1)) }
  return xs.all { withinTolerance(form, it, p.at(it)) }
}

/** Within 16 floats of a located corner, where the host and Compose may disagree about which side a value is on. */
private fun nearCorner(form: Form, x: Float): Boolean =
  (form as? Piecewise)?.segments?.any { it.from.isFinite() && abs(key(it.from) - key(x)) <= 16 } == true
