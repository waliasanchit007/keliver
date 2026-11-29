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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async

/**
 * MS4-15: `ScrollState`'s commands. The guest's `scrollTo` and `animateScrollTo` travel in the scroll
 * modifier's `state` property, through the real protocol (JSON text, the generated renderer), and run once
 * on the host's real state; the host's saver restores its position when the host is re-created.
 */
class ScrollStateCommandsTest {
  private fun startGuest(register: (ScrollState) -> Unit = {}, saved: SaveableStateRegistry? = null): GuestOnHost = guestOnHost(saveableStateRegistry = saved) {
    val state = rememberScrollState()
    register(state)
    Column(GuestModifier.fillMaxSize().verticalScroll(state)) {
      repeat(30) { GuestText("row $it", GuestModifier.height(100.guestDp)) }
    }
  }

  private fun ComposeUiTest.hostContent(guest: GuestOnHost, registry: SaveableStateRegistry? = null) {
    setContent {
      CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
        Box(Modifier.size(400.dp, 300.dp)) { guest.root.Render(null) }
      }
    }
  }

  private fun ComposeUiTest.sync(guest: GuestOnHost) {
    repeat(3) {
      Snapshot.sendApplyNotifications()
      guest.pump()
      waitForIdle()
    }
  }

  /** The guest's composition outlives the test: leave it with no invalidation waiting for a frame (`RetainedHostBackTest` counts running recomposers' pending work). */
  private fun ComposeUiTest.drain(guest: GuestOnHost) = repeat(5) { sync(guest) }

  private fun ComposeUiTest.until(guest: GuestOnHost, what: String, done: () -> Boolean) {
    repeat(300) {
      if (done()) return
      sync(guest)
    }
    assertTrue(done(), what)
  }

  private fun ComposeUiTest.isShown(text: String): Boolean = runCatching { onNodeWithText(text).assertIsDisplayed() }.isSuccess

  @Test fun aGuestScrollToReachesTheHostsRealState() = runComposeUiTest {
    lateinit var state: ScrollState
    val guest = startGuest(register = { state = it })
    hostContent(guest)
    sync(guest)
    onNodeWithText("row 0").assertIsDisplayed()
    onNodeWithText("row 20").assertIsNotDisplayed()
    val before = guest.wire.size
    // The guest's coroutines run with the guest's frame clock (a command suspends for one guest frame).
    val scrolled = GlobalScope.async(Dispatchers.Unconfined + guest.clock) { state.scrollTo(2000) }
    until(guest, "the command returned") { scrolled.isCompleted }
    assertEquals(2000f, scrolled.getCompleted())
    until(guest, "the host scrolled its real state") { isShown("row 20") }
    assertTrue(guest.wire.size > before && guest.wire.drop(before).any { "\"c\":[" in it }, "the command crossed in the modifier's property")
    // And an animated one, back to the top.
    val back = GlobalScope.async(Dispatchers.Unconfined + guest.clock) { state.animateScrollTo(0) }
    until(guest, "the animated command returned") { back.isCompleted }
    until(guest, "the host animated back to the top") { isShown("row 0") }
    drain(guest)
  }

  @Test fun theHostRunsEachCommandOnce() = runComposeUiTest {
    lateinit var state: ScrollState
    val guest = startGuest(register = { state = it })
    hostContent(guest)
    sync(guest)
    val first = GlobalScope.async(Dispatchers.Unconfined + guest.clock) { state.scrollTo(2000) }
    until(guest, "the command returned") { first.isCompleted }
    first.getCompleted()
    until(guest, "scrolled") { isShown("row 20") }
    // The host's own scroll (the user's) is not undone by recomposition: the old command is not run again.
    onNodeWithText("row 20").assertIsDisplayed()
    drain(guest)
    onNodeWithText("row 20").assertIsDisplayed()
  }

  /**
   * The host's saver restores the position when the host's composition is re-created over the same
   * widgets (a recreated activity, a back-stack entry coming back) and does not run the old command again.
   * Across a new process the host's saved keys do not match: `ScopedChildren` keys each widget by its
   * identity (`key(widget)`), which differs per process, so a position the guest cannot report back
   * (a modifier has no event) does not survive process death. See the PR's decisions.
   */
  @Test fun theHostsPositionRestoresWhenItsCompositionIsRecreated() = runComposeUiTest {
    lateinit var state: ScrollState
    val first = SaveableStateRegistry(null) { true }
    var registry by mutableStateOf(first)
    val guest = startGuest(register = { state = it })
    setContent {
      val current = registry
      key(current) {
        CompositionLocalProvider(LocalSaveableStateRegistry provides current) {
          Box(Modifier.size(400.dp, 300.dp)) { guest.root.Render(null) }
        }
      }
    }
    sync(guest)
    val scrolled = GlobalScope.async(Dispatchers.Unconfined + guest.clock) { state.scrollTo(2000) }
    until(guest, "the command returned") { scrolled.isCompleted }
    scrolled.getCompleted()
    until(guest, "scrolled") { isShown("row 20") }
    val saved = first.performSave()
    assertTrue(saved.values.any { "2000" in it.toString() }, "the host saved its position: $saved")

    registry = SaveableStateRegistry(saved) { true }
    drain(guest)
    assertTrue(isShown("row 20"), "the re-created host is where it was, and did not run the old command again from the top")
  }
}
