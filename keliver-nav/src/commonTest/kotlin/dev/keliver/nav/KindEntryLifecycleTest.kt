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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

private val LocalDynamic = compositionLocalOf { "none" }
private val LocalStatic = staticCompositionLocalOf { "none" }

/**
 * The life of a prepared simple kind's entry on the real controller and host (NF5 B2 S1, docs/nf5-b2/DESIGN.md 2.3, 3.2):
 * prepare (one call per frame), bind, park, unpark, a tap during a preparation, discard, the composed-park rule, and the
 * invariants I6 (a prepared entry runs no effect) and "inert after a visit".
 */
@OptIn(ExperimentalKeliverNavApi::class)
class KindEntryLifecycleTest {
  /** A profile screen that logs what its effects do: one keyed on the route (the usual), one on nothing. */
  private fun TestScope.rig(effects: Boolean = true, content: (@Composable (KRoute.Profile?) -> Unit)? = null): KindRig {
    lateinit var rig: KindRig
    rig = KindRig(
      this,
      content = content ?: { route ->
        Leaf("profile:${route?.id}")
        if (effects) {
          LaunchedEffect(route) { rig.probe += "keyed ${route?.id}" }
          LaunchedEffect(Unit) { rig.probe += "constant" }
        }
      },
    )
    return rig
  }

  @Test
  fun aCompositionLocalThatChangesReachesAPreparedEntry() = runTest {
    // Ported from the B1 spike's `compositionLocalsReachTheSubCompositionAndFollowTheMain`: the entry's own composition reads
    // the main composition's locals, and follows a change of them while it is still only prepared. A static local too: its
    // change reaches the entry only if the entry's copy of the locals is taken again.
    var value by mutableStateOf("1")
    val r = KindRig(
      this,
      around = { content -> CompositionLocalProvider(LocalDynamic provides value, LocalStatic provides value, content = content) },
    ) { _ -> Leaf("profile:${LocalDynamic.current}:${LocalStatic.current}") }
    try {
      r.prepare()
      assertTrue("profile:1:1" in r.dump, r.dump)
      value = "2"
      r.h.settle()
      assertTrue("profile:2:2" in r.dump, r.dump)
    } finally {
      r.close()
    }
  }

  @Test
  fun aPreparedEntryRecomposesOnlyWhenItReadsWhatChanged() = runTest {
    // The controller's debug counter for a prepared entry that pays for changes it does not show (the spike's
    // `preparedEntriesRecomposeOnlyWhenTheyReadWhatChanges`).
    for (reads in listOf(false, true)) {
      var ticker by mutableStateOf(0)
      val r = KindRig(this) { _ -> Leaf(if (reads) "profile:$ticker" else "profile") }
      try {
        r.prepare()
        r.h.settle()
        val before = r.nav.kindController.preparedRecompositions()
        repeat(3) {
          ticker++
          r.h.settle()
        }
        assertEquals(if (reads) 3L else 0L, r.nav.kindController.preparedRecompositions() - before, "reads=$reads")
      } finally {
        r.close()
      }
    }
  }

  @Test
  fun preparingTakesOneCallPerFrame() = runTest {
    val r = rig()
    try {
      assertEquals("root[stack[entry[S1][epoch(1)[home]]]]", r.dump)
      r.prepare()
      // Frame 1 ran C0 (the entry's start), frame 2 C1 (its content), and nothing after.
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P1][epoch(1)[profile:null]]]]", r.dump)
    } finally {
      r.close()
    }
  }

  @Test
  fun theCallsComeOnePerFrame() = runTest {
    val r = rig()
    try {
      r.nav.kindController.prepare(r.kind)
      r.h.runTasks()
      assertEquals("root[stack[entry[S1][epoch(1)[home]]]]", r.dump, "nothing is composed before a frame")
      r.h.frame()
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P1]]]", r.dump, "C0: the entry's node, no content")
      r.h.frame()
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P1][epoch(1)[profile:null]]]]", r.dump, "C1: its content")
    } finally {
      r.close()
    }
  }

  @Test
  fun aPreparedSimpleKindRunsNoEffectBeforeTheBind() = runTest {
    // I6: composed and applied, but held.
    val r = rig()
    try {
      r.prepare()
      r.h.settle()
      assertEquals(emptyList(), r.probe.log, "no effect runs while the entry is only prepared")
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(setOf("keyed 7", "constant"), r.probe.log.toSet(), "released at the bind")
      assertEquals(2, r.probe.log.size, "the unbound key's block never ran: ${r.probe.log}")
    } finally {
      r.close()
    }
  }

  @Test
  fun bindingKeepsTheNodeAndShowsTheRouteInPlace() = runTest {
    val r = rig()
    try {
      r.prepare()
      val node = r.h.root.all("entry").first { it.state == KeliverNavEntryState.Prepared }
      val profileLeaf = node.all("profile:null").single()
      r.nav.navigate(KRoute.Profile(7))
      assertEquals(KRoute.Profile(7), r.nav.current)
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S2][epoch(2)[profile:7]]]]", r.dump)
      val shown = r.h.root.all("entry").last()
      assertSame(node, shown, "the same host node: already after the stack, so not moved and not recreated (I4b)")
      assertSame(profileLeaf, shown.all("profile:7").single(), "the content's nodes are the prepared ones, updated: no insert, no remove")
    } finally {
      r.close()
    }
  }

  @Test
  fun backParksTheEntryAndTheNextTapBindsItAgainInPlace() = runTest {
    val r = rig()
    try {
      r.prepare()
      val id = r.nav.kindController.prepared.single().nav.id
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertTrue(r.nav.pop())
      r.h.settle()
      assertEquals("root[stack[entry[S1][epoch(1)[home]],entry[P3][epoch(3)[profile:null]]]]", r.dump)
      assertEquals(1, r.nav.kindController.parks)
      assertEquals(0, r.nav.kindController.leakedParks)
      assertEquals(id, r.nav.kindController.prepared.single().nav.id, "the entry's id survives the park")
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S4][epoch(4)[profile:8]]]]", r.dump)
      assertEquals(id, r.nav.entries.last().id, "the same entry rebound")
    } finally {
      r.close()
    }
  }

  @Test
  fun aParkedSimpleKindRunsNothingUntilTheNextBind() = runTest {
    // Inert after a visit: the park held the dispatcher; what the park composition launched waits for the next bind.
    val r = rig()
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      r.h.settle()
      r.h.settle()
      val before = r.probe.log.toList()
      r.h.settle()
      assertEquals(before, r.probe.log, "nothing runs while parked")
      assertFalse(r.probe.log.any { it == "keyed null" }, "the unbound key's block never ran: ${r.probe.log}")
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(before + "keyed 8", r.probe.log, "only the new visit's effect started")
    } finally {
      r.close()
    }
  }

  @Test
  fun aTapDuringThePreparationDropsItAndComposesTheRouteInline() = runTest {
    val r = rig()
    try {
      r.nav.kindController.prepare(r.kind)
      r.h.runTasks()
      r.h.frame() // C0 only
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertTrue(r.nav.kindController.prepared.isEmpty(), "the half-prepared entry is dropped")
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S1][epoch(1)[profile:7]]]]", r.dump, "inline, an ordinary entry")
      assertEquals(listOf("dropped profile Tap 1"), r.recorded.events.filter { it.startsWith("dropped") }, "dropped by the tap after C0")
      r.nav.pop()
      r.h.settle()
      assertEquals("root[stack[entry[S1][epoch(1)[home]]]]", r.dump, "back reaches the list; an inline entry is not parked")
    } finally {
      r.close()
    }
  }

  @Test
  fun aTapWithNothingPreparedComposesInline() = runTest {
    val r = rig()
    try {
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S1][epoch(1)[profile:7]]]]", r.dump)
      assertEquals(listOf("keyed 7", "constant").toSet(), r.probe.log.toSet())
    } finally {
      r.close()
    }
  }

  @Test
  fun discardDropsThePreparedEntry() = runTest {
    val r = rig()
    try {
      r.prepare()
      r.nav.discard(r.kind)
      r.h.settle()
      assertEquals("root[stack[entry[S1][epoch(1)[home]]]]", r.dump)
      assertTrue(r.nav.kindController.prepared.isEmpty())
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S1][epoch(1)[profile:7]]]]", r.dump, "composed fresh")
    } finally {
      r.close()
    }
  }

  @Test
  fun aTapBeforeTheParkComposedComposesTheParkAndThenBinds() = runTest {
    // B1's "coalesced park": the pop and the tap in one task would rebind Profile(7) straight into Profile(8). The tap composes
    // the park first, so the entry is bound (KindQuickRetapTest has what a visit remembered, the leak check and the reveal).
    val r = rig(content = { route ->
      Leaf("profile:${route?.id}")
    })
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      val id = r.nav.entries.last().id
      r.nav.pop()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertEquals(emptyList(), r.recorded.events.filter { it.startsWith("dropped") })
      assertEquals(id, r.nav.entries.last().id, "the kept entry, rebound")
      assertEquals("root[stack[entry[R1][epoch(1)[home]],entry[S4][epoch(4)[profile:8]]]]", r.dump)
    } finally {
      r.close()
    }
  }

  @Test
  fun withoutTheComposedParkRuleACoalescedRebindShowsTheLastVisit() = runTest {
    // The hazard, shown: a presenter-less content that remembers without the route as a key.
    var remembered: String? = null
    val r = rig(content = { route ->
      val kept = androidx.compose.runtime.remember { route?.id?.toString() ?: remembered }
      if (route != null && remembered == null) remembered = kept
      Leaf("profile:$kept")
    })
    try {
      r.nav.kindController.bindOnlyComposedParks = false
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.pop()
      r.nav.navigate(KRoute.Profile(8))
      r.h.settle()
      assertTrue(r.dump.contains("profile:null") || r.dump.contains("profile:7"), "the rebind kept what was remembered: ${r.dump}")
      assertFalse(r.dump.contains("profile:8"), r.dump)
    } finally {
      r.close()
    }
  }

  @Test
  fun oneEntryPerKind() = runTest {
    val r = rig()
    try {
      r.prepare()
      r.nav.kindController.prepare(r.kind)
      assertEquals(1, r.nav.kindController.prepared.size)
      // The kind's second entry (a fresh open while one is prepared) is disposed at its park, not kept.
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.kindController.prepare(r.kind)
      r.h.settle()
      assertEquals(1, r.nav.kindController.prepared.size)
      r.nav.pop()
      r.h.settle()
      assertEquals(1, r.nav.kindController.prepared.size, "the bound entry was disposed at its park: the kind already has one")
    } finally {
      r.close()
    }
  }

  @Test
  fun atMostTwoKindsArePrepared() = runTest {
    val order = KeliverNavKind.simple<KRoute, KRoute.Order>("order", { it as? KRoute.Order }) { Leaf("order") }
    val third = KeliverNavKind.simple<KRoute, KRoute.Profile>("third", { null }) { Leaf("third") }
    val r = KindRig(this, extraKinds = listOf(order, third)) { Leaf("profile:${it?.id}") }
    try {
      r.nav.kindController.prepare(r.kind)
      r.nav.kindController.prepare(order)
      r.nav.kindController.prepare(third)
      assertEquals(2, r.nav.kindController.prepared.size)
    } finally {
      r.close()
    }
  }

  @Test
  fun aParkAlsoRespectsTheCapOfTwoPreparedKinds() = runTest {
    val order = KeliverNavKind.simple<KRoute, KRoute.Order>("order", { it as? KRoute.Order }) { Leaf("order") }
    val plain = KeliverNavKind.simple<KRoute, KRoute.Plain>("plain", { it as? KRoute.Plain }) { Leaf("plain") }
    val r = KindRig(this, extraKinds = listOf(order, plain)) { Leaf("profile:${it?.id}") }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7)) // binds the profile entry: it leaves the prepared set
      r.h.settle()
      r.nav.kindController.prepare(order)
      r.nav.kindController.prepare(plain)
      r.h.settle()
      assertEquals(2, r.nav.kindController.prepared.size, "the other two kinds, at the cap")
      r.nav.pop()
      r.h.settle()
      assertEquals(2, r.nav.kindController.prepared.size, "the cap holds at the park: the profile entry is not kept as a third")
      assertEquals(setOf(order, plain), r.nav.kindController.prepared.map { it.kind }.toSet())
      assertEquals(0, r.nav.kindController.parks)
    } finally {
      r.close()
    }
  }

  @Test
  fun replacingTheStackDisposesABoundKindsEntry() = runTest {
    val r = rig()
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.replaceAll(KRoute.Home)
      r.h.settle()
      assertTrue(r.nav.kindController.prepared.isEmpty(), "disposed, not parked")
      assertEquals("root[stack[entry[S1][epoch(1)[home]]]]", r.dump)
    } finally {
      r.close()
    }
  }

  @Test
  fun anEntryEvictedFromTheRetentionWindowIsAnOrdinaryEntryWhenItReturns() = runTest {
    val r = KindRig(this, retentionDepth = 1) { Leaf("profile:${it?.id}") }
    try {
      r.prepare()
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      r.nav.navigate(KRoute.Plain)
      r.h.settle()
      r.nav.navigate(KRoute.Order(1)) // pushes the profile out of the depth-1 window
      r.h.settle()
      assertNull(r.nav.entries.first { it.route == KRoute.Profile(7) }.kindEntry, "disposed with its slot")
      r.nav.pop()
      r.nav.pop()
      r.h.settle()
      assertEquals(KRoute.Profile(7), r.nav.current)
      assertEquals(1, r.h.root.all("profile:7").size, "composed inline in the ordinary slot")
    } finally {
      r.close()
    }
  }

  @Test
  fun leavingTheHostDisposesThePreparedEntries() = runTest {
    val r = rig()
    try {
      r.prepare()
      assertNotNull(r.nav.kindController.prepared.singleOrNull())
      r.close()
      r.h.runTasks()
      assertTrue(r.nav.kindController.prepared.isEmpty())
    } finally {
      r.close()
    }
  }

  @Test
  fun aNeverFinishedEffectIsNotTheKindsConcernUntilThePark() = runTest {
    // A constant-key effect that never ends, on a screen that was never bound, does not matter: it never ran.
    val r = rig(content = { route ->
      Leaf("profile:${route?.id}")
      LaunchedEffect(Unit) { awaitCancellation() }
    })
    try {
      r.prepare()
      r.h.settle()
      assertEquals(1, r.nav.kindController.prepared.size)
    } finally {
      r.close()
    }
  }
}
