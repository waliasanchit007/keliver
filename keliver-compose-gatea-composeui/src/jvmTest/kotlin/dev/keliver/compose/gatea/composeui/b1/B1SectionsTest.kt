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
import dev.keliver.nf5.b1.B1NavEntry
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
 * NF5 B1 SECTIONS (docs/nf5-b1/SECTIONS.md): ONE prepared entry composed as a chrome plus N sections,
 * each its own composition (its own recomposer and held effects, the main applier moved to its node),
 * sharing the entry's epoch. N+2 recomposers feed one applier: the main composition's ([MAIN]), the
 * chrome's ([CHROME]) and the sections' ([S0] and up), each on a frame clock of its own, so a test steps
 * them in EVERY order (24 for two sections, 120 for three).
 *
 * One suite, several runs ([B1SectionsTest]: the heavy kind, a chrome with fixed labels and two sections;
 * [B1ListSectionsTest]: the list kind, a skeleton chrome with a frame section and one section of rows,
 * and [B1ListSectionsWideTest] with two; [B1LazySectionsTest] and [B1LazyListSectionsTest]: the same with
 * each section's composition created at its own call). Tests that differ between the runs say so.
 */
@OptIn(ExperimentalTestApi::class)
abstract class B1SectionsTestBase(
  /** The list kind: a skeleton chrome (placeholders only), the frame in section 0, rows in the rest. */
  private val list: Boolean,
  /** Each section's composition is created at its own call (B1Env.lazySections). */
  private val lazy: Boolean,
  /** The list kind's row sections after the frame section. */
  private val rowSections: Int = 1,
) {
  /** How many sections the entry has: the heavy kind's two, the list kind's frame and its row sections. */
  private val n = if (list) 1 + rowSections else 2

  private companion object {
    const val MAIN = 0
    const val CHROME = 1
    const val S0 = 2

    fun permutations(xs: List<Int>): List<List<Int>> =
      if (xs.size <= 1) listOf(xs) else xs.flatMap { x -> permutations(xs - x).map { listOf(x) + it } }
  }

  private val names = listOf("main", "chrome") + (0 until n).map { "s$it" }

  /**
   * The orders the recomposers step in: every one up to four recomposers (24) or five (120 is more than the 512 MB
   * test JVM holds across the suite's loops, so it is not run). With more: EVERY order of the main composition, the
   * chrome and the frame section (the three that take part in the bind's own state: 6), each with six seeded
   * random placements of the row sections among them (36 orders in all, the same on every run).
   */
  private val orders: List<List<Int>> = if (n + 2 <= 4) {
    permutations((0 until n + 2).toList())
  } else {
    val random = kotlin.random.Random(534)
    permutations(listOf(MAIN, CHROME, S0)).flatMap { base ->
      List(6) {
        val rows = (S0 + 1 until n + 2).toMutableList()
        val order = base.toMutableList()
        while (rows.isNotEmpty()) order.add(random.nextInt(order.size + 1), rows.removeAt(random.nextInt(rows.size)))
        order
      }
    }
  }

  /** The last section's recomposer. */
  private val last = S0 + n - 1

  private fun ComposeUiTest.fixture(): B1Fixture {
    val f = B1Fixture(this, sectioned = true, listKind = list, rowSections = rowSections, lazySections = lazy)
    f.guest.clockPerComposition = true
    return f
  }

  /** The N+2 recomposers' frame clocks of the Prepared (or bound) entry: main, chrome, s0, s1, ... */
  private fun B1Fixture.clocksOf(): List<BroadcastFrameClock> {
    assertEquals(n + 1, guest.clocks.size, "one clock per entry composition: chrome and $n sections")
    return listOf(guest.clock) + guest.clocks
  }

  /** One guest frame of recomposer [which], its batch applied, and one host frame. */
  private fun B1Fixture.step(which: Int): Drawn {
    assertTrue(guestStep(clocksOf()[which]), "recomposer ${names[which]} had a batch to send")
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

  /** The entry's compositions not composed and applied yet: the chrome, and each section, created or not. */
  private fun B1NavEntry<Route>.unfinished(): Int =
    (if (composition?.isComplete == false) 1 else 0) + (sections?.pendingCount() ?: 0)

  private fun B1Fixture.structural(from: Int): List<dev.keliver.protocol.Change> =
    guest.batches.drop(from).flatten().filter { it is Create || it is ChildrenChange }

  /** Every text the sections show, bound: `line k of id`. */
  private fun bound(id: Int) = (0 until n).map { "line $it of $id" }

  @Test
  fun preparedInCallsTheChromeThenEachSectionAndNothingStartsOrShows() = runComposeUiTest {
    val f = fixture()
    try {
      f.guest.guestTask { f.nav.prepare(DetailKind) }
      f.guestSettle()
      val entry = f.nav.prepared.single()
      assertEquals(emptyList(), f.composed, "nothing composed before the first call")
      assertEquals(listOf(), entry.sections?.compositions.orEmpty())

      assertFalse(f.nav.slice { false }, "the chrome's call leaves $n sections")
      assertEquals(listOf("chrome:null"), f.composed)
      assertEquals(n, entry.sections!!.pendingCount(), "the chrome's apply registered every section")
      assertEquals(
        if (lazy) 0 else n,
        entry.sections!!.compositions.size,
        "lazy: no section's composition exists yet; eager: all of them, from the chrome's apply",
      )
      f.guestStep()
      assertEquals(null, f.host.container!!.entry(entry.id)!!.effective, "Pending while a section has no content root")

      for (k in 0 until n) {
        val done = f.nav.slice { false }
        assertEquals(k == n - 1, done, "section $k's call${if (k == n - 1) " completes the preparation" else " leaves more"}")
        assertEquals(listOf("chrome:null") + (0..k).map { "s$it:null" }, f.composed)
        assertEquals(if (lazy) k + 1 else n, entry.sections!!.compositions.size, "lazy: created at its own call")
        f.guestStep()
        if (k < n - 1) {
          assertEquals(null, f.host.container!!.entry(entry.id)!!.effective, "still Pending: section ${k + 1} has no content root")
        }
      }
      f.hostFrame()
      assertEquals(EntryState.Prepared, f.host.container!!.entry(entry.id)!!.effective)

      assertEquals(emptyList(), f.effectStarts, "held: no effect started")
      assertEquals(emptyList(), f.sectionStarts)
      assertTrue(entry.compositions().all { it.held.held && it.held.heldTasks > 0 }, "every composition holds its own effects")
      val texts = f.textsOf(entry.id)
      assertTrue("Summary" in texts && "Pay" in texts && (0 until n).all { "Part $it" in texts }, "$texts")
      assertTrue(f.drawn().has("row 1"), "the list stays drawn: ${f.drawn()}")
      if (list) {
        // The skeleton rule: the chrome places one placeholder per section, and every text of the entry is
        // under one of them (the chrome's own composition has no text: the fixture's DetailListKind emits none).
        val host = f.host.container!!.entry(entry.id)!!
        assertEquals(n, host.sectionEntries().size)
        assertEquals(f.textsOf(entry.id).size, host.sectionEntries().sumOf { f.textsUnder(it).size }, "every text is in a section")
      }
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
      val before = f.textsOf(id)
      assertTrue("Order …" in before && (0 until n).all { "line $it …" in before }, "$before")
      f.step(last)
      val afterLast = f.textsOf(id)
      assertTrue("line ${n - 1} of 1" in afterLast && "line 0 …" in afterLast && "Order …" in afterLast, "only the last section: $afterLast")
      f.step(CHROME)
      val afterChrome = f.textsOf(id)
      if (list) {
        // The skeleton chrome has nothing bound: its frame changes no text; "Order" is the frame section's.
        assertTrue("Order …" in afterChrome && "line 0 …" in afterChrome, "chrome: $afterChrome")
      } else {
        assertTrue("Order 1" in afterChrome && "line 0 …" in afterChrome, "chrome: $afterChrome")
      }
      f.step(S0)
      assertTrue("line 0 of 1" in f.textsOf(id))
      if (list) assertTrue("Order 1" in f.textsOf(id), "the frame section carries the title")
    } finally {
      f.close()
    }
  }

  // I4b

  @Test
  fun i4bBindingFillsEverySectionInPlaceInEveryOrderAndTheFixedLabelsKeepTheirNodes() {
    for (order in orders) {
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
          assertEquals(EntryState.Shown, f.host.container!!.entry(id)!!.effective, "live after all ${n + 2}: $order")
          f.guestSettle()
          f.hostFrame()
          // The data arrives later, section by section (last first): still in place.
          for (k in n - 1 downTo 0) {
            f.loadSection(k, 1, "data $k")
            f.hostFrame()
          }

          val after = f.widgetsOf(id)
          assertEquals(before.size, after.size, "no node added or removed: $order")
          before.zip(after).forEachIndexed { i, (b, a) -> assertSame(b, a, "node $i moved or was replaced: $order") }
          val textsAfter = f.textsOf(id)
          for (fixed in listOf("Summary", "Pay") + (0 until n).map { "Part $it" }) {
            assertEquals(textsBefore.indexOf(fixed), textsAfter.indexOf(fixed), "the fixed label '$fixed' kept its place: $order")
          }
          assertTrue((0 until n).all { "data $it" in textsAfter } && "Order 1" in textsAfter, "$textsAfter")
          assertFalse((0 until n).any { "loading $it" in textsAfter }, "$textsAfter")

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
  fun i14TheEntrysStateTakesEffectOnlyWhenAllRecomposersHaveSentAndALaggardKeepsItPending() {
    for (order in orders) {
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
              assertNull(entry.effective, "Pending after ${order.take(i + 1).map(names::get)}: ${entry.contentEpochs} ${entry.parsed}")
              assertTrue(drawn.inert, "the revealed shell stays inert while Pending: $order $drawn")
            }
          }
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
      for (k in 0 until n - 1) f.step(S0 + k)
      // the last section has not sent: its root is still at the old epoch.
      assertEquals(List(n) { 2 } + 1, entry.contentEpochs, "all but the last at the bound epoch 2, the last at 1")
      repeat(5) {
        assertTrue(f.hostFrame().inert)
        assertNull(entry.effective)
      }
      f.guestTasks()
      assertNull(entry.effective)
      f.step(last)
      assertEquals(EntryState.Shown, entry.effective)
      assertEquals(List(n + 1) { 2 }, entry.contentEpochs)
    } finally {
      f.close()
    }
  }

  @Test
  fun i14TheNonRevealingPathKeepsTheListUntilAllHaveSent() {
    for (order in orders) {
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
  fun i13ATapBetweenTheSectionsDropsTheEntryAndTheLastSectionIsNeverComposed() {
    for (calls in 1..n) {
      runComposeUiTest {
        val f = fixture()
        try {
          f.prepareCalls(calls)
          val half = f.nav.prepared.single()
          val compositions = half.compositions()
          assertEquals(n + 1 - calls, half.unfinished(), "calls=$calls: the chrome and ${calls - 1} section(s) composed")
          if (lazy) {
            assertEquals(calls, compositions.size, "lazy: only the composed compositions exist (the chrome and ${calls - 1} section(s))")
          }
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

          assertFalse("s${n - 1}:null" in f.composed, "the last section was never composed (calls=$calls): ${f.composed}")
          for (k in 0 until n) assertEquals(calls >= k + 2, "s$k:null" in f.composed, "section $k composed iff its call ran (calls=$calls)")
          assertTrue(compositions.all { it.disposed }, "the half-prepared entry's compositions are all disposed")
          assertEquals(null, f.host.container!!.entry(half.id), "the entry left the container")
          for (frame in frames) assertTrue(frame.id != half.id, "the half-prepared entry was never drawn: $frames")
          assertEquals(listOf(Route.List, Route.Detail(1)), f.guestStack())
          val live = frames.last()
          assertTrue(live.has("Order 1") && (0 until n).all { live.has("Part $it") } && !live.inert, "composed fresh, whole: $live")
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
  fun i12ACancelBetweenTheSectionsDiscardsTheEntryAndTheLaterSectionsAreNeverComposed() = runComposeUiTest {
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
      assertTrue(live.has("Order 1") && live.has("Part ${n - 1}") && !live.inert, "$live")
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
      repeat(n - 1) { assertFalse(f.nav.slice { false }) }
      assertTrue(f.nav.slice { false })
      repeat(n) { f.guestStep() }
      f.hostFrame()
      f.tap("row 1")
      assertNotNull(f.host.reveal, "all sections prepared: the tap reveals")
    } finally {
      f.close()
    }
  }

  @Test
  fun i12ACancelWhileASectionLagsTheBoundEpochKeepsTheListAndHoldsCancelledUntilEverySectionCaughtUp() {
    for (order in orders) {
      runComposeUiTest {
        val f = fixture()
        try {
          f.prepare()
          val id = f.nav.prepared.single().id
          val listId = f.drawn().id
          f.tap("row 1")
          f.guestTasks()
          // Two recomposers send the bind's changes, then the user goes back before the others.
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
              assertTrue(f.host.reveal is Reveal.Cancelled, "still Cancelled while a root lags (after ${names[which]}): $order ${f.host.reveal}")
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
    for (order in orders) {
      runComposeUiTest {
        val f = fixture()
        try {
          f.prepare()
          val entry = f.nav.prepared.single()
          val parts = entry.compositions()
          assertEquals(n + 1, parts.size)
          assertEquals(emptyList(), f.effectStarts, "held while Prepared")
          assertTrue(parts.all { it.held.held && it.held.heldTasks > 0 })
          val batchesBefore = f.guest.batches.size

          f.tap("row 1")
          f.guestTasks()
          val all = listOf("chrome") + (0 until n).map { "s$it" }
          assertEquals(all, f.effectStarts, "released together by the click's own task, before any frame")
          assertTrue(parts.none { it.held.held })
          assertEquals(batchesBefore, f.guest.batches.size, "no guest frame ran in between")
          assertEquals(emptyList(), f.sectionStarts, "the loads wait for the bind's id")

          for (which in order) f.step(which)
          f.guestSettle()
          val sections = order.filter { it >= S0 }.map { "s${it - S0}:1" }
          assertEquals(sections.toSet(), f.sectionStarts.toSet(), "each section's load started once, after its own bind: $order")
          assertEquals(sections, f.sectionStarts, "in the order the sections' batches went: $order")

          // The back parks the entry: every composition holds again at the same moment.
          f.back()
          f.guestTasks()
          assertTrue(parts.all { it.held.held }, "held again at the park")
          f.guestSettle()
          f.hostFrame()
          assertEquals(all, f.effectStarts, "no effect restarted by the park")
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
   * (With lazy creation the late section is registered the same way, never created, never composed.)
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
      assertFalse("s$n:2" in f.composed, "BROKEN: the late section was never composed: ${f.composed}")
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
      for (which in listOf(MAIN) + (S0..last) + CHROME) f.step(which)
      val entry = f.host.container!!.entry(id)!!
      assertEquals(EntryState.Shown, entry.effective, "the host sees every root at the bound epoch")
      val texts = f.textsOf(id)
      assertTrue("Order 1" in texts && "line ${n - 1} of 1" in texts, "the chrome (or the frame section) and the route-derived sections are bound: $texts")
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
      f.leakySection = n - 1
      f.prepare()
      val entry = f.nav.prepared.single()
      f.tap("row 1")
      f.guestTasks()
      f.guestSettle()
      f.hostFrame()
      f.back()
      f.guestTasks()
      // The park: every composition but the leaky last section composes it: no verdict.
      f.step(MAIN)
      f.step(CHROME)
      for (k in 0 until n - 1) f.step(S0 + k)
      assertEquals(0, f.nav.leakedParks, "the last section has not composed the park yet")
      assertTrue(f.nav.prepared.contains(entry))
      f.step(last)
      assertEquals(1, f.nav.leakedParks, "${f.nav.log}")
      assertFalse(f.nav.prepared.contains(entry), "the entry is disposed: an effect of the visit is alive in section ${n - 1}")
    } finally {
      f.close()
    }
  }
}

/** The heavy kind: a chrome with fixed labels and two sections, eager creation (SECTIONS.md's first step). */
@OptIn(ExperimentalTestApi::class)
class B1SectionsTest : B1SectionsTestBase(list = false, lazy = false)

/** The list kind: a skeleton chrome, the frame as section 0 and one section of rows: four recomposers, the same 24 orders. */
@OptIn(ExperimentalTestApi::class)
class B1ListSectionsTest : B1SectionsTestBase(list = true, lazy = false)

/** The heavy kind with each section's composition created at its own call. */
@OptIn(ExperimentalTestApi::class)
class B1LazySectionsTest : B1SectionsTestBase(list = false, lazy = true)

/**
 * The MEASURED list shape: the frame and FOUR row sections (SECTIONS.md, "The list kind"): six recomposers, 720 orders
 * are too many for the test JVM, so 36 (every order of the main composition, the chrome and the frame, each with six
 * seeded placements of the row sections: see [B1SectionsTestBase]'s `orders`).
 */
@OptIn(ExperimentalTestApi::class)
class B1ListMeasuredShapeSectionsTest : B1SectionsTestBase(list = true, lazy = false, rowSections = 4)

/** The list kind with each section's composition created at its own call. */
@OptIn(ExperimentalTestApi::class)
class B1LazyListSectionsTest : B1SectionsTestBase(list = true, lazy = true)
