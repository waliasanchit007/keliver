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
import dev.keliver.compose.core.composeui.samples.guest.WideRailPanel as GuestWideRailPanel
import dev.keliver.compose.core.composeui.samples.native.WideRailPanel as NativeWideRailPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-50, `WideNavigationRail` on `WideNavigationRailState` (a G2 remote object): the same screen draws the same pixels
 * natively and as a guest at rest (collapsed), after a tap on the first item (a selection the screen holds), and after a
 * tap on the second item, whose handler sends `expand()` to the host's state (the command reaches the real rail, which
 * grows, and the observed `currentValue` comes back so the guest's text and its items' `railExpanded` follow).
 */
@OptIn(ExperimentalTestApi::class)
class WideRailTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.pictures(host: GuestOnHost?): List<ImageBitmap> {
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 400.dp).testTag("slot")) {
          if (host != null) host.root.Render(null) else NativeWideRailPanel()
        }
      }
    }
    settle(host)
    onAllNodesWithText("item 0, expanded false").assertCountEquals(1)
    val rest = onNodeWithTag("slot").captureToImage()
    // A tap that CHANGES the selection and does not expand: the second item is drawn selected, the rail stays collapsed.
    onNodeWithText("S").performClick()
    settle(host)
    onAllNodesWithText("item 1, expanded false").assertCountEquals(1)
    val first = onNodeWithTag("slot").captureToImage()
    onNodeWithText("M").performClick()
    settle(host)
    onAllNodesWithText("item 2, expanded true").assertCountEquals(1)
    return listOf(rest, first, onNodeWithTag("slot").captureToImage())
  }

  @Test fun theRailDrawsTheSamePixelsAtRestAndAfterTheStateChanges() {
    var native: List<ImageBitmap>? = null
    runComposeUiTest { native = pictures(null) }
    var guest: List<ImageBitmap>? = null
    runComposeUiTest { guest = pictures(guestOnHost { GuestWideRailPanel() }.also { hosts += it }) }
    // The selection step is a real change (not the rest picture again).
    assertTrue(differingPixels(native!![0], native!![1], "ms4-50/wide-rail-selection-change.png") > 0, "the selection tap changed nothing")
    for ((i, step) in listOf("rest", "selected", "expanded").withIndex()) {
      saveImage("ms4-50/wide-rail-$step-native.png", native!![i])
      saveImage("ms4-50/wide-rail-$step-guest.png", guest!![i])
      assertEquals(0, differingPixels(native!![i], guest!![i], "ms4-50/wide-rail-$step-diff.png"), "$step: pixels that differ between native Compose and the guest")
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
