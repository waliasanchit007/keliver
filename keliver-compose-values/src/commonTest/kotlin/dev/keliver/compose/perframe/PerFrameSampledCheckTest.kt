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
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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
