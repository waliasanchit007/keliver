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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * NF5 B4d review fixes, on the container and a dispatcher that behaves as the platform's (the newest enabled callback takes a press,
 * else the activity): a back released at `CANCEL_LIMIT`, and later ones, go to the list's own back; a guest callback added after the
 * tap does not get ahead of the reveal's; the callback follows the dispatcher, and goes with a hidden container. Time is `host.now`.
 */
@OptIn(ExperimentalTestApi::class)
class RevealBackReviewTest {
  private val box = 200.dp to 100.dp

  private fun ComposeUiTest.frame(count: Int = 1) {
    repeat(count) {
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
    }
  }

  /** `home` below `list` (shown), `detail` prepared: the list has an entry below it. */
  private fun DrawHost.withHome() {
    addEntry("home", ENTRY_STATE_RETAINED, 1)
    content("home", 1, "home", box)
    addEntry("list", ENTRY_STATE_SHOWN, 1)
    content("list", 1, "list", box)
    addEntry("detail", ENTRY_STATE_PREPARED, 1)
    content("detail", 1, "shell", box)
  }

  /** The list is the root. */
  private fun DrawHost.rootOnly() {
    addEntry("list", ENTRY_STATE_SHOWN, 1)
    content("list", 1, "list", box)
    addEntry("detail", ENTRY_STATE_PREPARED, 1)
    content("detail", 1, "shell", box)
  }

  private fun ComposeUiTest.begin(host: DrawHost, extra: @androidx.compose.runtime.Composable (@androidx.compose.runtime.Composable () -> Unit) -> Unit = { it() }): DrawHost {
    mainClock.autoAdvance = false
    startHost(host, extra = extra)
    frame(2)
    return host
  }

  private fun DrawHost.tap(): Int {
    val tap = container.revealTap("detail", "detail")
    assertIs<RevealTap.Reveal>(tap)
    return tap.token
  }

  // ---- 1. A back released at CANCEL_LIMIT, and every later one, is the list's own ------------------------------------------------

  /** Taps, backs (the reveal's), holds a second back, and lets CANCEL_LIMIT pass with no ack. */
  private fun ComposeUiTest.releasedAtTheLimit(host: DrawHost, held: Boolean) {
    host.tap()
    frame()
    host.now = 20
    runOnUiThread { host.back.userBack() }
    if (held) runOnUiThread { host.back.userBack() }
    host.now = 20 + CANCEL_LIMIT_MS
    frame()
  }

  @Test
  fun aHeldBackReleasedAtTheLimitGoesToTheEntryBelowTheListNotToTheActivity() = runComposeUiTest {
    val host = begin(DrawHost().also { it.withHome() })
    val guest = GuestBack()
    host.back.addCallback(guest.callback)
    releasedAtTheLimit(host, held = true)
    assertIs<RevealState.Cancelled>(host.container.revealMachine.state, "the list stays until the ack")
    assertEquals(listOf("home"), host.backsToGuest, "the stack's own back, computed from the list shown at the tap")
    assertEquals(0, host.back.activityBacks, "the app did not close")
    assertEquals(0, guest.presses, "and the guest's own callback did not take what the stack could")
  }

  @Test
  fun everyLaterBackWhileTheAckIsAwaitedGoesToTheEntryBelowTheListToo() = runComposeUiTest {
    val host = begin(DrawHost().also { it.withHome() })
    releasedAtTheLimit(host, held = false)
    assertEquals(emptyList(), host.backsToGuest, "nothing was held")
    runOnUiThread { host.back.userBack() }
    assertEquals(listOf("home"), host.backsToGuest, "a back after the release: the stack's own")
    assertEquals(0, host.back.activityBacks)
    assertTrue(host.container.revealMachine.state is RevealState.Cancelled, "still awaiting the ack")
  }

  @Test
  fun aHeldBackReleasedAtTheLimitOfTheRootReachesTheGuestsCallbackOrTheActivity() = runComposeUiTest {
    // With a guest callback.
    val with = begin(DrawHost().also { it.rootOnly() })
    val guest = GuestBack()
    with.back.addCallback(guest.callback)
    releasedAtTheLimit(with, held = true)
    assertEquals(1, guest.presses, "the root has nothing below it: the guest's callback takes it")
    assertEquals(emptyList(), with.backsToGuest)
    assertEquals(0, with.back.activityBacks)
  }

  @Test
  fun aHeldBackReleasedAtTheLimitOfTheRootWithNoGuestCallbackReachesTheActivity() = runComposeUiTest {
    val host = begin(DrawHost().also { it.rootOnly() })
    releasedAtTheLimit(host, held = true)
    assertEquals(1, host.back.activityBacks, "the root, no callback: the activity, once")
    // And a later one while the ack is still awaited.
    runOnUiThread { host.back.userBack() }
    assertEquals(2, host.back.activityBacks)
  }

  @Test
  fun aBackAfterTheLimitOfTheRootIsTheGuestsAndAfterTheAckNothingIsLeft() = runComposeUiTest {
    val host = begin(DrawHost().also { it.rootOnly() })
    val guest = GuestBack()
    host.back.addCallback(guest.callback)
    releasedAtTheLimit(host, held = false)
    runOnUiThread { host.back.userBack() }
    assertEquals(1, guest.presses)
    assertEquals(0, host.back.activityBacks)
  }

  // ---- 2. The reveal's callback stays ahead of callbacks added after the tap -----------------------------------------------------

  @Test
  fun aGuestCallbackAddedAfterTheTapDuringRevealedDoesNotGetAheadOfTheReveals() = runComposeUiTest {
    val host = begin(DrawHost().also { it.rootOnly() })
    val token = host.tap()
    frame()
    val late = GuestBack()
    host.back.addCallback(late.callback) // the guest's `BackHandler` of the detail, added asynchronously
    runOnUiThread { host.neutralBatch() } // the batch that composed it is applied
    frame() // the frame after a batch: the reveal's callback goes in again
    runOnUiThread { host.back.userBack() }
    assertEquals(0, late.presses, "the back was the reveal's")
    assertEquals(0, host.back.activityBacks)
    assertEquals(listOf(token), host.cancels)
    assertIs<RevealState.Cancelled>(host.container.revealMachine.state)
  }

  @Test
  fun aGuestCallbackRegisteredWhileBindingDoesNotGetAheadOfTheReveals() = runComposeUiTest {
    val host = begin(DrawHost().also { it.rootOnly() })
    val token = host.tap()
    frame()
    runOnUiThread { host.answers(host.bind(token, "detail")) }
    frame()
    assertIs<RevealState.Binding>(host.container.revealMachine.state, "bound, its content not yet applied")
    val late = GuestBack()
    host.back.addCallback(late.callback)
    runOnUiThread { host.neutralBatch() }
    frame()
    runOnUiThread { host.back.userBack() }
    assertEquals(0, late.presses)
    assertEquals(listOf(token), host.cancels, "the reveal's back, which undoes the navigation")
  }

  @Test
  fun theReveals_CallbackIsAddedAgainOnlyWhileItIsRegistered() = runComposeUiTest {
    val host = begin(DrawHost().also { it.rootOnly() })
    host.tap()
    val adds = host.back.adds
    frame(3)
    assertEquals(adds, host.back.adds, "quiet frames add nothing (no binder call per frame on Android 33+)")
    runOnUiThread { host.neutralBatch() }
    frame(3)
    assertEquals(adds + 1, host.back.adds, "a frame after an applied batch adds it again, once")
    assertEquals(1, host.back.callbacks.size, "never two of them (the list is the root: the stack registers none of its own)")
    runOnUiThread { host.back.userBack() }
    frame(2)
    val after = host.back.adds
    host.now = 20 + CANCEL_LIMIT_MS
    frame(3)
    assertEquals(after, host.back.adds, "released: nothing is added again")
  }

  @Test
  fun sixtyQuietFramesOfARevealRegisterTheCallbackOnce() = runComposeUiTest {
    val host = begin(DrawHost().also { it.rootOnly() })
    val adds = host.back.adds
    host.tap()
    frame(60)
    assertEquals(1, host.container.counts.revealBackAdds, "the container's own count: one registration for the tap, none per frame")
    assertEquals(adds + 1, host.back.adds, "and the dispatcher saw one add, no removes")
    assertEquals(0, host.back.removes)
  }

  // ---- 2b. The dispatcher changes, or the container is hidden (N4) ---------------------------------------------------------------

  @Test
  fun theCallbackMovesToANewDispatcherAndBackAndANullOneRemovesIt() = runComposeUiTest {
    val first = DrawBack()
    val second = DrawBack()
    var current: HostBackDispatcher? by mutableStateOf(first)
    val host = begin(DrawHost().also { it.rootOnly() }) { content ->
      CompositionLocalProvider(LocalHostBackDispatcher provides current) { content() }
    }
    host.tap()
    frame()
    assertEquals(1, first.callbacks.size, "registered on the dispatcher the container saw")
    current = second
    frame(2)
    assertTrue(first.callbacks.isEmpty(), "gone from the old dispatcher")
    assertEquals(1, second.callbacks.size, "and on the new one")
    runOnUiThread { second.userBack() }
    assertEquals(1, host.cancels.size, "which takes the back")
    current = null // the container's entry is hidden: it sees no dispatcher
    frame(2)
    assertTrue(second.callbacks.isEmpty(), "none: nothing acts for a hidden screen")
  }

  @Test
  fun aHiddenContainerDropsAHeldBackAndTheCallbackReturnsWhenItIsShownAgain() = runComposeUiTest {
    val dispatcher = DrawBack()
    var current: HostBackDispatcher? by mutableStateOf(dispatcher)
    val host = begin(DrawHost().also { it.rootOnly() }) { content ->
      CompositionLocalProvider(LocalHostBackDispatcher provides current) { content() }
    }
    host.tap()
    frame()
    current = null
    frame(2)
    assertTrue(dispatcher.callbacks.isEmpty())
    assertIs<RevealState.Revealed>(host.container.revealMachine.state, "the reveal itself goes on")
    current = dispatcher
    frame(2)
    runOnUiThread { dispatcher.userBack() }
    assertEquals(1, host.cancels.size, "back is the reveal's again once the container is visible")
    assertEquals(0, dispatcher.activityBacks)
  }
}
