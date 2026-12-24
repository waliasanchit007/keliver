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

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.down
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.core.compose.ExtraContentEpoch as GuestContentEpoch
import dev.keliver.compose.core.compose.ExtraRetained as GuestRetained
import dev.keliver.compose.core.compose.ExtraRetainedEntry as GuestRetainedEntry
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.widget.Widget
import dev.keliver.widget.compose.ProvideHostInput
import dev.keliver.widget.compose.observeHostInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NF5 B0 (docs/SHOW_BEFORE_COMPUTE.md 3.5, I14): the production retained container's explicit entry states and the
 * epoch rule, ported from B1's host (`keliver-compose-gatea-composeui`'s `B1Host.kt`, `B1EpochRuleTest.kt`).
 *
 * The state and the content reach the host in two batches, in either order, because they come from two recomposers
 * (the entry's state from keliver-nav's main composition, its content from the entry's own): every test below that
 * has a rule about the order runs both orders, each step its own apply and its own frame.
 */
@OptIn(ExperimentalTestApi::class)
class RetainedEntryStatesTest {
  /** A content widget that counts what the container does with it. */
  private class Probe(initialText: String) : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: KeliverModifier = KeliverModifier
    var text by mutableStateOf(initialText)
    var measures = 0
    var placements = 0
    var lastConstraints: Constraints? = null
    var focusable = false
    var focused = false

    override val value: @Composable (Modifier) -> Unit = { incoming ->
      val target = if (focusable) incoming.onFocusChanged { focused = it.isFocused }.focusable() else incoming
      Layout(content = { BasicText(text) }, modifier = target) { measurables, constraints ->
        measures++
        lastConstraints = constraints
        val placeables = measurables.map { it.measure(constraints) }
        layout(placeables.maxOf { it.width }, placeables.maxOf { it.height }) {
          placements++
          placeables.forEach { it.place(0, 0) }
        }
      }
    }
  }

  private class Back : HostBackDispatcher {
    val callbacks = mutableListOf<OnBackPressedCallback>()

    override fun onBackPressed() {
      press()
    }

    override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
      callbacks += onBackPressedCallback
      return object : Cancellable {
        override fun cancel() {
          callbacks -= onBackPressedCallback
        }
      }
    }

    fun press(): Boolean {
      val callback = callbacks.lastOrNull { it.isEnabled } ?: return false
      callback.handleOnBackPressed()
      return true
    }
  }

  /** The container as the host's protocol applier builds it, driven by hand: one call is one applied batch. */
  private class Host {
    val container = ComposeUiExtraRetained()
    val back = Back()
    val backsToGuest = mutableListOf<String>()
    val probes = mutableMapOf<String, Probe>()
    private val entries = mutableMapOf<String, ComposeUiExtraRetainedEntry>()

    init {
      container.onBack { backsToGuest += it }
    }

    /** The batch that creates an entry on top of the stack, declaring [state] at [epoch] (state 0 declares nothing). */
    fun addEntry(key: String, state: Int = 0, epoch: Int = 0, hostBack: Boolean = true) {
      val entry = ComposeUiExtraRetainedEntry()
      entry.key(key)
      entry.hostBack(hostBack)
      if (state != ENTRY_STATE_UNDECLARED) {
        entry.state(state)
        entry.epoch(epoch)
      }
      entries[key] = entry
      container.entries.insert(container.entries.widgets.size, entry)
    }

    /** The batch that moves an entry: its newest declared `(state, epoch)`. */
    fun declare(key: String, state: Int, epoch: Int) {
      entries.getValue(key).state(state)
      entries.getValue(key).epoch(epoch)
    }

    /** The batch that applies an entry's content root `ContentEpoch(epoch)` holding [text]. */
    fun content(key: String, epoch: Int, text: String) {
      val entry = entries.getValue(key)
      val root = entry.content.widgets.firstOrNull() as? ComposeUiExtraContentEpoch
      if (root == null) {
        val newRoot = ComposeUiExtraContentEpoch()
        newRoot.epoch(epoch)
        val probe = Probe(text)
        probes[key] = probe
        newRoot.content.insert(0, probe)
        entry.content.insert(0, newRoot)
      } else {
        root.epoch(epoch)
        probes.getValue(key).text = text
      }
    }

    fun effectiveOf(key: String): EffectiveState = container.effectiveState(container.entries.widgets.indexOf(entries.getValue(key)))
  }

  /** One apply, then the host's frame. */
  private fun ComposeUiTest.batch(change: () -> Unit) {
    runOnIdle { change() }
    Snapshot.sendApplyNotifications()
    waitForIdle()
  }

  private fun ComposeUiTest.start(host: Host) {
    setContent {
      CompositionLocalProvider(LocalHostBackDispatcher provides host.back) {
        host.container.value(Modifier.size(200.dp))
      }
    }
  }

  private fun ComposeUiTest.assertDrawn(text: String) = onNodeWithText(text).assertIsDisplayed()

  private fun ComposeUiTest.assertNoNode(vararg texts: String) {
    for (t in texts) onAllNodesWithText(t).assertCountEquals(0)
  }

  /** A host with `list` retained and `detail` shown, as keliver-nav declares a stack of two, both at epoch 1. */
  private fun Host.twoShown() {
    addEntry("list", ENTRY_STATE_RETAINED, 1)
    content("list", 1, "list")
    addEntry("detail", ENTRY_STATE_SHOWN, 1)
    content("detail", 1, "detail one")
  }

  // ---- 1. The states --------------------------------------------------------------------------------------------

  @Test
  fun aPreparedEntryIsMeasuredWithTheContainersConstraintsAndNeverPlacedOrDrawn() = runComposeUiTest {
    val host = Host()
    host.twoShown()
    start(host)
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    val shell = host.probes.getValue("shell")
    val shown = host.probes.getValue("detail")
    assertDrawn("detail one")
    assertNoNode("shell", "list")
    assertTrue(shell.measures > 0, "a Prepared entry is measured while idle")
    assertEquals(shown.lastConstraints, shell.lastConstraints, "with the constraints the shown entry gets")
    assertEquals(0, shell.placements, "and never placed")
  }

  @Test
  fun aPreparedEntryAboveTheShownOneIsNotShownAndTheShownEntryStays() = runComposeUiTest {
    val host = Host()
    host.twoShown()
    start(host)
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    // The last entry is not the shown one: the old order rule would have shown it.
    assertEquals(1, host.container.shownIndex)
    assertDrawn("detail one")
    assertNoNode("shell")
  }

  @Test
  fun backSkipsAPreparedEntry() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.content("list", 1, "list")
    host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
    host.content("shell", 1, "shell")
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.content("detail", 1, "detail one")
    start(host)
    waitForIdle()
    assertDrawn("detail one")
    runOnIdle { assertTrue(host.back.press(), "the host takes the press") }
    waitForIdle()
    assertEquals(listOf("list"), host.backsToGuest, "back goes to the entry below, not to the Prepared one")
    assertDrawn("list")
    assertNoNode("shell", "detail one")
  }

  @Test
  fun aPreparedEntryIsNoBackTarget() = runComposeUiTest {
    val host = Host()
    host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
    host.content("shell", 1, "shell")
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.content("detail", 1, "detail one")
    start(host)
    waitForIdle()
    assertFalse(host.container.canGoBack, "only a Prepared entry is below")
    runOnIdle { assertFalse(host.back.press(), "no callback is added: the press goes on to the guest or the activity") }
    assertEquals(emptyList(), host.backsToGuest)
  }

  // The container does not read the ORDER of the entries of a guest that declares states. keliver-nav now composes prepared
  // and kept entries after the stack; a bundle built with an earlier one composes them before it. Both, on this host:

  @Test
  fun aPreparedEntryAfterTheStackIsUnreachable() = preparedEntryIsUnreachable(preparedFirst = false)

  @Test
  fun aPreparedEntryBeforeTheStackIsUnreachableAsAnOlderBundleSendsIt() = preparedEntryIsUnreachable(preparedFirst = true)

  private fun preparedEntryIsUnreachable(preparedFirst: Boolean) = runComposeUiTest {
    val host = Host()
    val shell: () -> Unit = {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    if (preparedFirst) shell()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.content("list", 1, "list")
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.content("detail", 1, "detail one")
    if (!preparedFirst) shell()
    host.probes.values.forEach { it.focusable = true }
    lateinit var focus: FocusManager
    setContent {
      focus = LocalFocusManager.current
      CompositionLocalProvider(LocalHostBackDispatcher provides host.back) {
        host.container.value(Modifier.size(200.dp))
      }
    }
    waitForIdle()
    assertDrawn("detail one")
    // Not drawn, and not there for a screen reader.
    assertNoNode("shell", "list")
    assertEquals(0, host.probes.getValue("shell").placements)
    // Not focused, however far the traversal goes.
    repeat(4) { runOnIdle { focus.moveFocus(FocusDirection.Next) } }
    waitForIdle()
    assertTrue(host.probes.getValue("detail").focused, "the shown entry takes the focus")
    assertFalse(host.probes.getValue("shell").focused)
    assertFalse(host.probes.getValue("list").focused)
    // And no back target: back goes to the list.
    runOnIdle { assertTrue(host.back.press()) }
    waitForIdle()
    assertEquals(listOf("list"), host.backsToGuest)
    assertDrawn("list")
    assertNoNode("shell", "detail one")
  }

  @Test
  fun aPreparedEntryThatTheGuestBindsIsShownOnlyWhenItsContentAgrees() = runComposeUiTest {
    val host = Host()
    host.twoShown()
    start(host)
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    batch { host.declare("shell", ENTRY_STATE_SHOWN, 2) }
    assertDrawn("detail one") // the state is Pending: the bound content has not come
    batch { host.content("shell", 2, "item 8") }
    assertDrawn("item 8")
    assertNoNode("shell", "detail one", "list")
  }

  // ---- 2. I14: the epoch rule, both orders ----------------------------------------------------------------------

  @Test
  fun stateFirstThenContent_theEntryIsPendingUntilItsContentArrives() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list")
    start(host)
    batch {
      host.addEntry("detail", ENTRY_STATE_SHOWN, 2)
      host.declare("list", ENTRY_STATE_RETAINED, 1)
    }
    // (Shown, 2) with no content: Pending, never drawn; the nearest drawable entry below shows.
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
    assertDrawn("list")
    assertTrue(host.back.callbacks.none { it.isEnabled }, "a Pending entry has no back to a list below it")
    batch { host.content("detail", 2, "detail two") }
    assertEquals(EffectiveState.Shown, host.effectiveOf("detail"))
    assertDrawn("detail two")
    assertNoNode("list")
  }

  @Test
  fun contentFirstThenState_theBoundContentIsNotDrawnUnderTheOldState() = runComposeUiTest {
    val host = Host()
    host.twoShown()
    start(host)
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    // The bound content (epoch 2) lands before the state (Shown, 2): the entry is (Prepared, 1) with epoch-2
    // content, so Pending: still not drawn, and the shown entry is undisturbed.
    batch { host.content("shell", 2, "item 8") }
    assertDrawn("detail one")
    assertNoNode("item 8", "shell")
    batch { host.declare("shell", ENTRY_STATE_SHOWN, 2) }
    assertEquals(listOf(EffectiveState.Retained, EffectiveState.Shown, EffectiveState.Shown), (0..2).map { host.container.effectiveState(it) })
    assertEquals(2, host.container.shownIndex)
    assertDrawn("item 8")
    assertNoNode("detail one")
  }

  @Test
  fun aStateIsNeverShownWithAnEarlierContent_theCoalescedParkNeverDrawsTheLastItem() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.content("list", 1, "list")
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.content("detail", 1, "item 7")
    start(host)
    assertDrawn("item 7")
    // Back: the guest pops and parks the entry: (Prepared, 2). Its content skips epoch 2 and comes as 3.
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 2) }
    assertDrawn("list")
    assertNoNode("item 7")
    batch { host.content("detail", 3, "shell") }
    assertDrawn("list")
    assertNoNode("item 7", "shell")
    // Epoch 3 declared: effective, and Prepared is not drawn either.
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 3) }
    assertDrawn("list")
    assertNoNode("item 7", "shell")
    assertEquals(EffectiveState.Prepared, host.effectiveOf("detail"))
  }

  @Test
  fun coalescedPark_contentFirst_theContentArrivesBeforeTheState() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.content("list", 1, "list")
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.content("detail", 1, "item 7")
    start(host)
    // The parked content (epoch 3, skipping 2) lands while the declared state is still (Shown, 1): Pending, not item 7.
    batch { host.content("detail", 3, "shell") }
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
    assertDrawn("list")
    assertNoNode("item 7", "shell")
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 2) }
    assertDrawn("list")
    assertNoNode("item 7", "shell")
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 3) }
    assertEquals(EffectiveState.Prepared, host.effectiveOf("detail"))
    assertDrawn("list")
    assertNoNode("item 7", "shell")
  }

  @Test
  fun coalescedPark_afterAHostBack_theLeftEntryIsNeverDrawnAgain() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.content("list", 1, "list")
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.content("detail", 1, "item 7")
    start(host)
    waitForIdle()
    runOnIdle { assertTrue(host.back.press()) }
    waitForIdle()
    assertEquals(listOf("list"), host.backsToGuest)
    assertDrawn("list")
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 2) }
    batch { host.content("detail", 3, "shell") }
    assertDrawn("list")
    assertNoNode("item 7", "shell")
    batch { host.container.backHandled(1) }
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 3) }
    assertDrawn("list")
    assertNoNode("item 7", "shell")
  }

  @Test
  fun hostBackTargetThatGoesPendingBeforeTheGuestAnswersNeverShowsTheEntryTheUserLeft() = runComposeUiTest {
    val host = Host()
    host.addEntry("root", ENTRY_STATE_RETAINED, 1)
    host.content("root", 1, "root")
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.content("list", 1, "list")
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.content("detail", 1, "item 7")
    start(host)
    waitForIdle()
    runOnIdle { assertTrue(host.back.press()) }
    waitForIdle()
    assertDrawn("list")
    // Before the guest has answered the back, the target is declared Shown again at an epoch its content lacks: Pending.
    batch { host.declare("list", ENTRY_STATE_SHOWN, 2) }
    assertEquals(EffectiveState.Pending, host.effectiveOf("list"))
    assertEquals(0, host.container.shownIndex, "the nearest drawable entry below the target, not the one above it")
    assertDrawn("root")
    assertNoNode("item 7", "list")
    batch { host.content("list", 2, "list two") }
    assertDrawn("list two")
    assertNoNode("item 7")
  }

  @Test
  fun thePendingFallbackIsTheNearestDrawableBelowEvenWithARetainedEntryAboveTheShownOne() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.content("list", 1, "list")
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.content("detail", 1, "detail one")
    host.addEntry("above", ENTRY_STATE_RETAINED, 1)
    host.content("above", 1, "above")
    start(host)
    waitForIdle()
    assertEquals(1, host.container.shownIndex, "the declared Shown entry, not the topmost drawable")
    assertDrawn("detail one")
    assertNoNode("above")
    batch { host.declare("detail", ENTRY_STATE_SHOWN, 2) }
    assertEquals(0, host.container.shownIndex, "Pending: the nearest drawable below it")
    assertDrawn("list")
    assertNoNode("above", "detail one")
    batch { host.content("detail", 2, "detail two") }
    assertDrawn("detail two")
    assertNoNode("above", "list")
  }

  @Test
  fun aTapOnItem8AfterTheParkFindsOnlyAnEffectivelyPreparedEntry() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.content("list", 1, "list")
    host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    host.content("detail", 1, "item 7")
    start(host)
    batch { host.declare("detail", ENTRY_STATE_PREPARED, 2) }
    // The state came first: not effectively Prepared until its content's epoch agrees (the reveal, B4, reads this).
    assertTrue(host.effectiveOf("detail") != EffectiveState.Prepared)
    batch { host.content("detail", 2, "shell") }
    assertEquals(EffectiveState.Prepared, host.effectiveOf("detail"))
  }

  @Test
  fun anEntryWhoseContentRootHasNoEpochStaysPending() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list")
    start(host)
    batch { host.addEntry("detail", ENTRY_STATE_SHOWN, 2) }
    assertDrawn("list")
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
  }

  @Test
  fun backTargetsTheNearestDrawableEntryAndNeverAPendingOne() = runComposeUiTest {
    val host = Host()
    host.addEntry("list", ENTRY_STATE_RETAINED, 1)
    host.content("list", 1, "list")
    host.addEntry("b", ENTRY_STATE_RETAINED, 1)
    // b's content has not arrived for its epoch: Pending, below the shown entry.
    host.addEntry("c", ENTRY_STATE_SHOWN, 1)
    host.content("c", 1, "c screen")
    start(host)
    waitForIdle()
    runOnIdle { assertTrue(host.back.press()) }
    waitForIdle()
    assertEquals(listOf("list"), host.backsToGuest, "b is Pending: not a back target")
  }

  // ---- 3. An old guest ------------------------------------------------------------------------------------------

  @Test
  fun aGuestThatDeclaresNoStateGetsTheOrderRule() = runComposeUiTest {
    val host = Host()
    host.addEntry("a")
    host.addEntry("b")
    host.addEntry("c")
    host.content("a", 0, "a screen")
    host.content("b", 0, "b screen")
    host.content("c", 0, "c screen")
    start(host)
    waitForIdle()
    assertFalse(host.container.statesDeclared)
    assertEquals(2, host.container.shownIndex, "the last entry is shown")
    assertDrawn("c screen")
    assertNoNode("a screen", "b screen")
    runOnIdle { assertTrue(host.back.press()) }
    waitForIdle()
    assertEquals(listOf("b"), host.backsToGuest, "back goes one entry down")
    assertDrawn("b screen")
  }

  @Test
  fun anOldGuestsBatchesRenderTheSameAsTheSameStackDeclaringStates() = runComposeUiTest {
    val old = Host()
    old.addEntry("list")
    old.content("list", 0, "list")
    old.addEntry("detail")
    old.content("detail", 0, "detail")
    val declared = Host()
    declared.addEntry("list", ENTRY_STATE_RETAINED, 1)
    declared.content("list", 1, "list")
    declared.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    declared.content("detail", 1, "detail")
    var which by mutableStateOf(old)
    setContent {
      CompositionLocalProvider(LocalHostBackDispatcher provides which.back) {
        which.container.value(Modifier.size(200.dp))
      }
    }
    waitForIdle()
    val oldChildren = onRoot().fetchSemanticsNode().children.size
    val oldBounds = onNodeWithText("detail").fetchSemanticsNode().boundsInRoot
    which = declared
    waitForIdle()
    assertEquals(oldChildren, onRoot().fetchSemanticsNode().children.size)
    assertEquals(oldBounds, onNodeWithText("detail").fetchSemanticsNode().boundsInRoot)
    assertNoNode("list")
  }

  // ---- 4. The idle measure --------------------------------------------------------------------------------------

  @Test
  fun aPreparedEntryIsNotMeasuredWhileAFingerIsDownAndIsOnceItLifts() = runComposeUiTest {
    val host = Host()
    host.twoShown()
    start(host)
    waitForIdle()
    onRoot().performTouchInput { down(center) }
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    val shell = host.probes.getValue("shell")
    assertEquals(0, shell.measures, "no idle measure while the user's input is active")
    onRoot().performTouchInput { up() }
    waitForIdle()
    assertTrue(shell.measures > 0, "measured once the finger lifts")
    assertEquals(0, shell.placements)
  }

  /**
   * NF5 B3b: where the host observes the content's pointers (`LocalHostInput`), a Prepared entry is measured only while "user
   * input active" is false: not with a finger down anywhere in the content (not only inside the container), not in the two
   * frames after a lift, and not while a fling runs (a scroll container registers it).
   */
  @Test
  fun withTheHostsInputObserverAPreparedEntryIsNotMeasuredDuringAFlingOrInTheFramesAfterALift() = runComposeUiTest {
    val host = Host()
    host.twoShown()
    var flinging by mutableStateOf(false)
    mainClock.autoAdvance = false
    setContent {
      ProvideHostInput(onChange = {}) { input ->
        DisposableEffect(input) {
          val registration = input.registerScroll { flinging }
          onDispose { registration.close() }
        }
        CompositionLocalProvider(LocalHostBackDispatcher provides host.back) {
          Box(Modifier.size(200.dp).observeHostInput(input)) { host.container.value(Modifier.size(200.dp)) }
        }
      }
    }
    mainClock.advanceTimeByFrame()
    onRoot().performTouchInput { down(center) }
    batch {
      host.addEntry("shell", ENTRY_STATE_PREPARED, 1)
      host.content("shell", 1, "shell")
    }
    mainClock.advanceTimeByFrame()
    val shell = host.probes.getValue("shell")
    assertEquals(0, shell.measures, "a finger is down")
    onRoot().performTouchInput { up() }
    flinging = true // the lift starts a fling
    repeat(8) { mainClock.advanceTimeByFrame() }
    assertEquals(0, shell.measures, "the lift's frames and the fling: not measured")
    flinging = false
    repeat(4) { mainClock.advanceTimeByFrame() }
    assertTrue(shell.measures > 0, "measured once the fling ended and the quiet frames passed")
    assertEquals(0, shell.placements)
  }

  /**
   * NF5 B3b review: an app that declares no entry state never reads the host's input, so a touch, a lift and a fling cost it no
   * layout. Counted as READS of the answer: a scroll container's `isMoving` runs each time `active` is evaluated while no
   * finger is down, so its call count is the reads. The container adds none for an undeclared app (the same count as with no
   * container at all), and does for a declared one (the control: the counter can tell).
   */
  private fun ComposeUiTest.readsOverATouchALiftAndAFling(container: Boolean, declared: Boolean): Int {
    val host = Host()
    var flinging by mutableStateOf(false)
    var reads = 0
    mainClock.autoAdvance = false
    if (declared) {
      host.addEntry("list", ENTRY_STATE_RETAINED, 1)
      host.content("list", 1, "list")
      host.addEntry("detail", ENTRY_STATE_SHOWN, 1)
    } else {
      host.addEntry("list")
      host.content("list", 0, "list")
      host.addEntry("detail")
    }
    host.content("detail", if (declared) 1 else 0, "detail")
    setContent {
      ProvideHostInput(onChange = {}) { input ->
        DisposableEffect(input) {
          val registration = input.registerScroll {
            reads++
            flinging
          }
          onDispose { registration.close() }
        }
        CompositionLocalProvider(LocalHostBackDispatcher provides host.back) {
          Box(Modifier.size(200.dp).observeHostInput(input)) { if (container) host.container.value(Modifier.size(200.dp)) }
        }
      }
    }
    repeat(3) { mainClock.advanceTimeByFrame() }
    val before = reads
    onRoot().performTouchInput { down(center) }
    repeat(2) { mainClock.advanceTimeByFrame() }
    onRoot().performTouchInput { up() }
    flinging = true
    repeat(4) { mainClock.advanceTimeByFrame() }
    flinging = false
    repeat(4) { mainClock.advanceTimeByFrame() }
    return reads - before
  }

  @Test
  fun anAppThatDeclaresNoStateNeverReadsTheHostsInputOverATouchALiftAndAFling() = runComposeUiTest {
    val none = readsOverATouchALiftAndAFling(container = false, declared = false)
    val undeclared = readsOverATouchALiftAndAFling(container = true, declared = false)
    assertEquals(none, undeclared, "the container of an app that declares nothing adds no read, so no layout, over touch, lift and fling")
  }

  @Test
  fun theControlAnAppThatDeclaresStatesReadsTheInputOverTheSameSequence() = runComposeUiTest {
    val none = readsOverATouchALiftAndAFling(container = false, declared = true)
    val declared = readsOverATouchALiftAndAFling(container = true, declared = true)
    assertTrue(declared > none, "the counter can tell: a declared app's container reads it ($declared against $none)")
  }

  // ---- 5. The protocol, from a real guest -----------------------------------------------------------------------

  @Test
  fun aGuestDeclaringStatesOverTheRealProtocolIsDrawnByTheRules() = runComposeUiTest {
    val back = Back()
    val tap = EventTap()
    var detailState by mutableStateOf(ENTRY_STATE_PREPARED)
    var detailEpoch by mutableStateOf(1)
    var detailContentEpoch by mutableStateOf(1)
    var detailText by mutableStateOf("shell")
    val guest = guestOnHost(tap, back) {
      GuestRetained(backHandled = 0, onBack = {}, modifier = GuestModifier.fillMaxSize()) {
        GuestRetainedEntry(key = "list", hostBack = false, state = ENTRY_STATE_RETAINED, epoch = 1) {
          GuestContentEpoch(epoch = 1) { GuestText("list") }
        }
        GuestRetainedEntry(key = "detail", hostBack = true, state = detailState, epoch = detailEpoch) {
          GuestContentEpoch(epoch = detailContentEpoch) { GuestText(detailText) }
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
    // The list is Retained and the detail Prepared: the nearest drawable entry is the list.
    assertDrawn("list")
    assertNoNode("shell")
    // The bind: the state in one batch, the content in the next.
    detailState = ENTRY_STATE_SHOWN
    detailEpoch = 2
    sync()
    assertDrawn("list")
    detailContentEpoch = 2
    detailText = "item 8"
    sync()
    assertDrawn("item 8")
    assertNoNode("list", "shell")
    guest.close()
  }
}
