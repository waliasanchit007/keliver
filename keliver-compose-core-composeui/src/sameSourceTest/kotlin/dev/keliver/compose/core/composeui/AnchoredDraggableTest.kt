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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.gestures.guest.AnchoredProgrammatic as GuestAnchoredProgrammatic
import dev.keliver.compose.core.composeui.gestures.guest.AnchoredSheet as GuestAnchoredSheet
import dev.keliver.compose.core.composeui.gestures.guest.AnchoredThree as GuestAnchoredThree
import dev.keliver.compose.core.composeui.gestures.guest.ScrollableInsideScroll as GuestScrollableInsideScroll
import dev.keliver.compose.core.composeui.gestures.native.AnchoredProgrammatic as NativeAnchoredProgrammatic
import dev.keliver.compose.core.composeui.gestures.native.AnchoredSheet as NativeAnchoredSheet
import dev.keliver.compose.core.composeui.gestures.native.AnchoredThree as NativeAnchoredThree
import dev.keliver.compose.core.composeui.gestures.native.ScrollableInsideScroll as NativeScrollableInsideScroll
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private typealias Step = ComposeUiTest.() -> Unit

/**
 * MS4-47 slice 3 (design §41.2): `anchoredDraggable` with `AnchoredDraggableState`, and `scrollable(ScrollState)`. The same source
 * against native Compose and against the guest on the host, on PRODUCTION's root shape (a `ComposeWidgetChildren`): the pixels and the
 * values the state reads (current, settled, target, offset) at rest, in the middle of a drag (the finger still down), settled after the
 * drag, and moved by `animateTo` and `snapTo`.
 */
@OptIn(ExperimentalTestApi::class)
class AnchoredDraggableTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(5) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  private class Shot(val image: ImageBitmap, val line: String)

  /** The screen after each of [steps], natively and then in the guest; [onLine] feeds the screen's reading of its state. */
  private fun ComposeUiTest.shots(
    native: @Composable ((String) -> Unit) -> Unit,
    guest: @Composable ((String) -> Unit) -> Unit,
    steps: List<Step>,
    production: Boolean = true,
    width: Int = 200,
    height: Int = 200,
  ): Pair<List<Shot>, List<Shot>> {
    var line = ""
    var showGuest by mutableStateOf(false)
    val host = guestOnHost(productionRoot = production) { guest { line = it } }.also { hosts += it }
    setContent {
      MaterialTheme {
        Box(Modifier.size(width.dp, height.dp).testTag("slot")) {
          if (showGuest) {
            if (production) host.productionRoot!!.Render() else host.root.Render(null)
          } else {
            native { line = it }
          }
        }
      }
    }
    fun run(h: GuestOnHost?): List<Shot> {
      val out = mutableListOf<Shot>()
      for (step in steps) {
        step()
        settle(h)
        out += Shot(onNodeWithTag("slot").captureToImage(), line)
      }
      return out
    }
    settle(null)
    val nativeShots = run(null)
    line = ""
    showGuest = true
    settle(host)
    val guestShots = run(host)
    return nativeShots to guestShots
  }

  private fun ComposeUiTest.assertSame(name: String, labels: List<String>, n: List<Shot>, g: List<Shot>) {
    for (i in n.indices) {
      saveImage("ms4-47c/$name-${labels[i]}-native.png", n[i].image)
      saveImage("ms4-47c/$name-${labels[i]}-guest.png", g[i].image)
      assertEquals(0, differingPixels(n[i].image, g[i].image, "ms4-47c/$name-${labels[i]}-diff.png"), "$name at ${labels[i]}: pixels that differ between native Compose and the guest")
      assertEquals(n[i].line, g[i].line, "$name at ${labels[i]}: what the state reads (current/settled/target/offset)")
    }
  }

  /** A finger down at the first point, moved through the rest, and lifted when [release]. */
  private fun finger(vararg points: Pair<Float, Float>, release: Boolean = false): Step = {
    onNodeWithTag("slot").performTouchInput {
      down(Offset(points[0].first, points[0].second))
      for (p in points.drop(1)) moveTo(Offset(p.first, p.second))
      if (release) up()
    }
  }

  private val fingerUp: Step = { onNodeWithTag("slot").performTouchInput { up() } }

  @Test fun aSheetAtRestMidDragAndSettledDrawsLikeNative() = runComposeUiTest {
    val labels = listOf("rest", "mid-drag", "settled-open", "mid-drag-back", "settled-closed")
    val steps: List<Step> = listOf(
      {},
      finger(50f to 50f, 50f to 100f, 50f to 150f),
      fingerUp,
      finger(50f to 190f, 50f to 150f, 50f to 70f),
      fingerUp,
    )
    val (n, g) = shots({ NativeAnchoredSheet(it) }, { GuestAnchoredSheet(it) }, steps)
    assertEquals("Closed/Closed/Closed/0.0", n[0].line, "native at rest")
    assertTrue(n[1].line.startsWith("Closed/Closed/Open/"), "native mid-drag: the target is Open already: ${n[1].line}")
    assertEquals("Open/Open/Open/160.0", n[2].line, "native settles at Open")
    assertEquals("Closed/Closed/Closed/0.0", n[4].line, "native settles back at Closed")
    assertSame("sheet", labels, n, g)
  }

  @Test fun aSheetOnACoreOnlyRootDrawsLikeNativeToo() = runComposeUiTest {
    val labels = listOf("rest", "settled-open")
    val steps: List<Step> = listOf({}, finger(50f to 50f, 50f to 100f, 50f to 150f, release = true))
    val (n, g) = shots({ NativeAnchoredSheet(it) }, { GuestAnchoredSheet(it) }, steps, production = false)
    assertEquals("Open/Open/Open/160.0", n[1].line)
    assertSame("sheet-core", labels, n, g)
  }

  @Test fun aShortDragSpringsBackLikeNative() = runComposeUiTest {
    val labels = listOf("rest", "settled")
    val steps: List<Step> = listOf({}, finger(50f to 50f, 50f to 70f, 50f to 90f, release = true))
    val (n, g) = shots({ NativeAnchoredSheet(it) }, { GuestAnchoredSheet(it) }, steps)
    assertEquals("Closed/Closed/Closed/0.0", n[1].line, "native: not past the threshold")
    assertSame("sheet-short", labels, n, g)
  }

  @Test fun animateToAndSnapToMoveTheStateLikeNative() = runComposeUiTest {
    var open by mutableStateOf(false)
    val labels = listOf("rest", "animated-open", "snapped-closed")
    val steps: List<Step> = listOf({ open = false }, { open = true }, { open = false })
    val (n, g) = shots({ NativeAnchoredProgrammatic(open, it) }, { GuestAnchoredProgrammatic(open, it) }, steps)
    assertEquals("Open/Open/Open/160.0", n[1].line, "native animates to Open")
    assertEquals("Closed/Closed/Closed/0.0", n[2].line, "and snaps back")
    assertSame("programmatic", labels, n, g)
  }

  @Test fun threeIntegerAnchorsWithAReversedDirectionDrawLikeNative() = runComposeUiTest {
    val labels = listOf("rest", "mid-drag", "settled")
    val steps: List<Step> = listOf(
      {},
      finger(80f to 90f, 50f to 90f, 20f to 90f),
      fingerUp,
    )
    val (n, g) = shots({ NativeAnchoredThree(it) }, { GuestAnchoredThree(it) }, steps, height = 100)
    assertTrue(n[0].line.startsWith("1/1/1/60.0/"), "native starts at the middle anchor: ${n[0].line}")
    assertSame("three", labels, n, g)
  }

  @Test fun aScrollableScrollStateTakesTheDragFromTheColumnBehindIt() = runComposeUiTest {
    val labels = listOf("rest", "dragged-over-the-box")
    val steps: List<Step> = listOf({}, finger(100f to 180f, 100f to 150f, 100f to 100f, release = true))
    val (n, g) = shots({ NativeScrollableInsideScroll() }, { GuestScrollableInsideScroll() }, steps)
    assertEquals(0, differingPixels(n[0].image, n[1].image, "ms4-47c/scrollable-native-moved-diff.png"), "native: the box's own state took the drag, the column did not scroll")
    assertEquals(0, differingPixels(g[0].image, g[1].image, "ms4-47c/scrollable-guest-moved-diff.png"), "the guest: the same")
    assertSame("scrollable", labels, n, g)
  }
}
