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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.SelectionPanel as GuestSelectionPanel
import dev.keliver.compose.core.composeui.samples.native.SelectionPanel as NativeSelectionPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Design §45.2: one source, written for Compose (`TextRange`, `rememberTextFieldState(text, selection)`, `edit { selection = … }`,
 * `substring(range)`), compiles for the guest by its imports alone and draws the same pixels as native Compose, the selection
 * reads included (they are text in the panel, so a read that differs shows as a pixel).
 */
@OptIn(ExperimentalTestApi::class)
class SelectionSameSourceTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  @Test fun theSelectionPanelDrawsTheSamePixelsAsNativeCompose() = runComposeUiTest {
    val host = guestOnHost { GuestSelectionPanel() }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 400.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            NativeSelectionPanel()
          }
        }
      }
    }
    repeat(5) { waitForIdle() }
    val native = onNodeWithTag("slot").captureToImage()
    onNodeWithText("edited: goodbye, Compose Compose").assertExists()
    onNodeWithText("initial: Initial 7").assertExists()
    onNodeWithText("moved: Compose 6..13").assertExists()
    onNodeWithText("ended collapsed: true at 16").assertExists()
    onNodeWithText("all: pick it all true").assertExists()
    onNodeWithText("zero: true true true").assertExists()
    showGuest = true
    repeat(8) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("textrange/selection-native.png", native)
    saveImage("textrange/selection-guest.png", guest)
    // The guest shows the same reads as native Compose did.
    onNodeWithText("edited: goodbye, Compose Compose").assertExists()
    onNodeWithText("initial: Initial 7").assertExists()
    onNodeWithText("moved: Compose 6..13").assertExists()
    onNodeWithText("ended collapsed: true at 16").assertExists()
    onNodeWithText("all: pick it all true").assertExists()
    onNodeWithText("zero: true true true").assertExists()
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "textrange/selection-diff.png"), "pixels that differ between native Compose and the generated guest")
  }
}
