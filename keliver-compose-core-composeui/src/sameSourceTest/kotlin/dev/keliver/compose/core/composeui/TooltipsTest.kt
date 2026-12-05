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
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.TooltipsPanel as GuestTooltipsPanel
import dev.keliver.compose.core.composeui.samples.native.TooltipsPanel as NativeTooltipsPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-17b (docs/COMPOSE_GENERATOR_DESIGN.md §31): a plain and a rich tooltip, each a widget on TooltipBox's `TooltipScope`,
 * draw the same pixels natively and as a guest; the rich tooltip's action reaches the guest (its count), and the
 * `TooltipState.dismiss()` the guest sends hides the real tooltip.
 */
@OptIn(ExperimentalTestApi::class)
class TooltipsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  @Test fun tooltipsDrawTheSamePixelsAndTheActionReachesTheGuest() = runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) {
    mainClock.autoAdvance = false
    val host = guestOnHost { GuestTooltipsPanel() }.also { hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp)) {
          if (showGuest) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else NativeTooltipsPanel()
        }
      }
    }
    repeat(SETTLE) { mainClock.advanceTimeByFrame() }
    val native = captureToImage()
    val pixels = native.toPixelMap()
    val first = pixels[0, 0]
    assertTrue((0 until native.height).any { y -> (0 until native.width).any { x -> pixels[x, y] != first } }, "the native image shows the tooltips")
    onAllNodesWithText("Rich title").assertCountEquals(1)
    showGuest = true
    repeat(SETTLE) {
      mainClock.advanceTimeByFrame()
      host.pump(mainClock.currentTime * 1_000_000)
    }
    onAllNodesWithText("Rich title").assertCountEquals(1)
    val guest = captureToImage()
    saveImage("ms4-17b/tooltips-native.png", native)
    saveImage("ms4-17b/tooltips-guest.png", guest)
    assertEquals(0, differingPixels(native, guest, "ms4-17b/tooltips-diff.png"), "pixels that differ between native Compose and the guest")
    // The action's tap reaches the guest, which dismisses the real tooltip through its state.
    onNodeWithText("Got it").performSemanticsAction(SemanticsActions.OnClick)
    repeat(SETTLE) {
      mainClock.advanceTimeByFrame()
      host.pump(mainClock.currentTime * 1_000_000)
    }
    onAllNodesWithText("taps 1, rich visible false").assertCountEquals(1)
    onAllNodesWithText("Rich title").assertCountEquals(0)
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }

  private companion object {
    const val SETTLE = 40
  }
}
