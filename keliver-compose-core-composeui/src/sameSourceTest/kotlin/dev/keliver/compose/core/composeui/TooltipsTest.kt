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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.TooltipPositionPanel as GuestTooltipPositionPanel
import dev.keliver.compose.core.composeui.samples.guest.TooltipsPanel as GuestTooltipsPanel
import dev.keliver.compose.core.composeui.samples.native.TooltipPositionPanel as NativeTooltipPositionPanel
import dev.keliver.compose.core.composeui.samples.native.TooltipsPanel as NativeTooltipsPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-17b (docs/COMPOSE_GENERATOR_DESIGN.md §31): a rich and a plain tooltip, each a widget on TooltipBox's `TooltipScope`,
 * draw the same pixels natively and as a guest. The rich tooltip's action reaches the guest (its count), whose
 * `TooltipState.dismiss()` hides the real tooltip and whose next `show()` shows the plain one.
 */
@OptIn(ExperimentalTestApi::class)
class TooltipsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun SkikoComposeUiTest.advance(host: GuestOnHost?) {
    repeat(SETTLE) {
      mainClock.advanceTimeByFrame()
      host?.pump(mainClock.currentTime * 1_000_000)
    }
  }

  /** The screen with the rich tooltip, then after its action (the plain tooltip). */
  private fun SkikoComposeUiTest.pictures(host: GuestOnHost?): Pair<ImageBitmap, ImageBitmap> {
    mainClock.autoAdvance = false
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp)) {
          if (host != null) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else NativeTooltipsPanel()
        }
      }
    }
    advance(host)
    onAllNodesWithText("Rich title").assertCountEquals(1)
    val before = captureToImage()
    onNodeWithText("Got it").performSemanticsAction(SemanticsActions.OnClick)
    advance(host)
    onAllNodesWithText("taps 1, rich visible false").assertCountEquals(1)
    onAllNodesWithText("Rich title").assertCountEquals(0)
    onAllNodesWithText("Plain tip").assertCountEquals(1)
    return before to captureToImage()
  }

  @Test fun tooltipsDrawTheSamePixelsAndTheActionReachesTheGuest() {
    var native: Pair<ImageBitmap, ImageBitmap>? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { native = pictures(null) }
    var guest: Pair<ImageBitmap, ImageBitmap>? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) {
      guest = pictures(guestOnHost { GuestTooltipsPanel() }.also { hosts += it })
    }
    // A tooltip is a popup: a native image of the anchors alone would equal a guest one that drew none, so the native one must differ.
    val plain = native!!.second.toPixelMap()
    val green = Color(0xFF1B5E20)
    assertTrue((0 until plain.height).any { y -> (0 until plain.width).any { x -> plain[x, y] == green } }, "the native plain tooltip's container is drawn")
    for ((step, images) in listOf("rich" to (native!!.first to guest!!.first), "plain" to (native!!.second to guest!!.second))) {
      saveImage("ms4-17b/tooltips-$step-native.png", images.first)
      saveImage("ms4-17b/tooltips-$step-guest.png", images.second)
      assertEquals(0, differingPixels(images.first, images.second, "ms4-17b/tooltips-$step-diff.png"), "the $step tooltip: pixels that differ between native Compose and the guest")
    }
  }

  private fun SkikoComposeUiTest.positioned(host: GuestOnHost?): Triple<ImageBitmap, androidx.compose.ui.geometry.Rect, androidx.compose.ui.geometry.Rect> {
    mainClock.autoAdvance = false
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp)) {
          if (host != null) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else NativeTooltipPositionPanel()
        }
      }
    }
    advance(host)
    onAllNodesWithText("Below tip").assertCountEquals(1)
    val anchor = onNodeWithText("Below anchor").fetchSemanticsNode().boundsInRoot
    val tip = onNodeWithText("Below tip").fetchSemanticsNode().boundsInRoot
    return Triple(captureToImage(), anchor, tip)
  }

  /** Review fix (MS4-17h): a visible tooltip positioned by `rememberTooltipPositionProvider(Below)`: the default (Above) would put it over the anchor. */
  @Test fun aVisibleTooltipIsPositionedByTheModernFactory() {
    var native: Triple<ImageBitmap, androidx.compose.ui.geometry.Rect, androidx.compose.ui.geometry.Rect>? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { native = positioned(null) }
    var guest: Triple<ImageBitmap, androidx.compose.ui.geometry.Rect, androidx.compose.ui.geometry.Rect>? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { guest = positioned(guestOnHost { GuestTooltipPositionPanel() }.also { hosts += it }) }
    val n = native!!
    val g = guest!!
    assertTrue(n.third.top >= n.second.bottom, "natively the tooltip is below its anchor: tip ${n.third}, anchor ${n.second}")
    assertTrue(g.third.top >= g.second.bottom, "as a guest the tooltip is below its anchor (not the default, above it): tip ${g.third}, anchor ${g.second}")
    assertEquals(n.third, g.third, "the tooltip's bounds")
    saveImage("ms4-17h/tooltip-below-native.png", n.first)
    saveImage("ms4-17h/tooltip-below-guest.png", g.first)
    assertEquals(0, differingPixels(n.first, g.first, "ms4-17h/tooltip-below-diff.png"), "pixels that differ between native Compose and the guest")
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }

  private companion object {
    const val SETTLE = 40
  }
}
