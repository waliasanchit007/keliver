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
import androidx.compose.runtime.setValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** What the controller reported, one line per event: tests assert these and never a wall time. */
@OptIn(ExperimentalKeliverNavApi::class)
internal class RecordingListener : KeliverNavListener {
  val events = mutableListOf<String>()

  override fun prepareCall(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long) {
    events += "call ${kind.id} $callIndex $millis"
  }

  override fun preparedDropped(kind: KeliverNavKind<*, *>, reason: KeliverNavDropReason, callIndex: Int) {
    events += "dropped ${kind.id} $reason $callIndex"
  }

  override fun prepareTooSlow(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long, marked: Boolean) {
    events += "tooSlow ${kind.id} $callIndex $millis"
    if (marked) events += "marked ${kind.id}"
  }

  override fun parked(kind: KeliverNavKind<*, *>) {
    events += "parked ${kind.id}"
  }

  override fun disposed(kind: KeliverNavKind<*, *>, leaked: Boolean) {
    events += "disposed ${kind.id} $leaked"
  }

  override fun preparedAgain(kind: KeliverNavKind<*, *>, count: Int) {
    events += "again ${kind.id} $count"
  }

  override fun reprepareStopped(kind: KeliverNavKind<*, *>, count: Int) {
    events += "stopped ${kind.id} $count"
  }
}

/**
 * A call clock that says how long each call took, in the order the calls run (one `markNow` per call); after the list every
 * call takes 0 ms. Nothing here reads a real clock.
 */
internal class ScriptedTime(vararg millis: Long) : TimeSource {
  private val script = millis.toList()
  var marks = 0
    private set

  override fun markNow(): TimeMark {
    val took = script.getOrElse(marks++) { 0L }
    return object : TimeMark {
      override fun elapsedNow() = took.milliseconds
    }
  }
}

/** A clock the test moves by hand. */
internal class FakeTime : TimeSource {
  var nanos = 0L

  fun advance(millis: Long) {
    nanos += millis * 1_000_000L
  }

  override fun markNow(): TimeMark {
    val start = nanos
    return object : TimeMark {
      override fun elapsedNow() = ((nanos - start) / 1_000_000L).milliseconds
    }
  }
}

/** A gate that records every ask, may be closed by state, and checks that it is never asked during a call. */
@OptIn(ExperimentalKeliverNavApi::class)
internal class ScriptedGate(private val rig: () -> KindRig) : KeliverNavPreparationGate {
  /** Snapshot state: writing it is what wakes the driver. */
  var open by mutableStateOf(true)
  var openUntilIndex by mutableStateOf(Int.MAX_VALUE)
  val asks = mutableListOf<String>()
  var askedDuringACall = false

  override fun maySpendCall(kind: KeliverNavKind<*, *>, callIndex: Int): Boolean {
    asks += "${kind.id}:$callIndex"
    if (rig().nav.kindController.callRunning) askedDuringACall = true
    return open && callIndex < openUntilIndex
  }
}

/** The preparation gate and driver, and the listener (NF5 B2 S4, docs/nf5-b2/DESIGN.md 3.2 and 3.4). */
@OptIn(ExperimentalKeliverNavApi::class)
class KindGateTest {
  private lateinit var current: KindRig

  private fun TestScope.rig(content: @Composable (KRoute.Profile?) -> Unit = { route -> Leaf("profile:${route?.id}") }): KindRig {
    current = KindRig(this, content = content)
    return current
  }

  private fun gate(): ScriptedGate = ScriptedGate { current }

  @Test
  fun aGateThatClosesBetweenTwoCallsStopsTheSecondCall() = runTest {
    val r = rig()
    try {
      val g = gate().also { it.openUntilIndex = 1 }
      r.nav.preparationGate = g
      r.nav.kindController.prepare(r.kind)
      r.h.settle(8)
      assertEquals(listOf("call profile 0 0"), r.recorded.events, "C0 ran, C1 was refused")
      assertEquals(1, r.nav.pendingCalls)
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P1]]]", r.dump, "the entry's node, no content")
      g.openUntilIndex = 2
      r.h.settle(4)
      assertEquals(0, r.nav.pendingCalls)
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P1][epoch(1)[profile:null]]]]", r.dump)
      assertFalse(g.askedDuringACall)
    } finally {
      r.close()
    }
  }

  @Test
  fun aGateThatOpensAgainWakesTheDriverWithNoRecomposition() = runTest {
    val r = rig()
    try {
      val g = gate().also { it.open = false }
      r.nav.preparationGate = g
      r.nav.kindController.prepare(r.kind)
      r.h.settle(5)
      assertEquals(2, r.nav.pendingCalls, "closed: nothing ran")
      assertEquals(emptyList(), r.recorded.events)
      g.open = true // a state write, nothing else
      r.h.settle(4)
      assertEquals(0, r.nav.pendingCalls)
      assertEquals(listOf("call profile 0 0", "call profile 1 0"), r.recorded.events)
    } finally {
      r.close()
    }
  }

  @Test
  fun aClosedGateIsNotPolledFrameAfterFrame() = runTest {
    val r = rig()
    try {
      val g = gate().also { it.open = false }
      r.nav.preparationGate = g
      r.nav.kindController.prepare(r.kind)
      r.h.settle(3)
      val after3 = g.asks.size
      r.h.settle(40)
      assertEquals(after3, g.asks.size, "forty more frames, no more asks: the driver waits on state, it does not spin")
    } finally {
      r.close()
    }
  }

  @Test
  fun assigningAnotherGateWakesTheDriver() = runTest {
    val r = rig()
    try {
      r.nav.preparationGate = gate().also { it.open = false }
      r.nav.kindController.prepare(r.kind)
      r.h.settle(4)
      assertEquals(2, r.nav.pendingCalls)
      r.nav.preparationGate = gate()
      r.h.settle(4)
      assertEquals(0, r.nav.pendingCalls)
    } finally {
      r.close()
    }
  }

  @Test
  fun oneCallPerFrameEvenWhenTimeIsLeft() = runTest {
    val r = rig()
    try {
      r.nav.kindController.timeSource = FakeTime() // the clock never moves: every call is instant
      val g = gate()
      r.nav.preparationGate = g
      r.nav.kindController.prepare(r.kind)
      r.h.runTasks()
      r.h.frame()
      assertEquals(listOf("call profile 0 0"), r.recorded.events, "frame 1: one call")
      r.h.frame()
      assertEquals(listOf("call profile 0 0", "call profile 1 0"), r.recorded.events, "frame 2: the next, one")
      assertEquals(0, r.nav.pendingCalls)
    } finally {
      r.close()
    }
  }

  @Test
  fun twoKindsAreOneCallPerFrameBetweenThemNotOneEach() = runTest {
    val orders = KeliverNavKind.simple<KRoute, KRoute.Order>("order", { it as? KRoute.Order }) { Leaf("order") }
    val r = KindRig(this, extraKinds = listOf(orders), content = { Leaf("profile") })
    try {
      r.nav.kindController.timeSource = FakeTime() // time is never short
      r.nav.kindController.prepare(r.kind)
      r.nav.kindController.prepare(orders)
      r.h.runTasks()
      val seen = mutableListOf<Int>()
      repeat(5) {
        r.h.frame()
        seen += r.recorded.events.size
      }
      assertEquals(listOf(1, 2, 3, 4, 4), seen, "one call in each of the first four frames, whichever kind it is")
    } finally {
      r.close()
    }
  }

  @Test
  fun theGateIsAskedBeforeEveryCallWithItsIndexAndNeverDuringOne() = runTest {
    val r = rig()
    try {
      val g = gate()
      r.nav.preparationGate = g
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertEquals(listOf("profile:0", "profile:1"), g.asks.distinct(), "asked for call 0 and again for call 1")
      assertFalse(g.askedDuringACall)
      assertEquals(2, r.recorded.events.count { it.startsWith("call") })
    } finally {
      r.close()
    }
  }

  @Test
  fun aSlowLastCallKeepsTheFinishedEntryAndIsOneStrikeNotAMark() = runTest {
    val r = rig()
    try {
      r.nav.kindController.timeSource = ScriptedTime(0, 250) // the content takes 250 ms by the injected clock; the limit is 100
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertEquals(
        listOf("call profile 0 0", "call profile 1 250", "tooSlow profile 1 250"),
        r.recorded.events,
        "slow once, not marked, and nothing dropped: C1 was the last call",
      )
      assertFalse(r.kind in r.nav.kindController.tooSlow)
      assertEquals(1, r.nav.kindController.prepared.size, "the finished entry is kept for the next tap")
      assertEquals(0, r.nav.pendingCalls)
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S2][epoch(2)[profile:7]]]]", r.dump, "the tap bound the kept entry")
      r.nav.pop()
      r.h.settle(20)
      r.nav.kindController.discard(r.kind)
      r.h.settle()
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertEquals(1, r.nav.kindController.prepared.size, "prepared again: one slow moment did not stop the kind")
    } finally {
      r.close()
    }
  }

  @Test
  fun aSlowFirstCallOfAColdGuestDropsTheEntryAndTheKindIsPreparedAgain() = runTest {
    val r = rig()
    try {
      r.nav.kindController.timeSource = ScriptedTime(250) // the very first call of the guest; every later one is instant
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertEquals(
        listOf("call profile 0 250", "tooSlow profile 0 250", "dropped profile TooSlow 1", "disposed profile false"),
        r.recorded.events,
        "slow once: reported, the unfinished entry dropped, no mark",
      )
      assertTrue(r.nav.kindController.prepared.isEmpty(), "the unfinished entry is gone")
      assertFalse(r.kind in r.nav.kindController.tooSlow)
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertEquals(1, r.nav.kindController.prepared.size, "prepared again, and complete")
      assertEquals(0, r.nav.pendingCalls)
      assertTrue(r.recorded.events.none { it.startsWith("marked") }, "${r.recorded.events}")
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S2][epoch(2)[profile:7]]]]", r.dump, "the second preparation was bound")
    } finally {
      r.close()
    }
  }

  @Test
  fun twoSlowPreparationsInARowMarkTheKindAndItOpensInline() = runTest {
    val r = rig()
    try {
      r.nav.kindController.timeSource = ScriptedTime(250, 250) // C0 of the first preparation, C0 of the second
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertFalse(r.kind in r.nav.kindController.tooSlow, "one strike")
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertEquals(
        listOf(
          "call profile 0 250", "tooSlow profile 0 250", "dropped profile TooSlow 1", "disposed profile false",
          "call profile 0 250", "tooSlow profile 0 250", "marked profile", "dropped profile TooSlow 1", "disposed profile false",
        ),
        r.recorded.events,
        "every slow call is reported; the mark once, at the second",
      )
      assertTrue(r.kind in r.nav.kindController.tooSlow)
      r.nav.kindController.prepare(r.kind)
      assertTrue(r.nav.kindController.prepared.isEmpty(), "not prepared again this session")
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S1][epoch(1)[profile:7]]]]", r.dump, "composed inline, an ordinary entry")
    } finally {
      r.close()
    }
  }

  @Test
  fun aSlowLastCallOfTheSecondPreparationMarksTheKindAndKeepsItsFinishedEntry() = runTest {
    val r = rig()
    try {
      // A slow C0 drops its entry (strike 1); the next preparation is complete, and its slow C1 is the second strike.
      r.nav.kindController.timeSource = ScriptedTime(250, 0, 250)
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertTrue(r.kind in r.nav.kindController.tooSlow, "slow, then slow again in the next preparation: marked")
      assertEquals(1, r.nav.kindController.prepared.size, "the second preparation was complete (its last call was the slow one): kept")
    } finally {
      r.close()
    }
  }

  /** Prepares the kind once for each of [contentMillis] (the time of its content call, C1), and drops it after each, as a used-up entry. */
  private fun KindRig.prepareOnceForEach(vararg contentMillis: Long) {
    nav.kindController.timeSource = ScriptedTime(*contentMillis.flatMap { listOf(1L, it) }.toLongArray())
    for (ms in contentMillis) {
      nav.kindController.prepare(kind)
      h.settle(6)
      nav.kindController.discard(kind)
      h.settle()
    }
  }

  @Test
  fun theCollectorsSlowCallEveryDozenOpensNeverMarksTheKind() = runTest {
    // The A12, 2026-12-24 (docs/nf5-b5): a simple kind prepared afresh for each of 17 opens. One of them, always at open 11 or 12,
    // holds the garbage collector's run. Twice over: a session goes on.
    val r = rig()
    try {
      val launch = longArrayOf(148, 121, 114, 117, 115, 119, 114, 116, 121, 114, 265, 105, 109, 112, 115, 118, 114)
      r.prepareOnceForEach(*launch, *launch)
      assertEquals(2, r.recorded.events.count { it.startsWith("tooSlow") }, "each slow call is reported")
      assertTrue(r.recorded.events.none { it.startsWith("marked") }, "${r.recorded.events}")
      assertFalse(r.kind in r.nav.kindController.tooSlow)
    } finally {
      r.close()
    }
  }

  @Test
  fun aKindWhoseEveryPreparationIsTooSlowIsMarkedAtTheSecond() = runTest {
    // The heavy kind of the same session.
    val r = rig()
    try {
      r.prepareOnceForEach(433, 498, 440)
      assertTrue(r.kind in r.nav.kindController.tooSlow)
      assertEquals(2, r.recorded.events.count { it.startsWith("tooSlow") }, "the third was not started: ${r.recorded.events}")
      assertEquals(1, r.recorded.events.count { it.startsWith("marked") })
    } finally {
      r.close()
    }
  }

  @Test
  fun aPreparationWithoutASlowCallBetweenTwoSlowOnesStartsTheCountOver() = runTest {
    val r = rig()
    try {
      r.nav.kindController.timeSource = ScriptedTime(250, 0, 0, 250)
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6) // slow C0: dropped, one strike
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6) // C0, C1 fast: complete, the count starts over
      r.nav.kindController.discard(r.kind)
      r.h.settle()
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6) // slow C0: one strike again, not two
      assertFalse(r.kind in r.nav.kindController.tooSlow, "slow, fast, slow: not marked")
      assertTrue(r.recorded.events.none { it.startsWith("marked") }, "${r.recorded.events}")
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertEquals(1, r.nav.kindController.prepared.size, "still prepared")
    } finally {
      r.close()
    }
  }

  @Test
  fun theCountIsPerKind() = runTest {
    val orders = KeliverNavKind.simple<KRoute, KRoute.Order>("order", { it as? KRoute.Order }) { Leaf("order") }
    val r = KindRig(this, extraKinds = listOf(orders), content = { Leaf("profile") })
    try {
      val kc = r.nav.kindController
      kc.timeSource = ScriptedTime(250, 250, 250) // profile slow, orders slow, profile slow
      kc.prepare(r.kind)
      r.h.settle(6)
      kc.prepare(orders)
      r.h.settle(6)
      assertFalse(r.kind in kc.tooSlow || orders in kc.tooSlow, "one strike each")
      kc.prepare(r.kind)
      r.h.settle(6)
      assertTrue(r.kind in kc.tooSlow, "profile's second strike")
      assertFalse(orders in kc.tooSlow, "orders has one strike only")
      kc.prepare(orders)
      r.h.settle(6)
      assertEquals(listOf(orders), kc.prepared.map { it.kind }, "orders is still prepared")
    } finally {
      r.close()
    }
  }

  @Test
  fun aCallAtTwiceTheLimitExactlyIsNotTooSlow() = runTest {
    val time = FakeTime()
    val r = rig { route ->
      time.advance(200)
      Leaf("profile:${route?.id}")
    }
    try {
      r.nav.kindController.timeSource = time
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertTrue(r.recorded.events.none { it.startsWith("tooSlow") }, "${r.recorded.events}")
      assertEquals(0, r.nav.pendingCalls)
      assertEquals(1, r.nav.kindController.prepared.size)
    } finally {
      r.close()
    }
  }

  @Test
  fun discardAllBetweenTwoCallsDropsTheEntryAndNoCallRunsAfterIt() = runTest {
    val r = rig()
    try {
      val g = gate()
      r.nav.preparationGate = g
      r.nav.kindController.prepare(r.kind)
      r.h.runTasks()
      r.h.frame() // C0
      r.nav.discardAll(KeliverNavDiscardReason.MemoryPressure)
      r.h.settle(6)
      assertEquals(
        listOf("call profile 0 0", "dropped profile MemoryPressure 1", "disposed profile false"),
        r.recorded.events,
      )
      assertTrue(r.nav.kindController.prepared.isEmpty())
      assertEquals(0, r.nav.pendingCalls)
      assertEquals("root[stack[entry[S1][epoch(1)[home]]]]", r.dump)
      assertFalse(g.asks.any { it.endsWith(":1") }, "call 1 was never started: ${g.asks}")
    } finally {
      r.close()
    }
  }

  @Test
  fun discardAllDoesNotTouchABoundKind() = runTest {
    val r = rig()
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.recorded.events.clear()
      r.nav.discardAll(KeliverNavDiscardReason.Background)
      r.h.settle()
      assertEquals(emptyList(), r.recorded.events)
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S2][epoch(2)[profile:7]]]]", r.dump)
    } finally {
      r.close()
    }
  }

  @Test
  fun eachListenerMethodFiresOncePerEventWithTheRightIndex() = runTest {
    val r = rig()
    try {
      r.prepare()
      assertEquals(listOf("call profile 0 0", "call profile 1 0"), r.recorded.events, "prepareCall: one per call, indices 0 and 1")
      r.recorded.events.clear()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(emptyList(), r.recorded.events, "a bind reports nothing")
      r.nav.pop()
      r.h.settle()
      assertEquals(listOf("parked profile"), r.recorded.events, "parked: once")
      r.recorded.events.clear()
      r.nav.discard(r.kind)
      assertEquals(listOf("dropped profile Discarded 2", "disposed profile false"), r.recorded.events, "a complete entry: index = the plan's length")
    } finally {
      r.close()
    }
  }

  @Test
  fun aLeakedParkReportsDroppedAndDisposedWithLeakedTrue() = runTest {
    val r = rig { route ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(Unit) { awaitCancellation() }
    }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.recorded.events.clear()
      r.nav.pop()
      r.h.settle()
      assertEquals(
        listOf("parked profile", "dropped profile LeakedPark 2", "disposed profile true"),
        r.recorded.events,
      )
    } finally {
      r.close()
    }
  }

  @Test
  fun aPreparationDroppedByATapOrByMemoryNeitherCountsNorResetsTheStrikes() = runTest {
    val r = rig()
    try {
      // Review of #564: "a dropped preparation neither counts nor resets". Mutation `reset the count in dispose` fails this.
      r.nav.kindController.timeSource = ScriptedTime(250, 250)
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6) // slow C0: strike 1, dropped
      assertFalse(r.kind in r.nav.kindController.tooSlow)
      r.nav.kindController.prepare(r.kind)
      r.nav.kindController.discardAll(KeliverNavDropReason.MemoryPressure) // dropped by memory before any call
      r.nav.kindController.prepare(r.kind)
      r.h.runTasks()
      r.nav.navigate(KRoute.Profile(7)) // dropped by a tap before any call
      r.h.settle()
      assertTrue(r.recorded.events.any { it == "dropped profile MemoryPressure 0" }, "${r.recorded.events}")
      assertTrue(r.recorded.events.any { it == "dropped profile Tap 0" }, "${r.recorded.events}")
      assertFalse(r.kind in r.nav.kindController.tooSlow, "two drops are neither a strike nor a reset: not marked yet")
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6) // slow C0: strike 2
      assertTrue(r.kind in r.nav.kindController.tooSlow, "slow, dropped (tap, memory), slow: marked")
      assertEquals(1, r.recorded.events.count { it == "marked profile" }, "${r.recorded.events}")
    } finally {
      r.close()
    }
  }

  @Test
  fun aTapDuringAPreparationReportsTheTapWithTheCallItLandedBefore() = runTest {
    val r = rig()
    try {
      r.nav.kindController.prepare(r.kind)
      r.h.runTasks()
      r.h.frame() // C0
      r.nav.navigate(KRoute.Profile(7))
      assertEquals(listOf("call profile 0 0", "dropped profile Tap 1", "disposed profile false"), r.recorded.events)
    } finally {
      r.close()
    }
  }
}
