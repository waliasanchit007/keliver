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
package dev.keliver.compose.gatea.composeui.b1

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.nf5.b1.EntryState
import dev.keliver.protocol.ChildrenChange
import dev.keliver.protocol.Create
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * NF5 B1 SECTIONS, first step (docs/nf5-b1/SECTIONS.md): ONE prepared entry of the heavy kind
 * composed as a chrome plus TWO sections, each its own composition (its own recomposer and held
 * effects, the main applier moved to its node), sharing the entry's epoch. Four recomposers feed one
 * applier: the main composition's ([MAIN]), the chrome's ([CHROME]) and the two sections' ([S0],
 * [S1]), each on a frame clock of its own, so a test steps them in ALL 24 orders.
 */
@OptIn(ExperimentalTestApi::class)
class B1SectionsTest {
  private companion object {
    const val MAIN = 0
    const val CHROME = 1
    const val S0 = 2
    const val S1 = 3
    val NAMES = listOf("main", "chrome", "s0", "s1")

    val ORDERS: List<List<Int>> = permutations(listOf(MAIN, CHROME, S0, S1))

    fun permutations(xs: List<Int>): List<List<Int>> =
      if (xs.size <= 1) listOf(xs) else xs.flatMap { x -> permutations(xs - x).map { listOf(x) + it } }
  }

  private fun ComposeUiTest.fixture(): B1Fixture {
    val f = B1Fixture(this, sectioned = true)
    f.guest.clockPerComposition = true
    return f
  }

  /** The four recomposers' frame clocks of the Prepared (or bound) entry: main, chrome, s0, s1. */
  private fun B1Fixture.clocksOf(): List<BroadcastFrameClock> {
    assertEquals(3, guest.clocks.size, "one clock per entry composition: chrome, s0, s1")
    return listOf(guest.clock) + guest.clocks
  }

  /** One guest frame of recomposer [which], its batch applied, and one host frame. */
  private fun B1Fixture.step(which: Int): Drawn {
    assertTrue(guestStep(clocksOf()[which]), "recomposer ${NAMES[which]} had a batch to send")
    return hostFrame()
  }

  /** Prepares the entry stepwise: the chrome's call, then each section's, each with its batch (`calls` of them). */
  private fun B1Fixture.prepareCalls(calls: Int) {
    guest.guestTask { nav.prepare(DetailKind) }
    guestSettle()
    repeat(calls) {
      nav.slice { false }
      guestStep()
      hostFrame()
    }
  }

  private fun B1Fixture.structural(from: Int): List<dev.keliver.protocol.Change> =
    guest.batches.drop(from).flatten().filter { it is Create || it is ChildrenChange }

  @Test
  fun preparedInThreeCallsTheChromeThenEachSectionAndNothingStartsOrShows() = runComposeUiTest {
    val f = fixture()
    try {
      f.guest.guestTask { f.nav.prepare(DetailKind) }
      f.guestSettle()
      val entry = f.nav.prepared.single()
      assertEquals(emptyList(), f.composed, "nothing composed before the first call")
      assertEquals(listOf(), entry.sections?.compositions.orEmpty())

      assertFalse(f.nav.slice { false }, "the chrome's call leaves two sections")
      assertEquals(listOf("chrome:null"), f.composed)
      assertEquals(2, entry.sections!!.compositions.size, "the chrome's apply registered both sections")
      f.guestStep()
      assertEquals(null, f.host.container!!.entry(entry.id)!!.effective, "Pending while a section has no content root")

      assertFalse(f.nav.slice { false }, "section 0's call leaves section 1")
      assertEquals(listOf("chrome:null", "s0:null"), f.composed)
      f.guestStep()
      assertEquals(null, f.host.container!!.entry(entry.id)!!.effective, "still Pending: section 1 has no content root")

      assertTrue(f.nav.slice { false }, "section 1's call completes the preparation")
      assertEquals(listOf("chrome:null", "s0:null", "s1:null"), f.composed)
      f.guestStep()
      f.hostFrame()
      assertEquals(EntryState.Prepared, f.host.container!!.entry(entry.id)!!.effective)

      assertEquals(emptyList(), f.effectStarts, "held: no effect started")
      assertEquals(emptyList(), f.sectionStarts)
      assertTrue(entry.compositions().all { it.held.held && it.held.heldTasks > 0 }, "every composition holds its own effects")
      val texts = f.textsOf(entry.id)
      assertTrue("Summary" in texts && "Part 0" in texts && "Part 1" in texts && "Pay" in texts, "$texts")
      assertTrue(f.drawn().has("row 1"), "the list stays drawn: ${f.drawn()}")
    } finally {
      f.close()
    }
  }

  @Test
  fun eachFrameClockDrivesOnlyItsOwnComposition() = runComposeUiTest {
    val f = fixture()
    try {
      f.prepare()
      val id = f.nav.prepared.single().id
      f.tap("row 1")
      f.guestTasks()
      f.step(MAIN)
      // Only the entry's state moved: no content changed yet.
      assertTrue("Order …" in f.textsOf(id) && "line 0 …" in f.textsOf(id) && "line 1 …" in f.textsOf(id), "${f.textsOf(id)}")
      f.step(S1)
      assertTrue("line 1 of 1" in f.textsOf(id) && "line 0 …" in f.textsOf(id) && "Order …" in f.textsOf(id), "only s1: ${f.textsOf(id)}")
      f.step(CHROME)
      assertTrue("Order 1" in f.textsOf(id) && "line 0 …" in f.textsOf(id), "chrome: ${f.textsOf(id)}")
      f.step(S0)
      assertTrue("line 0 of 1" in f.textsOf(id))
    } finally {
      f.close()
    }
  }

  // I4b

  @Test
  fun i4bBindingFillsBothSectionsInPlaceInEveryOrderAndTheFixedLabelsKeepTheirNodes() {
    for (order in ORDERS) {
      runComposeUiTest {
        val f = fixture()
        try {
          f.prepare()
          val id = f.nav.prepared.single().id
          val before = f.widgetsOf(id)
          val textsBefore = f.textsOf(id)
          val fromBatch = f.guest.batches.size

          f.tap("row 1")
          f.guestTasks()
          for (which in order) f.step(which)
          assertEquals(EntryState.Shown, f.host.container!!.entry(id)!!.effective, "live after all four: $order")
          f.guestSettle()
          f.hostFrame()
          // The data arrives later, section by section: still in place.
          f.loadSection(1, 1, "data B")
          f.hostFrame()
          f.loadSection(0, 1, "data A")
          f.hostFrame()

          val after = f.widgetsOf(id)
          assertEquals(before.size, after.size, "no node added or removed: $order")
          before.zip(after).forEachIndexed { i, (b, a) -> assertSame(b, a, "node $i moved or was replaced: $order") }
          val textsAfter = f.textsOf(id)
          for (fixed in listOf("Summary", "Part 0", "Part 1", "Pay")) {
            assertEquals(textsBefore.indexOf(fixed), textsAfter.indexOf(fixed), "the fixed label '$fixed' kept its place: $order")
          }
          assertTrue("data A" in textsAfter && "data B" in textsAfter && "Order 1" in textsAfter, "$textsAfter")
          assertFalse("loading 0" in textsAfter || "loading 1" in textsAfter, "$textsAfter")

          // On the wire: nothing under the entry was created, added, moved or removed after the tap; the only
          // structural changes are the container's own (its entries reorder: the bound entry becomes the top).
          for (change in f.structural(fromBatch)) {
            assertTrue(change is ChildrenChange && f.guest.widgetOf(change.id) === f.host.container, "structural change below the container: $change in $order")
          }
        } finally {
          f.close()
        }
      }
    }
  }

  // I14

  @Test
  fun i14TheEntrysStateTakesEffectOnlyWhenAllFourRecomposersHaveSentAndALaggardKeepsItPending() {
    for (order in ORDERS) {
      runComposeUiTest {
        val f = fixture()
        try {
          f.prepare()
          val id = f.nav.prepared.single().id
          f.tap("row 1")
          f.guestTasks()
          val entry = f.host.container!!.entry(id)!!
          for ((i, which) in order.withIndex()) {
            val drawn = f.step(which)
            if (i < order.lastIndex) {
              assertNull(entry.effective, "Pending after ${order.take(i + 1).map(NAMES::get)}: ${entry.contentEpochs} ${entry.parsed}")
              assertTrue(drawn.inert, "the revealed shell stays inert while Pending: $order $drawn")
            }
          }
          // The laggard: the last one in the order. Others settle and the host runs on; it stays Pending.
          assertEquals(EntryState.Shown, entry.effective)
          assertFalse(f.hostFrame().inert, "live once every root is at the bound epoch: $order")
        } finally {
          f.close()
        }
      }
    }
  }

  @Test
  fun i14ASectionLaggingAnEpochKeepsTheEntryPendingThroughManyHostFramesAndOtherBatches() = runComposeUiTest {
    val f = fixture()
    try {
      f.prepare()
      val id = f.nav.prepared.single().id
      f.tap("row 1")
      f.guestTasks()
      val entry = f.host.container!!.entry(id)!!
      f.step(MAIN)
      f.step(CHROME)
      f.step(S0)
      // s1 has not sent: its root is still at the old epoch.
      assertEquals(listOf(2, 2, 1), entry.contentEpochs, "chrome and s0 at the bound epoch 2, s1 at 1")
      repeat(5) {
        assertTrue(f.hostFrame().inert)
        assertNull(entry.effective)
      }
      f.guestTasks()
      assertNull(entry.effective)
      f.step(S1)
      assertEquals(EntryState.Shown, entry.effective)
      assertEquals(listOf(2, 2, 2), entry.contentEpochs)
    } finally {
      f.close()
    }
  }

  @Test
  fun i14TheNonRevealingPathKeepsTheListUntilAllFourHaveSent() {
    for (order in ORDERS) {
      runComposeUiTest {
        val f = fixture()
        try {
          f.prepare()
          f.tap("plain 2")
          f.guestTasks()
          for ((i, which) in order.withIndex()) {
            val drawn = f.step(which)
            if (i < order.lastIndex) assertTrue(drawn.has("row 1") && !drawn.inert, "the list while the entry is Pending: $order $drawn")
          }
          val live = f.hostFrame()
          assertTrue(live.has("Order 2") && !live.inert, "$order $live")
        } finally {
          f.close()
        }
      }
    }
  }

  // I12, I13

  @Test
  fun i13ATapBetweenTheSectionsDropsTheEntryAndTheSecondSectionIsNeverComposed() {
    for (calls in 1..2) {
      runComposeUiTest {
        val f = fixture()
        try {
          f.prepareCalls(calls)
          val half = f.nav.prepared.single()
          val compositions = half.compositions()
          assertEquals(3 - calls, compositions.count { !it.isComplete }, "calls=$calls: the chrome and ${calls - 1} section(s) composed")
          val listId = f.drawn().id

          f.tap("row 1")
          assertNull(f.host.reveal, "a half-prepared entry is not revealable")
          assertTrue("revealSkipped(detail, notPrepared)" in f.host.counts, "${f.host.counts}")
          val frames = mutableListOf(f.hostFrame())
          f.guestTasks()
          assertTrue(f.nav.log.any { it.startsWith("tap during a slice: ${half.id} dropped") }, "${f.nav.log}")
          f.guestSettle()
          frames += f.hostFrame()
          frames += f.hostFrame()

          assertFalse("s1:null" in f.composed, "section 1 was never composed (calls=$calls): ${f.composed}")
          assertEquals(calls >= 2, "s0:null" in f.composed)
          assertTrue(compositions.all { it.disposed }, "the half-prepared entry's compositions are all disposed")
          assertEquals(null, f.host.container!!.entry(half.id), "the entry left the container")
          for (frame in frames) assertTrue(frame.id != half.id, "the half-prepared entry was never drawn: $frames")
          assertEquals(listOf(Route.List, Route.Detail(1)), f.guestStack())
          val live = frames.last()
          assertTrue(live.has("Order 1") && live.has("Part 0") && live.has("Part 1") && !live.inert, "composed fresh, whole: $live")
          // Back from the fresh detail reaches the list: the dropped entry is not a back target.
          f.back()
          assertEquals(listId, f.hostFrame().id)
          assertEquals(0, f.dispatcher.activityBacks)
        } finally {
          f.close()
        }
      }
    }
  }

  @Test
  fun i12ACancelBetweenTheSectionsDiscardsTheEntryAndTheSecondSectionIsNeverComposed() = runComposeUiTest {
    val f = fixture()
    try {
      f.prepareCalls(2)
      val half = f.nav.prepared.single()
      val compositions = half.compositions()
      // A cancel for a token nobody started only acks and leaves the preparation alone.
      f.guest.postTask { f.nav.onHostEvent("cancel:9") }
      f.guestTasks()
      assertTrue(f.nav.log.any { it.startsWith("cancel 9 acked") })
      assertEquals(half, f.nav.prepared.single())
      assertTrue(compositions.none { it.disposed })

      // The memory trim (B3's policy) discards the half-prepared kind between the sections' calls.
      f.guest.guestTask { f.nav.discard(DetailKind) }
      f.guestSettle()
      f.hostFrame()
      assertTrue(f.nav.slice { false }, "nothing left to slice")
      f.guestSettle()
      assertFalse("s1:null" in f.composed, "${f.composed}")
      assertTrue(compositions.all { it.disposed })
      assertEquals(null, f.host.container!!.entry(half.id))
      assertTrue(f.drawn().has("row 1"))
      // A later tap composes fresh and whole.
      f.tap("row 1")
      f.guestTasks()
      f.guestSettle()
      val live = f.hostFrame()
      assertTrue(live.has("Order 1") && live.has("Part 1") && !live.inert, "$live")
    } finally {
      f.close()
    }
  }

  @Test
  fun i12ThePreparationContinuesAfterAnUnrelatedCancelAndThenIsRevealable() = runComposeUiTest {
    val f = fixture()
    try {
      f.prepareCalls(1)
      f.guest.postTask { f.nav.onHostEvent("cancel:9") }
      f.guestTasks()
      assertFalse(f.nav.slice { false })
      assertTrue(f.nav.slice { false })
      f.guestStep()
      f.guestStep()
      f.hostFrame()
      f.tap("row 1")
      assertNotNull(f.host.reveal, "all sections prepared: the tap reveals")
    } finally {
      f.close()
    }
  }

  @Test
  fun i12ACancelWhileASectionLagsTheBoundEpochKeepsTheListAndHoldsCancelledUntilEverySectionCaughtUp() {
    for (order in ORDERS) {
      runComposeUiTest {
        val f = fixture()
        try {
          f.prepare()
          val id = f.nav.prepared.single().id
          val listId = f.drawn().id
          f.tap("row 1")
          f.guestTasks()
          // Two recomposers send the bind's changes, then the user goes back before the other two.
          f.step(order[0])
          f.step(order[1])
          f.back()
          assertTrue(f.host.reveal is Reveal.Cancelled, "${f.host.reveal}")
          val frames = mutableListOf(f.hostFrame())
          f.guestTasks()
          val rest = order.drop(2)
          for ((i, which) in rest.withIndex()) {
            frames += f.step(which)
            // Between the steps (before guestSettle): Cancelled holds until the LAST root reaches the ack's epoch.
            if (i < rest.lastIndex) {
              assertTrue(f.host.reveal is Reveal.Cancelled, "still Cancelled while a root lags (after ${NAMES[which]}): $order ${f.host.reveal}")
            }
          }
          f.guestSettle()
          frames += f.hostFrame()
          frames += f.hostFrame()
          for (frame in frames) assertEquals(listId, frame.id, "the list throughout, never the half-bound entry: $order $frames")
          assertNull(f.host.reveal, "the cancel completed once every root reached e_ack: $order")
          assertEquals(1, f.nav.parks, "the entry was parked, not dropped: $order")
          assertEquals(listOf(Route.List), f.guestStack())
          val entry = assertNotNull(f.host.container!!.entry(id), "$order ${f.nav.log} prepared=${f.nav.prepared.map { it.id }} stack=${f.nav.stack.map { it.id }} counts=${f.host.counts}")
          assertEquals(EntryState.Prepared, entry.effective, "parked and Prepared again once every root is at the park's epoch: $order")
        } finally {
          f.close()
        }
      }
    }
  }

  // I6

  @Test
  fun i6EffectsAreHeldPerSectionUntilTheRevealAndReleasedTogetherInEveryOrder() {
    for (order in ORDERS) {
      runComposeUiTest {
        val f = fixture()
        try {
          f.prepare()
          val entry = f.nav.prepared.single()
          val parts = entry.compositions()
          assertEquals(3, parts.size)
          assertEquals(emptyList(), f.effectStarts, "held while Prepared")
          assertTrue(parts.all { it.held.held && it.held.heldTasks > 0 })
          val batchesBefore = f.guest.batches.size

          f.tap("row 1")
          f.guestTasks()
          assertEquals(listOf("chrome", "s0", "s1"), f.effectStarts, "released together by the click's own task, before any frame")
          assertTrue(parts.none { it.held.held })
          assertEquals(batchesBefore, f.guest.batches.size, "no guest frame ran in between")
          assertEquals(emptyList(), f.sectionStarts, "the loads wait for the bind's id")

          for (which in order) f.step(which)
          f.guestSettle()
          val sections = order.filter { it == S0 || it == S1 }.map { "s${it - S0}:1" }
          assertEquals(sections.toSet(), f.sectionStarts.toSet(), "each section's load started once, after its own bind: $order")
          assertEquals(sections, f.sectionStarts, "in the order the sections' batches went: $order")

          // The back parks the entry: every composition holds again at the same moment.
          f.back()
          f.guestTasks()
          assertTrue(parts.all { it.held.held }, "held again at the park")
          f.guestSettle()
          f.hostFrame()
          assertEquals(listOf("chrome", "s0", "s1"), f.effectStarts, "no effect restarted by the park")
        } finally {
          f.close()
        }
      }
    }
  }

  @Test
  fun findingAKeyedEffectRelaunchedHeldAtThePark() = runComposeUiTest {
    // Not a sections problem (the plain entry has it too), found here: an effect keyed on the route
    // that is composed for the unbound key relaunches at the park into the HELD dispatcher; the
    // coroutine is unstarted but active, and the park check counts it: the parked entry is disposed.
    val f = fixture()
    try {
      f.relaunchAtPark = true
      f.prepare()
      f.tap("row 1")
      f.guestTasks()
      f.guestSettle()
      f.back()
      f.guestTasks()
      f.guestSettle()
      assertEquals(1, f.nav.leakedParks, "${f.nav.log}")
    } finally {
      f.close()
    }
  }

  /**
   * KNOWN BROKEN (review of #519, SECTIONS.md "A late section"): pins today's behaviour, which B2 must
   * change. A Section that first appears AFTER the bind (a data-dependent branch) is registered paused
   * (the entry was first composed as Prepared) and nothing ever slices it (`slice()` looks only at
   * entries in `prepared`, and this one is on the stack): its placeholder never gets a content root, so
   * the entry stays Pending for the rest of the visit and the host keeps drawing the list.
   * When B2 fixes it (a section registered on a bound entry composes at once), flip the assertions.
   */
  @Test
  fun aLateSectionNeverComposesAndTheBoundEntryStaysPendingUnderTheList() = runComposeUiTest {
    val f = fixture()
    try {
      f.lateSection = true
      f.prepare()
      val id = f.nav.prepared.single().id
      f.tap("plain 2") // the non-revealing path: the list stays drawn until the entry is effective
      f.guestTasks()
      f.guestSettle()
      repeat(5) { f.hostFrame() }
      val entry = f.host.container!!.entry(id)!!
      assertNull(entry.effective, "BROKEN: still Pending, the late section has no content root: ${entry.contentEpochs}")
      assertTrue(entry.contentEpochs.last() == null, "the late section's placeholder has no content root: ${entry.contentEpochs}")
      assertFalse("s2:2" in f.composed, "BROKEN: the late section was never composed: ${f.composed}")
      assertTrue(f.hostFrame().has("row 1"), "BROKEN: the list is still drawn under the bound entry")
    } finally {
      f.close()
    }
  }

  /**
   * The route rule's hazard, pinned (SECTIONS.md): a composable lambda is updated in place when the
   * chrome recomposes (and then invalidates the section), so a lambda that captures the chrome's `id` is
   * STALE in the section's composition until the chrome has recomposed. With the section stepping before
   * the chrome, its content root is written at the NEW epoch with the OLD data; once the chrome's root
   * is at the epoch too, the host calls the entry effective, and the section shows old data until its
   * own next frame (a window of frames, shown and live: the host cannot see it).
   */
  @Test
  fun aSectionLambdaCapturingTheChromesIdClaimsTheNewEpochWithOldData() = runComposeUiTest {
    val f = fixture()
    try {
      f.captureChromeId = true
      f.prepare()
      val id = f.nav.prepared.single().id
      f.tap("row 1")
      f.guestTasks()
      for (which in listOf(MAIN, S0, S1, CHROME)) f.step(which)
      val entry = f.host.container!!.entry(id)!!
      assertEquals(EntryState.Shown, entry.effective, "the host sees every root at the bound epoch")
      val texts = f.textsOf(id)
      assertTrue("Order 1" in texts && "line 1 of 1" in texts, "the chrome and the route-derived section are bound: $texts")
      assertTrue("line 0 …" in texts && "line 0 of 1" !in texts, "section 0 shows the OLD data under the new epoch, live: $texts")
      assertFalse(f.hostFrame().inert, "and the entry is live")
      // Only the section's next frame (invalidated by the chrome's recomposition) repairs it.
      f.step(S0)
      assertTrue("line 0 of 1" in f.textsOf(id), "${f.textsOf(id)}")
    } finally {
      f.close()
    }
  }

  @Test
  fun i6AnEffectThatOutlivesTheVisitInOneSectionDisposesTheEntryOnlyOnceEveryCompositionComposedThePark() = runComposeUiTest {
    val f = fixture()
    try {
      f.leakySection = 1
      f.prepare()
      val entry = f.nav.prepared.single()
      f.tap("row 1")
      f.guestTasks()
      f.guestSettle()
      f.hostFrame()
      f.back()
      f.guestTasks()
      // The park: the chrome and section 0 compose it, section 1 does not yet: no verdict.
      f.step(MAIN)
      f.step(CHROME)
      f.step(S0)
      assertEquals(0, f.nav.leakedParks, "section 1 has not composed the park yet")
      assertTrue(f.nav.prepared.contains(entry))
      f.step(S1)
      assertEquals(1, f.nav.leakedParks, "${f.nav.log}")
      assertFalse(f.nav.prepared.contains(entry), "the entry is disposed: an effect of the visit is alive in section 1")
    } finally {
      f.close()
    }
  }
}
