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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.animation.AnimatedVisibility
import dev.keliver.compose.animation.animateContentSize
import dev.keliver.compose.core.composeui.samples.guest.AnimatedPanel
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * NF5 A4a, replay snapping (docs/SHOW_BEFORE_COMPUTE.md 2.4): a node replayed from a stored frame is
 * composed once, with its end state already in place, so its first frame is the settled one. The
 * generated host widgets do this with Material's own `AnimatedVisibility` and `animateContentSize`
 * (an animation plays only on a change after the first composition), so nothing here builds a
 * special case; these tests hold it so, with the frame clock stopped so that any animation that did
 * start would show as a first frame short of its end.
 */
@OptIn(ExperimentalTestApi::class)
class ReplaySnapTest {
  // A guest's recomposer would outlive its test and show as pending work to a later test's frame checks.
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  /** The host tree for [content], composed once from a first batch (as a replay applies it), clock stopped. */
  private fun ComposeUiTest.replay(content: @Composable () -> Unit) {
    val host = guestOnHost { content() }.also { hosts += it }
    mainClock.autoAdvance = false
    setContent { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { host.root.Render(null) } } }
    mainClock.advanceTimeByFrame() // the first frame
  }

  private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

  @Composable
  private fun VisibilityProbe(visible: Boolean) {
    GuestColumn(GuestModifier.guestSize(200.guestDp, 200.guestDp)) {
      AnimatedVisibility(visible) { GuestBox(GuestModifier.guestSize(80.guestDp, 40.guestDp).background(GuestColor.Red)) }
    }
  }

  private fun ComposeUiTest.pixel(x: Int, y: Int): Color = onRoot().captureToImage().toPixelMap()[x, y]

  @Test fun aReplayedVisibleNodeShowsInFullOnTheFirstFrame() = runComposeUiTest {
    replay { VisibilityProbe(visible = true) }

    // Full alpha, full size: the box is red through its whole 80x40 area, and not beyond it.
    assertEquals(Color.Red, pixel(40, 20))
    assertEquals(Color.Red, pixel(2, 2))
    assertEquals(Color.Red, pixel(77, 37))
    assertTrue(pixel(100, 20) != Color.Red, "nothing beyond the box")
    val first = (pixel(40, 20))

    mainClock.advanceTimeBy(2_000)
    assertEquals(first, pixel(40, 20), "settled is what the first frame showed")
  }

  @Test fun aReplayedHiddenNodeIsNotThereOnTheFirstFrame() = runComposeUiTest {
    replay { VisibilityProbe(visible = false) }

    // Compared with the background, not with red: a half-faded red would also differ from red.
    val background = pixel(250, 350)
    assertEquals(background, pixel(40, 20), "nothing is drawn, and nothing fades out")
    mainClock.advanceTimeBy(2_000)
    assertEquals(background, pixel(40, 20))
  }

  @Test fun anExtraAnimatedValueIsAtItsTargetOnTheFirstFrame() = runComposeUiTest {
    // `animateFloatAsState`, `animateDpAsState` and `animateColorAsState` of the panel travel as
    // ExtraAnimated references; their first composition is at the target: 96 dp, alpha 1, the purple.
    val purple = Color(0xFF6750A4)
    replay { AnimatedPanel(expanded = true) }
    // The box is at 16 dp, 96 dp square (a collapsed one would end at 64): in at 100, out at 120.
    assertEquals(purple, pixel(64, 64), "full alpha, the target colour")
    assertEquals(purple, pixel(100, 100), "the target size, not the start's 48 dp")
    val first = listOf(pixel(64, 64), pixel(100, 100), pixel(120, 64))

    mainClock.advanceTimeBy(2_000)
    assertEquals(first, listOf(pixel(64, 64), pixel(100, 100), pixel(120, 64)), "settled is what the first frame showed")
  }

  @Test fun anAnimatedItemOfALazyListIsPlacedAndShownOnTheFirstFrame() = runComposeUiTest {
    // `Modifier.animateItem()` animates an item's placement and its fade after the list is composed;
    // the items of the first composition are neither moved nor faded in.
    replay {
      dev.keliver.compose.foundation.lazy.LazyColumn(GuestModifier.guestSize(200.guestDp, 400.guestDp)) {
        items(6, key = { it }) { index ->
          GuestText("Item $index", GuestModifier.animateItem().guestSize(200.guestDp, 40.guestDp).background(GuestColor.Red))
        }
      }
    }
    val tops = (0 until 6).map { onNodeWithText("Item $it").bounds().top }
    assertEquals(listOf(0f, 40f, 80f, 120f, 160f, 200f), tops, "placed at their slots")
    assertEquals(Color.Red, pixel(2, 2), "fully opaque on the first frame")
    assertEquals(Color.Red, pixel(2, 222), "the last of the six rows too")

    mainClock.advanceTimeBy(2_000)
    assertEquals(tops, (0 until 6).map { onNodeWithText("Item $it").bounds().top })
    assertEquals(Color.Red, pixel(2, 2))
  }

  @Test fun theSamplesAnimatedVisibilityIsSettledOnTheFirstFrame() = runComposeUiTest {
    replay { AnimatedPanel(expanded = true) }
    val first = onNodeWithText("Shown when expanded").bounds()
    mainClock.advanceTimeBy(2_000)
    assertEquals(first, onNodeWithText("Shown when expanded").bounds(), "the node did not grow after the first frame")
  }

  @Test fun animateContentSizeLaysOutAtItsFinalSizeOnTheFirstFrame() = runComposeUiTest {
    replay { AnimatedPanel(expanded = true) }
    val first = onNodeWithText("Two\nlines").bounds()
    mainClock.advanceTimeBy(2_000)
    val settled = onNodeWithText("Two\nlines").bounds()

    assertEquals(settled, first, "first-frame size equals the settled size")
    assertTrue(first.height > 0f)
  }

  @Test fun animateContentSizeOfACollapsedTextIsAlsoSettled() = runComposeUiTest {
    replay { AnimatedPanel(expanded = false) }
    val first = onNodeWithText("One line").bounds()
    mainClock.advanceTimeBy(2_000)

    assertEquals(first, onNodeWithText("One line").bounds())
  }

  @Test fun theAnimateContentSizeModifierStillAnimatesALaterChange() = runComposeUiTest {
    // The other half of the rule: only the first composition snaps. A change after it is animated.
    var expanded by mutableStateOf(false)
    val host = guestOnHost {
      GuestColumn(GuestModifier.guestSize(200.guestDp, 200.guestDp)) {
        GuestText(if (expanded) "Two\nlines" else "One line", GuestModifier.animateContentSize())
      }
    }
    hosts += host
    mainClock.autoAdvance = false
    setContent { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { host.root.Render(null) } } }
    mainClock.advanceTimeByFrame()
    val before = onNodeWithText("One line").bounds().height

    expanded = true
    repeat(3) {
      mainClock.advanceTimeByFrame()
      host.pump()
    }
    mainClock.advanceTimeByFrame()
    val midway = onNodeWithText("Two\nlines").bounds().height
    mainClock.advanceTimeBy(2_000)
    val settled = onNodeWithText("Two\nlines").bounds().height

    assertTrue(settled > before, "two lines are taller than one: $before, $settled")
    assertTrue(midway < settled, "a later change is animated: $midway of $settled")
  }
}
