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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.M3OpenMenu as GuestM3OpenMenu
import dev.keliver.compose.core.composeui.samples.guest.M3SheetCommands as GuestM3SheetCommands
import dev.keliver.compose.core.composeui.samples.native.M3OpenMenu as NativeM3OpenMenu
import dev.keliver.compose.core.composeui.samples.native.M3SheetCommands as NativeM3SheetCommands
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-18, the overlays group (`keliver-compose-material3-overlays`): an open `DropdownMenu` with its styling draws the
 * same pixels as native Compose (the whole scene, so the menu's popup layer is compared), and a `SheetState` the guest
 * holds drives the real `ModalBottomSheet` the generated renderer draws: `hide()` and `show()` reach the host's state,
 * and `isVisible` comes back, in the same steps as the native sample.
 */
@OptIn(ExperimentalTestApi::class)
class OverlaysTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  @Test fun anOpenMenuDrawsTheSamePixelsAsNativeCompose() = runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) {
    mainClock.autoAdvance = false
    val host = guestOnHost { GuestM3OpenMenu() }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp)) {
          if (showGuest) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else NativeM3OpenMenu()
        }
      }
    }
    repeat(SETTLE) { mainClock.advanceTimeByFrame() }
    val native = captureToImage()
    // The anchor box draws nothing, so a popup that was not captured would leave both images blank and pass: the native one drew the menu.
    val pixels = native.toPixelMap()
    val first = pixels[0, 0]
    assertTrue((0 until native.height).any { y -> (0 until native.width).any { x -> pixels[x, y] != first } }, "the native image shows the open menu")
    showGuest = true
    repeat(SETTLE) {
      mainClock.advanceTimeByFrame()
      host.pump(mainClock.currentTime * 1_000_000)
    }
    val guest = captureToImage()
    saveImage("ms4-18/open-menu-native.png", native)
    saveImage("ms4-18/open-menu-guest.png", guest)
    assertEquals(0, differingPixels(native, guest, "ms4-18/open-menu-diff.png"), "pixels that differ between native Compose and the generated guest")
  }

  /** The steps of [M3SheetCommands]: shown on entry, hidden by the sheet's `hide()`, shown again by the page's `show()`. */
  private fun ComposeUiTest.sheetSteps(host: GuestOnHost?): List<String> {
    val steps = mutableListOf<String>()
    settle(host)
    steps += "start: ${observe()}"
    onNodeWithText("Hide").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "after hide(): ${observe()}"
    onNodeWithText("Show").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "after show(): ${observe()}"
    return steps
  }

  @Test fun aSheetStateCommandDrivesTheRealSheetAndItsValueComesBack() {
    val expected = listOf(
      "start: visible: true, body shown: true",
      "after hide(): visible: false, body shown: false",
      "after show(): visible: true, body shown: true",
    )
    val native = mutableListOf<String>()
    runComposeUiTest {
      setContent { Theme { NativeM3SheetCommands() } }
      native += sheetSteps(null)
    }
    assertEquals(expected, native, "the native sample's steps")
    val guest = mutableListOf<String>()
    runComposeUiTest {
      val host = guestOnHost { GuestM3SheetCommands() }.also { hosts += it }
      setContent { Theme { Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } } }
      guest += sheetSteps(host)
    }
    assertEquals(expected, guest, "the guest's steps, through the generated ModalBottomSheet and the host's real SheetState")
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(PUMPS) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.observe(): String {
    val visible = when {
      onAllNodesWithText("visible: true").fetchSemanticsNodes().size == 1 -> "true"
      onAllNodesWithText("visible: false").fetchSemanticsNodes().size == 1 -> "false"
      else -> "?"
    }
    val shown = try {
      onNodeWithText("Sheet body").assertIsDisplayed()
      true
    } catch (e: AssertionError) {
      false
    }
    return "visible: $visible, body shown: $shown"
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }

  private companion object {
    const val SETTLE = 40
    const val PUMPS = 12
  }
}
