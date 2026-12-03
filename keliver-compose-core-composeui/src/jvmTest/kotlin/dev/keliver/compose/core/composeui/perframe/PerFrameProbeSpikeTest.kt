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

  private fun record(name: String, form: Form, p: Probe, m: Measured) {
    println("SPIKE $name | $form | ${p.calls} lambda calls | max ${"%.3f".format(m.maxUlps)} ULPs of the largest term over ${m.inputs} inputs | ${m.notBitwise} not bitwise")
    assertTrue(m.maxUlps <= TOLERANCE_ULPS, "$name: ${m.maxUlps} ULPs > $TOLERANCE_ULPS")
  }
}

// ---------------------------------------------------------------------------------------------------------
// The spike's probe runner (docs/PER_FRAME_LAMBDAS.md section 3.1, steps 3–7). Not product code.

private const val TOLERANCE_ULPS = 4.0
private const val MAX_CORNERS = 4

private class NotBindable(message: String) : Exception(message)

/** Runs the lambda at an input, under a snapshot read observer (rule (2)), counting the calls. */
private class Probe(private val setInput: (Float) -> Unit, private val lambda: () -> Float) {
  var calls = 0
  val reads = HashSet<Any>()

  fun at(x: Float): Float {
    setInput(x)
    calls++
    return Snapshot.observe(readObserver = { reads += it }) { lambda() }
  }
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
    lo = if (segments.first().constant && segments.last().constant) tails.min() else null
    hi = if (segments.first().constant && segments.last().constant) tails.max() else null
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
private fun ladder(usual: ClosedFloatingPointRange<Float>): List<Float> {
  val xs = sortedSetOf(0f)
  for (i in 0..8) xs += usual.start + (usual.endInclusive - usual.start) * i / 8f
  for (k in -8..24) {
    xs += 2f.pow(k)
    xs += -(2f.pow(k))
  }
  return xs.toList()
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
    if (lo.x != run.last().x) run.add(lo)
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
  return Piecewise(segments)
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
private fun recognise(p: Probe, usual: ClosedFloatingPointRange<Float>): Form {
  // Step 4 (rule (3)): the first and the last evaluation of a run are at one input inside the usual range,
  // where a Float is fine-grained enough to show a change (at ±2^24 a change of 0.5 rounds away).
  val x0 = (usual.start + usual.endInclusive) / 2f
  val first = p.at(x0)
  val pts = ladder(usual).map { Pt(it, p.at(it)) }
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

/** Within 16 floats of a located corner, where the host and Compose may disagree about which side a value is on. */
private fun nearCorner(form: Form, x: Float): Boolean =
  (form as? Piecewise)?.segments?.any { it.from.isFinite() && abs(key(it.from) - key(x)) <= 16 } == true
