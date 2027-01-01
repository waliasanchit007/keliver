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
import dev.keliver.compose.remote.PerFrameField
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.CompiledPerFrameForm
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameComponent
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameRemoteInput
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
import kotlinx.serialization.json.floatOrNull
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
    // Remembered probes and the per-site budget are process-wide: each test starts with neither.
    PerFrameCache.clear()
    PerFrameBudget.reset()
  }

  @AfterTest fun followTheHost() {
    PerFrameProbes.strictOverride = null
    PerFrameProbes.pending.clear()
    AnimationMismatches.sink = { println("keliver-compose: $it") }
    AnimationMismatches.reset()
  }

  /**
   * A state write as a guest makes one: from an event or a composition, in a snapshot that is then applied. (A write
   * straight into the global snapshot that created the state overwrites its record in place, and no `derivedStateOf`,
   * Compose's included, sees it until the global snapshot advances.)
   */
  private fun write(block: () -> Unit) = Snapshot.withMutableSnapshot(block)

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
    // MS4-36 slice 2: the debug label is not part of the form's wire (compile() reads it as the host does).
    assertEquals(null, form.input!!.ref.label)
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

  /**
   * The snap's early exit (MS4-51b remainder): a segment whose unsnapped fit already reproduces every probe and check point
   * bit for bit skips the candidate search. The result is the same either way (the existing affine tests hold the bits);
   * here, that the exit is taken for some forms and the search for others, and every segment is one or the other.
   */
  @Test fun theSnapExitsEarlyWhenTheFitIsAlreadyExact() {
    val a = anim(0f)
    SnapStats.earlyExits = 0
    SnapStats.searches = 0
    // Pass-through and a constant have no sloped segment: neither counts.
    compile(perFrameFloat("pass") { a.value })
    assertEquals(0, SnapStats.earlyExits + SnapStats.searches)
    // A power-of-two slope and intercept are exact in the fit: no search.
    val exact = compile(perFrameFloat("exact") { a.value * 0.5f + 0.25f })
    // (The fit runs twice per segment: once to place the check points, with none, and once against them.)
    assertTrue(SnapStats.earlyExits >= 1, "the exact fit exits early (searches ${SnapStats.searches})")
    assertEquals(0, SnapStats.searches)
    val m = measure(exact, 0f..1f) { it * 0.5f + 0.25f }
    assertEquals(0, m.notBitwise, "${exact.components[0]}")
    // A `lerp` is two products, which no single line reproduces in `Float`: the fit is not exact, so the search runs.
    SnapStats.earlyExits = 0
    SnapStats.searches = 0
    compile(perFrameFloat("lerp") { (1f - a.value) * 0.5f + a.value * 1.25f })
    assertTrue(SnapStats.searches >= 1, "a fit no line reproduces searches (exits ${SnapStats.earlyExits})")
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

  private fun collectReports(): MutableList<String> {
    val reports = mutableListOf<String>()
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    return reports
  }

  /** A remote object shaped like the generated `SwipeToDismissBoxState` proxy: `progress` (1) and `requireOffset()` (9) per-frame. */
  private fun swipe(progress: Float? = null, offset: Float? = null): RemoteObject =
    RemoteObject(RemoteObject.nextId(), 9, name = "SwipeToDismissBoxState").apply {
      perFrame(1, PerFrameField("SwipeToDismissBoxState.progress", 0f, 1f, 0f, 1f))
      perFrame(9, PerFrameField("SwipeToDismissBoxState.requireOffset()", -TWO_24, TWO_24, -1000f, 1000f))
      seed(3, JsonPrimitive("Settled"))
      progress?.let { seed(1, JsonPrimitive(it)) }
      offset?.let { seed(9, JsonPrimitive(it)) }
    }

  private fun RemoteObject.progress(): Float = read(1)?.jsonPrimitive?.floatOrNull ?: 0f

  private fun RemoteObject.requireOffset(): Float = read(9)?.jsonPrimitive?.floatOrNull ?: throw IllegalStateException("The offset was read before being initialized")

  /**
   * Slice 2a (design §37.1): a per-frame remote field is an input. `{ state.progress }` is a pass-through of the host's own
   * field, written as version 2 with the object's id, class tag and the member's tag; the field is never observed (the
   * guest is not told it each frame); the fallback is the value known at rest.
   */
  @Test fun aRemotePerFrameFieldIsAnInputAndIsNeverObserved() {
    val s = swipe(progress = 0.25f)
    val form = perFrameFloat("LinearProgressIndicator(progress = { … })") { s.progress() }
    val json = form.json.toString()
    assertTrue(json.startsWith("""{"v":2,"in":{"remote":{"obj":"${s.id}","cls":9,"m":1}}"""), json)
    val c = compile(form)
    assertEquals(PerFrameComponent.PassThrough, c.components.single())
    assertEquals(PerFrameRemoteInput(s.id, 9, 1), c.remote)
    assertNull(c.input)
    assertEquals(0.25f, c.fallback.single())
    assertFalse(s.observes(1), "a probe never observes a per-frame field")
    // Outside a probe the same read is an ordinary one: observed.
    s.progress()
    assertTrue(s.observes(1))
  }

  /** The ladder never leaves a field's domain: a lambda that validates `progress` (0..1) is recognised, bitwise. */
  @Test fun aRemoteFieldIsProbedInsideItsDomainOnly() {
    val s = swipe()
    val f: (Float) -> Float = { p -> (1f - p).coerceIn(0f, 1f) }
    val form = compile(
      perFrameFloat("p") {
        val p = s.progress()
        require(p in 0f..1f) { "progress out of range: $p" }
        f(p)
      },
    )
    val c = form.components.single() as PerFrameComponent.Lines
    assertEquals(-1f, c.slopes.last(), "$c")
    assertEquals(1f, c.intercepts.last(), "$c")
    for (i in 0..2000) {
      val x = fr(i / 2000f)
      assertEquals(f(x).toRawBits(), form.eval(0, x).toRawBits(), "at $x")
    }
  }

  /**
   * `offset { IntOffset(0, state.requireOffset().roundToInt()) }` before the host's first report: the probe starts at 0 (the
   * field has no value yet, where the guest's own read would throw as Compose's does), and the form is a rounded pass-through.
   */
  @Test fun aRoundedRemoteOffsetIsARoundedPassThrough() {
    val s = swipe()
    assertFailsWith<IllegalStateException> { s.requireOffset() }
    val form = compile(perFrameIntOffset("Modifier.offset { … }") { IntOffset(0, s.requireOffset().roundToInt()) })
    assertEquals(PerFrameRemoteInput(s.id, 9, 9), form.remote)
    assertEquals(0f, (form.components[0] as PerFrameComponent.Constant).value)
    val y = form.components[1] as PerFrameComponent.Lines
    assertTrue(y.rounded)
    var differ = 0
    val random = Random(7)
    val xs = (-3000..3000).map { it * 0.37f } + List(2000) { fr(random.nextDouble(-1e6, 1e6).toFloat()) }
    for (x in xs) if (form.evalInt(1, x) != x.roundToInt()) differ++
    println("MS4-51b slice 2a | requireOffset().roundToInt() | $y | ${PerFrameProbeStats.lastCalls} calls | $differ of ${xs.size} differ")
    assertEquals(0, differ)
    assertEquals(listOf(0f, 0f), form.fallback.toList())
  }

  /**
   * An animated value and a remote field in one lambda are two inputs (design §37.4): a sum or a product of one form of each
   * is a form; anything that mixes them is refused with both inputs named.
   */
  @Test fun aRemoteFieldAndAnAnimatedValueThatMixAreRefusedWithBothNamed() {
    val s = swipe(progress = 0.5f)
    val a = anim(1f, label = "fade")
    val e = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { maxOf(s.progress(), a.value) } }
    assertTrue("two host values" in e.message!! && "`SwipeToDismissBoxState.progress`" in e.message!! && "'fade'" in e.message!!, e.message)
    assertTrue("a sum" in e.message!! && "a product" in e.message!!, e.message)
  }

  /**
   * A field that is not per-frame (`currentValue`) is an ordinary read: observed, a constant of the form, and a host report
   * of it re-probes (the same lambda instance: the remembered probe sees the change).
   */
  @Test fun aDiscreteFieldIsAConstantOfTheFormAndAReportReprobes() {
    val s = swipe(progress = 0.5f)
    val lambda = { if (s.read(3)?.jsonPrimitive?.content == "StartToEnd") s.progress() else 0f }
    val atRest = compile(perFrameFloat("p", lambda))
    assertEquals(0f, (atRest.components.single() as PerFrameComponent.Constant).value)
    assertTrue(s.observes(3), "a discrete field read inside is observed")
    write { s.onHostReport(RemoteReport(fields = mapOf(3 to JsonPrimitive("StartToEnd")))) }
    val swiping = compile(perFrameFloat("p", lambda))
    assertEquals(PerFrameComponent.PassThrough, swiping.components.single())
    assertFalse(s.observes(1))
  }

  /**
   * Remembered probes (design §37.1): the same lambda with nothing it read changed costs no probe; a change of guest state
   * it read re-probes once; a change of state it did not read does not; a host report of a per-frame field does not (it is
   * not a dependency); a changed spec or label of its animated input does.
   */
  @Test fun recompositionsThatChangeNothingDoNotReprobe() {
    val a = anim(0f, label = "slide")
    val drag = mutableStateOf(40f)
    val unrelated = mutableStateOf(0)
    val lambda: () -> Float = { drag.value * a.value }
    perFrameFloat("p", lambda)
    val runs = PerFrameProbeStats.runs
    repeat(5) { perFrameFloat("p", lambda) }
    assertEquals(runs, PerFrameProbeStats.runs, "five calls with nothing changed probe nothing")
    write { unrelated.value = 1 }
    perFrameFloat("p", lambda)
    assertEquals(runs, PerFrameProbeStats.runs, "a state the lambda did not read")
    write { drag.value = 100f }
    val form = compile(perFrameFloat("p", lambda))
    assertEquals(runs + 1, PerFrameProbeStats.runs, "a state it read: one probe")
    assertEquals(100f, (form.components.single() as PerFrameComponent.Lines).slopes.single())
    perFrameFloat("p", lambda)
    assertEquals(runs + 1, PerFrameProbeStats.runs)
    // The input's reference changed (a new label: the call site recomposed with other arguments) without its target.
    a.handle.ref = AnimatedRef(a.handle.id, null, label = "slide2")
    val relabelled = compile(perFrameFloat("p", lambda))
    assertEquals(runs + 2, PerFrameProbeStats.runs, "a changed reference re-probes")
    // (The label is guest-side only now: the compiled form, as the host reads it, has none.)
    assertEquals(null, relabelled.input!!.ref.label)
    val s = swipe(progress = 0.1f)
    val follow: () -> Float = { s.progress() }
    perFrameFloat("p", follow)
    val before = PerFrameProbeStats.runs
    write { s.onHostReport(RemoteReport(fields = mapOf(1 to JsonPrimitive(0.9f)))) }
    perFrameFloat("p", follow)
    assertEquals(before, PerFrameProbeStats.runs, "a host report of a per-frame field is not a dependency")
  }

  /** The cache is bounded: the least recently used lambda is dropped first. */
  @Test fun theCacheKeepsTheMostRecentLambdas() {
    PerFrameCache.clear()
    val a = anim(0f)
    val first: () -> Float = { a.value }
    perFrameFloat("p", first)
    repeat(PerFrameCache.SIZE) { perFrameFloat("p") { a.value } }
    assertEquals(PerFrameCache.SIZE, PerFrameCache.size)
    val runs = PerFrameProbeStats.runs
    perFrameFloat("p", first)
    assertEquals(runs + 1, PerFrameProbeStats.runs, "the oldest entry was dropped")
  }

  /** U96: a lambda's probe goes with the last place that sends it, and so does what waits to learn its build. */
  @Test fun aProbeIsForgottenWithTheLastPlaceThatSendsIt() {
    val a = anim(0f)
    val both: () -> Float = { a.value * 2f }
    val first = PerFrameTurn(null)
    val second = PerFrameTurn(null)
    perFrameFloat("p", both, null, first)
    perFrameFloat("p", { a.value * 3f }, null, first)
    perFrameFloat("p", both, null, second)
    first.onForgotten()
    assertEquals(1, PerFrameCache.size, "the other place still sends this one")
    val runs = PerFrameProbeStats.runs
    perFrameFloat("p", both, null, second)
    assertEquals(runs, PerFrameProbeStats.runs)
    // A composition that fails never brings its places in.
    second.onAbandoned()
    assertEquals(0, PerFrameCache.size)
    assertEquals(0, PerFrameProbes.awaitingBuild.size)
    perFrameFloat("p", both, null, second)
    assertEquals(0, PerFrameCache.size, "nothing is kept for a place that is gone")
  }

  private fun siteLambdaA(a: LoggedState<Float>, drag: androidx.compose.runtime.State<Float>): () -> Float = { drag.value + a.value }

  private fun siteLambdaB(a: LoggedState<Float>, drag: androidx.compose.runtime.State<Float>): () -> Float = { drag.value - a.value }

  /**
   * Design §37.3: the budget's key also carries the stub's site text, so on EVERY platform (Kotlin/JS gives every function one
   * class) lambdas passed to two different stubs do not share a budget. Here both lambdas come from one literal (one class
   * everywhere), 20 re-probes a second each.
   */
  @Test fun twoStubsDoNotPoolTheirReprobesWhateverTheLambdaClass() {
    val reports = collectReports()
    var now = 0L
    val oldClock = PerFrameBudget.clock
    PerFrameBudget.reset()
    PerFrameBudget.clock = { now }
    try {
      val a = anim(0f)
      val drag = mutableStateOf(0f)
      val first = siteLambdaA(a, drag)
      val second = siteLambdaA(a, drag)
      assertEquals(first::class, second::class)
      perFrameFloat("LinearProgressIndicator(progress = { … })", first)
      perFrameFloat("Modifier.offset { … }", second)
      repeat(20) {
        write { drag.value = it.toFloat() }
        perFrameFloat("LinearProgressIndicator(progress = { … })", first)
        perFrameFloat("Modifier.offset { … }", second)
        now += 16
      }
      assertEquals(0, reports.size, reports.toString())
    } finally {
      PerFrameBudget.clock = oldClock
      PerFrameBudget.reset()
    }
  }

  /**
   * The budget's key is the call site (the lambda's class), and only a re-probe of a remembered entry counts (review of
   * #451, M2): many NEW instances of one literal (a list composing its items) are first probes, and two call sites do not
   * pool their re-probes.
   */
  @Test fun theBudgetCountsReprobesPerCallSiteNotNewInstancesOrOtherSites() {
    val reports = collectReports()
    var now = 0L
    val oldClock = PerFrameBudget.clock
    PerFrameBudget.reset()
    PerFrameBudget.clock = { now }
    try {
      val a = anim(0f)
      val drag = mutableStateOf(0f)
      // 100 items composing within one second, each a new instance of the same literal: first probes, no report.
      repeat(100) {
        perFrameFloat("Modifier.offset { … }", siteLambdaA(a, drag))
        now += 5
      }
      assertEquals(0, reports.size, reports.toString())
      // Two call sites each re-probe 20 times in a second (40 in all): neither is over the budget. Where the platform gives
      // two lambda literals two classes (the JVM, Kotlin/Native); Kotlin/JS gives every function the same class, so there the
      // call sites pool (the new-instance rule above holds on every platform).
      val first = siteLambdaA(a, drag)
      val second = siteLambdaB(a, drag)
      if (first::class == second::class) return
      perFrameFloat("Modifier.offset { … }", first)
      perFrameFloat("Modifier.offset { … }", second)
      repeat(20) {
        write { drag.value = it.toFloat() }
        perFrameFloat("Modifier.offset { … }", first)
        perFrameFloat("Modifier.offset { … }", second)
        now += 16
      }
      assertEquals(0, reports.size, reports.toString())
    } finally {
      PerFrameBudget.clock = oldClock
      PerFrameBudget.reset()
    }
  }

  /** The per-site budget (note §9.3): more than 30 re-probes of one call site within a second reports once, naming the site. */
  @Test fun aSiteThatProbesEveryFrameReportsOnce() {
    val reports = collectReports()
    var now = 0L
    val oldClock = PerFrameBudget.clock
    PerFrameBudget.reset()
    PerFrameBudget.clock = { now }
    try {
      val a = anim(0f)
      val drag = mutableStateOf(0f)
      val lambda: () -> Float = { drag.value + a.value }
      // 30 probes in a second, then a quiet second: no report.
      repeat(30) {
        write { drag.value = it.toFloat() }
        perFrameFloat("Modifier.offset { … }", lambda)
        now += 16
      }
      now += 1000
      assertEquals(0, reports.size, reports.toString())
      // Every frame (60 a second): one report, naming the site and the count.
      repeat(60) {
        write { drag.value = 100f + it }
        perFrameFloat("Modifier.offset { … }", lambda)
        now += 16
      }
      assertEquals(1, reports.size, reports.toString())
      assertTrue(reports[0].startsWith("Keliver: `Modifier.offset { … }` was probed again 31 times within one second"), reports[0])
      // The excess window keeps its report; a quiet window (one probe) re-arms it; a second excess reports AGAIN with the
      // same text ("31 times"), which the duplicate filter of AnimationMismatches.report would have dropped.
      // (Only a re-probe counts, so each quiet probe follows a write.)
      now += 1000
      write { drag.value = 150f }
      perFrameFloat("Modifier.offset { … }", lambda)
      now += 1000
      write { drag.value = 151f }
      perFrameFloat("Modifier.offset { … }", lambda)
      assertEquals(1, reports.size, reports.toString())
      repeat(60) {
        write { drag.value = 200f + it }
        perFrameFloat("Modifier.offset { … }", lambda)
        now += 16
      }
      assertEquals(2, reports.size, reports.toString())
      assertEquals(reports[0], reports[1])
    } finally {
      PerFrameBudget.clock = oldClock
      PerFrameBudget.reset()
    }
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

  /**
   * Nine cards on one dragged offset, each bent around its own place (most of them outside the usual range of -1000..1000), the
   * first one around zero, where a `Float`'s smallest steps are: every card's tilt is recognised.
   */
  @Test fun everyCardOfADraggedCarouselIsRecognised() {
    val step = 312f
    val refused = mutableListOf<String>()
    for (index in 0..8) {
      fun slots(offset: Float) = (offset / step + index).coerceIn(-1.6f, 1.6f)
      val parts = listOf<Pair<String, (Float) -> Float>>(
        "offset + index * step" to { it + index * step },
        "slots * 4f" to { slots(it) * 4f },
        "abs(slots) * 12f" to { abs(slots(it)) * 12f },
        "1f - abs(slots) * 0.01f" to { 1f - abs(slots(it)) * 0.01f },
        "1f - abs(slots) * 0.1f" to { 1f - abs(slots(it)) * 0.1f },
      )
      for ((name, f) in parts) {
        val s = swipe(offset = -4 * step)
        try {
          val form = compile(perFrameFloat("p") { f(s.requireOffset()) })
          // Every half pixel of the carousel's whole way and beyond it: far less than a pixel or a hundredth of a degree off.
          val worst = (-7000..2000).maxOf { i -> abs(form.eval(0, i / 2f) - f(i / 2f)) }
          assertTrue(worst < 0.001f, "$worst off")
        } catch (e: Throwable) {
          refused += "card $index, $name: ${e.message?.take(260)}"
        }
      }
    }
    assertEquals(emptyList(), refused.toList(), refused.joinToString("\n"))
  }

  /** What the closer look must not take: a smooth curve, a bend too many and a jump, each only between two far probes of the ladder. */
  @Test fun aCurveAndAJumpBetweenTwoFarProbesAreStillRefused() {
    val shapes = listOf<Pair<String, (Float) -> Float>>(
      "a dent" to { x -> if (x > -4096f && x < -2048f) (x + 4096f) * (x + 2048f) * 0.0001f else 0f },
      "a jump and back" to { x -> if (x < -2500f && x > -3300f) 40f else 0f },
      "five bends" to { x -> abs(x + 2100f) + abs(x + 2500f) + abs(x + 2900f) + abs(x + 3300f) + abs(x + 3700f) },
    )
    for ((name, f) in shapes) {
      val s = swipe(offset = 0f)
      var calls = 0
      assertFailsWith<PerFrameLambdaException>(name) {
        perFrameFloat("p") {
          calls++
          f(s.requireOffset())
        }
      }
      println("lookCloser | $name | refused after $calls calls")
      assertTrue(calls < 1500, "$name: $calls calls before the refusal")
    }
  }

  /** `coerceIn(.41f, .42f)`: both bends between 0.375 and 0.5 of the ladder. 0.5.0 refused it. */
  @Test fun aNarrowClampIsRecognised() {
    val a = anim(0f)
    val f: (Float) -> Float = { it.coerceIn(0.41f, 0.42f) }
    assertWithin(compile(perFrameFloat("p") { f(a.value) }), 0f..1f, "p.coerceIn(.41f, .42f)", f)
  }

  /**
   * With a second input the closer look is off: card 9's three bends all lie between two probes, beyond the 7 x 7 grid, where the
   * card's lift by a press (a product) and a sum give the same values. A refusal is right there; a wrong form is not.
   */
  @Test fun aFarCardThatAlsoFollowsAPressIsRefusedNotMisread() {
    val s = swipe(offset = 0f)
    val press = anim(0f)
    val refused = assertFailsWith<PerFrameLambdaException> {
      perFrameFloat("p") { abs((s.requireOffset() / 312f + 9).coerceIn(-1.6f, 1.6f)) * 6f * (1f + press.value) }
    }
    println("two inputs | ${refused.message?.take(200)}")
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
    // A product of the two is a form since §37.4 (PerFrameTwoInputTest); a lambda that mixes them is not.
    val atRest = assertFailsWith<PerFrameLambdaException> { perFrameFloat("p") { maxOf(a.value, b.value) } }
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
