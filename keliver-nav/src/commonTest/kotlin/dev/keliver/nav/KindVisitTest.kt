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
import dev.keliver.nav.entry.KindPhase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * The show counts of a prepared kind are per VISIT (NF5 B2 S4, docs/nf5-b2/DESIGN.md 2.3 and SHOW_BEFORE_COMPUTE.md 3.3):
 * [LaunchedOnceShown] once per visit (item 7, then item 8), never for the shell, a revealed bind only at `revealLive`;
 * [LaunchedOnReturn] never on a visit's first show, and again on each show after the first within the visit. An ordinary
 * entry keeps its rules, which one test pins.
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)
class KindVisitTest {
  private lateinit var current: KindRig

  /** A profile screen whose three show effects log what they do. */
  private fun TestScope.rig(plain: @Composable () -> Unit = { Leaf("other") }, whileVisible: Boolean = false): KindRig {
    current = KindRig(
      this,
      plain = plain,
      content = { route ->
        Leaf("profile:${route?.id}")
        LaunchedOnceShown { current.probe += "once ${route?.id}" }
        LaunchedOnReturn { current.probe += "return ${route?.id}" }
        if (whileVisible) {
          LaunchedWhileVisible {
            current.probe += "visible ${route?.id}"
            awaitCancellation()
          }
        }
      },
    )
    return current
  }

  private fun KindRig.coverAndBack() {
    nav.navigate(KRoute.Plain)
    h.settle()
    nav.pop()
    h.settle()
  }

  @Test
  fun onceShownRunsOncePerVisitItem7ThenItem8() = runTest {
    val r = rig()
    try {
      r.prepare()
      r.h.settle()
      assertEquals(emptyList(), r.probe.log, "the shell shows nothing, runs nothing")
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(listOf("once 7"), r.probe.log)
      r.nav.pop()
      r.h.settle()
      assertEquals(0, r.nav.kindController.leakedParks, "the visit's show effects are cancelled at the park: no leak")
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle(20)
      assertEquals(listOf("once 7", "once 8"), r.probe.log, "once per visit, and each visit's own route")
    } finally {
      r.close()
    }
  }

  @Test
  fun theShellIsNeverCountedAsAShow() = runTest {
    val r = rig()
    try {
      r.prepare()
      r.h.settle()
      assertEquals(0, r.kindEntry!!.visitShows, "prepared: no show")
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(1, r.kindEntry!!.visitShows)
      r.nav.pop()
      r.h.settle(20)
      assertEquals(0, r.nav.kindController.prepared.single().visitShows, "parked: the shell, no show")
      assertEquals(listOf("once 7"), r.probe.log, "the parked shell ran nothing")
    } finally {
      r.close()
    }
  }

  @Test
  fun aParkedEntrysVisitShowsAreResetByTheNextBindAndTheShellCountsNone() = runTest {
    val r = rig()
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.coverAndBack()
      assertEquals(2, r.kindEntry!!.visitShows, "a return is a second show of the same visit")
      r.nav.pop()
      r.h.settle()
      val parked = r.nav.kindController.prepared.single()
      assertEquals(KindPhase.Parked, parked.phase)
      assertEquals(0, parked.visitShows, "the shell is no show, whatever the last visit counted")
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(1, r.kindEntry!!.visitShows, "the next visit starts at its own first show")
    } finally {
      r.close()
    }
  }

  @Test
  fun onReturnNeverRunsOnAVisitsFirstShowAndRunsAgainOnEachShowAfterIt() = runTest {
    val r = rig()
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(listOf("once 7"), r.probe.log, "the first show is not a return")
      r.coverAndBack()
      assertEquals(listOf("once 7", "return 7"), r.probe.log)
      r.coverAndBack()
      assertEquals(listOf("once 7", "return 7", "return 7"), r.probe.log, "again on a second show after the first")
    } finally {
      r.close()
    }
  }

  @Test
  fun aParkedEntrysRebindIsNotAReturn() = runTest {
    val r = rig()
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      r.h.settle()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle(20)
      assertEquals(listOf("once 7", "once 8"), r.probe.log, "no return: the rebind is item 8's first show")
      r.coverAndBack()
      assertEquals(listOf("once 7", "once 8", "return 8"), r.probe.log, "item 8's own return, for item 8")
    } finally {
      r.close()
    }
  }

  @Test
  fun aRevealedBindCountsItsFirstShowOnlyAtRevealLiveAndABackBeforeItRunsNothing() = runTest {
    val r = rig()
    val ch = FakeRevealChannel()
    try {
      r.prepare()
      val reveal = r.nav.attachRevealChannel(ch)
      fun key() = r.nav.kindController.prepared.first { it.kind === r.kind }.nav.id.toString()

      reveal.reveal(1, key())
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(emptyList(), r.probe.log, "bound, but the host has not shown it live")
      reveal.revealLive(1)
      r.h.settle()
      assertEquals(listOf("once 7"), r.probe.log, "counted at revealLive")

      r.nav.pop()
      r.h.settle()
      reveal.reveal(2, key())
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      r.nav.pop() // back before revealLive
      r.h.settle()
      reveal.revealLive(2) // arrives after the park
      r.h.settle(20)
      assertEquals(listOf("once 7"), r.probe.log, "the visit left before revealLive ran no block")
      assertEquals(0, r.nav.kindController.leakedParks)

      r.nav.navigate(KRoute.Profile(9))
      r.h.settle()
      assertEquals(listOf("once 7", "once 9"), r.probe.log, "the next visit runs exactly one")
    } finally {
      r.close()
    }
  }

  @Test
  fun whileVisibleStartsEachVisitAndNeverForTheShellAndIsNotALeak() = runTest {
    val r = rig(whileVisible = true)
    try {
      r.prepare()
      r.h.settle()
      assertEquals(emptyList(), r.probe.log)
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(setOf("once 7", "visible 7"), r.probe.log.toSet())
      r.nav.pop()
      r.h.settle()
      assertEquals(0, r.nav.kindController.leakedParks, "cancelled at the park")
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertTrue("visible 8" in r.probe.log && "once 8" in r.probe.log, "${r.probe.log}")
    } finally {
      r.close()
    }
  }

  @Test
  fun anOrdinaryEntryKeepsTodaysCounts() = runTest {
    // A non-kind screen in the same host: once per composition of the effect (not per visit), a return on each later show.
    val r = rig(plain = {
      Leaf("plain")
      LaunchedOnceShown { current.probe += "plain once" }
      LaunchedOnReturn { current.probe += "plain return" }
    })
    try {
      r.nav.navigate(KRoute.Plain)
      r.h.settle()
      assertEquals(listOf("plain once"), r.probe.log)
      r.nav.navigate(KRoute.Home) // an ordinary route on top
      r.h.settle()
      r.nav.pop()
      r.h.settle()
      assertEquals(listOf("plain once", "plain return"), r.probe.log)
      r.nav.navigate(KRoute.Home)
      r.h.settle()
      r.nav.pop()
      r.h.settle()
      assertEquals(listOf("plain once", "plain return", "plain return"), r.probe.log, "never a second once")
    } finally {
      r.close()
    }
  }

  @Test
  fun anAppWithNoKindsGetsTheSameWireWhateverTheControllerIsGiven() = runTest {
    // Same navigations, same effects, one with a gate and a listener installed: the tree a host receives is identical.
    fun TestScope.run(install: Boolean): String {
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
        val dumps = StringBuilder()
        for (route in listOf(KRoute.Plain, KRoute.Profile(3), KRoute.Plain)) {
          r.nav.navigate(route)
          r.h.settle()
          dumps.append(r.dump).append('|')
        }
        r.nav.pop()
        r.h.settle()
        dumps.append(r.dump)
        return dumps.toString()
      } finally {
        r.close()
      }
    }
    assertEquals(run(install = false), run(install = true))
  }
}
