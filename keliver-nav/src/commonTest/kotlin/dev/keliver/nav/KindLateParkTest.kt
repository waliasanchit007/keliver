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

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/**
 * A popped entry that is kept is told so one frame after the pop: the back's frame composes the list only, and the content
 * composes the shell in the next one.
 */
class KindLateParkTest {
  /** What the content composed, one line per composition. */
  private val composed = mutableListOf<String>()

  private fun TestScope.rig(other: () -> Int = { 0 }): KindRig {
    lateinit var rig: KindRig
    rig = KindRig(this) { route ->
      composed += "profile:${route?.id} other=${other()}"
      Leaf("profile:${route?.id}")
      LaunchedEffect(route) {
        rig.probe += "run ${route?.id}"
        awaitCancellation()
      }
      LaunchedOnceShown(route?.id) { rig.probe += "shown ${route?.id}" }
    }
    return rig
  }

  private fun KindRig.open(id: Int) {
    prepare()
    nav.navigate(KRoute.Profile(id))
    h.settle()
    composed.clear()
  }

  private fun KindRig.dropped(): List<String> = recorded.events.filter { it.startsWith("dropped") }

  @Test
  fun theBacksFrameDoesNotComposeThePoppedContent() = runTest {
    val r = rig()
    try {
      r.open(7)
      r.nav.pop()
      r.h.frame()
      // The entry is declared Prepared at its new epoch at once; the content is still the old epoch's, so no host draws it.
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P3][epoch(2)[profile:7]]]]", r.dump)
      assertEquals(emptyList(), composed, "the back's frame composed the content")
      // The next frame tells the content; its own recomposer composes it in the one after.
      r.h.frame()
      r.h.frame()
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P3][epoch(3)[profile:null]]]]", r.dump)
      assertEquals(listOf("profile:null other=0"), composed)
      r.h.settle()
      assertEquals(listOf("run 7", "shown 7"), r.probe.log, "nothing of the visit ran again, and nothing of the shell")
      assertEquals(1, r.nav.kindController.parks)
      assertEquals(0, r.nav.kindController.leakedParks)
      assertEquals(emptyList(), r.dropped())
      assertEquals(0, r.nav.kindController.preparedRecompositions())
    } finally {
      r.close()
    }
  }

  @Test
  fun aContentThatRecomposesForItsOwnStateBeforeItIsToldStillSeesTheVisit() = runTest {
    var other by mutableStateOf(0)
    val r = rig(other = { other })
    try {
      r.open(7)
      r.nav.pop()
      other = 1
      r.h.frame()
      assertEquals(listOf("profile:7 other=1"), composed, "the old route: the park is not composed yet")
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P3][epoch(2)[profile:7]]]]", r.dump)
      r.h.settle()
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P3][epoch(3)[profile:null]]]]", r.dump)
      assertEquals(listOf("run 7", "shown 7"), r.probe.log, "no effect of the visit started again")
      assertEquals(0, r.nav.kindController.leakedParks)
      assertEquals(1, r.nav.kindController.prepared.size)
    } finally {
      r.close()
    }
  }

  @Test
  fun anEffectCreatedBetweenThePopAndTheTellIsTheVisitsAndALeakIfTheParkKeepsIt() = runTest {
    // Not keyed on the route, created with the visit's: kept, it would be released at the next bind and run "late 7" for item 8.
    var other by mutableStateOf(0)
    lateinit var r: KindRig
    r = KindRig(this) { route ->
      Leaf("profile:${route?.id}")
      if (other == 1) {
        LaunchedEffect(Unit) {
          r.probe += "late ${route?.id}"
          awaitCancellation()
        }
      }
    }
    try {
      r.open(7)
      r.nav.pop()
      other = 1
      r.h.settle()
      assertEquals(1, r.nav.kindController.leakedParks)
      assertEquals(1, r.dropped().count { it.startsWith("dropped profile LeakedPark") }, "${r.dropped()}")
      assertEquals("root[stack[entry[S1][epoch(1)[home]]]]", r.dump, "disposed, not kept")
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(listOf("late 8"), r.probe.log, "the effect of item 7 never ran under item 8")
    } finally {
      r.close()
    }
  }

  @Test
  fun aRouteKeyedEffectCreatedBetweenThePopAndTheTellIsNotALeak() = runTest {
    // The same window, keyed on the route as the kinds' rule says: the park's composition cancels it, and the entry is kept.
    var other by mutableStateOf(0)
    lateinit var r: KindRig
    r = KindRig(this) { route ->
      Leaf("profile:${route?.id}")
      if (other == 1) {
        LaunchedEffect(route) {
          r.probe += "late ${route?.id}"
          awaitCancellation()
        }
      }
    }
    try {
      r.open(7)
      r.nav.pop()
      other = 1
      r.h.settle()
      assertEquals(0, r.nav.kindController.leakedParks)
      assertEquals(1, r.nav.kindController.prepared.size)
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(listOf("late 8"), r.probe.log)
    } finally {
      r.close()
    }
  }

  @Test
  fun aTapOnTheSameRowBeforeTheContentIsToldComposesFresh() = runTest {
    // As a tap in the pop's own task always did: the park has not composed, so the entry is not bound again.
    val r = rig()
    try {
      r.open(7)
      r.nav.pop()
      r.h.frame()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(1, r.dropped().count { it.startsWith("dropped profile Tap") }, "${r.dropped()}")
      assertTrue(r.dump.endsWith("[epoch(1)[profile:7]]]]"), r.dump)
      assertEquals(0, r.nav.kindController.prepared.size)
    } finally {
      r.close()
    }
  }

  @Test
  fun aKindDiscardedBeforeItsContentIsToldIsDisposedAndNothingWaitsForAFrame() = runTest {
    val r = rig()
    try {
      r.open(7)
      r.nav.pop()
      r.h.frame()
      assertTrue(r.nav.kindController.hasUntold())
      r.nav.discard(r.kind)
      r.h.settle()
      assertFalse(r.nav.kindController.hasUntold())
      assertEquals("root[stack[entry[S1][epoch(1)[home]]]]", r.dump)
      assertEquals(1, r.dropped().count { it.startsWith("dropped profile Discarded") }, "${r.dropped()}")
      assertEquals(emptyList(), composed, "the content of a discarded entry composed")
      assertEquals(listOf("run 7", "shown 7"), r.probe.log)
      assertFalse(r.h.framesAsked, "the driver waits for no frame")
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(listOf("run 7", "shown 7", "run 8", "shown 8"), r.probe.log, "the next tap composes fresh")
    } finally {
      r.close()
    }
  }

  @Test
  fun aHostThatLeavesBeforeTheContentIsToldDisposesItAndNothingWaitsForAFrame() = runTest {
    val r = rig()
    try {
      r.open(7)
      r.nav.pop()
      r.h.frame()
      assertTrue(r.nav.kindController.hasUntold())
      r.hostShown = false
      r.h.settle()
      assertFalse(r.nav.kindController.hasUntold())
      assertEquals("root", r.dump)
      assertEquals(1, r.dropped().count { it.startsWith("dropped profile HostLeft") }, "${r.dropped()}")
      assertEquals(emptyList(), composed, "the content of an entry whose host left composed")
      assertEquals(listOf("run 7", "shown 7"), r.probe.log)
      assertEquals(0, r.nav.kindController.leakedParks)
      assertFalse(r.h.framesAsked, "the driver waits for no frame")
    } finally {
      r.close()
    }
  }

  /** Home, a profile and an order (a second kind) on the stack, both bound from prepared entries. */
  private fun TestScope.twoKinds(): KindRig {
    val order = KeliverNavKind.simple<KRoute, KRoute.Order>("order", { it as? KRoute.Order }) { route -> Leaf("order:${route?.id}") }
    val r = KindRig(this, extraKinds = listOf(order)) { route -> Leaf("profile:${route?.id}") }
    r.prepare()
    r.nav.kindController.prepare(order)
    r.h.settle()
    r.nav.navigate(KRoute.Profile(7))
    r.h.settle()
    r.nav.navigate(KRoute.Order(3))
    r.h.settle()
    assertEquals(emptyList(), r.dropped(), "both were bound")
    return r
  }

  private fun KindRig.assertBothTold() {
    h.settle()
    assertFalse(nav.kindController.hasUntold())
    assertEquals(2, nav.kindController.prepared.size)
    assertTrue("[order:null]" in dump && "[profile:null]" in dump, dump)
    assertEquals(2, nav.kindController.parks)
    assertEquals(0, nav.kindController.leakedParks)
    assertFalse(h.framesAsked, "nothing waits for a frame once both are told")
    nav.navigate(KRoute.Profile(8))
    h.settle()
    nav.navigate(KRoute.Order(4))
    h.settle()
    assertEquals(emptyList(), dropped(), "both kept entries are bound again")
    assertTrue("[profile:8]" in dump && "[order:4]" in dump, dump)
  }

  @Test
  fun aSecondKindPoppedInTheFrameThatToldTheFirstIsToldToo() = runTest {
    // The pop runs in that frame's callback, right after the tell: no composition of the host sees "nothing untold" between.
    val r = twoKinds()
    try {
      r.nav.pop()
      r.h.frame()
      r.h.inNextFrame {
        assertFalse(r.nav.kindController.hasUntold(), "the first was told in this frame, before this callback")
        r.nav.pop()
      }
      r.h.frame()
      assertTrue("[profile:7]" in r.dump, "the second waits for a frame of its own: ${r.dump}")
      r.assertBothTold()
    } finally {
      r.close()
    }
  }

  @Test
  fun aSecondKindPoppedInTheTaskAfterTheTellIsToldToo() = runTest {
    val r = twoKinds()
    try {
      r.nav.pop()
      r.h.frame()
      r.h.frame() // tells the first; the host has not composed since
      r.nav.pop()
      r.h.frame()
      assertTrue("[profile:7]" in r.dump, "the back's frame composed the popped content: ${r.dump}")
      r.assertBothTold()
    } finally {
      r.close()
    }
  }

  @Test
  fun aSecondKindPoppedBeforeTheFirstIsToldGetsAFrameOfItsOwn() = runTest {
    val r = twoKinds()
    try {
      r.nav.pop()
      r.h.frame()
      r.nav.pop()
      r.h.frame()
      assertTrue("[profile:7]" in r.dump, "the back's frame composed the popped content: ${r.dump}")
      r.assertBothTold()
    } finally {
      r.close()
    }
  }

  @Test
  fun theNextTapAfterTheContentIsToldBindsTheKeptEntry() = runTest {
    val r = rig()
    try {
      r.open(7)
      r.nav.pop()
      r.h.frame()
      r.h.frame()
      r.h.frame()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S4][epoch(4)[profile:8]]]]", r.dump)
      assertEquals(listOf("run 7", "shown 7", "run 8", "shown 8"), r.probe.log)
      assertEquals(emptyList(), r.dropped())
    } finally {
      r.close()
    }
  }
}
