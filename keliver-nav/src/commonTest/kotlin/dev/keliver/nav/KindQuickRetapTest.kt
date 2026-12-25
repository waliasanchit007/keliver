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
@file:OptIn(ExperimentalKeliverNavApi::class)

package dev.keliver.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * A row tapped right after a back, before the kept entry's content has composed its park: the tap composes the park and binds
 * the entry, as a tap a moment later does. (On the A12 every such tap dropped the entry, 2026-12-24: docs/nf5-b5/BIND_GAP.md.)
 */
class KindQuickRetapTest {
  /** What the content composed, one line per composition. */
  private val composed = mutableListOf<String>()

  private fun TestScope.rig(): KindRig {
    lateinit var rig: KindRig
    rig = KindRig(this) { route ->
      composed += "profile:${route?.id}"
      // Structured as a screen is: what the item needs is under the item, and it is remembered with no key.
      if (route != null) {
        val kept = remember { route.id }
        Leaf("profile:${route.id} kept:$kept")
      } else {
        Leaf("shell")
      }
      LaunchedEffect(route) {
        rig.probe += "run ${route?.id}"
        awaitCancellation()
      }
      LaunchedOnceShown(route?.id) { rig.probe += "shown ${route?.id}" }
    }
    return rig
  }

  private fun KindRig.visitAndPop(id: Int = 7) {
    prepare()
    nav.navigate(KRoute.Profile(id))
    h.settle()
    composed.clear()
    nav.pop()
  }

  private fun KindRig.dropped(): List<String> = recorded.events.filter { it.startsWith("dropped") }

  /** Taps [id] after [frames] frames of the back: the kept entry (id [key]) is bound, and nothing of item 7 is left in it. */
  private fun tapAfter(frames: Int, id: Int) = runTest {
    val r = rig()
    try {
      r.prepare()
      val key = r.nav.kindController.prepared.single().nav.id
      r.visitAndPop()
      repeat(frames) { r.h.frame() }
      r.nav.navigate(KRoute.Profile(id))
      assertEquals(emptyList(), r.dropped(), "the tap dropped the kept entry")
      r.h.settle()
      assertEquals(key, r.nav.entries.last().id, "the kept entry is bound")
      // Epochs: prepared 1, bound 2, parked 3, bound 4. The list is behind it, and what item 7's visit remembered is gone.
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S4][epoch(4)[profile:$id kept:$id]]]]", r.dump)
      assertEquals(listOf("run 7", "shown 7", "run $id", "shown $id"), r.probe.log, "a new visit, and nothing of the shell ran")
      assertEquals(listOf("profile:null", "profile:$id"), composed, "the park, then the bind: one composition each")
      assertEquals(1, r.nav.kindController.parks)
      assertEquals(0, r.nav.kindController.leakedParks)
      assertFalse(r.h.framesAsked, "nothing waits for a frame")
      // And the entry goes on as any other: parked and bound again.
      r.nav.pop()
      r.h.settle()
      assertTrue(r.dump.endsWith("entry[P5][epoch(5)[shell]]]]"), r.dump)
    } finally {
      r.close()
    }
  }

  @Test
  fun aTapInThePopsOwnTaskBindsTheKeptEntry() = tapAfter(frames = 0, id = 8)

  @Test
  fun aTapAfterTheBacksFrameBindsTheKeptEntry() = tapAfter(frames = 1, id = 8)

  @Test
  fun aTapAfterTheContentIsToldAndBeforeItComposesBindsTheKeptEntry() = tapAfter(frames = 2, id = 8)

  @Test
  fun aTapOnTheSameRowIsANewVisitOfTheKeptEntry() = tapAfter(frames = 1, id = 7)

  @Test
  fun aTapOnTheSameRowInThePopsOwnTaskIsANewVisitOfTheKeptEntry() = tapAfter(frames = 0, id = 7)

  @Test
  fun aPersonWhoBrowsesQuicklyBindsTheKeptEntryEveryTime() = runTest {
    // The A12's stage: open, back, another row as soon as the list is drawn, over and over.
    val r = rig()
    try {
      r.prepare()
      val key = r.nav.kindController.prepared.single().nav.id
      for (id in 1..12) {
        r.nav.navigate(KRoute.Profile(id))
        r.h.settle(4)
        assertEquals(key, r.nav.entries.last().id, "open $id is bound")
        assertTrue("[profile:$id kept:$id]" in r.dump, r.dump)
        r.nav.pop()
        r.h.settle(id % 3) // 0, 1 or 2 frames after the back
      }
      assertEquals(emptyList(), r.dropped())
      assertEquals(12, r.nav.kindController.parks)
      assertEquals((1..12).flatMap { listOf("run $it", "shown $it") }, r.probe.log)
    } finally {
      r.close()
    }
  }

  @Test
  fun aPopAndATapBeforeTheBindEverComposedBindTheKeptEntry() = runTest {
    // Open, back and another row in one task: the content never composed item 7, so it was not held at all.
    val r = rig()
    try {
      r.prepare()
      val key = r.nav.kindController.prepared.single().nav.id
      r.nav.navigate(KRoute.Profile(7))
      r.nav.pop()
      r.nav.navigate(KRoute.Profile(8))
      assertEquals(emptyList(), r.dropped())
      r.h.settle()
      assertEquals(key, r.nav.entries.last().id)
      assertTrue("[profile:8 kept:8]" in r.dump, r.dump)
      assertEquals(listOf("run 8", "shown 8"), r.probe.log)
    } finally {
      r.close()
    }
  }

  // --- What the park record protects is protected at the tap too. ---

  @Test
  fun anEffectOfTheVisitThatOutlivesItIsStillALeakAtTheQuickTap() = runTest {
    val r = rigWith(this) { route, probe ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(Unit) {
        probe += "collect ${route?.id}"
        awaitCancellation()
      }
    }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      r.h.frame()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(1, r.nav.kindController.leakedParks)
      assertEquals(listOf("dropped profile LeakedPark 2"), r.recorded.events.filter { it.startsWith("dropped") })
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S1][epoch(1)[profile:8]]]]", r.dump, "composed fresh")
      assertEquals(2, r.probe.log.size, "item 7's collector and the fresh screen's own: ${r.probe.log}")
    } finally {
      r.close()
    }
  }

  @Test
  fun anEffectCreatedAfterThePopIsTheVisitsAtTheQuickTapToo() = runTest {
    var other by mutableStateOf(0)
    val r = rigWith(this) { route, probe ->
      Leaf("profile:${route?.id}")
      if (other == 1) {
        LaunchedEffect(Unit) {
          probe += "late ${route?.id}"
          awaitCancellation()
        }
      }
    }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      other = 1
      r.h.frame() // the content composes for `other`, still with item 7
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(1, r.nav.kindController.leakedParks)
      assertEquals(listOf("late 8"), r.probe.log, "item 7's effect never ran under item 8")
    } finally {
      r.close()
    }
  }

  @Test
  fun aVisitsAnimationGetsNoFrameFromTheQuickTap() = runTest {
    // The park is composed outside a frame: an effect of the visit that waits for one must not run because of it.
    val r = rigWith(this) { route, probe ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(route) {
        if (route != null) {
          while (true) {
            withFrameNanos { }
            probe += "frame ${route.id}"
          }
        }
      }
    }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      val before = r.probe.log.size
      r.nav.navigate(KRoute.Profile(8))
      r.h.runTasks()
      assertEquals(before, r.probe.log.size, "item 7 animated after its pop")
      r.h.settle()
      assertEquals(emptyList(), r.probe.log.drop(before).filter { it == "frame 7" })
      assertTrue("frame 8" in r.probe.log)
      assertEquals(emptyList(), r.recorded.events.filter { it.startsWith("dropped") })
    } finally {
      r.close()
    }
  }

  @Test
  fun theOldVisitsDisposableEffectsGoBeforeTheNewOnesAndItsSaveableStateIsGone() = runTest {
    var picked: MutableState<Int>? = null
    val r = rigWith(this) { route, probe ->
      if (route != null) {
        val saved = rememberSaveable { mutableStateOf(0) }
        picked = saved
        Leaf("profile:${route.id} picked:${saved.value}")
      } else {
        Leaf("shell")
      }
      DisposableEffect(route) {
        probe += "in ${route?.id}"
        onDispose { probe += "out ${route?.id}" }
      }
    }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      picked!!.value = 5
      r.h.settle()
      assertTrue("[profile:7 picked:5]" in r.dump, r.dump)
      r.probe.log.clear()
      r.nav.pop()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(emptyList(), r.dropped())
      assertEquals(listOf("out 7", "in null", "out null", "in 8"), r.probe.log)
      assertTrue("[profile:8 picked:0]" in r.dump, r.dump)
    } finally {
      r.close()
    }
  }

  /** The throw is the screen's own composition error: it is not swallowed, and a host ends the session for it. */
  @Test
  fun aParkThatThrowsAtTheQuickTapDropsTheEntryAndReportsTheError() = runTest {
    var visited = false
    lateinit var r: KindRig
    r = KindRig(this, isolated = true) { route ->
      if (route != null) {
        visited = true
      } else if (visited) {
        throw IllegalStateException("boom")
      }
      Leaf("profile:${route?.id}")
    }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(listOf("dropped profile Tap 2"), r.dropped(), "the tap does not bind what could not be composed")
      assertEquals(KRoute.Profile(8), r.nav.entries.last().route, "and the tap's route is on the stack")
      assertEquals(listOf("boom"), r.h.uncaught.map { it.message }, "the guest scope's handler was told")
    } finally {
      r.close()
    }
  }

  /** A "next item" button of the screen: its own coroutine pops and navigates, and is still running when the park is checked. */
  private fun nextFromTheVisitsOwnCoroutine(anotherOutlivesIt: Boolean, dropped: String, leaks: Int) = runTest {
    var next: () -> Unit = {}
    lateinit var r: KindRig
    r = rigWith(this) { route, probe ->
      Leaf("profile:${route?.id}")
      val scope = rememberCoroutineScope()
      if (route != null) {
        SideEffect {
          next = {
            scope.launch {
              r.nav.pop()
              r.nav.navigate(KRoute.Profile(route.id + 1))
              probe += "returned"
            }
          }
        }
      }
      if (anotherOutlivesIt) {
        LaunchedEffect(Unit) { awaitCancellation() }
      }
    }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      next()
      r.h.settle()
      assertEquals(listOf("returned"), r.probe.log)
      assertEquals(listOf(dropped), r.dropped())
      assertEquals(leaks, r.nav.kindController.leakedParks)
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S1][epoch(1)[profile:8]]]]", r.dump, "composed fresh")
    } finally {
      r.close()
    }
  }

  @Test
  fun popThenNavigateInTheVisitsOwnCoroutineIsNotCountedAsALeak() =
    nextFromTheVisitsOwnCoroutine(anotherOutlivesIt = false, dropped = "dropped profile Tap 2", leaks = 0)

  @Test
  fun popThenNavigateInTheVisitsOwnCoroutineBesideALeakIsStillALeak() =
    nextFromTheVisitsOwnCoroutine(anotherOutlivesIt = true, dropped = "dropped profile LeakedPark 2", leaks = 1)

  // --- Two kinds kept. ---

  /** A profile and an order (a second kind) both popped before either was told; the back's frame ran. */
  private fun TestScope.twoPopped(): KindRig {
    val order = KeliverNavKind.simple<KRoute, KRoute.Order>("order", { it as? KRoute.Order }) { route -> Leaf("order:${route?.id}") }
    val r = KindRig(this, extraKinds = listOf(order)) { route -> Leaf("profile:${route?.id}") }
    r.prepare()
    r.nav.kindController.prepare(order)
    r.h.settle()
    r.nav.navigate(KRoute.Profile(7))
    r.h.settle()
    r.nav.navigate(KRoute.Order(3))
    r.h.settle()
    r.nav.pop()
    r.nav.pop()
    r.h.frame()
    assertTrue(r.nav.kindController.hasUntold())
    return r
  }

  private fun quickTapOfOneOfTwo(tap: KRoute, bound: String, other: String) = runTest {
    val r = twoPopped()
    try {
      r.nav.navigate(tap)
      assertEquals(emptyList(), r.dropped())
      assertTrue(r.nav.kindController.hasUntold(), "the other kind waits for its own frame")
      r.h.settle()
      assertFalse(r.nav.kindController.hasUntold())
      assertTrue(bound in r.dump && other in r.dump, r.dump)
      assertEquals(1, r.nav.kindController.prepared.size, "the other kind is still kept")
      assertEquals(emptyList(), r.dropped())
      assertFalse(r.h.framesAsked)
    } finally {
      r.close()
    }
  }

  @Test
  fun aQuickTapOfTheKindPoppedFirstLeavesTheOtherKept() = quickTapOfOneOfTwo(KRoute.Order(4), "[order:4]", "[profile:null]")

  @Test
  fun aQuickTapOfTheKindPoppedLastLeavesTheOtherKept() = quickTapOfOneOfTwo(KRoute.Profile(8), "[profile:8]", "[order:null]")

  // --- With the reveal. ---

  @Test
  fun aQuickTapWithTheRevealAttachedBindsTheKeptEntryAndTheNextRevealIsAnswered() = runTest {
    // The host reveals nothing for the quick tap (the kept entry's content is not at its epoch yet, so it is not drawable): the click
    // comes alone. The entry is bound all the same, and the tap after an ordinary back is revealed.
    val r = rig()
    try {
      val channel = FakeRevealChannel()
      val reveal = r.nav.attachRevealChannel(channel)
      r.prepare()
      val key = r.nav.kindController.prepared.single().nav.id
      reveal.reveal(1, key.toString())
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      reveal.revealLive(1)
      r.nav.pop()
      r.h.frame()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(key, r.nav.entries.last().id)
      assertEquals(emptyList(), r.dropped())
      assertEquals(1, channel.last.answers.size, "no token, no answer")
      r.nav.pop()
      r.h.settle()
      reveal.reveal(2, key.toString())
      r.nav.navigate(KRoute.Profile(9))
      r.h.settle()
      assertEquals(RevealAnswer(2, RevealOutcome.Bind(key.toString())), channel.last.answers.last())
    } finally {
      r.close()
    }
  }
}

/** [KindRig] whose content is given the rig's probe. */
private fun rigWith(scope: TestScope, content: @Composable (KRoute.Profile?, Probe) -> Unit): KindRig {
  lateinit var rig: KindRig
  rig = KindRig(scope) { route -> content(route, rig.probe) }
  return rig
}
