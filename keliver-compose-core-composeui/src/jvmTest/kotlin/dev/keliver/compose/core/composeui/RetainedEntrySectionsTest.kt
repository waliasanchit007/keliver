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
package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.compose.ExtraContentEpoch as GuestContentEpoch
import dev.keliver.compose.core.compose.ExtraEntrySection as GuestEntrySection
import dev.keliver.compose.core.compose.ExtraRetained as GuestRetained
import dev.keliver.compose.core.compose.ExtraRetainedEntry as GuestRetainedEntry
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * NF5 B0b (docs/SHOW_BEFORE_COMPUTE.md 3.5, I14): an entry's sections in the production retained container, ported from
 * B1's `B1SectionsTest` (the host-relevant cases; docs/nf5-b1/SECTIONS.md). An entry has four senders, each a recomposer of
 * the guest: the main composition (the entry's declared `(state, epoch)`), the entry's chrome (the `ExtraContentEpoch` root)
 * and one per section (`ExtraEntrySection.contentEpoch`). Each is its own apply and its own host frame here, in every one
 * of the 24 orders.
 */
@OptIn(ExperimentalTestApi::class)
class RetainedEntrySectionsTest {
  private class Label(initial: String) : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: KeliverModifier = KeliverModifier
    var text by mutableStateOf(initial)
    override val value: @Composable (Modifier) -> Unit = { incoming -> BasicText(text, incoming) }
  }

  /** The container driven by hand, one call a batch; an entry has a chrome label, and [sections] sections. */
  private class Host {
    val container = ComposeUiExtraRetained()
    private val entries = mutableMapOf<String, ComposeUiExtraRetainedEntry>()
    private val roots = mutableMapOf<String, ComposeUiExtraContentEpoch>()
    private val sections = mutableMapOf<String, MutableList<ComposeUiExtraEntrySection>>()
    private val labels = mutableMapOf<String, MutableList<Label>>()

    /** An entry on top, declaring [state] at [epoch], with no content yet. */
    fun addEntry(key: String, state: Int, epoch: Int) {
      val entry = ComposeUiExtraRetainedEntry()
      entry.key(key)
      entry.hostBack(true)
      entry.state(state)
      entry.epoch(epoch)
      entries[key] = entry
      container.entries.insert(container.entries.widgets.size, entry)
    }

    /** The batch that applies the chrome with [count] sections (each at the unset epoch 0) and its root at [epoch]. */
    fun chrome(key: String, epoch: Int, text: String, count: Int) {
      val root = ComposeUiExtraContentEpoch()
      root.epoch(epoch)
      val chromeLabel = Label(text)
      root.content.insert(0, chromeLabel)
      val ls = mutableListOf(chromeLabel)
      val ss = mutableListOf<ComposeUiExtraEntrySection>()
      for (i in 0 until count) {
        val section = ComposeUiExtraEntrySection()
        section.contentEpoch(0)
        ss += section
        root.content.insert(root.content.widgets.size, section)
      }
      roots[key] = root
      labels[key] = ls
      sections[key] = ss
      entries.getValue(key).content.insert(0, root)
    }

    /** The batch of the chrome's recomposer for a bind or a park: its root's epoch and its own text. */
    fun chromeAt(key: String, epoch: Int, text: String) {
      roots.getValue(key).epoch(epoch)
      labels.getValue(key)[0].text = text
    }

    /** The batch of one section's recomposer: its [contentEpoch] and its content, one label, in place. */
    fun sectionAt(key: String, index: Int, contentEpoch: Int, text: String) {
      val section = sections.getValue(key)[index]
      section.contentEpoch(contentEpoch)
      val ls = labels.getValue(key)
      val existing = ls.getOrNull(index + 1)
      if (existing == null) {
        val label = Label(text)
        ls += label
        section.content.insert(0, label)
      } else {
        existing.text = text
      }
    }

    /** The batch that attaches one more section to the chrome after its first apply. */
    fun addSection(key: String, section: ComposeUiExtraEntrySection) {
      val root = roots.getValue(key)
      root.content.insert(root.content.widgets.size, section)
    }

    /** The batch that adds any widget to the chrome's layout. */
    fun addWidget(key: String, widget: Widget<@Composable (Modifier) -> Unit>) {
      val root = roots.getValue(key)
      root.content.insert(root.content.widgets.size, widget)
    }

    fun removeSection(key: String, index: Int) {
      val root = roots.getValue(key)
      val section = sections.getValue(key)[index]
      root.content.remove(root.content.widgets.indexOf(section), 1)
    }

    fun declare(key: String, state: Int, epoch: Int) {
      entries.getValue(key).state(state)
      entries.getValue(key).epoch(epoch)
    }

    fun effectiveOf(key: String): EffectiveState = container.effectiveState(container.entries.widgets.indexOf(entries.getValue(key)))
  }

  private fun ComposeUiTest.batch(change: () -> Unit) {
    runOnIdle { change() }
    Snapshot.sendApplyNotifications()
    waitForIdle()
  }

  private fun ComposeUiTest.start(host: Host) {
    setContent { host.container.value(Modifier.size(200.dp)) }
  }

  private fun ComposeUiTest.assertDrawn(text: String) = onNodeWithText(text).assertIsDisplayed()

  /** In no frame is [text] placed or drawn. The semantics of a slot lag a frame behind a section's joining; placement does not. */
  private fun ComposeUiTest.assertNotPlaced(vararg texts: String) {
    for (t in texts) {
      onAllNodesWithText(t, useUnmergedTree = true).fetchSemanticsNodes().indices.forEach {
        onAllNodesWithText(t, useUnmergedTree = true)[it].assertIsNotDisplayed()
      }
    }
  }

  private fun ComposeUiTest.assertNoNode(vararg texts: String) {
    for (t in texts) onAllNodesWithText(t).assertCountEquals(0)
  }

  /** `list` shown at epoch 1 with no sections, and `detail` parked (Prepared, 1) with its chrome and two sections at epoch 1. */
  private fun ComposeUiTest.parked(host: Host) {
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.chrome("list", 1, "list", 0)
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.chrome("detail", 1, "Summary", 2)
    host.sectionAt("detail", 0, 1, "part 0 e1")
    host.sectionAt("detail", 1, 1, "part 1 e1")
    start(host)
    assertDrawn("list")
    assertEquals(EffectiveState.Prepared, host.effectiveOf("detail"))
  }

  // the four senders: the main composition's declaration, the chrome's root, and the two sections
  private val steps: List<Pair<String, (Host, Int) -> Unit>> = listOf(
    "main" to { h, e -> h.declare("detail", ENTRY_STATE_SHOWN, e) },
    "chrome" to { h, e -> h.chromeAt("detail", e, "Summary") },
    "s0" to { h, e -> h.sectionAt("detail", 0, e, "part 0 e$e") },
    "s1" to { h, e -> h.sectionAt("detail", 1, e, "part 1 e$e") },
  )

  private fun permutations(xs: List<Int>): List<List<Int>> =
    if (xs.size <= 1) listOf(xs) else xs.flatMap { x -> permutations(xs - x).map { listOf(x) + it } }

  private val orders = permutations(listOf(0, 1, 2, 3))

  @Test
  fun theFixtureHas24Orders() {
    assertEquals(24, orders.size)
  }

  // ---- I14 with sections ------------------------------------------------------------------------------------------

  @Test
  fun aBindIsEffectiveOnlyWhenTheMainDeclarationTheChromeAndEverySectionAgreeInEveryOrder() {
    for (order in orders) {
      runComposeUiTest {
        val host = Host()
        parked(host)
        for ((i, which) in order.withIndex()) {
          batch { steps[which].second(host, 2) }
          if (i < order.lastIndex) {
            assertEquals(EffectiveState.Pending, host.effectiveOf("detail"), "Pending after ${order.take(i + 1).map { steps[it].first }}")
            // The list stays drawn, the half-bound entry never is.
            assertDrawn("list")
            assertNoNode("Summary", "part 0 e2", "part 1 e2", "part 0 e1", "part 1 e1")
          }
        }
        assertEquals(EffectiveState.Shown, host.effectiveOf("detail"), "after all four, order $order")
        assertDrawn("part 0 e2")
        assertDrawn("part 1 e2")
        assertNoNode("list")
      }
    }
  }

  @Test
  fun aSectionLaggingAnEpochKeepsTheEntryPendingThroughManyFramesAndOtherBatches() = runComposeUiTest {
    val host = Host()
    parked(host)
    batch { host.declare("detail", ENTRY_STATE_SHOWN, 2) }
    batch { host.chromeAt("detail", 2, "Summary") }
    batch { host.sectionAt("detail", 0, 2, "part 0 e2") }
    // Section 1 has not sent: the main declaration, the chrome and section 0 are at epoch 2, it is at 1.
    repeat(5) {
      batch { host.sectionAt("detail", 0, 2, "part 0 e2") }
      assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
      assertDrawn("list")
    }
    batch { host.sectionAt("detail", 1, 2, "part 1 e2") }
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
    assertDrawn("part 1 e2")
  }

  @Test
  fun aParkLeavesTheEntryPendingUntilEveryRootReachesTheParkEpochAndTheListIsDrawnThroughout() {
    // A cancel is a park: the guest declares (Prepared, 3) and every root must reach 3 before the entry is Prepared again;
    // the host's drawn entry is the list throughout, never the half-bound entry.
    for (order in orders) {
      runComposeUiTest {
        val host = Host()
        parked(host)
        // The bind's declaration and two of the three content senders reach the host, the rest lag (the user goes back).
        batch { host.declare("detail", ENTRY_STATE_SHOWN, 2) }
        batch { host.chromeAt("detail", 2, "Summary") }
        batch { host.sectionAt("detail", 0, 2, "part 0 e2") }
        assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
        assertDrawn("list")
        // The park: (Prepared, 3) with every root, in some order, last.
        val parkSteps: List<(Host) -> Unit> = listOf(
          { h -> h.declare("detail", ENTRY_STATE_PREPARED, 3) },
          { h -> h.chromeAt("detail", 3, "Summary") },
          { h -> h.sectionAt("detail", 0, 3, "part 0 e3") },
          { h -> h.sectionAt("detail", 1, 3, "part 1 e3") },
        )
        for ((i, which) in order.withIndex()) {
          batch { parkSteps[which](host) }
          if (i < order.lastIndex) {
            assertEquals(EffectiveState.Pending, host.effectiveOf("detail"), "order $order after $i")
            assertDrawn("list")
            assertNoNode("part 0 e2", "part 0 e3", "part 1 e3", "part 1 e2", "Summary")
          }
        }
        assertEquals(EffectiveState.Prepared, host.effectiveOf("detail"), "order $order")
        assertDrawn("list")
        assertNoNode("Summary")
      }
    }
  }

  @Test
  fun theNonRevealingPathKeepsTheListDrawnUntilAllFourHaveSent() {
    // The list is the shown entry the whole time; a detail is bound (non-revealing: only the guest's own batches).
    for (order in orders) {
      runComposeUiTest {
        val host = Host()
        parked(host)
        order.forEachIndexed { i, which ->
          batch { steps[which].second(host, 2) }
          if (i < order.lastIndex) assertDrawn("list")
        }
        assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
        assertDrawn("part 0 e2")
      }
    }
  }

  // ---- The registry ------------------------------------------------------------------------------------------------

  @Test
  fun anEntryWithoutSectionsIsDecidedByItsRootAloneAsInB0() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.chrome("list", 1, "list", 0)
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.chrome("detail", 1, "detail one", 0)
    start(host)
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
    assertDrawn("detail one")
    batch { host.declare("detail", ENTRY_STATE_SHOWN, 2) }
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
    assertDrawn("list")
    batch { host.chromeAt("detail", 2, "detail two") }
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
    assertDrawn("detail two")
  }

  @Test
  fun aSectionNotYetComposedHoldsTheEntryPendingAndASectionAtEpochZeroNeverMatches() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.chrome("list", 1, "list", 0)
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.chrome("detail", 1, "Summary", 1) // the section exists from the chrome's first apply, content-less at 0
    // Frame by frame from the first composition: the content-less section is known before the frame is drawn, so the chrome
    // at the entry's epoch is never drawn alone, not even for one frame.
    mainClock.autoAdvance = false
    start(host)
    repeat(4) {
      assertNotPlaced("Summary")
      mainClock.advanceTimeByFrame()
    }
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
    mainClock.autoAdvance = true
    assertDrawn("list")
    batch { host.sectionAt("detail", 0, 1, "part 0") }
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
    assertDrawn("part 0")
  }

  @Test
  fun anEntryAppliedWithItsChromeAndSectionsInOneBatchIsNeverDrawnInTheFirstFrame() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.chrome("list", 1, "list", 0)
    start(host)
    assertDrawn("list")
    mainClock.autoAdvance = false
    runOnIdle {
      host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
      host.chrome("detail", 1, "Summary", 1)
    }
    Snapshot.sendApplyNotifications()
    repeat(4) {
      mainClock.advanceTimeByFrame()
      assertNotPlaced("Summary")
    }
    mainClock.autoAdvance = true
    assertDrawn("list")
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
  }

  @Test
  fun aSectionDetachedFromTheEntryStopsHoldingItAndASectionNeverComposedNeverDid() = runComposeUiTest {
    val host = Host()
    parked(host)
    batch { host.declare("detail", ENTRY_STATE_SHOWN, 2) }
    batch { host.chromeAt("detail", 2, "Summary") }
    batch { host.sectionAt("detail", 0, 2, "part 0 e2") }
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"), "section 1 lags")
    // The guest removes the lagging section: it does not hold the entry any more.
    batch { host.removeSection("detail", 1) }
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
    assertDrawn("part 0 e2")
  }

  @Test
  fun aSectionAttachedLaterHoldsTheEntryPendingUntilItCatchesUp() = runComposeUiTest {
    // SECTIONS.md's late section (the guest's rule is "every section exists from the first apply"): the host's side is that
    // the entry goes Pending, never drawn with the new section empty, and recovers when the section's epoch arrives.
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.chrome("list", 1, "list", 0)
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.chrome("detail", 1, "Summary", 0)
    start(host)
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
    val late = ComposeUiExtraEntrySection()
    late.contentEpoch(0)
    late.content.insert(0, Label("late part"))
    batch { host.addSection("detail", late) }
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
    assertDrawn("list")
    batch { late.contentEpoch(1) }
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
  }

  /** A widget whose lazy list's second row composes [section] only once scrolled to (the hazard of a section in a lazy item). */
  private class LazyHolder(val section: ComposeUiExtraEntrySection) : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: KeliverModifier = KeliverModifier
    val state = LazyListState()
    override val value: @Composable (Modifier) -> Unit = { incoming ->
      LazyColumn(incoming.size(100.dp), state = state) {
        item { Box(Modifier.size(300.dp)) }
        item { section.value(Modifier) }
      }
    }
  }

  @Test
  fun aSectionComposedByALazyItemJoinsLateAndHoldsTheShownEntryPending() = runComposeUiTest {
    // PINS TODAY'S BEHAVIOUR (B2 requirement: sections are never lazy items; a list kind's rows live inside ONE section):
    // a section a lazy item composes on scroll joins a Shown entry late, so the entry goes Pending until its epoch arrives.
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.chrome("list", 1, "list", 0)
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.chrome("detail", 1, "Summary", 0)
    val lazySection = ComposeUiExtraEntrySection()
    lazySection.contentEpoch(0)
    lazySection.content.insert(0, Label("lazy part"))
    val holder = LazyHolder(lazySection)
    host.addWidget("detail", holder)
    start(host)
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"), "the row is not composed: nothing holds the entry")
    batch { holder.state.requestScrollToItem(1) }
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
    assertDrawn("list")
    batch { lazySection.contentEpoch(1) }
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
  }

  // ---- windows (U86): a window is over everything, so "not placed" does not hide it ----------------------------------

  /** What a dialog holds: every composition of it is counted, so a dialog that is open for one frame is seen. */
  private class Counted(private val text: String) : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: KeliverModifier = KeliverModifier
    var compositions = 0
    override val value: @Composable (Modifier) -> Unit = { incoming ->
      compositions++
      BasicText(text, incoming)
    }
  }

  private fun dialog(content: Widget<@Composable (Modifier) -> Unit>): Widget<@Composable (Modifier) -> Unit> =
    ComposeUiKeliverComposeCoreWidgetFactory().GenDialog1().also {
      it.onDismissRequest { }
      it.content.insert(0, content)
    }

  /** The section composes after the dialog, so the dialog's entry is not yet known to be held when the dialog composes. */
  @Test
  fun aDialogAppliedWithANewSectionIsNotOpenForAFrame() {
    for (inTheFirstFrame in listOf(true, false)) {
      runComposeUiTest {
        val host = Host()
        val inside = Counted("in the dialog")
        val section = ComposeUiExtraEntrySection().also { it.contentEpoch(0) }
        fun attach() {
          host.addWidget("detail", dialog(inside))
          host.addSection("detail", section)
        }
        host.addEntry("list", ENTRY_STATE_RETAINED, 1)
        host.chrome("list", 1, "list", 0)
        host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
        host.chrome("detail", 1, "Summary", 0)
        if (inTheFirstFrame) attach()
        start(host)
        waitForIdle()
        if (!inTheFirstFrame) batch { attach() }
        assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
        assertEquals(0, inside.compositions, "the dialog never opened, first frame: $inTheFirstFrame")
        batch { section.contentEpoch(1) }
        assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
        onNodeWithText("in the dialog").assertIsDisplayed()
      }
    }
  }

  /** A prepared entry with sections, the whole way: its dialog opens with the bind's last sender, in every order, and closes with the park. */
  @Test
  fun aPreparedEntrysDialogOpensOnlyWithItsScreen() {
    for (order in orders) {
      runComposeUiTest {
        val host = Host()
        val inside = Counted("in the dialog")
        parked(host)
        batch { host.addWidget("detail", dialog(inside)) }
        for ((i, which) in order.withIndex()) {
          assertEquals(0, inside.compositions, "not open before the bind's sender $i, order $order")
          batch { steps[which].second(host, 2) }
        }
        onNodeWithText("in the dialog").assertIsDisplayed()
        batch { host.declare("detail", ENTRY_STATE_PREPARED, 3) }
        assertNoNode("in the dialog")
        assertDrawn("list")
        val opened = inside.compositions
        batch { host.chromeAt("detail", 3, "Summary") }
        for (i in 0..1) batch { host.sectionAt("detail", i, 3, "part $i e3") }
        assertEquals(EffectiveState.Prepared, host.effectiveOf("detail"))
        assertNoNode("in the dialog")
        assertEquals(opened, inside.compositions, "nor for a frame while it parks")
      }
    }
  }

  @Test
  fun backSkipsAnEntryALaggingSectionHoldsPending() = runComposeUiTest {
    val host = Host()
    val goneBackTo = mutableListOf<String>()
    host.container.onBack { goneBackTo += it }
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.chrome("list", 1, "list", 0)
    host.addEntry("mid", ENTRY_STATE_RETAINED, 1)
    host.chrome("mid", 1, "mid", 1) // its section has no content: Pending
    host.addEntry("top", ENTRY_STATE_SHOWN, 1)
    host.chrome("top", 1, "top", 0)
    start(host)
    assertEquals(EffectiveState.Pending, host.effectiveOf("mid"))
    assertDrawn("top")
    runOnIdle { assertEquals(true, host.container.goBack()) }
    waitForIdle()
    assertEquals(listOf("list"), goneBackTo)
  }

  @Test
  fun aSectionComposedTwiceIsNotUnregisteredByTheEndOfOneComposition() = runComposeUiTest {
    val sections = EntrySections()
    val section = ComposeUiExtraEntrySection()
    val first = SectionRegistration(sections, section)
    val second = SectionRegistration(sections, section)
    first.onForgotten()
    assertEquals(false, sections.allAt(1), "still registered by the second composition, content-less")
    second.onForgotten()
    assertEquals(true, sections.allAt(1), "no registration left")
  }

  @Test
  fun sectionsOfAnotherEntryNeverHoldThisOne() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.chrome("list", 1, "list", 1) // the list's own section never composes content (0)
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.chrome("detail", 1, "Summary", 1)
    host.sectionAt("detail", 0, 1, "part 0")
    start(host)
    assertEquals(EffectiveState.Pending, host.effectiveOf("list"))
    assertEquals(EffectiveState.Prepared, host.effectiveOf("detail"))
  }

  // ---- Over the real protocol ---------------------------------------------------------------------------------------

  @Test
  fun aGuestWithSectionsOverTheRealProtocolIsDrawnOnlyWhenEverySectionAgrees() = runComposeUiTest {
    val back = HostBack()
    val tap = EventTap()
    var state by mutableStateOf(ENTRY_STATE_PREPARED)
    var entryEpoch by mutableStateOf(1)
    var chromeEpoch by mutableStateOf(1)
    var s0Epoch by mutableStateOf(1)
    var s1Epoch by mutableStateOf(1)
    var s0Text by mutableStateOf("part 0 e1")
    var s1Text by mutableStateOf("part 1 e1")
    val guest = guestOnHost(tap, back) {
      GuestRetained(backHandled = 0, onBack = {}, modifier = GuestModifier.fillMaxSize()) {
        GuestRetainedEntry(key = "list", hostBack = false, state = ENTRY_STATE_RETAINED, epoch = 1) {
          GuestContentEpoch(epoch = 1) { GuestText("list") }
        }
        GuestRetainedEntry(key = "detail", hostBack = true, state = state, epoch = entryEpoch) {
          GuestContentEpoch(epoch = chromeEpoch) {
            GuestText("Summary")
            GuestEntrySection(contentEpoch = s0Epoch) { GuestText(s0Text) }
            GuestEntrySection(contentEpoch = s1Epoch) { GuestText(s1Text) }
          }
        }
      }
    }
    setContent { CompositionLocalProvider(LocalHostBackDispatcher provides back) { guest.root.Render(null) } }
    fun sync() = repeat(3) {
      Snapshot.sendApplyNotifications()
      guest.pump()
      waitForIdle()
    }
    sync()
    assertDrawn("list")
    assertNoNode("Summary", "part 0 e1")
    state = ENTRY_STATE_SHOWN
    entryEpoch = 2
    chromeEpoch = 2
    sync()
    assertDrawn("list")
    s0Epoch = 2
    s0Text = "part 0 e2"
    sync()
    assertDrawn("list") // section 1 still at 1
    assertNoNode("part 0 e2")
    s1Epoch = 2
    s1Text = "part 1 e2"
    sync()
    assertDrawn("part 0 e2")
    assertDrawn("part 1 e2")
    assertNoNode("list")
    guest.close()
  }

  private class HostBack : HostBackDispatcher {
    override fun onBackPressed() {}

    override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable =
      object : Cancellable {
        override fun cancel() {}
      }
  }
}
