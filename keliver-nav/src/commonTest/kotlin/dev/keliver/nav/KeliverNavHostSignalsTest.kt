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
package dev.keliver.nav

import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.HostSignalCodes
import dev.keliver.compose.HostSignalHub
import dev.keliver.compose.KeliverHostFeatures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * NF5 B3b, the guest half: the host's signals reach the idle gate through the hub, by the codes the host sends
 * (`AppLifecycle.hostSignal`), and the gate asks for them only while it runs. Time is the test scheduler's virtual clock.
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class, ExperimentalKeliverHostFeaturesApi::class)
class KeliverNavHostSignalsTest {
  private fun TestScope.virtualClock(): TimeSource = object : TimeSource {
    override fun markNow(): TimeMark {
      val start = testScheduler.currentTime
      return object : TimeMark {
        override fun elapsedNow() = (testScheduler.currentTime - start).milliseconds
      }
    }
  }

  /** What the guest told its host about wanting signals, in order. */
  private val wanted = mutableListOf<Boolean>()
  private val hub = HostSignalHub { wanted += it }

  private fun TestScope.rig(
    idle: KeliverNavIdle?,
    features: Set<String> = Container2 + KeliverHostFeatures.HOST_SIGNALS_1,
    signals: HostSignalHub? = hub,
  ): KindRig {
    idle?.timeSource = virtualClock()
    val r = KindRig(this, features = features, signals = signals, prepareInHome = true) { route -> Leaf("profile:${route?.id}") }
    if (idle != null) r.nav.preparationGate = idle
    r.h.settle(3)
    return r
  }

  private fun KindRig.calls(): List<String> = recorded.events.filter { it.startsWith("call") }

  private fun KindRig.quiet(millis: Long = 301, frames: Int = 6) {
    h.advance(millis)
    h.settle(frames)
  }

  @Test
  fun noCallStartsBetweenTheTouchDownAndTheQuietPeriodAfterTheUp() = runTest {
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      hub.dispatch(HostSignalCodes.INPUT_ACTIVE)
      r.quiet(5_000)
      assertEquals(emptyList(), r.calls(), "the touch-down arrived: nothing starts, however long the finger stays")
      assertFalse(r.h.framesAsked, "a signal costs the guest no frame: it only writes the gate's own state")
      hub.dispatch(HostSignalCodes.INPUT_IDLE)
      r.quiet(299, 2)
      assertEquals(emptyList(), r.calls(), "the finger is up: the quiet period has not passed")
      r.quiet(2)
      assertEquals(2, r.calls().size, "after the quiet period")
    } finally {
      r.close()
    }
  }

  @Test
  fun aFlingIsTheHostSayingActiveUntilItEnds() = runTest {
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      hub.dispatch(HostSignalCodes.INPUT_ACTIVE) // touch-down
      r.quiet(100)
      hub.dispatch(HostSignalCodes.INPUT_ACTIVE) // the lift into a fling: still active (a repeat is one touch)
      r.quiet(4_000)
      assertEquals(emptyList(), r.calls(), "the fling runs: closed")
      hub.dispatch(HostSignalCodes.INPUT_IDLE)
      r.quiet(299, 2)
      assertEquals(emptyList(), r.calls())
      r.quiet(2)
      assertEquals(2, r.calls().size)
    } finally {
      r.close()
    }
  }

  @Test
  fun aRealTwoMinuteHoldStillHoldsBecauseTheHostRepeatsActiveEveryTenSeconds() = runTest {
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      hub.dispatch(HostSignalCodes.INPUT_ACTIVE)
      repeat(12) {
        r.quiet(10_000)
        hub.dispatch(HostSignalCodes.INPUT_ACTIVE) // HostSignals.refreshInputActive's heartbeat
      }
      assertEquals(emptyList(), r.calls(), "two minutes with a finger down: no call started")
      hub.dispatch(HostSignalCodes.INPUT_IDLE)
      r.quiet(301)
      assertEquals(2, r.calls().size)
    } finally {
      r.close()
    }
  }

  @Test
  fun anActiveWhoseIdleNeverCameIsTreatedAsIdleAfterThirtySecondsWithoutARepeat() = runTest {
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      hub.dispatch(HostSignalCodes.INPUT_ACTIVE)
      r.quiet(29_000)
      assertEquals(emptyList(), r.calls(), "29 s: still held")
      r.quiet(2_000) // 31 s without a repeat: the last resort, then the quiet period
      r.quiet(301)
      assertEquals(2, r.calls().size, "treated as idle again: preparation resumes")
    } finally {
      r.close()
    }
  }

  @Test
  fun aFingerAlreadyDownWhenTheGuestAsksHoldsFromTheFirstFrame() = runTest {
    // The host replays "active" to a guest that asks while a finger is down (HostSignals.attach): it arrives with no gap.
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      hub.dispatch(HostSignalCodes.INPUT_ACTIVE)
      r.quiet(301)
      assertEquals(emptyList(), r.calls())
    } finally {
      r.close()
    }
  }

  @Test
  fun aTouchThatEndsInACancelIsTheHostsIdleLikeAnyOther() = runTest {
    // The host turns a cancelled gesture into "no pointer is down" (all pointers up), which is INPUT_IDLE: a guest has nothing
    // special to handle, and a cancel that never produced the idle would keep the gate shut (the host's test pins that).
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      hub.dispatch(HostSignalCodes.INPUT_ACTIVE)
      r.quiet(1_000)
      hub.dispatch(HostSignalCodes.INPUT_IDLE)
      r.quiet(301)
      assertEquals(2, r.calls().size)
    } finally {
      r.close()
    }
  }

  @Test
  fun memoryPressureAndTheBackgroundDropEverythingAndBackInFrontPreparesAgain() = runTest {
    val r = rig(KeliverNavIdle(ready = { true }, memoryHoldMillis = 60_000))
    try {
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size)
      hub.dispatch(HostSignalCodes.MEMORY_PRESSURE)
      r.h.settle(2)
      assertEquals(listOf("dropped profile MemoryPressure 2"), r.recorded.events.filter { it.startsWith("dropped") })
      r.quiet(30_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "held")
      hub.dispatch(HostSignalCodes.IN_BACKGROUND)
      r.quiet(120_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "in the background nothing is prepared")
      hub.dispatch(HostSignalCodes.IN_FRONT) // back: ends the hold
      r.quiet(301)
      assertEquals(1, r.nav.kindController.prepared.size, "prepared again after the return and a quiet period")
    } finally {
      r.close()
    }
  }

  @Test
  fun theGuestAsksForSignalsOnlyWhileItsGateRuns() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      assertEquals(listOf(true), wanted, "the first host that runs the gate asks, once")
      assertTrue(idle.listeningToHost)
      r.hostShown = false
      r.h.settle(3)
      assertEquals(listOf(true, false), wanted, "and says so when the host leaves")
      assertFalse(hub.wanted)
    } finally {
      r.close()
    }
  }

  @Test
  fun anAppThatInstallsNoGateNeverAsksAndIgnoresTheSignals() = runTest {
    val r = rig(idle = null)
    try {
      r.quiet()
      assertEquals(emptyList(), wanted, "no gate: the host is never asked to send anything")
      assertFalse(hub.wanted)
      hub.dispatch(HostSignalCodes.INPUT_ACTIVE) // a stray signal changes nothing
      hub.dispatch(HostSignalCodes.MEMORY_PRESSURE)
      r.quiet()
      assertEquals(emptyList(), r.recorded.events.filter { it.startsWith("dropped") })
    } finally {
      r.close()
    }
  }

  @Test
  fun aHostWithoutTheFeatureIsNeverAsked() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle, features = Container2) // the hub exists (the guest library has it) but the host did not declare the feature
    try {
      assertEquals(emptyList(), wanted, "no feature: no request")
      assertFalse(idle.listeningToHost)
      // Without the host's events the gate works as in B3a: ready and a quiet guest.
      r.quiet(1_001)
      assertEquals(2, r.calls().size)
    } finally {
      r.close()
    }
  }

  @Test
  fun aHostThatSendsNoHubGivesTheGateNothingToListenTo() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle, signals = null)
    try {
      assertFalse(idle.listeningToHost)
      r.quiet(1_001)
      assertEquals(2, r.calls().size)
    } finally {
      r.close()
    }
  }
}
