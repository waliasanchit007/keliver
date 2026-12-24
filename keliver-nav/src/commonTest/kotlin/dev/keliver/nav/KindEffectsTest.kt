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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.KeliverScreenPresence
import dev.keliver.compose.LocalKeliverScreenPresence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield

/**
 * What a kind's effects do before and after the bind (SHOW_BEFORE_COMPUTE I6) and what happens to an exception one throws
 * (review of PR #542): coroutines are held until the bind, plain effect bodies run at prepare time, a failing effect is
 * reported to the guest scope's handler exactly as on the plain path, and a drop cancels what was held.
 */
@OptIn(ExperimentalKeliverNavApi::class)
class KindEffectsTest {
  private fun TestScope.rig(isolated: Boolean = false, content: @Composable (KRoute.Profile?, Probe) -> Unit): KindRig {
    lateinit var rig: KindRig
    rig = KindRig(this, isolated = isolated) { route -> content(route, rig.probe) }
    return rig
  }

  // --- the screen presence a kind's content reads (design 45.8: what holds its platform commands) ---

  @OptIn(ExperimentalKeliverBackApi::class)
  @Test
  fun aPreparedShellIsNotSeenAndABoundEntryIs() = runTest {
    var presence: KeliverScreenPresence? = null
    val r = rig { route, _ ->
      Leaf("profile:${route?.id}")
      presence = LocalKeliverScreenPresence.current
    }
    try {
      r.prepare()
      val shell = presence!!
      assertFalse(shell.isSeen, "a prepared shell is not seen")
      val visit = shell.visit
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertTrue(shell.isSeen, "bound and shown")
      assertTrue(shell.visit != visit, "the bind is a new visit")
      val bound = shell.visit
      r.nav.pop()
      r.h.settle()
      assertFalse(shell.isSeen, "parked")
      assertTrue(shell.visit != bound, "the park ends the visit, so its held commands are dropped")
    } finally {
      r.close()
    }
  }

  // --- I6: every coroutine builder waits for the bind ---

  @Test
  fun produceStateCollectAsStateSnapshotFlowAndARememberedScopeLaunchWaitForTheBind() = runTest {
    val observed = mutableStateOf(1)
    val r = rig { route, probe ->
      Leaf("profile:${route?.id}")
      val produced by produceState(0) {
        probe += "produce"
        value = 1
      }
      val collected by flow {
        probe += "collect"
        emit(1)
      }.collectAsState(0)
      LaunchedEffect(Unit) {
        snapshotFlow { observed.value }.collect { probe += "snapshotFlow $it" }
      }
      val scope = rememberCoroutineScope()
      DisposableEffect(Unit) {
        probe += "disposable"
        scope.launch { probe += "launched into the remembered scope" }
        onDispose { }
      }
      SideEffect { probe += "side effect" }
      Leaf("seen:$produced:$collected")
    }
    try {
      r.prepare()
      // Plain bodies run at prepare time (I6's second half); not one coroutine has.
      assertEquals(setOf("disposable", "side effect"), r.probe.log.toSet(), "${r.probe.log}")
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(
        setOf("disposable", "side effect", "produce", "collect", "snapshotFlow 1", "launched into the remembered scope"),
        r.probe.log.toSet(),
        "${r.probe.log}",
      )
      assertEquals(1, r.probe.log.count { it == "produce" })
    } finally {
      r.close()
    }
  }

  @Test
  fun aKindPrepareInsideTheContentRunsAtPrepareTime() = runTest {
    // KeliverNavPrepare is a DisposableEffect: a kind's content that contains one prepares the other kind at once.
    val inner = KeliverNavKind.simple<KRoute, KRoute.Order>("order", { it as? KRoute.Order }) { Leaf("order") }
    lateinit var rig: KindRig
    rig = KindRig(this, extraKinds = listOf(inner)) { route ->
      Leaf("profile:${route?.id}")
      KeliverNavPrepare(rig.nav, inner)
    }
    try {
      rig.prepare()
      assertEquals(2, rig.nav.kindController.prepared.size, "the inner prepare ran with the content, before any tap")
    } finally {
      rig.close()
    }
  }

  // --- a drop after the content composed cancels what was held ---

  @Test
  fun aDropAfterTheContentComposedCancelsTheHeldEffects() = runTest {
    val r = rig { route, probe ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(Unit) {
        probe += "ran"
        awaitCancellation()
      }
    }
    try {
      r.prepare()
      val root = r.nav.kindController.prepared.single().compositions.single().effectsRoot
      assertEquals(1, root.children.count { it.isActive }, "the held effect exists, queued")
      r.nav.discard(r.kind)
      r.h.settle()
      assertFalse(root.isActive, "the entry's effect root is cancelled")
      assertTrue(root.children.none { it.isActive }, "and so is what was held under it")
      assertEquals(emptyList(), r.probe.log, "it never started")
    } finally {
      r.close()
    }
  }

  // --- exceptions: reported as on the plain path ---

  private val boom get() = IllegalStateException("boom")

  @Test
  fun anEffectThatThrowsAfterTheBindIsReportedAsOnThePlainPath() = runTest {
    val r = rig(isolated = true) { route, _ ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(route) {
        if (route != null) {
          yield()
          throw boom
        }
      }
    }
    try {
      r.prepare()
      assertEquals(emptyList(), r.h.uncaught.map { it.message })
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(listOf("boom"), r.h.uncaught.map { it.message }, "the guest scope's handler was told")
      assertEquals(plainPathReport(), r.h.uncaught.map { it::class to it.message })
    } finally {
      r.close()
    }
  }

  @Test
  fun anEffectThatThrowsWhileItIsReleasedIsReportedAsOnThePlainPath() = runTest {
    // Composed at the prepare, queued, and it throws the moment the bind releases it.
    val r = rig(isolated = true) { route, _ ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(Unit) { throw boom }
    }
    try {
      r.prepare()
      assertEquals(emptyList(), r.h.uncaught.map { it.message }, "held: nothing thrown yet")
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(plainPathReport(), r.h.uncaught.map { it::class to it.message })
    } finally {
      r.close()
    }
  }

  /** The report of the same failing effect in the main composition (the plain path): what the entries must match. */
  private fun TestScope.plainPathReport(): List<Pair<Any, String?>> {
    val h = KHarness(this, isolated = true)
    try {
      h.setContent { LaunchedEffect(Unit) { throw boom } }
      h.settle()
      return h.uncaught.map { it::class to it.message }
    } finally {
      h.close()
    }
  }

  @Test
  fun thePlainPathReportsTheThrowingEffect() = runTest {
    assertEquals(listOf(IllegalStateException::class to "boom"), plainPathReport())
  }
}
