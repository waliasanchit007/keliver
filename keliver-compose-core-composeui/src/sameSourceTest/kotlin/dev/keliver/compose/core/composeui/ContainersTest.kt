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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.core.composeui.samples.guest.M3DrawerCommands as GuestM3DrawerCommands
import dev.keliver.compose.core.composeui.samples.native.M3DrawerCommands as NativeM3DrawerCommands
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-18, core's containers (drawers, snackbar, swipe to dismiss, pull to refresh): each gate drives the real widget the
 * generated renderer draws, through the guest's state handle, in the same steps as the native sample.
 */
@OptIn(ExperimentalTestApi::class)
class ContainersTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  /** The steps of [M3DrawerCommands]: closed on entry, opened by the page's `open()`, closed by the drawer item's `close()`. */
  private fun ComposeUiTest.drawerSteps(host: GuestOnHost?): List<String> {
    val steps = mutableListOf<String>()
    settle(host)
    steps += "start: ${observeDrawer()}"
    onNodeWithText("Open").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "after open(): ${observeDrawer()}"
    onNodeWithText("Close").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "after close(): ${observeDrawer()}"
    return steps
  }

  @Test fun aDrawerStateCommandDrivesTheRealDrawerAndItsValueComesBack() {
    val expected = listOf(
      "start: drawer: Closed, body shown: false",
      "after open(): drawer: Open, body shown: true",
      "after close(): drawer: Closed, body shown: false",
    )
    val native = mutableListOf<String>()
    runComposeUiTest {
      setContent { Theme { NativeM3DrawerCommands() } }
      native += drawerSteps(null)
    }
    assertEquals(expected, native, "the native sample's steps")
    val guest = mutableListOf<String>()
    runComposeUiTest {
      val host = guestOnHost { GuestM3DrawerCommands() }.also { hosts += it }
      setContent { Theme { Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } } }
      guest += drawerSteps(host)
    }
    assertEquals(expected, guest, "the guest's steps, through the generated ModalNavigationDrawer and the host's real DrawerState")
  }

  private fun ComposeUiTest.observeDrawer(): String {
    val value = listOf("Closed", "Open").singleOrNull { onAllNodesWithText("drawer: $it").fetchSemanticsNodes().size == 1 } ?: "?"
    val shown = try {
      onNodeWithText("Drawer body").assertIsDisplayed()
      true
    } catch (e: AssertionError) {
      false
    }
    return "drawer: $value, body shown: $shown"
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(PUMPS) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }

  private companion object {
    const val PUMPS = 12
  }
}
