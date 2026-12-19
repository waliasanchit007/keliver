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
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.remote.PerFrameField
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.unit.Density
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameForm
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-51b slice 2b (design §37.2): the debug-build sampled check. A remembered probe is probed again on its first reuse and
 * every [PerFrameProbes.sampleEvery]-th after, in a host that declares `keliver.animationAudit@1`, and a form that differs
 * from the one the host holds is reported (the note's rule (3): a plain `var` changed after probing).
 */
class PerFrameSampledCheckTest {
  private val reports = ArrayList<String>()

  @BeforeTest fun setUp() {
    PerFrameProbes.strictOverride = null
    PerFrameProbes.sampleEvery = 1
    PerFrameCache.clear()
    PerFrameBudget.reset()
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
  }

  @AfterTest fun tearDown() {
    PerFrameProbes.sampleEvery = 16
    PerFrameProbes.pending.clear()
    AnimationMismatches.sink = { println("keliver-compose: $it") }
    AnimationMismatches.reset()
  }

  private fun anim(target: Float): LoggedState<Float> {
    val h = FloatReadHandle()
    h.ref = AnimatedRef(h.id, null, label = "fade")
    return LoggedState(target, h)
  }

  @Test fun aPlainVarChangedAfterProbingIsReportedOnTheNextReuse() {
    val a = anim(0.5f)
    var plain = 0f
    val lambda: () -> Float = { a.value * 0.5f + plain }
    perFrameFloat("LinearProgressIndicator(progress = { … })", lambda, true)
    plain = 0.25f
    // The remembered probe is not invalidated (nothing observable changed): the host would keep drawing the old form.
    val still = perFrameFloat("LinearProgressIndicator(progress = { … })", lambda, true)
    assertEquals(1, reports.size, reports.toString())
    assertTrue("gave a different form when probed again" in reports.single() && "[0.5]" in reports.single() && "[0.25]" in reports.single(), reports.single())
    assertTrue("cannot observe" in reports.single(), reports.single())
    // It is reported, not thrown, and the form the host holds is unchanged.
    assertEquals(0.25f, still.fallback()!![0], "the remembered form: 0.5 * 0.5 + 0")
  }

  /**
   * Review of #471, item 1: a remote per-frame field's value at rest is the newest value the host reported, which nothing
   * observes and which changes by design. A correct `progress = { state.progress }` must not be reported once the host
   * reports a new value (only the fallback `fb` differs); the host reads the field itself each frame.
   */
  @Test fun aNewValueTheHostReportedForARemoteInputIsNotReported() {
    val s = RemoteObject(RemoteObject.nextId(), 9, name = "SwipeToDismissBoxState").apply {
      perFrame(1, PerFrameField("SwipeToDismissBoxState.progress", 0f, 1f, 0f, 1f))
      seed(1, JsonPrimitive(0.25f))
    }
    val lambda: () -> Float = { s.read(1)?.jsonPrimitive?.floatOrNull ?: 0f }
    val first = perFrameFloat("LinearProgressIndicator(progress = { … })", lambda, true)
    assertEquals(0.25f, first.fallback()!![0])
    Snapshot.withMutableSnapshot { s.onHostReport(RemoteReport(fields = mapOf(1 to JsonPrimitive(0.9f)))) }
    val before = PerFrameProbeStats.runs
    val still = perFrameFloat("LinearProgressIndicator(progress = { … })", lambda, true)
    assertTrue(PerFrameProbeStats.runs > before, "the sampled check probed again")
    assertEquals(emptyList(), reports)
    assertEquals(0.25f, still.fallback()!![0], "the form the host holds is unchanged")
  }

  /**
   * Review of #471, item 2: `Modifier.offset { … }` is made outside a composable call, so its stub passes no build. The
   * widget stub it is passed to settles the flag ([settlePerFrameRefusals]): a debug host samples it, a release host does not.
   */
  @Test fun anOffsetLambdaIsSampledOnceTheStubItIsPassedToSettlesTheBuild() {
    val a = anim(0.5f)
    var plain = 0
    val lambda: Density.() -> IntOffset = { IntOffset((a.value * 100f).roundToInt() + plain, 0) }
    perFrameIntOffset("Modifier.offset { … }", lambda)
    assertTrue(perFrameRefusalsPending(), "the modifier waits for its stub")
    settlePerFrameRefusals(debug = true)
    plain = 7
    perFrameIntOffset("Modifier.offset { … }", lambda)
    assertEquals(1, reports.size, reports.toString())
    assertTrue("Modifier.offset { … }" in reports.single() && "gave a different form when probed again" in reports.single(), reports.single())
  }

  /** Review of #471, low 1: a re-probe of a remembered entry (its reference changed) keeps the build its stub already settled. */
  @Test fun aReprobedOffsetLambdaKeepsItsSettledBuild() {
    val a = anim(0.5f)
    var plain = 0
    val lambda: Density.() -> IntOffset = { IntOffset((a.value * 100f).roundToInt() + plain, 0) }
    perFrameIntOffset("Modifier.offset { … }", lambda)
    settlePerFrameRefusals(debug = true)
    assertTrue(!perFrameRefusalsPending())
    // The input's reference changed without its target: the entry is probed again and made anew.
    a.handle.ref = AnimatedRef(a.handle.id, null, label = "other")
    perFrameIntOffset("Modifier.offset { … }", lambda)
    assertTrue(!perFrameRefusalsPending(), "the new entry does not wait for another stub: it has the build")
    plain = 7
    perFrameIntOffset("Modifier.offset { … }", lambda)
    assertEquals(1, reports.size, reports.toString())
  }

  /** Review of #471, low 2: past the queue's size the oldest waiting entry is not left unsampled for good. */
  @Test fun anOffsetLambdaDroppedFromTheBuildQueueQueuesAgainAtItsNextReuse() {
    val a = anim(0.5f)
    var plain = 0
    val first: Density.() -> IntOffset = { IntOffset((a.value * 100f).roundToInt() + plain, 0) }
    perFrameIntOffset("Modifier.offset { … } first", first)
    val others = List(PerFrameCache.SIZE) { i ->
      val f: Density.() -> IntOffset = { IntOffset(i, 0) }
      f
    }
    others.take(PerFrameCache.SIZE - 1).forEachIndexed { i, f -> perFrameIntOffset("Modifier.offset { … } $i", f) }
    // A reuse keeps `first` the most recent entry, so one more waiter pushes the queue past its size and drops the OLDEST
    // waiter, `first`'s, while `first` itself stays in the cache.
    perFrameIntOffset("Modifier.offset { … } first", first)
    perFrameIntOffset("Modifier.offset { … } last", others.last())
    // Reusing it queues it again, so the next stub settles it.
    perFrameIntOffset("Modifier.offset { … } first", first)
    settlePerFrameRefusals(debug = true)
    plain = 7
    perFrameIntOffset("Modifier.offset { … } first", first)
    assertTrue(reports.any { "Modifier.offset { … } first" in it }, reports.toString())
  }

  @Test fun anOffsetLambdaInAReleaseHostIsNeverSampled() {
    val a = anim(0.5f)
    var plain = 0
    val lambda: Density.() -> IntOffset = { IntOffset((a.value * 100f).roundToInt() + plain, 0) }
    perFrameIntOffset("Modifier.offset { … }", lambda)
    settlePerFrameRefusals(debug = false)
    plain = 7
    val before = PerFrameProbeStats.runs
    repeat(3) { perFrameIntOffset("Modifier.offset { … }", lambda) }
    assertEquals(before, PerFrameProbeStats.runs)
    assertEquals(emptyList(), reports)
  }

  @Test fun aLambdaThatChangedNothingIsNeverReported() {
    val a = anim(0.5f)
    val lambda: () -> Float = { a.value * 0.5f }
    repeat(6) { perFrameFloat("site", lambda, true) }
    assertEquals(emptyList(), reports)
  }

  @Test fun guestStateTheLambdaReadIsFollowedNotReported() {
    val a = anim(0.5f)
    val drag = mutableStateOf(0f)
    val lambda: () -> Float = { a.value * 0.5f + drag.value }
    perFrameFloat("site", lambda, true)
    Snapshot.withMutableSnapshot { drag.value = 0.25f }
    val form = perFrameFloat("site", lambda, true)
    assertEquals(emptyList(), reports)
    assertEquals(0.5f, form.fallback()!![0], "re-probed through its own state: 0.25 + 0.25")
  }

  @Test fun theCheckRunsOnTheFirstReuseAndThenEveryNth() {
    PerFrameProbes.sampleEvery = 4
    val a = anim(0.5f)
    val lambda: () -> Float = { a.value }
    perFrameFloat("site", lambda, true) // the probe
    val afterProbe = PerFrameProbeStats.runs
    val runs = ArrayList<Int>()
    repeat(10) {
      perFrameFloat("site", lambda, true)
      runs += PerFrameProbeStats.runs - afterProbe
    }
    // Reuses 1, 5 and 9 are sampled.
    assertEquals(listOf(1, 1, 1, 1, 2, 2, 2, 2, 3, 3), runs)
  }

  /**
   * The sampled check for `graphicsLayer {}` blocks ([PerFrameLayerSampler], design §37.3): the block is probed again on the
   * first composition and every [PerFrameProbes.sampleEvery]-th, in a debug host only, and a layer form that differs from the
   * one held is reported.
   */
  @Test fun aLayerBlockWhoseFormChangedAfterProbingIsReportedInADebugHostOnly() {
    val a = anim(1f)
    var plain = 0f
    fun layer(): PerFrameForm? = perFrameLayer("Modifier.graphicsLayer { … }", debug = true) { v -> v[LayerSlots.ALPHA] = a.value * 0.5f + plain }
    val sampler = PerFrameLayerSampler("Modifier.graphicsLayer { … }")
    sampler.held(layer(), 0f, 0f)
    // Nothing changed: the sample is clean.
    sampler.check(true) { _, _ -> layer() }
    assertEquals(emptyList(), reports)
    plain = 0.25f
    // A release host never samples (and a host whose build is not known does not either).
    val before = PerFrameProbeStats.runs
    repeat(5) { sampler.check(false) { _, _ -> layer() } }
    sampler.check(null) { _, _ -> layer() }
    assertEquals(before, PerFrameProbeStats.runs)
    // The next debug composition on the cadence (sampleEvery = 1 here) reports the difference, naming both forms.
    sampler.check(true) { _, _ -> layer() }
    assertEquals(1, reports.size, reports.toString())
    assertTrue("gave a different layer form when probed again" in reports.single() && "[0.5]" in reports.single() && "[0.75]" in reports.single(), reports.single())
  }

  @Test fun aLayerBlockIsSampledOnTheFirstCompositionAndThenEveryNth() {
    PerFrameProbes.sampleEvery = 4
    val a = anim(1f)
    val sampler = PerFrameLayerSampler("Modifier.graphicsLayer { … }")
    fun layer(): PerFrameForm? = perFrameLayer("Modifier.graphicsLayer { … }", debug = true) { v -> v[LayerSlots.ALPHA] = a.value }
    sampler.held(layer(), 0f, 0f)
    var probes = 0
    val seen = ArrayList<Int>()
    repeat(10) {
      sampler.check(true) { _, _ ->
        probes++
        layer()
      }
      seen += probes
    }
    assertEquals(listOf(1, 1, 1, 1, 2, 2, 2, 2, 3, 3), seen)
  }

  /** Design §37.3: a listed per-frame field read outside a per-frame lambda is reported once; inside one it is not. */
  @Test fun aListedFieldReadOutsideAPerFrameLambdaIsReportedOnce() {
    val s = RemoteObject(RemoteObject.nextId(), 9, name = "SwipeToDismissBoxState").apply {
      perFrame(1, PerFrameField("SwipeToDismissBoxState.progress", 0f, 1f, 0f, 1f))
      perFrame(2, PerFrameField("SwipeToDismissBoxState.requireOffset()", -100f, 100f, -100f, 100f))
    }
    perFrameFloat("LinearProgressIndicator(progress = { … })", { s.read(1)?.jsonPrimitive?.floatOrNull ?: 0f }, true)
    assertEquals(emptyList(), reports, "a read inside the lambda is the binding's own")
    s.read(1)
    s.read(1)
    assertEquals(1, reports.size, reports.toString())
    assertTrue("SwipeToDismissBoxState.progress" in reports.single() && "outside a per-frame lambda" in reports.single(), reports.single())
    s.read(2)
    assertEquals(2, reports.size, "each listed field is said once")
    // A member that is not listed is an ordinary read.
    s.read(5)
    assertEquals(2, reports.size)
  }

  @Test fun aHostThatIsNotADebugBuildNeverSamples() {
    val a = anim(0.5f)
    var plain = 0f
    val lambda: () -> Float = { a.value * 0.5f + plain }
    perFrameFloat("site", lambda, false)
    plain = 0.25f
    val before = PerFrameProbeStats.runs
    repeat(5) { perFrameFloat("site", lambda, false) }
    assertEquals(before, PerFrameProbeStats.runs, "no probe on a reuse in a release host")
    assertEquals(emptyList(), reports)
  }
}
