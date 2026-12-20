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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.SwitchColorsPadding as GuestSwitchColorsPadding
import dev.keliver.compose.core.composeui.samples.native.SwitchColorsPadding as NativeSwitchColorsPadding
import dev.keliver.compose.foundation.layout.PaddingValues as GuestPaddingValues
import dev.keliver.compose.material3.OutlinedTextFieldDefaults as GuestOutlinedTextFieldDefaults
import dev.keliver.compose.material3.TextFieldDefaults as GuestTextFieldDefaults
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-17f (docs/COMPOSE_GENERATOR_DESIGN.md §30.3): `SwitchDefaults.colors(...)` with arguments and the text fields'
 * `contentPadding` (with the three `*Defaults` factories that make it). A coloured switch (checked, unchecked, disabled) and a
 * padded field of each kind draw the same pixels from the guest as natively, and the factories the guest computes are Compose's.
 */
@OptIn(ExperimentalTestApi::class)
class SwitchPaddingTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.pump(host: GuestOnHost, times: Int) {
    repeat(times) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  @Test fun samePixelsForColouredSwitchesAndPaddedFields() = runComposeUiTest {
    val host = guestOnHost { GuestSwitchColorsPadding() }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 420.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            Box(Modifier.testTag("native")) { NativeSwitchColorsPadding() }
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    pump(host, 5)
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-17f/switch-padding-native.png", native)
    saveImage("ms4-17f/switch-padding-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-17f/switch-padding-diff.png"), "pixels that differ between native Compose and the generated guest")
  }

  private fun assertSame(what: String, native: PaddingValues, guest: GuestPaddingValues) {
    // Left to right: the start edge is the left one.
    val d = LayoutDirection.Ltr
    assertEquals(
      listOf(native.calculateLeftPadding(d).value, native.calculateTopPadding().value, native.calculateRightPadding(d).value, native.calculateBottomPadding().value),
      listOf(guest.start.value, guest.top.value, guest.end.value, guest.bottom.value),
      what,
    )
  }

  /** The three factories the guest computes are Compose's: their defaults, and each argument on its own. */
  @Test fun theGuestComputedPaddingFactoriesAreComposes() {
    assertSame("contentPaddingWithLabel()", TextFieldDefaults.contentPaddingWithLabel(), GuestTextFieldDefaults.contentPaddingWithLabel())
    assertSame("contentPaddingWithoutLabel()", TextFieldDefaults.contentPaddingWithoutLabel(), GuestTextFieldDefaults.contentPaddingWithoutLabel())
    assertSame("OutlinedTextFieldDefaults.contentPadding()", OutlinedTextFieldDefaults.contentPadding(), GuestOutlinedTextFieldDefaults.contentPadding())
    assertSame(
      "contentPaddingWithLabel(start, end, top, bottom)",
      TextFieldDefaults.contentPaddingWithLabel(start = 1.dp, end = 2.dp, top = 3.dp, bottom = 4.dp),
      GuestTextFieldDefaults.contentPaddingWithLabel(start = 1.guestDp, end = 2.guestDp, top = 3.guestDp, bottom = 4.guestDp),
    )
    assertSame(
      "contentPaddingWithoutLabel(start, top, end, bottom)",
      TextFieldDefaults.contentPaddingWithoutLabel(start = 1.dp, top = 2.dp, end = 3.dp, bottom = 4.dp),
      GuestTextFieldDefaults.contentPaddingWithoutLabel(start = 1.guestDp, top = 2.guestDp, end = 3.guestDp, bottom = 4.guestDp),
    )
    assertSame(
      "OutlinedTextFieldDefaults.contentPadding(start, top, end, bottom)",
      OutlinedTextFieldDefaults.contentPadding(start = 1.dp, top = 2.dp, end = 3.dp, bottom = 4.dp),
      GuestOutlinedTextFieldDefaults.contentPadding(start = 1.guestDp, top = 2.guestDp, end = 3.guestDp, bottom = 4.guestDp),
    )
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
