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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.NavigationPanel as GuestNavigationPanel
import dev.keliver.compose.core.composeui.samples.native.NavigationPanel as NativeNavigationPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-18, core's navigation family (CenterAlignedTopAppBar, PrimaryTabRow, Tab, NavigationRail, NavigationRailItem): the
 * same screen draws the same pixels natively and as a guest through the generated renderers, before and after a tap on a
 * tab and on a rail item. The taps reach the guest (its text follows), and the moved tab indicator and the newly selected
 * rail item are drawn as natively.
 */
@OptIn(ExperimentalTestApi::class)
class NavigationTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  /** The screen before and after the taps, on one side. */
  private fun ComposeUiTest.pictures(host: GuestOnHost?): Pair<ImageBitmap, ImageBitmap> {
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (host != null) host.root.Render(null) else NativeNavigationPanel()
        }
      }
    }
    settle(host)
    onAllNodesWithText("tab 0, rail 0").assertCountEquals(1)
    val before = onNodeWithTag("slot").captureToImage()
    onNodeWithText("Meet").performClick()
    settle(host)
    onNodeWithText("Starred").performClick()
    settle(host)
    onAllNodesWithText("tab 2, rail 1").assertCountEquals(1)
    return before to onNodeWithTag("slot").captureToImage()
  }

  @Test fun theNavigationScreenDrawsTheSamePixelsBeforeAndAfterTaps() {
    var native: Pair<ImageBitmap, ImageBitmap>? = null
    runComposeUiTest { native = pictures(null) }
    var guest: Pair<ImageBitmap, ImageBitmap>? = null
    runComposeUiTest { guest = pictures(guestOnHost { GuestNavigationPanel() }.also { hosts += it }) }
    for ((step, images) in listOf("before" to (native!!.first to guest!!.first), "after" to (native!!.second to guest!!.second))) {
      saveImage("ms4-18/navigation-$step-native.png", images.first)
      saveImage("ms4-18/navigation-$step-guest.png", images.second)
      assertEquals(0, differingPixels(images.first, images.second, "ms4-18/navigation-$step-diff.png"), "$step the taps: pixels that differ between native Compose and the guest")
    }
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
    const val PUMPS = 8
  }
}
