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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest

/**
 * The review's fixes for NF5 B2 S4 (PR #545): a listener that throws, `HostLeft`, a gate that cannot wake the driver, the
 * wire of an app with no kinds, and the per-visit counts around a reveal and a nested stack.
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)
class KindReviewTest {
  private lateinit var current: KindRig

  private fun kindRig(
    scope: kotlinx.coroutines.test.TestScope,
    content: @androidx.compose.runtime.Composable (KRoute.Profile?) -> Unit = { Leaf("profile:${it?.id}") },
  ): KindRig {
    current = KindRig(scope, content = content)
    return current
  }

  /** A listener that throws from every method. */
  private class ThrowingListener : KeliverNavListener {
    var calls = 0

    override fun prepareCall(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long) = boom()

    override fun preparedDropped(kind: KeliverNavKind<*, *>, reason: KeliverNavDropReason, callIndex: Int) = boom()

    override fun prepareTooSlow(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long, marked: Boolean) = boom()

    override fun parked(kind: KeliverNavKind<*, *>) = boom()

    override fun disposed(kind: KeliverNavKind<*, *>, leaked: Boolean) = boom()

    private fun boom() {
      calls++
      error("listener bug")
    }
  }

  @Test
  fun aListenerThatThrowsBreaksNeitherATapNorABackNorAPrepareCallAndIsReportedOnce() = runTest {
    val r = kindRig(this)
    try {
      val l = ThrowingListener()
      r.nav.listener = l
      // A prepare call: C0 runs, its report throws; the next call still runs.
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertEquals(0, r.nav.pendingCalls, "both calls ran although the listener threw after each")
      // navigate: the prepared entry binds; its report path is guarded too (dropped on a tap, below).
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S2][epoch(2)[profile:7]]]]", r.dump)
      // pop: the entry is parked and `parked` throws; the pop happened.
      r.nav.pop()
      r.h.settle(20)
      assertTrue("profile:7" !in r.dump, "popped: ${r.dump}")
      assertEquals(1, r.nav.kindController.parks)
      // navigate while an entry is unfinished: a tap drops it (`preparedDropped` throws) and the route opens inline.
      r.nav.kindController.discard(r.kind)
      r.nav.preparationGate = KeliverNavPreparationGate { _, index -> index < 1 }
      r.nav.kindController.prepare(r.kind)
      r.h.settle(4)
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertTrue("profile:8" in r.dump, r.dump)
      assertTrue(l.calls > 4, "the listener was called each time: ${l.calls}")
      assertEquals(1, r.nav.kindController.debugErrors.count { "KeliverNavListener" in it }, "reported once: ${r.nav.kindController.debugErrors}")
    } finally {
      r.close()
    }
  }

  @Test
  fun theHostLeavingReportsHostLeftForWhatItStillHeld() = runTest {
    val r = kindRig(this)
    try {
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      r.recorded.events.clear()
      r.hostShown = false
      r.h.settle(4)
      assertEquals(listOf("dropped profile HostLeft 2", "disposed profile false"), r.recorded.events)
      assertTrue(r.nav.kindController.prepared.isEmpty())
    } finally {
      r.close()
    }
  }

  @Test
  fun aGateThatAnswersFalseWithoutReadingStateIsReportedOnceAndOneThatReadsStateIsNot() = runTest {
    val r = kindRig(this)
    try {
      var plain = false // a plain var: nothing can wake the driver when it flips
      r.nav.preparationGate = KeliverNavPreparationGate { _, _ -> plain }
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      val errors = r.nav.kindController.debugErrors
      assertEquals(1, errors.size, "$errors")
      assertTrue("without reading any snapshot state" in errors.single(), errors.single())
      assertEquals(2, r.nav.pendingCalls, "nothing ran")
      plain = true // a gate that waits on it forever
      r.h.settle(4)
      assertEquals(2, r.nav.pendingCalls, "and it stays asleep: that is what the error says")
    } finally {
      r.close()
    }
  }

  @Test
  fun aGateThatReadsStateAndAnswersFalseRaisesNothing() = runTest {
    val r = kindRig(this)
    try {
      var open by mutableStateOf(false)
      r.nav.preparationGate = KeliverNavPreparationGate { _, _ -> open }
      r.nav.kindController.prepare(r.kind)
      r.h.settle(6)
      assertEquals(emptyList(), r.nav.kindController.debugErrors)
      open = true
      r.h.settle(6)
      assertEquals(0, r.nav.pendingCalls, "woken by the write")
      assertEquals(emptyList(), r.nav.kindController.debugErrors)
    } finally {
      r.close()
    }
  }

  /** The dumps of an app with no kinds on four navigations: its wire, recorded from an app without the preparation code. */
  private val noKindsGolden =
    "root[stack[entry[home],entry[plain]]]|" +
      "root[stack[entry[home],entry[plain],entry[profile:3]]]|" +
      "root[stack[entry[plain],entry[profile:3],entry[plain]]]|" +
      "root[stack[entry[plain],entry[profile:3]]]"

  @Test
  fun anAppWithNoKindsSendsExactlyTheGoldenWireWhateverTheControllerIsGiven() = runTest {
    for (install in listOf(false, true)) {
      val r = KindRig(
        this,
        declareKinds = false,
        plain = {
          Leaf("plain")
          LaunchedOnceShown {}
          LaunchedOnReturn {}
          LaunchedWhileVisible { awaitCancellation() }
        },
        content = { Leaf("profile:${it?.id}") },
      )
      if (install) {
        r.nav.preparationGate = KeliverNavPreparationGate { _, _ -> false }
        r.nav.listener = RecordingListener()
      }
      try {
        val dumps = ArrayList<String>()
        for (route in listOf(KRoute.Plain, KRoute.Profile(3), KRoute.Plain)) {
          r.nav.navigate(route)
          r.h.settle()
          dumps += r.dump
        }
        r.nav.pop()
        r.h.settle()
        dumps += r.dump
        assertEquals(noKindsGolden, dumps.joinToString("|"), "install=$install")
      } finally {
        r.close()
      }
    }
  }

  @Test
  fun aRevealLiveAfterThePark_countsNoShowForTheShell() = runTest {
    val r = kindRig(this)
    val ch = FakeRevealChannel()
    try {
      r.prepare()
      val reveal = r.nav.attachRevealChannel(ch)
      val key = r.nav.kindController.prepared.first { it.kind === r.kind }.nav.id.toString()
      reveal.reveal(1, key)
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      r.h.settle(20)
      reveal.revealLive(1)
      r.h.settle()
      assertEquals(0, r.nav.kindController.prepared.single().visitShows, "the parked shell has no shows")
    } finally {
      r.close()
    }
  }

  @Test
  fun anEntryCoveredAndShownAgainBeforeRevealLiveRunsNoReturn() = runTest {
    val r = kindRig(this) { route ->
      Leaf("profile:${route?.id}")
      LaunchedOnceShown { current.probe += "once ${route?.id}" }
      LaunchedOnReturn { current.probe += "return ${route?.id}" }
    }
    val ch = FakeRevealChannel()
    try {
      r.prepare()
      val reveal = r.nav.attachRevealChannel(ch)
      val key = r.nav.kindController.prepared.first { it.kind === r.kind }.nav.id.toString()
      reveal.reveal(1, key)
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.navigate(KRoute.Plain) // covered before the host showed it live
      r.h.settle()
      r.nav.pop() // shown again, still before revealLive
      r.h.settle()
      assertEquals(emptyList(), r.probe.log, "not yet shown live")
      reveal.revealLive(1)
      r.h.settle()
      assertEquals(listOf("once 7"), r.probe.log, "the first show, and no return")
      assertEquals(1, r.kindEntry!!.visitShows)
    } finally {
      r.close()
    }
  }

  @Test
  fun aStackNestedInAKindDoesNotInheritTheKindsVisit() = runTest {
    var seenInside: Any? = "unset"
    var seenInKind: Any? = "unset"
    val r = kindRig(this) { route ->
      seenInKind = LocalKeliverNavEntryVisit.current
      Leaf("profile:${route?.id}")
      KeliverRetainedStack(listOf("tab"), KeliverNavRetention(KFrame, 1)) { _ ->
        seenInside = LocalKeliverNavEntryVisit.current
        Leaf("inner")
      }
    }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertTrue(seenInKind != null, "the kind's own content has the visit")
      assertNull(seenInside, "an ordinary entry of a nested stack has none")
    } finally {
      r.close()
    }
  }
}
