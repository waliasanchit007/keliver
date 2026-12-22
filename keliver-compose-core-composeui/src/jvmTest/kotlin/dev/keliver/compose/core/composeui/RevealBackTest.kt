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

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.ui.OnBackPressedCallback
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * NF5 B4d (docs/SHOW_BEFORE_COMPUTE.md 3.2, I13), the container's half of back during a reveal, on the real container and a
 * dispatcher that behaves as the platform's does (the newest enabled callback takes a press, else the activity). The tap is made
 * on the container directly (what B4c's click does), one host frame at a time; time is `host.now`, set by the test.
 *
 * The rules, each with the test that can fail it:
 * 1. the callback is registered in the tap's own call, ahead of the guest's and of the retained stack's;
 * 2. back while `Revealed` or `Binding` shows the list in the next frame, cancels, and a second back is held until the ack or
 *    `CANCEL_LIMIT`, then dispatched once, to the guest's callback if one is enabled, else to the activity;
 * 3. an app that never reveals registers nothing for it;
 * 4. a code swap, the guest's death and a recreation leave no inert shell, no held back and no callback.
 */
@OptIn(ExperimentalTestApi::class)
class RevealBackTest {
  private val box = 200.dp to 100.dp

  private fun ComposeUiTest.frame(count: Int = 1) {
    repeat(count) {
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
    }
  }

  private fun DrawHost.screen(): String {
    val index = container.counts.placedIndex
    if (index < 0) return "nothing"
    val key = (container.entries.widgets[index] as ComposeUiExtraRetainedEntry).key ?: return "nothing"
    return "$key${if (container.counts.placedInert) " (inert)" else ""}"
  }

  /** `list` shown and `detail` prepared (the state of a screen with a kind), started and drawn. */
  private fun DrawHost.stack() {
    addEntry("list", ENTRY_STATE_SHOWN, 1)
    content("list", 1, "list", box)
    addEntry("detail", ENTRY_STATE_PREPARED, 1)
    content("detail", 1, "shell", box)
  }

  private fun ComposeUiTest.begin(host: DrawHost = DrawHost().also { it.stack() }): DrawHost {
    mainClock.autoAdvance = false
    startHost(host)
    frame(2)
    return host
  }

  private fun DrawHost.tap(): Int {
    val tap = container.revealTap("detail", "detail")
    assertIs<RevealTap.Reveal>(tap)
    return tap.token
  }

  /** The guest's own callback as the bridge adds it to the dispatcher: older than anything the host registers later. */
  private class GuestBack(val enabled: Boolean = true) {
    var presses = 0
    val callback = object : OnBackPressedCallback(enabled) {
      override fun handleOnBackPressed() {
        presses++
      }
    }
  }

  /** The guest's answers to the click, as the wire carries them: the entry bound, its state and content applied. */
  private fun ComposeUiTest.bind(host: DrawHost, token: Int) {
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "bound")
    }
  }

  /** The cancel's ack: the cancel parked the detail again and the list is shown at epoch 3. */
  private fun ComposeUiTest.ack(host: DrawHost, token: Int) {
    runOnUiThread {
      host.declare("detail", ENTRY_STATE_PREPARED, 3)
      host.content("detail", 3, "shell")
      host.declare("list", ENTRY_STATE_SHOWN, 3)
      host.content("list", 3, "list")
      host.ack(token, "detail" to 3)
    }
  }

  // ---- 1. Registered in the tap's own call ---------------------------------------------------------------------------------

  @Test
  fun theCallbackIsRegisteredInTheSameCallAsTheTapAheadOfTheGuestsOwn() = runComposeUiTest {
    val host = DrawHost().also { it.stack() }
    val guest = GuestBack()
    host.back.addCallback(guest.callback)
    begin(host)
    val adds = host.back.adds
    host.tap()
    // No frame has run since the tap: the callback is there already, and it is the newest.
    assertEquals(adds + 1, host.back.adds, "one callback, added by the tap")
    assertSame(host.back.callbacks.last(), host.back.callbacks.last { it.isEnabled })
    assertTrue(host.container.revealMachine.backCallbackRegistered)
    runOnUiThread { host.back.userBack() }
    assertEquals(0, guest.presses, "the guest's callback never saw the back")
    assertEquals(0, host.back.activityBacks, "and the app did not close")
    assertIs<RevealState.Cancelled>(host.container.revealMachine.state)
    assertEquals(1, host.cancels.size)
  }

  @Test
  fun theRetainedStacksOwnCallbackDoesNotTakeABackInTheTapsFrame() = runComposeUiTest {
    // The detail is shown live and a back goes to the list through the stack's callback; a reveal tapped on another kind's
    // entry must still be ahead of it, in the frame of the tap, before the container recomposes and drops the stack's callback.
    val host = DrawHost()
    host.addEntry("home", ENTRY_STATE_RETAINED, 1)
    host.content("home", 1, "home", box)
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list", box)
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.content("detail", 1, "shell", box)
    begin(host)
    assertEquals(1, host.back.callbacks.size, "the stack's own callback (the list has the home below it)")
    host.tap()
    runOnUiThread { host.back.userBack() }
    assertEquals(emptyList(), host.backsToGuest, "the stack did not go back to home")
    assertIs<RevealState.Cancelled>(host.container.revealMachine.state)
  }

  @Test
  fun theCallbackIsRemovedWhenTheRevealEndsInEachWay() {
    for (end in listOf("live", "decline", "ack", "limit", "timeout")) {
      runComposeUiTest {
        val host = begin()
        val token = host.tap()
        frame()
        assertEquals(1, host.back.callbacks.size, "$end: registered")
        when (end) {
          "live" -> bind(host, token)
          "decline" -> runOnUiThread { host.answers(host.decline(token, "noNavigation")) }
          "ack" -> {
            runOnUiThread { host.back.userBack() }
            ack(host, token)
          }
          "limit" -> {
            runOnUiThread { host.back.userBack() }
            host.now = CANCEL_LIMIT_MS
          }
          "timeout" -> host.now = REVEAL_LIMIT_MS
        }
        frame(2)
        if (end == "timeout") {
          // The limit cancelled the token; back is still the reveal's (held) until the cancel limit or the ack.
          assertIs<RevealState.Cancelled>(host.container.revealMachine.state)
          assertEquals(1, host.back.callbacks.size)
          host.now = REVEAL_LIMIT_MS + CANCEL_LIMIT_MS
          frame(2)
        }
        // Only the retained stack's own callback may be left (the detail is live after a bind); never the reveal's.
        val expected = if (end == "live") 1 else 0
        assertEquals(expected, host.back.callbacks.size, "$end: the reveal's callback is gone")
        assertEquals(host.back.adds - host.back.removes, host.back.callbacks.size, "$end: every add was cancelled")
        assertFalse(host.container.revealMachine.backCallbackRegistered, "$end")
      }
    }
  }

  // ---- 2. Back at each moment ----------------------------------------------------------------------------------------------

  /** Back at [at] ms after the tap: what the user sees from the next frame, what the guest gets. */
  private fun ComposeUiTest.backAt(at: Long, bound: Boolean = false): Pair<DrawHost, Int> {
    val host = begin()
    host.now = 0
    val token = host.tap()
    frame()
    host.now = at
    if (bound) bind(host, token)
    runOnUiThread { host.back.userBack() }
    frame()
    return host to token
  }

  @Test
  fun backAt0_20_80And200MsShowsTheListInTheNextFrameAndSendsOneCancel() {
    for (at in listOf(0L, 20L, 80L, 200L)) {
      runComposeUiTest {
        val (host, token) = backAt(at)
        assertEquals("list", host.screen(), "back at $at ms: the list, live, in the next frame")
        assertEquals(listOf(token), host.cancels, "back at $at ms: the guest is told once")
        assertEquals(emptyList(), host.backsToGuest, "back at $at ms: no back reaches the guest")
        assertEquals(0, host.back.activityBacks, "back at $at ms: the app stays open")
        assertIs<RevealState.Cancelled>(host.container.revealMachine.state)
      }
    }
  }

  @Test
  fun backWhileBindingShowsTheListAndTheBoundDetailIsNeverDrawn() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    // The bind's answer arrived, its content has not: `Binding`.
    runOnUiThread { host.answers(host.bind(token, "detail")) }
    frame()
    assertIs<RevealState.Binding>(host.container.revealMachine.state)
    runOnUiThread { host.back.userBack() }
    frame()
    assertEquals("list", host.screen())
    // The guest's click declared the detail Shown with its bound content before it saw the cancel: not drawn.
    runOnUiThread {
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "bound")
    }
    frame()
    assertEquals("list", host.screen(), "the detail the user backed out of is never drawn")
  }

  @Test
  fun aSecondBackIsHeldAndAfterTheAckGoesOnceToTheGuestsCallbackWhenItIsEnabled() = runComposeUiTest {
    val host = DrawHost().also { it.stack() }
    val guest = GuestBack()
    host.back.addCallback(guest.callback)
    begin(host)
    val token = host.tap()
    frame()
    host.now = 20
    runOnUiThread { host.back.userBack() }
    host.now = 40
    runOnUiThread { host.back.userBack() }
    runOnUiThread { host.back.userBack() } // a third one is dropped, never queued
    frame()
    assertEquals(0, guest.presses, "held: never reaches the guest while the cancel is outstanding")
    assertEquals(0, host.back.activityBacks)
    assertEquals(1, host.cancels.size)
    ack(host, token)
    frame(2)
    assertNull(host.container.revealMachine.state)
    assertEquals(1, guest.presses, "dispatched again once, to the guest's callback")
    assertEquals(0, host.back.activityBacks)
    frame(3)
    assertEquals(1, guest.presses, "exactly once")
  }

  @Test
  fun aHeldBackGoesToTheActivityWhenTheGuestHasNoEnabledCallback() = runComposeUiTest {
    val host = DrawHost().also { it.stack() }
    val guest = GuestBack(enabled = false)
    host.back.addCallback(guest.callback)
    begin(host)
    val token = host.tap()
    frame()
    runOnUiThread { host.back.userBack() }
    runOnUiThread { host.back.userBack() }
    ack(host, token)
    frame(2)
    assertEquals(0, guest.presses)
    assertEquals(1, host.back.activityBacks, "the list has nothing to pop: the activity takes it, once")
    frame(3)
    assertEquals(1, host.back.activityBacks)
  }

  @Test
  fun aHeldBackGoesToTheStacksOwnBackWhenTheListHasAnEntryBelowIt() = runComposeUiTest {
    val host = DrawHost()
    host.addEntry("home", ENTRY_STATE_RETAINED, 1)
    host.content("home", 1, "home", box)
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list", box)
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.content("detail", 1, "shell", box)
    begin(host)
    val token = host.tap()
    frame()
    runOnUiThread { host.back.userBack() }
    runOnUiThread { host.back.userBack() }
    ack(host, token)
    frame(2)
    assertEquals(listOf("home"), host.backsToGuest, "as a back on the list: the host goes back to home, once")
    assertEquals(0, host.back.activityBacks)
  }

  @Test
  fun aGuestThatNeverAcksHasTheHeldBackReleasedAtCancelLimitAndDispatchedOnce() = runComposeUiTest {
    val host = DrawHost().also { it.stack() }
    val guest = GuestBack()
    host.back.addCallback(guest.callback)
    begin(host)
    val token = host.tap()
    frame()
    host.now = 20
    runOnUiThread { host.back.userBack() }
    host.now = 300
    runOnUiThread { host.back.userBack() }
    frame()
    assertEquals(0, guest.presses)
    host.now = 20 + CANCEL_LIMIT_MS - 1
    frame()
    assertEquals(0, guest.presses, "not before the limit")
    assertTrue(host.back.callbacks.any { it is OnBackPressedCallback && it !== guest.callback }, "the reveal's callback is still there")
    host.now = 20 + CANCEL_LIMIT_MS
    frame()
    assertEquals(1, guest.presses, "at the limit the held back goes on, once")
    assertEquals(listOf(guest.callback), host.back.callbacks.toList(), "and the reveal's callback is gone")
    assertIs<RevealState.Cancelled>(host.container.revealMachine.state, "the list stays until the ack")
    assertEquals("list", host.screen())
    // The ack arriving at 2 s changes nothing about the back: it was released already.
    host.now = 2_000
    ack(host, token)
    frame(3)
    assertEquals(1, guest.presses, "never twice")
    assertEquals(0, host.back.activityBacks)
    assertNull(host.container.revealMachine.state)
  }

  @Test
  fun aBackAfterTheLimitReachesTheGuestAtOnceAndIsNotHeld() = runComposeUiTest {
    val host = DrawHost().also { it.stack() }
    val guest = GuestBack()
    host.back.addCallback(guest.callback)
    begin(host)
    host.tap()
    frame()
    runOnUiThread { host.back.userBack() }
    host.now = CANCEL_LIMIT_MS
    frame()
    runOnUiThread { host.back.userBack() }
    assertEquals(1, guest.presses, "after the release a back is the guest's again (the one that was held was never pressed)")
  }

  @Test
  fun backInTheFrameThatGoesLiveIsTheRevealsBeforeTheFrameAndTheStacksAfter() = runComposeUiTest {
    // Before the host's frame resolves the bind: the user left before seeing the detail, so the list.
    run {
      val host = begin()
      val token = host.tap()
      frame()
      bind(host, token) // applied, the host's frame has not run
      runOnUiThread { host.back.userBack() }
      frame()
      assertEquals("list", host.screen())
      assertEquals(listOf(token), host.cancels)
      assertEquals(0, host.back.activityBacks)
    }
    // After it: the detail is live, the reveal's callback is gone and back is the retained stack's, as before NF5 B4.
    run {
      val host = begin()
      val token = host.tap()
      frame()
      bind(host, token)
      frame()
      assertEquals("detail", host.screen())
      assertEquals(listOf(token), host.lives)
      assertTrue(host.cancels.isEmpty())
      runOnUiThread { host.back.userBack() }
      assertEquals(listOf("list"), host.backsToGuest, "the retained back")
      assertEquals(0, host.back.activityBacks)
      assertTrue(host.cancels.isEmpty(), "no cancel: the reveal was over")
    }
  }

  @Test
  fun backAfterADeclineIsTheActivitysWhenTheListIsTheRoot() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    runOnUiThread { host.answers(host.decline(token, "noNavigation")) }
    frame()
    assertNull(host.container.revealMachine.state)
    assertEquals("list", host.screen())
    assertTrue(host.back.callbacks.none { it.isEnabled }, "the callback went with the decline")
    runOnUiThread { host.back.userBack() }
    assertEquals(1, host.back.activityBacks)
    assertTrue(host.cancels.isEmpty())
  }

  @Test
  fun backBeforeTheReveal_NothingOutstanding_IsNotTouchedByTheContainer() = runComposeUiTest {
    val host = begin()
    assertFalse(host.container.revealBack(), "no reveal, no back taken")
    runOnUiThread { host.back.userBack() }
    assertEquals(1, host.back.activityBacks)
  }

  // ---- 3. An app without reveals -------------------------------------------------------------------------------------------

  @Test
  fun anAppThatNeverRevealsRegistersNoRevealCallbackAndItsBackIsAsBefore() = runComposeUiTest {
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list", box)
    host.addEntry("detail", ENTRY_STATE_SHOWN, 2)
    host.content("detail", 2, "detail", box)
    begin(host)
    frame(5)
    // The stack's own callback, as since NF1, and nothing else: exactly one registration.
    assertEquals(1, host.back.adds)
    assertFalse(host.container.revealMachine.backCallbackRegistered)
    runOnUiThread { host.back.userBack() }
    assertEquals(listOf("list"), host.backsToGuest)
    assertEquals(0, host.back.activityBacks)
    assertEquals(0, host.container.counts.framesAsked)
  }

  @Test
  fun aSkippedTapRegistersNothing() = runComposeUiTest {
    val host = begin()
    val before = host.back.adds
    assertIs<RevealTap.Skipped>(host.container.revealTap("detail", null))
    assertEquals(before, host.back.adds)
    val token = host.tap()
    val second = host.container.revealTap("detail", "detail")
    assertIs<RevealTap.Skipped>(second)
    assertEquals(before + 1, host.back.adds, "one token, one callback")
    assertEquals(token, host.container.revealMachine.state?.token)
  }

  // ---- 4. A swap, a death, a recreation ------------------------------------------------------------------------------------

  /** A container whose composition the test can end (the code swap and the guest's death end it; so does a recreation). */
  private class Shell {
    var present by mutableStateOf(true)
    val owner = TestLifecycle()
  }

  private fun ComposeUiTest.beginShell(host: DrawHost, shell: Shell) {
    mainClock.autoAdvance = false
    setContent {
      CompositionLocalProvider(LocalHostBackDispatcher provides host.back) {
        if (shell.present) host.container.value(androidx.compose.ui.Modifier.size(200.dp))
      }
    }
    frame(2)
  }

  @Test
  fun theContainerLeavingTheCompositionAt50MsLeavesNoInertShellNoHeldBackAndNoCallback() = runComposeUiTest {
    val host = DrawHost().also { it.stack() }
    val shell = Shell()
    beginShell(host, shell)
    host.now = 0
    host.tap()
    frame()
    host.now = 20
    runOnUiThread { host.back.userBack() }
    runOnUiThread { host.back.userBack() } // held
    host.now = 50
    shell.present = false
    frame(2)
    assertTrue(host.back.callbacks.isEmpty(), "no callback left behind")
    assertNull(host.container.revealMachine.state)
    assertFalse(host.container.inertForTest())
    assertEquals(0, host.back.activityBacks, "the held back died with the old guest: it is not dispatched to a new one")
    runOnUiThread { host.back.userBack() }
    assertEquals(1, host.back.activityBacks, "the next back reaches the activity")
  }

  @Test
  fun aSwapBetweenTheClickAndTheFirstCompositionLeavesNoCallback() = runComposeUiTest {
    val host = DrawHost().also { it.stack() }
    val shell = Shell()
    beginShell(host, shell)
    host.tap() // the click handler has added and registered the callback
    assertEquals(1, host.back.callbacks.size)
    shell.present = false // the code swaps before any frame composes
    frame(2)
    assertTrue(host.back.callbacks.isEmpty())
    assertEquals(host.back.adds, host.back.removes)
    runOnUiThread { host.back.userBack() }
    assertEquals(1, host.back.activityBacks)
  }

  @Test
  fun aRecreationInEachStateLeavesTheOldContainerNothingAndTheNewOneNoReveal() {
    for (state in listOf("Revealed", "Binding", "Cancelled", "CancelledHeld")) {
      runComposeUiTest {
        val old = DrawHost().also { it.stack() }
        val shell = Shell()
        beginShell(old, shell)
        val token = old.tap()
        frame()
        when (state) {
          "Binding" -> {
            runOnUiThread { old.answers(old.bind(token, "detail")) }
            frame()
          }
          "Cancelled", "CancelledHeld" -> {
            runOnUiThread { old.back.userBack() }
            if (state == "CancelledHeld") runOnUiThread { old.back.userBack() }
            frame()
          }
        }
        // The activity is recreated: its composition is disposed, a new view, container, machine and dispatcher take its place.
        shell.present = false
        frame(2)
        assertTrue(old.back.callbacks.isEmpty(), "$state: nothing left on the old dispatcher")
        assertNull(old.container.revealMachine.state, "$state: the old container holds no reveal")
        assertEquals(0, old.back.activityBacks, "$state: a held back is not carried over")
        val fresh = DrawHost().also { it.stack() }
        val freshShell = Shell()
        mainClock.autoAdvance = false
        setContent {
          CompositionLocalProvider(LocalHostBackDispatcher provides fresh.back) {
            if (freshShell.present) fresh.container.value(androidx.compose.ui.Modifier.size(200.dp))
          }
        }
        frame(2)
        assertNull(fresh.container.revealMachine.state, "$state: the new view starts with no reveal")
        assertEquals("list", fresh.screen(), "$state: no inert shell")
        assertEquals(0, fresh.back.adds, "$state: and no callback")
        runOnUiThread { fresh.back.userBack() }
        assertEquals(1, fresh.back.activityBacks, "$state: back is the activity's")
        assertTrue(fresh.container.revealMachine.state == null)
      }
    }
  }

  private fun ComposeUiExtraRetained.inertForTest(): Boolean = revealMachine.inert
}
