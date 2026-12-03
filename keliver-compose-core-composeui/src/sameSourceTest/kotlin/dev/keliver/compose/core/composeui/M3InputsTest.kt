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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.M3InputsPanel as GuestM3InputsPanel
import dev.keliver.compose.core.composeui.samples.native.M3InputsPanel as NativeM3InputsPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-17: Material 3 part 2 (checkbox, tri-state checkbox, switch, radio button, slider, two text fields on a
 * `TextFieldState`) draws the same pixels as native Compose. The guest goes through the real protocol into the
 * generated renderers, which bind each `TextFieldState` through `handWrittenRemoteHost`. Typing into the real
 * field reaches the guest, which redraws the `Text` that reads the state, and a tap on a checkbox or a switch
 * reaches the guest once.
 */
@OptIn(ExperimentalTestApi::class)
class M3InputsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.samePixels(onEvent: (String) -> Unit): GuestOnHost {
    val host = guestOnHost { GuestM3InputsPanel(onEvent = onEvent) }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            NativeM3InputsPanel(onEvent = {})
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    pump(host, 5)
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-17/m3-inputs-native.png", native)
    saveImage("ms4-17/m3-inputs-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-17/m3-inputs-diff.png"), "pixels that differ between native Compose and the generated guest")
    return host
  }

  private fun ComposeUiTest.pump(host: GuestOnHost, times: Int) {
    repeat(times) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  @Test fun samePixelsForTheMaterial3Part2Sample() = runComposeUiTest {
    samePixels { }
    Unit
  }

  /** The host's real field is typed into; the edit reaches the guest's `TextFieldState` once, with the cursor after it. */
  @Test fun typingReachesTheGuestAndComesBackOnce() = runComposeUiTest {
    val host = samePixels { }
    onNodeWithText("Hello, Ada").assertExistsOnce()
    val field = onAllNodes(hasSetTextAction() and hasAnyAncestor(hasTestTag("guest")))[0]
    field.performTextInput("!")
    pump(host, 6)
    onNodeWithText("Hello, Ada!").assertExistsOnce()
    // A second edit lands after the first: the host's selection followed the first one, and the guest did not undo it.
    field.performTextInput("?")
    pump(host, 6)
    onNodeWithText("Hello, Ada!?").assertExistsOnce()
  }

  @Test fun aTapOnACheckboxAndASwitchReachesTheGuestOnce() = runComposeUiTest {
    val events = mutableListOf<String>()
    val host = samePixels { events += it }
    onAllNodes(isToggleable())[0].performClick()
    pump(host, 4)
    onAllNodes(isToggleable())[2].performClick()
    pump(host, 4)
    assertEquals(listOf("check:true", "switch:false"), events)
  }

  private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertExistsOnce() {
    assertExists()
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
