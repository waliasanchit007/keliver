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
@file:OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.TopAppBarState
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.material3.TopAppBarState as GuestTopAppBarState
import dev.keliver.compose.material3.rememberTopAppBarState as guestTopAppBarState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-39: the top app bar's scroll behaviours (hand-written) over the real `TopAppBarState` that the guest's proxy
 * reports. A drag of the content under the bar reaches the behaviour's nested-scroll connection; the connection
 * moves the real state; the guest's observed fields follow.
 */
class TopAppBarScrollBehaviorTest {
  private class Run {
    lateinit var proxy: GuestTopAppBarState
    lateinit var behavior: TopAppBarScrollBehavior
  }

  private fun ComposeUiTest.idle() {
    repeat(3) {
      Snapshot.sendApplyNotifications()
      waitForIdle()
    }
  }

  private fun ComposeUiTest.until(what: String, done: () -> Boolean) {
    repeat(300) {
      if (done()) return
      idle()
    }
    assertTrue(done(), what)
  }

  private fun ComposeUiTest.start(kind: TopAppBarScrollKind, run: Run) {
    fakeHost(
      make = { guestTopAppBarState().also { run.proxy = it } },
      remoteOf = { it.remote },
      widget = { s ->
        run.behavior = rememberTopAppBarScrollBehavior(kind, s as TopAppBarState)
        Box(Modifier.size(1.dp))
      },
    )
    idle()
    // The bar's layout sets the limit (the collapsible height); the test plays the bar's layout.
    run.behavior.state.heightOffsetLimit = -100f
    // The screen reads both fields, so the host reports them.
    run.proxy.heightOffset
    run.proxy.contentOffset
    until("the fields are observed") { run.proxy.remote.wire.observed.isNotEmpty() }
  }

  @Test fun enterAlwaysMovesTheStateOnAPreScroll() = runComposeUiTest {
    val run = Run()
    start(TopAppBarScrollKind.EnterAlways, run)
    val consumed = run.behavior.nestedScrollConnection.onPreScroll(Offset(0f, -30f), NestedScrollSource.UserInput)
    assertEquals(Offset(0f, -30f), consumed, "the bar takes the scroll before the content does")
    assertEquals(-30f, run.behavior.state.heightOffset)
    until("the guest's heightOffset follows the host's") { run.proxy.heightOffset == -30f }
  }

  @Test fun pinnedMovesOnlyTheContentOffset() = runComposeUiTest {
    val run = Run()
    start(TopAppBarScrollKind.Pinned, run)
    run.behavior.nestedScrollConnection.onPostScroll(Offset(0f, -20f), Offset.Zero, NestedScrollSource.UserInput)
    assertEquals(-20f, run.behavior.state.contentOffset)
    assertEquals(0f, run.behavior.state.heightOffset, "a pinned bar does not collapse")
    until("the guest's contentOffset follows the host's") { run.proxy.contentOffset == -20f }
  }

  @Test fun exitUntilCollapsedCollapsesOnAPreScrollAndTheGuestMayResetIt() = runComposeUiTest {
    val run = Run()
    start(TopAppBarScrollKind.ExitUntilCollapsed, run)
    run.behavior.nestedScrollConnection.onPreScroll(Offset(0f, -40f), NestedScrollSource.UserInput)
    until("the guest's heightOffset follows the host's") { run.proxy.heightOffset == -40f }
    // The guest sets the offset back (a command that is not awaited); the host's state is the one that moves.
    run.proxy.heightOffset = 0f
    until("the host's state followed the guest's command") { run.behavior.state.heightOffset == 0f }
  }
}
