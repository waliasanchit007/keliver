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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * The park check (docs/nf5-b2/DESIGN.md 4.2, T6): a leak is a coroutine that existed when the park held the
 * dispatchers and is still running once every composition composed the park. The first three are the ones the
 * review of the design asked for first.
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)
class ParkCheckTest {
  private fun TestScope.rig(content: @Composable (KRoute.Profile?, Probe) -> Unit): KindRig {
    lateinit var rig: KindRig
    rig = KindRig(this) { route -> content(route, rig.probe) }
    return rig
  }

  private fun KindRig.visit(id: Int = 7) {
    prepare()
    nav.navigate(KRoute.Profile(id))
    h.settle()
  }

  private fun KindRig.back() {
    nav.pop()
    h.settle()
  }

  @Test
  fun anUndispatchedFlowCollectorFromTheVisitDisposesTheEntry() = runTest {
    // The case a start classification cannot see: `launch(UNDISPATCHED)` runs to its first suspension at the call, so the
    // dispatcher never sees a start; the job tree has it all the same.
    val r = rig { route, probe ->
      Leaf("profile:${route?.id}")
      val scope = rememberCoroutineScope()
      LaunchedEffect(route) {
        if (route != null) {
          scope.launch(start = CoroutineStart.UNDISPATCHED) {
            probe += "collecting"
            awaitCancellation()
          }
        }
      }
    }
    try {
      r.visit()
      assertEquals(listOf("collecting"), r.probe.log)
      r.back()
      assertEquals(1, r.nav.kindController.leakedParks, "${r.nav.kindController.log}")
      assertTrue(r.nav.kindController.prepared.isEmpty(), "disposed, not kept prepared")
      assertEquals("root[stack[entry[S1][epoch(1)[home]]]]", r.dump)
    } finally {
      r.close()
    }
  }

  @Test
  fun aRouteKeyedEffectRelaunchedAtTheParkDoesNotCount() = runTest {
    // `LaunchedEffect(route)` composed for the unbound key relaunches at the park into the held dispatcher: created
    // after the hold, never started. The visit's own effect was cancelled by the key change. The fast back is kept.
    val r = rig { route, probe ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(route) {
        probe += "start ${route?.id}"
        awaitCancellation()
      }
    }
    try {
      r.visit()
      assertEquals(listOf("start 7"), r.probe.log)
      r.back()
      assertEquals(0, r.nav.kindController.leakedParks, "${r.nav.kindController.log}")
      assertEquals(1, r.nav.kindController.prepared.size)
      assertEquals(listOf("start 7"), r.probe.log, "the relaunch for the unbound key did not start")
    } finally {
      r.close()
    }
  }

  @Test
  fun anEffectCreatedAfterTheHoldIsNotALeak() = runTest {
    // A loading UI's constant-key effect, composed by the park itself (route null): created after the hold.
    val r = rig { route, probe ->
      Leaf("profile:${route?.id}")
      if (route == null) {
        LaunchedEffect(Unit) {
          probe += "loading"
          awaitCancellation()
        }
      }
    }
    try {
      r.visit()
      r.back()
      assertEquals(0, r.nav.kindController.leakedParks, "${r.nav.kindController.log}")
      assertEquals(1, r.nav.kindController.prepared.size)
      assertEquals(emptyList(), r.probe.log, "the shell's loading effect never ran: held, and abandoned at the bind")
    } finally {
      r.close()
    }
  }

  @Test
  fun theUnboundKeysBlockNeverRunsAtTheNextBind() = runTest {
    // R-release: held effects are released after the bind's recomposition applied, so the effect composed for the
    // unbound key is abandoned by it before it can start; at the first bind and at every later one.
    val r = rig { route, probe ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(route) {
        probe += "run ${route?.id}"
        awaitCancellation()
      }
    }
    try {
      r.visit(7)
      r.back()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(listOf("run 7", "run 8"), r.probe.log, "no `run null`, ever")
    } finally {
      r.close()
    }
  }

  @Test
  fun aConstantKeyLoadingEffectStartsAtTheNextVisit() = runTest {
    // `if (loading) LaunchedEffect(Unit) { … }`: the loading UI's work. Composed (held) by the park, it stays composed
    // through the bind and starts at the release in the next visit, not before.
    lateinit var finish: () -> Unit
    val r = rig { route, probe ->
      Leaf("profile:${route?.id}")
      var done by remember(route) { mutableStateOf(false) }
      finish = { done = true }
      if (!done) {
        LaunchedEffect(Unit) {
          probe += "loading"
          awaitCancellation()
        }
      }
    }
    try {
      r.visit(7)
      assertEquals(listOf("loading"), r.probe.log)
      finish() // the data arrived: the loading effect leaves
      r.h.settle()
      r.back()
      assertEquals(0, r.nav.kindController.leakedParks, "${r.nav.kindController.log}")
      assertEquals(listOf("loading"), r.probe.log, "composed by the park, held")
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(listOf("loading", "loading"), r.probe.log, "started at the next visit's release")
    } finally {
      r.close()
    }
  }

  @Test
  fun aPopBeforeTheBindAppliedParksWithAnEmptyRecord() = runTest {
    // The dispatcher is still ARMED at the hold (the bind's recomposition never applied): the visit ran nothing, so
    // what is queued (the unbound key's effect, composed at the prepare and never started) is not a leak, and the
    // entry parks. (S1's first version counted it and disposed the entry: correct but needlessly slow, 4.2.)
    val r = rig { route, probe ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(route) {
        probe += "run ${route?.id}"
        awaitCancellation()
      }
    }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.nav.pop() // same task: no frame between
      r.h.settle()
      assertEquals(0, r.nav.kindController.leakedParks, "${r.nav.kindController.log}")
      assertEquals(1, r.nav.kindController.prepared.size, "parked, not disposed")
      assertEquals(emptyList(), r.probe.log, "nothing ran")
    } finally {
      r.close()
    }
  }

  @Test
  fun aRememberedCoroutineScopeWithNothingLaunchedIsNotALeak() = runTest {
    // The scope's own Job stays active until its composition forgets it; it is not a coroutine.
    val r = rig { route, _ ->
      Leaf("profile:${route?.id}")
      rememberCoroutineScope()
    }
    try {
      r.visit()
      r.back()
      assertEquals(0, r.nav.kindController.leakedParks, "${r.nav.kindController.log}")
      assertEquals(1, r.nav.kindController.prepared.size)
    } finally {
      r.close()
    }
  }

  @Test
  fun aCoroutineLaunchedInARememberedScopeCountsAndCancelledOnesDoNot() = runTest {
    val r = rig { route, probe ->
      Leaf("profile:${route?.id}")
      val scope = rememberCoroutineScope()
      LaunchedEffect(route) {
        if (route != null) {
          val done = scope.launch { probe += "short" }
          done.join()
        }
      }
    }
    try {
      r.visit()
      assertEquals(listOf("short"), r.probe.log)
      r.back()
      assertEquals(0, r.nav.kindController.leakedParks, "a finished coroutine is not a leak: ${r.nav.kindController.log}")
    } finally {
      r.close()
    }
  }
}
