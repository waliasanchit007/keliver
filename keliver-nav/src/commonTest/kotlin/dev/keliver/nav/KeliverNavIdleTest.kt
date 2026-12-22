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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * The idle policy (NF5 B3a, docs/SHOW_BEFORE_COMPUTE.md 3.4, decisions 16 and items 18 to 20 of section 11). Time is the test
 * scheduler's virtual clock: nothing here reads the real one, and the rig's call clock stands still.
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)
class KeliverNavIdleTest {
  private fun TestScope.rig(
    idle: KeliverNavIdle,
    extraKinds: List<KeliverNavKind<KRoute, *>> = emptyList(),
    content: @Composable (KRoute.Profile?) -> Unit = { route -> Leaf("profile:${route?.id}") },
  ): KindRig {
    val r = KindRig(this, extraKinds = extraKinds, prepareInHome = true, content = content)
    r.nav.preparationGate = idle // before the first frame: no call has run
    r.h.settle(3)
    return r
  }

  private fun KindRig.calls(): List<String> = recorded.events.filter { it.startsWith("call") }

  /** The quiet period, plus the frames the driver then uses. */
  private fun KindRig.quiet(millis: Long = 301, frames: Int = 6) {
    h.advance(millis)
    h.settle(frames)
  }

  @Test
  fun nothingStartsUntilTheScreenIsReadyAndAQuietPeriodHasPassed() = runTest {
    var data by mutableStateOf(false)
    val r = rig(KeliverNavIdle(ready = { data }))
    try {
      r.quiet(10_000)
      assertEquals(emptyList(), r.calls(), "no data yet: closed however long we wait")
      assertFalse(r.h.framesAsked, "closed: no frame is asked for")
      data = true // the first screen has its data: that is a change, so the quiet period starts now
      r.h.advance(0)
      r.h.settle(3)
      r.h.advance(299)
      r.h.settle(3)
      assertEquals(emptyList(), r.calls(), "299 ms after the data: still quiet-period")
      r.quiet(2)
      assertEquals(listOf("call profile 0 0", "call profile 1 0"), r.calls())
    } finally {
      r.close()
    }
  }

  @Test
  fun aClosedGateAsksForNoFramesAndNoCallStartsAfterATouchDownHoweverLongTheFingerStays() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      idle.userInputActive(true) // the entry waits with both calls left
      r.quiet(60_000)
      r.quiet(60_000)
      assertEquals(emptyList(), r.calls(), "two minutes with the finger down: not one call")
      assertEquals(2, r.nav.pendingCalls)
      assertFalse(r.h.framesAsked, "the closed gate polls nothing")
      idle.userInputActive(false)
      r.quiet()
      assertEquals(2, r.calls().size)
      r.nav.discard(r.kind) // a dropped kind waits for the next quiet period too
      idle.userInputActive(true)
      r.quiet(60_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "not even prepared again while the finger is down")
      assertEquals(2, r.calls().size)
      assertFalse(r.h.framesAsked)
    } finally {
      r.close()
    }
  }

  @Test
  fun aTouchDownInTheMiddleKeepsTheCallsDoneAndContinuesAfterTheQuietPeriod() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      r.h.advance(301)
      r.h.frame() // C0
      assertEquals(listOf("call profile 0 0"), r.calls())
      idle.userInputActive(true)
      r.quiet(5_000)
      assertEquals(1, r.calls().size, "the finger is down: C1 waits")
      idle.userInputActive(false)
      r.quiet(299)
      assertEquals(1, r.calls().size, "finger up, but the quiet period has not passed (not opened at the finger-up)")
      r.quiet(2)
      assertEquals(listOf("call profile 0 0", "call profile 1 0"), r.calls(), "continued, not restarted")
      assertEquals(0, r.nav.pendingCalls)
      assertEquals(emptyList(), r.recorded.events.filter { it.startsWith("dropped") })
    } finally {
      r.close()
    }
  }

  @Test
  fun aFlingKeepsItClosed() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      idle.userInputActive(true) // touch-down
      r.h.advance(100)
      idle.userInputActive(true) // the finger lifts into a fling: the host still says active
      r.quiet(4_000)
      assertEquals(emptyList(), r.calls(), "the fling runs: closed")
      idle.userInputActive(false) // the fling ended
      r.quiet(200)
      assertEquals(emptyList(), r.calls(), "the quiet period starts at the end of the fling")
      r.quiet(101)
      assertEquals(2, r.calls().size)
    } finally {
      r.close()
    }
  }

  @Test
  fun aGuestChangeRestartsTheQuietPeriod() = runTest {
    var scrolled by mutableStateOf(0)
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      r.h.advance(250)
      scrolled++ // any state write the guest applies (an animation frame, a data batch) that is not the preparation's own
      Snapshot.sendApplyNotifications()
      r.h.advance(250)
      r.h.settle(3)
      assertEquals(emptyList(), r.calls(), "250 + 250 ms, but the write at 250 restarted the period")
      r.quiet(60)
      assertEquals(2, r.calls().size)
    } finally {
      r.close()
    }
  }

  @Test
  fun aTapDuringAPreparationComposesInlineAndTheKindIsPreparedAgainOnce() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      r.h.advance(301)
      r.h.frame() // C0
      idle.userInputActive(true)
      r.nav.navigate(KRoute.Profile(7)) // the tap: the half-prepared entry is dropped, the route composes here and now
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S1][epoch(1)[profile:7]]]]", r.dump, "inline")
      assertEquals(listOf("dropped profile Tap 1"), r.recorded.events.filter { it.startsWith("dropped") })
      idle.userInputActive(false)
      r.quiet(5_000, 3)
      assertEquals(0, r.nav.kindController.repreparationsOf(r.kind), "the list is covered: nothing is prepared behind the detail")
      r.nav.pop()
      r.h.settle(3) // the pop's own frames: guest changes, which restart the quiet period
      r.quiet(299, 0)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "after the pop, not before the quiet period")
      r.quiet(2)
      assertEquals(0, r.nav.pendingCalls)
      assertEquals(1, r.nav.kindController.prepared.size, "prepared again")
      r.quiet(10_000)
      assertEquals(listOf("again profile 1"), r.recorded.events.filter { it.startsWith("again") }, "once")
    } finally {
      r.close()
    }
  }

  @Test
  fun aKindThatLeaksAtEveryParkIsPreparedAgainOnlyUpToTheBound() = runTest {
    val idle = KeliverNavIdle(ready = { true }, maxReprepares = 2)
    val r = rig(
      idle,
      content = { route ->
        Leaf("profile:${route?.id}")
        val scope = rememberCoroutineScope()
        LaunchedEffect(route) {
          if (route != null) scope.launch(start = CoroutineStart.UNDISPATCHED) { awaitCancellation() } // outlives the visit
        }
      },
    )
    try {
      fun visit() {
        r.quiet()
        r.nav.navigate(KRoute.Profile(7))
        r.h.settle()
        r.nav.pop()
        r.h.settle()
      }
      visit() // the first preparation, then a leaked park
      assertEquals(1, r.nav.kindController.leakedParks)
      visit() // prepared again (1)
      visit() // prepared again (2)
      assertEquals(3, r.nav.kindController.leakedParks)
      r.quiet(60_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "the bound is used up: the kind opens inline from now on")
      assertEquals(2, r.nav.kindController.repreparationsOf(r.kind))
      assertEquals(
        listOf("again profile 1", "again profile 2", "stopped profile 2"),
        r.recorded.events.filter { it.startsWith("again") || it.startsWith("stopped") },
      )
    } finally {
      r.close()
    }
  }

  @Test
  fun aParkThatPassesItsCheckStartsTheBoundOver() = runTest {
    val idle = KeliverNavIdle(ready = { true }, maxReprepares = 1)
    val r = rig(idle)
    try {
      repeat(3) {
        r.quiet()
        r.nav.discard(r.kind) // dropped (counts)
        r.quiet()
        r.nav.navigate(KRoute.Profile(7))
        r.h.settle()
        r.nav.pop() // a clean park: the count starts over
        r.h.settle()
      }
      assertEquals(0, r.nav.kindController.repreparationsOf(r.kind))
      assertTrue(r.recorded.events.none { it.startsWith("stopped") }, "${r.recorded.events}")
    } finally {
      r.close()
    }
  }

  @Test
  fun aTooSlowKindIsNotPreparedAgain() = runTest {
    val slowOnce = object : TimeSource {
      var marks = 0
      override fun markNow(): TimeMark {
        val millis = if (marks++ == 0) 250L else 0L
        return object : TimeMark {
          override fun elapsedNow() = millis.milliseconds
        }
      }
    }
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      r.nav.kindController.timeSource = slowOnce
      r.quiet()
      assertTrue(r.kind in r.nav.kindController.tooSlow)
      r.quiet(60_000)
      assertTrue(r.nav.kindController.prepared.isEmpty())
      assertEquals(0, r.nav.kindController.repreparationsOf(r.kind))
    } finally {
      r.close()
    }
  }

  @Test
  fun memoryPressureDropsEverythingAndNothingIsPreparedUntilTheAppIsBackInFront() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size)
      idle.memoryPressure()
      r.h.settle(2)
      assertEquals(listOf("dropped profile MemoryPressure 2"), r.recorded.events.filter { it.startsWith("dropped") })
      r.quiet(60_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "memory is low: held")
      idle.appInFront(false)
      idle.appInFront(true)
      r.quiet(299, 2)
      assertTrue(r.nav.kindController.prepared.isEmpty())
      r.quiet(2)
      assertEquals(1, r.nav.kindController.prepared.size, "prepared again, after a quiet period in front")
      assertEquals(1, r.nav.kindController.repreparationsOf(r.kind))
    } finally {
      r.close()
    }
  }

  @Test
  fun theBackgroundDropsEverythingAndBackInFrontPreparesAgainAfterAQuietPeriod() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      r.quiet()
      idle.appInFront(false)
      r.h.settle(2)
      assertEquals(listOf("dropped profile Background 2"), r.recorded.events.filter { it.startsWith("dropped") })
      r.quiet(120_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "in the background: nothing is prepared")
      assertEquals(2, r.calls().size, "and no call ran")
      idle.appInFront(true)
      r.quiet(299, 2)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "in front, not yet quiet")
      r.quiet(2)
      assertEquals(0, r.nav.pendingCalls)
      assertEquals(1, r.nav.kindController.prepared.size)
      assertEquals(4, r.calls().size)
    } finally {
      r.close()
    }
  }

  @Test
  fun kindsArePreparedInTheOrderTheirPrepareWasComposedAndAtMostTwoAtOnce() = runTest {
    val orders = KeliverNavKind.simple<KRoute, KRoute.Order>("order", { it as? KRoute.Order }) { Leaf("order") }
    val third = KeliverNavKind.simple<KRoute, KRoute.Plain>("third", { it as? KRoute.Plain }) { Leaf("third") }
    val r = rig(KeliverNavIdle(ready = { true }), extraKinds = listOf(orders, third))
    try {
      r.quiet(301, 12)
      assertEquals(
        listOf("call profile 0 0", "call profile 1 0", "call order 0 0", "call order 1 0"),
        r.calls(),
        "the first composed first, its calls before the next kind's",
      )
      assertEquals(listOf("profile", "order"), r.nav.kindController.prepared.map { it.kind.id }, "the third waits: two at most")
      r.quiet(60_000)
      assertEquals(2, r.nav.kindController.prepared.size)
      r.nav.discard(orders) // a place frees up: the kind that is wanted first and has no entry, then the third
      r.quiet(301, 12)
      assertEquals(listOf("profile", "order"), r.nav.kindController.prepared.map { it.kind.id })
      r.nav.discard(r.kind)
      r.nav.discard(orders)
      r.quiet(301, 12)
      assertEquals(listOf("profile", "order"), r.nav.kindController.prepared.map { it.kind.id }, "the composed order again")
    } finally {
      r.close()
    }
  }

  @Test
  fun withoutTheIdleGateADroppedKindStaysUnpreparedAsBefore() = runTest {
    val r = KindRig(this, prepareInHome = true, content = { Leaf("profile") })
    try {
      r.h.settle(4)
      assertEquals(0, r.nav.pendingCalls, "the default gate prepares at once")
      r.nav.discard(r.kind)
      r.h.advance(60_000)
      r.h.settle(6)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "not prepared again: that is the idle policy's")
    } finally {
      r.close()
    }
  }
}
