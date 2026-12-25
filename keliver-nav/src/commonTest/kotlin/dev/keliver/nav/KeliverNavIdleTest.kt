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
@OptIn(ExperimentalKeliverNavApi::class)
class KeliverNavIdleTest {
  /** The test scheduler's virtual clock as a time source: the gate's timer measures with it, never the real one. */
  private fun TestScope.virtualClock(): TimeSource = object : TimeSource {
    override fun markNow(): TimeMark {
      val start = testScheduler.currentTime
      return object : TimeMark {
        override fun elapsedNow() = (testScheduler.currentTime - start).milliseconds
      }
    }
  }

  private fun TestScope.rig(
    idle: KeliverNavIdle,
    extraKinds: List<KeliverNavKind<KRoute, *>> = emptyList(),
    plain: @Composable () -> Unit = { Leaf("other") },
    isolated: Boolean = false,
    content: @Composable (KRoute.Profile?) -> Unit = { route -> Leaf("profile:${route?.id}") },
  ): KindRig {
    idle.timeSource = virtualClock()
    val r = KindRig(this, extraKinds = extraKinds, isolated = isolated, prepareInHome = true, plain = plain, content = content)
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
      repeat(12) {
        r.quiet(10_000)
        idle.userInputActive(true) // the host's heartbeat, every 10 s while a touch goes on
      }
      assertEquals(emptyList(), r.calls(), "two minutes with the finger down: not one call")
      assertEquals(2, r.nav.pendingCalls)
      assertFalse(r.h.framesAsked, "the closed gate polls nothing")
      idle.userInputActive(false)
      r.quiet()
      assertEquals(2, r.calls().size)
      r.nav.discard(r.kind) // a dropped kind waits for the next quiet period too
      idle.userInputActive(true)
      repeat(6) {
        r.quiet(10_000)
        idle.userInputActive(true)
      }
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
  fun anInlineOpenAfterAQuickTapDroppedTheEntryIsPreparedAgainAtTheNextQuietPeriod() = runTest {
    // The only drop a tap right after a back can still cause: the park it composes finds a coroutine of the visit alive.
    val r = rig(
      KeliverNavIdle(ready = { true }),
      content = { route ->
        Leaf("profile:${route?.id}")
        val scope = rememberCoroutineScope()
        LaunchedEffect(route) {
          if (route?.id == 7) scope.launch(start = CoroutineStart.UNDISPATCHED) { awaitCancellation() } // outlives item 7's visit
        }
      },
    )
    try {
      r.quiet()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      r.h.frame() // the back's frame: the content has not been told
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(listOf("dropped profile LeakedPark 2"), r.recorded.events.filter { it.startsWith("dropped") })
      assertTrue(r.dump.endsWith("entry[S1][epoch(1)[profile:8]]]]"), "inline: ${r.dump}")
      r.nav.pop()
      r.h.settle(3)
      r.quiet(299, 0)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "not before the quiet period")
      r.quiet(2)
      assertEquals(0, r.nav.pendingCalls)
      val again = r.nav.kindController.prepared.single().nav.id
      r.nav.navigate(KRoute.Profile(9))
      r.h.settle()
      assertEquals(again, r.nav.entries.last().id, "the next tap binds what was prepared again")
      assertEquals(listOf("again profile 1"), r.recorded.events.filter { it.startsWith("again") })
    } finally {
      r.close()
    }
  }

  @Test
  fun quickTapsNeverUseUpTheTapsTheIdlePolicyAllows() = runTest {
    // A person who browses quickly: no tap drops the entry, so none is counted against the kind and nothing is prepared again.
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      r.quiet()
      val key = r.nav.kindController.prepared.single().nav.id
      for (id in 1..idle.maxTapReprepares + 2) {
        r.nav.navigate(KRoute.Profile(id))
        r.h.settle(4)
        r.nav.pop()
        r.h.frame()
      }
      r.quiet(60_000)
      assertEquals(key, r.nav.kindController.prepared.single().nav.id, "the entry of the first preparation, still")
      assertEquals(
        emptyList(),
        r.recorded.events.filter { it.startsWith("dropped") || it.startsWith("again") || it.startsWith("stopped") },
      )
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
    var leak = true
    val r = rig(
      idle,
      content = { route ->
        Leaf("profile:${route?.id}")
        val scope = rememberCoroutineScope()
        LaunchedEffect(route) {
          if (route != null && leak) scope.launch(start = CoroutineStart.UNDISPATCHED) { awaitCancellation() }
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
      // One leaked park in a row is allowed (the bound is 1), then a clean park starts the count over: three rounds in all.
      repeat(3) {
        leak = true
        visit() // leaks: prepared again
        leak = false
        visit() // the entry prepared again parks clean: the bound starts over
      }
      assertEquals(3, r.nav.kindController.leakedParks)
      assertTrue(r.recorded.events.none { it.startsWith("stopped") }, "${r.recorded.events}")
    } finally {
      r.close()
    }
  }

  @Test
  fun aTooSlowKindIsNotPreparedAgain() = runTest {
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      r.nav.kindController.timeSource = ScriptedTime(250, 250) // two preparations in a row with a slow call
      r.quiet() // slow: dropped; the drop closes the gate, so nothing is prepared before the NEXT quiet period
      assertTrue(r.nav.kindController.prepared.isEmpty())
      assertFalse(r.kind in r.nav.kindController.tooSlow)
      r.quiet(299, 2)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "299 ms after the slow call: not prepared again")
      assertEquals(1, r.calls().size, "no second call yet")
      r.quiet(2) // the quiet period has passed: prepared again, slow again: marked
      assertTrue(r.kind in r.nav.kindController.tooSlow)
      assertEquals(1, r.recorded.events.count { it == "marked profile" }, "${r.recorded.events}")
      r.quiet(60_000)
      assertTrue(r.nav.kindController.prepared.isEmpty())
      assertEquals(1, r.nav.kindController.repreparationsOf(r.kind), "prepared again once, after the first slow one")
    } finally {
      r.close()
    }
  }

  @Test
  fun aReturnToTheFrontForgetsTheTooSlowMarkAndItsStrikes() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      r.nav.kindController.timeSource = ScriptedTime(250, 250, 250) // two that mark it, then one after the return
      r.quiet()
      r.quiet()
      assertTrue(r.kind in r.nav.kindController.tooSlow)
      idle.appInFront(false)
      idle.appInFront(true)
      r.quiet() // nothing else changed: the driver wakes because the mark went
      assertFalse(r.kind in r.nav.kindController.tooSlow, "one strike after the return, not the third in a row")
      assertEquals(3, r.calls().size, "prepared again, and the slow call dropped it: ${r.recorded.events}")
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size, "and again, to the end")
      assertEquals(0, r.nav.pendingCalls)
    } finally {
      r.close()
    }
  }

  @Test
  fun oneSlowMomentUnderTheIdleGateIsPreparedAgainAndKeptWhenItIsFast() = runTest {
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      r.nav.kindController.timeSource = ScriptedTime(250) // the first call of the guest only
      r.quiet()
      assertTrue(r.recorded.events.contains("dropped profile TooSlow 1"), "slow C0: the unfinished entry was dropped: ${r.recorded.events}")
      assertEquals(0, r.nav.kindController.repreparationsOf(r.kind), "not at once: the drop closed the quiet period")
      assertTrue(r.nav.kindController.prepared.isEmpty())
      r.quiet(299, 2)
      assertTrue(r.nav.kindController.prepared.isEmpty())
      r.quiet(2)
      assertEquals(1, r.nav.kindController.repreparationsOf(r.kind))
      assertFalse(r.kind in r.nav.kindController.tooSlow)
      assertEquals(1, r.nav.kindController.prepared.size, "prepared again by the idle policy, at the next quiet period")
      assertEquals(0, r.nav.pendingCalls)
      assertTrue(r.recorded.events.none { it.startsWith("marked") }, "${r.recorded.events}")
    } finally {
      r.close()
    }
  }

  @Test
  fun memoryPressureDropsEverythingAndHoldsForTheHoldOrUntilTheNextReturnToTheFront() = runTest {
    val idle = KeliverNavIdle(ready = { true }, memoryHoldMillis = 60_000)
    val r = rig(idle)
    try {
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size)
      idle.memoryPressure()
      r.h.settle(2)
      assertEquals(listOf("dropped profile MemoryPressure 2"), r.recorded.events.filter { it.startsWith("dropped") })
      r.quiet(59_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "memory is low: held for the hold")
      idle.memoryPressure() // a new warning restarts the hold
      r.quiet(59_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "restarted: 118 s after the first warning, still held")
      r.quiet(1_000) // 60 s after the second warning: the hold is over; the quiet period starts now
      assertTrue(r.nav.kindController.prepared.isEmpty())
      r.quiet(301)
      assertEquals(1, r.nav.kindController.prepared.size, "prepared again: the hold ended by itself, then a quiet period")
      assertEquals(1, r.nav.kindController.repreparationsOf(r.kind))
    } finally {
      r.close()
    }
  }

  @Test
  fun theNextReturnToTheFrontEndsTheHoldEarly() = runTest {
    val idle = KeliverNavIdle(ready = { true }, memoryHoldMillis = 60_000)
    val r = rig(idle)
    try {
      r.quiet()
      idle.memoryPressure()
      r.quiet(5_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "5 s into the hold")
      idle.appInFront(false)
      idle.appInFront(true) // the return to the front, 5 s into a 60 s hold
      r.quiet(299, 2)
      assertTrue(r.nav.kindController.prepared.isEmpty())
      r.quiet(2)
      assertEquals(1, r.nav.kindController.prepared.size, "prepared again after a quiet period, with 55 s of hold left")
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
      r.nav.discardAll(KeliverNavDiscardReason.Background) // both places free up: the composed order decides, not the third
      r.quiet(301, 12)
      assertEquals(listOf("profile", "order"), r.nav.kindController.prepared.map { it.kind.id }, "the composed order again")
    } finally {
      r.close()
    }
  }

  // --- The bound counts leaked parks only; taps have a cap of their own ---

  @Test
  fun tripsToTheBackgroundNeverCountAgainstTheBound() = runTest {
    val idle = KeliverNavIdle(ready = { true }, maxReprepares = 1)
    val r = rig(idle)
    try {
      repeat(5) {
        r.quiet()
        assertEquals(1, r.nav.kindController.prepared.size, "prepared again after trip $it")
        idle.appInFront(false)
        r.h.settle(2)
        assertTrue(r.nav.kindController.prepared.isEmpty())
        idle.appInFront(true)
      }
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size, "five trips later the kind is still on")
      assertTrue(r.recorded.events.none { it.startsWith("stopped") }, "${r.recorded.events}")
    } finally {
      r.close()
    }
  }

  @Test
  fun tapDropsHaveACapOfTheirOwnAndASuccessfulBindStartsItOver() = runTest {
    val idle = KeliverNavIdle(ready = { true }, maxTapReprepares = 2)
    val r = rig(idle)
    try {
      fun halfPreparedThenTap() {
        r.h.advance(301)
        r.h.frame() // C0 only
        r.nav.navigate(KRoute.Profile(7)) // the tap drops the half-prepared entry
        r.h.settle()
      }
      halfPreparedThenTap() // tap drop 1
      r.nav.pop()
      r.h.settle(3)
      r.quiet() // prepared again, whole
      assertEquals(0, r.nav.pendingCalls)
      r.nav.navigate(KRoute.Profile(7)) // a successful bind: the taps start over
      r.h.settle()
      r.nav.pop() // parked, clean
      r.h.settle()
      idle.appInFront(false) // dropped for the background
      r.h.settle(2)
      idle.appInFront(true)
      halfPreparedThenTap() // tap drop 1 again, not 2
      r.nav.pop()
      r.h.settle(3)
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size, "the bind started the count over: prepared again")
      // Two taps in a row with no bind between: the cap (2) is used up.
      r.nav.discardAll(KeliverNavDiscardReason.Background)
      r.h.settle(2)
      halfPreparedThenTap() // 2
      r.nav.pop()
      r.h.settle(3)
      r.quiet(10_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "second tap in a row: the kind opens inline from now on")
      assertEquals(1, r.recorded.events.count { it.startsWith("stopped") }, "${r.recorded.events}")
    } finally {
      r.close()
    }
  }

  // --- The cap on the wait ---

  @Test
  fun aGuestThatWritesStateEveryFrameOpensTheGateAtTheCap() = runTest {
    var tick by mutableStateOf(0)
    val r = rig(KeliverNavIdle(ready = { true }, maxWaitMillis = 1_000))
    try {
      repeat(56) {
        // 896 ms of a write per frame
        tick++
        r.h.advance(16)
        r.h.frame()
      }
      assertEquals(emptyList(), r.calls(), "896 ms in: the quiet period never came, the cap has not")
      repeat(14) {
        // up to 1120 ms
        tick++
        r.h.advance(16)
        r.h.frame()
      }
      assertEquals(2, r.calls().size, "the cap opened it at 1000 ms, and later writes did not close it again")
    } finally {
      r.close()
    }
  }

  @Test
  fun aGuestThatWritesEvery200MillisOpensAtTheCap() = runTest {
    var tick by mutableStateOf(0)
    val r = rig(KeliverNavIdle(ready = { true }, maxWaitMillis = 1_000))
    try {
      repeat(4) {
        // 800 ms
        tick++
        r.h.advance(200)
        r.h.settle(1)
      }
      assertEquals(emptyList(), r.calls())
      repeat(2) {
        tick++
        r.h.advance(200)
        r.h.settle(2)
      }
      assertEquals(2, r.calls().size, "1200 ms: the 300 ms quiet period never passed, the cap did")
    } finally {
      r.close()
    }
  }

  @Test
  fun aFingerHeldDownForTwoMinutesNeverOpensIt() = runTest {
    var tick by mutableStateOf(0)
    val idle = KeliverNavIdle(ready = { true }, maxWaitMillis = 1_000)
    val r = rig(idle)
    try {
      idle.userInputActive(true)
      repeat(120) {
        // a write per second for two minutes
        tick++
        r.h.advance(1_000)
        r.h.settle(1)
        if (it % 10 == 9) idle.userInputActive(true) // the host's heartbeat
      }
      assertEquals(emptyList(), r.calls(), "input holds it for as long as it lasts, the cap does not apply")
      idle.userInputActive(false)
      r.quiet()
      assertEquals(2, r.calls().size)
    } finally {
      r.close()
    }
  }

  @Test
  fun theCapIsCountedFromReadyIfLater() = runTest {
    var data by mutableStateOf(false)
    val r = rig(KeliverNavIdle(ready = { data }, maxWaitMillis = 1_000))
    try {
      r.quiet(5_000) // long past the cap since the start
      assertEquals(emptyList(), r.calls())
      data = true // ready: a change, and the cap is counted from here
      r.h.advance(0)
      r.h.settle(2)
      r.quiet(299, 2)
      assertEquals(emptyList(), r.calls(), "ready now: a quiet period, not an open gate")
      r.quiet(2)
      assertEquals(2, r.calls().size)
    } finally {
      r.close()
    }
  }

  @Test
  fun oneTimerMeasuresTheTimeSinceTheLastChangeNotOnePerApply() = runTest {
    var tick by mutableStateOf(0)
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      r.quiet()
      val before = idle.timersStarted
      repeat(100) {
        tick++
        Snapshot.sendApplyNotifications()
        r.h.advance(2)
      }
      assertEquals(1, idle.timersStarted - before, "100 applies, one timer")
    } finally {
      r.close()
    }
  }

  // --- One gate, several controllers ---

  @Test
  fun oneGateSharedByTwoHostsDropsInBothAndOpensForTheOneThatStays() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val one = rig(idle)
    val two = rig(idle)
    try {
      fun settle(frames: Int = 6) {
        one.h.settle(frames)
        two.h.settle(frames)
      }
      one.h.advance(301)
      settle()
      assertEquals(1, one.nav.kindController.prepared.size)
      assertEquals(1, two.nav.kindController.prepared.size)
      idle.memoryPressure()
      settle(2)
      assertTrue(one.nav.kindController.prepared.isEmpty() && two.nav.kindController.prepared.isEmpty(), "both dropped, not only the last")
      assertEquals(2, idle.hostCount)
      one.hostShown = false // the first host leaves
      settle()
      assertEquals(1, idle.hostCount)
      assertTrue(idle.observerRegistered)
      idle.appInFront(false)
      idle.appInFront(true)
      one.h.advance(301)
      settle()
      assertEquals(1, two.nav.kindController.prepared.size, "the host that stays still gets its gate opened")
      two.hostShown = false
      settle()
      assertEquals(0, idle.hostCount)
      assertFalse(idle.observerRegistered, "the last host left: no apply observer")
      assertFalse(idle.timerRunning, "and no timer")
    } finally {
      one.close()
      two.close()
    }
  }

  @Test
  fun twoHostsWithAGateEachDoNotTouchEachOther() = runTest {
    val a = KeliverNavIdle(ready = { true })
    val b = KeliverNavIdle(ready = { true })
    val one = rig(a)
    val two = rig(b)
    try {
      one.h.advance(301)
      one.h.settle(6)
      two.h.settle(6)
      a.memoryPressure()
      one.h.settle(2)
      two.h.settle(2)
      assertTrue(one.nav.kindController.prepared.isEmpty())
      assertEquals(1, two.nav.kindController.prepared.size, "the other gate's controller is not dropped")
      one.hostShown = false
      one.h.settle(3)
      assertEquals(0, a.hostCount)
      assertFalse(a.observerRegistered)
      assertEquals(1, b.hostCount)
      assertTrue(b.observerRegistered)
    } finally {
      one.close()
      two.close()
    }
  }

  @Test
  fun aControllerRecreatedOnACodeSwapTakesTheGateOverWithoutTheOldOneLingering() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val old = rig(idle)
    val fresh: KindRig
    try {
      old.h.advance(301)
      old.h.settle(6)
      old.hostShown = false // the swap: the old host and controller are gone
      old.h.settle(3)
      assertEquals(0, idle.hostCount)
      fresh = rig(idle) // a new controller, the same gate
    } catch (e: Throwable) {
      old.close()
      throw e
    }
    try {
      fresh.h.advance(301)
      fresh.h.settle(6)
      assertEquals(1, idle.hostCount)
      idle.memoryPressure()
      fresh.h.settle(2)
      assertTrue(fresh.nav.kindController.prepared.isEmpty())
      assertEquals(listOf("dropped profile MemoryPressure 2"), fresh.recorded.events.filter { it.startsWith("dropped") })
      assertEquals(emptyList(), old.recorded.events.filter { it.contains("MemoryPressure") }, "the old controller is not reached")
    } finally {
      old.close()
      fresh.close()
    }
  }

  @Test
  fun replacingAControllersGateDetachesTheOldOne() = runTest {
    val first = KeliverNavIdle(ready = { true })
    val second = KeliverNavIdle(ready = { true })
    val r = rig(first)
    try {
      r.h.advance(301)
      r.h.settle(6)
      assertEquals(1, first.hostCount)
      r.nav.preparationGate = second
      r.h.settle(3)
      assertEquals(0, first.hostCount)
      assertFalse(first.observerRegistered)
      assertEquals(1, second.hostCount)
      assertEquals(1, r.nav.kindController.prepared.size)
      first.memoryPressure() // the old gate can no longer discard this controller's kinds
      r.h.settle(2)
      assertEquals(1, r.nav.kindController.prepared.size)
    } finally {
      r.close()
    }
  }

  @Test
  fun aGateInstalledAfterAPreparationBeganTakesOverTheRest() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    idle.timeSource = virtualClock()
    val r = KindRig(this, prepareInHome = true, content = { Leaf("profile") })
    try {
      r.h.frame() // the default gate: C0 runs at once
      assertEquals(listOf("call profile 0 0"), r.calls())
      r.nav.preparationGate = idle // installed mid-preparation: C1 now waits for a quiet period
      r.h.settle(6)
      assertEquals(1, r.calls().size)
      r.quiet(299, 3)
      assertEquals(1, r.calls().size)
      r.quiet(2)
      assertEquals(2, r.calls().size)
      assertEquals(0, r.nav.pendingCalls)
    } finally {
      r.close()
    }
  }

  // --- The two-call preparation, under both dispatchers the harness has ---

  private fun twoCallPreparationFinishesOneQuietPeriodPlusTwoFramesLater(isolated: Boolean) = runTest {
    val r = rig(KeliverNavIdle(ready = { true }), isolated = isolated)
    try {
      r.h.advance(300) // the quiet period
      assertEquals(emptyList(), r.calls(), "before the frames")
      r.h.frame() // C0
      assertEquals(listOf("call profile 0 0"), r.calls())
      r.h.frame() // C1
      assertEquals(listOf("call profile 0 0", "call profile 1 0"), r.calls())
      assertEquals(0, r.nav.pendingCalls, "one quiet period plus two frames")
    } finally {
      r.close()
    }
  }

  @Test
  fun aTwoCallPreparationFinishesOneQuietPeriodPlusTwoFramesLater() = twoCallPreparationFinishesOneQuietPeriodPlusTwoFramesLater(false)

  @Test
  fun aTwoCallPreparationFinishesOneQuietPeriodPlusTwoFramesLaterUnderAnIsolatedRecomposer() =
    twoCallPreparationFinishesOneQuietPeriodPlusTwoFramesLater(true)

  // --- Which screen asked ---

  @Test
  fun aReadyThatAnswersFalseWithoutReadingStateRaisesTheDebugError() = runTest {
    var plain = false // a plain var: nothing can wake the gate when it turns true
    val r = rig(KeliverNavIdle(ready = { plain }))
    try {
      r.quiet(5_000)
      assertEquals(1, r.nav.kindController.debugErrors.count { "snapshot state" in it }, "${r.nav.kindController.debugErrors}")
    } finally {
      r.close()
    }
  }

  @Test
  fun aReadyThatReadsSnapshotStateRaisesNoError() = runTest {
    val data = mutableStateOf(false)
    val r = rig(KeliverNavIdle(ready = { data.value }))
    try {
      r.quiet(5_000)
      assertEquals(emptyList(), r.nav.kindController.debugErrors)
    } finally {
      r.close()
    }
  }

  @Test
  fun theAppsOwnDiscardIsNotUndoneUntilTheScreenIsEnteredAgain() = runTest {
    val r = rig(KeliverNavIdle(ready = { true }))
    try {
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size)
      r.nav.discard(r.kind)
      r.quiet(60_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "discarded by the app: stays dropped while the screen stays")
      // Entering the screen again composes a new KeliverNavPrepare, which asks for the kind again: push enough screens for
      // Home to leave the retention window (depth 2), then come back.
      repeat(3) {
        r.nav.navigate(KRoute.Plain)
        r.h.settle(3)
      }
      repeat(3) {
        r.nav.pop()
        r.h.settle(3)
      }
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size, "the screen was entered again")
    } finally {
      r.close()
    }
  }

  @Test
  fun aKindIsNotPreparedAgainWhileItsOwnDetailIsOnTheStackWithNoOwner() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    idle.timeSource = virtualClock()
    val r = KindRig(this, content = { Leaf("profile") }) // KeliverNavPrepare outside any entry
    r.nav.preparationGate = idle
    try {
      r.prepare()
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size)
      r.nav.navigate(KRoute.Profile(7)) // bound
      r.h.settle(3)
      idle.appInFront(false)
      idle.appInFront(true)
      r.quiet(5_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "its own detail is on screen: nothing is prepared behind it")
      r.nav.pop() // parked, not disposed
      r.h.settle(3)
      assertEquals(1, r.nav.kindController.prepared.size)
      assertEquals(1, r.recorded.events.count { it.startsWith("parked") })
    } finally {
      r.close()
    }
  }

  @Test
  fun aListRetainedUnderADetailDoesNotPrepareUntilItIsVisibleAgain() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(idle)
    try {
      r.quiet()
      r.nav.navigate(KRoute.Plain) // Home stays retained and hidden
      r.h.settle(3)
      idle.appInFront(false)
      r.h.settle(2)
      idle.appInFront(true)
      r.quiet(10_000)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "the list is not on screen")
      r.nav.pop()
      r.h.settle(3)
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size, "visible again")
    } finally {
      r.close()
    }
  }

  @Test
  fun aKindPreparedFromTwoScreensIsPreparedWhileEitherIsVisible() = runTest {
    val idle = KeliverNavIdle(ready = { true })
    lateinit var holder: KindRig
    val r = rig(idle, plain = { KeliverNavPrepare(holder.nav, holder.kind) })
    holder = r
    try {
      r.nav.navigate(KRoute.Plain) // Home (hidden) and Plain (visible) both ask for the kind
      r.h.settle(3)
      idle.appInFront(false)
      r.h.settle(2)
      idle.appInFront(true)
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size, "Plain asks for it and is visible")
      r.nav.navigate(KRoute.Profile(3)) // bound: the kind is on the stack, both screens are covered
      r.h.settle(3)
      idle.appInFront(false)
      r.h.settle(2)
      idle.appInFront(true)
      r.quiet(10_000)
      assertTrue(r.nav.kindController.prepared.isEmpty())
    } finally {
      r.close()
    }
  }

  @Test
  fun aNestedHostsScreenPreparesAgainBecauseItsOwnEntryIsVisible() = runTest {
    val inner = KeliverNavController<KRoute>(KRoute.Home)
    lateinit var outer: KindRig
    val idle = KeliverNavIdle(ready = { true })
    val r = rig(
      idle,
      plain = {
        KeliverNavHost(inner, KeliverNavRetention(KFrame, 2), { KeliverNavEntryRetention.Retain }) {
          KeliverNavPrepare(outer.nav, outer.kind)
        }
      },
    )
    outer = r
    try {
      r.nav.navigate(KRoute.Plain) // the inner host is on screen; its entry is not the outer stack's top
      r.h.settle(3)
      idle.appInFront(false)
      r.h.settle(2)
      idle.appInFront(true)
      r.quiet()
      assertEquals(1, r.nav.kindController.prepared.size, "prepared again from inside the nested host")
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
