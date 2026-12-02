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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.focusable
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.focus.FocusDirection as GuestFocusDirection
import dev.keliver.compose.ui.focus.FocusRequester as GuestFocusRequester
import dev.keliver.compose.ui.focus.focusProperties as guestFocusProperties
import dev.keliver.compose.ui.focus.focusRequester as guestFocusRequester
import dev.keliver.compose.ui.focus.onFocusChanged as guestOnFocusChanged
import dev.keliver.compose.ui.platform.LocalFocusManager as GuestLocalFocusManager
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-44: a focus round trip through the real protocol. The guest holds a `FocusRequester`; a click in
 * the guest sends `requestFocus`, the host runs it on its own requester (attached by `focusRequester`),
 * Compose moves the focus, and the new `FocusState` comes back to `onFocusChanged` in the guest.
 */
class FocusTest {
  private fun ComposeUiTest.sync(host: GuestOnHost) {
    repeat(5) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  private fun ComposeUiTest.start(features: Set<String>, guest: @Composable () -> Unit): GuestOnHost {
    val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { guest() } }
    setContent { Box(Modifier.size(300.dp)) { host.root.Render(null) } }
    sync(host)
    return host
  }

  private val hosted = setOf(KeliverHostFeatures.FOCUS_1)

  @Suppress("ktlint:compose:mutable-params-check")
  @Composable
  private fun Panel(log: MutableList<String>) {
    val requester = remember { GuestFocusRequester() }
    var state by remember { mutableStateOf("idle") }
    val manager = GuestLocalFocusManager.current
    Column {
      GuestBox(
        dev.keliver.compose.ui.Modifier
          .guestSize(40.guestDp)
          .guestFocusRequester(requester)
          .guestOnFocusChanged {
            state = if (it.isCaptured) {
              "captured"
            } else if (it.isFocused) {
              "focused"
            } else {
              "idle"
            }
            log += state
          }
          .focusable(),
      )
      Text("state: $state")
      Text("go", modifier = dev.keliver.compose.ui.Modifier.clickable { requester.requestFocus() })
      Text(
        "capture",
        modifier = dev.keliver.compose.ui.Modifier.clickable {
          requester.requestFocus()
          requester.captureFocus()
        },
      )
      Text("free", modifier = dev.keliver.compose.ui.Modifier.clickable { requester.freeFocus() })
      Text("clear", modifier = dev.keliver.compose.ui.Modifier.clickable { manager.clearFocus() })
    }
  }

  @Test fun requestFocusFromTheGuestMovesTheHostsFocusAndTheStateComesBack() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(hosted) { Panel(log) }
    onNodeWithText("state: idle").assertExists()
    onAllNodes(isFocusable()).onFirst().assertIsNotFocused()

    onNodeWithText("go").performClick()
    sync(host)

    onNodeWithText("state: focused").assertExists()
    assertTrue("focused" in log, "$log")
    host.close()
  }

  @Test fun captureAndFreeFocusAreSentAndTheCapturedStateComesBack() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(hosted) { Panel(log) }
    onNodeWithText("capture").performClick()
    sync(host)
    onNodeWithText("state: captured").assertExists()
    onNodeWithText("free").performClick()
    sync(host)
    onNodeWithText("state: focused").assertExists()
    host.close()
  }

  @Test fun theGuestsFocusManagerClearsTheHostsFocus() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(hosted) { Panel(log) }
    onNodeWithText("go").performClick()
    sync(host)
    onNodeWithText("state: focused").assertExists()
    onNodeWithText("clear").performClick()
    sync(host)
    onNodeWithText("state: idle").assertExists()
    host.close()
  }

  @Test fun aSecondRequestAfterTheFirstWasAcknowledgedStillWorks() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(hosted) { Panel(log) }
    repeat(2) {
      onNodeWithText("go").performClick()
      sync(host)
      onNodeWithText("state: focused").assertExists()
      onNodeWithText("clear").performClick()
      sync(host)
      onNodeWithText("state: idle").assertExists()
    }
    assertEquals(listOf("idle", "focused", "idle", "focused", "idle").takeLast(4), log.takeLast(4), "$log")
    host.close()
  }

  @Test fun focusPropertiesCanFocusFalseKeepsTheElementOutOfFocus() = runComposeUiTest {
    val requester = GuestFocusRequester()
    var focused by mutableStateOf(false)
    val host = start(hosted) {
      Column {
        GuestBox(
          dev.keliver.compose.ui.Modifier
            .guestSize(40.guestDp)
            .guestFocusRequester(requester)
            .guestFocusProperties { canFocus = false }
            .guestOnFocusChanged { focused = it.isFocused }
            .focusable(),
        )
        Text("go", modifier = dev.keliver.compose.ui.Modifier.clickable { requester.requestFocus() })
      }
    }
    onNodeWithText("go").performClick()
    sync(host)
    assertTrue(!focused, "an element with canFocus = false did not take the focus")
    host.close()
  }

  @Test fun aHostWithoutTheFeatureDropsFocusCommandsAndDoesNotCrash() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = start(emptySet()) { Panel(log) }
    onNodeWithText("go").performClick()
    sync(host)
    onNodeWithText("state: idle").assertExists()
    assertTrue(log.isEmpty(), "$log")
    host.close()
  }

  @Test fun directionsKeepComposesNumbers() {
    assertEquals(
      listOf(1, 2, 3, 4, 5, 6, 7, 8),
      listOf(
        GuestFocusDirection.Next,
        GuestFocusDirection.Previous,
        GuestFocusDirection.Left,
        GuestFocusDirection.Right,
        GuestFocusDirection.Up,
        GuestFocusDirection.Down,
        GuestFocusDirection.Enter,
        GuestFocusDirection.Exit,
      ).map { it.hashCode() },
    )
  }
}
