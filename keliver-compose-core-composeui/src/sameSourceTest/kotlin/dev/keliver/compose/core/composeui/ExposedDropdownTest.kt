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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SkikoComposeUiTest
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.ExposedDropdownDefaultsPanel as GuestExposedDropdownDefaultsPanel
import dev.keliver.compose.core.composeui.samples.guest.ExposedDropdownNestedPanel as GuestExposedDropdownNestedPanel
import dev.keliver.compose.core.composeui.samples.guest.ExposedDropdownPanel as GuestExposedDropdownPanel
import dev.keliver.compose.core.composeui.samples.native.ExposedDropdownDefaultsPanel as NativeExposedDropdownDefaultsPanel
import dev.keliver.compose.core.composeui.samples.native.ExposedDropdownNestedPanel as NativeExposedDropdownNestedPanel
import dev.keliver.compose.core.composeui.samples.native.ExposedDropdownPanel as NativeExposedDropdownPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * MS4-17h (docs/COMPOSE_GENERATOR_DESIGN.md §40): an exposed dropdown box (the box, its read-only field with `Modifier.menuAnchor`,
 * and `ExposedDropdownMenu` of items, written as Compose's own sample writes it) draws the same pixels natively and as a guest,
 * closed, open and after a pick; the open menu has the anchor's width and starts at its left edge, below it; a tap on the field
 * reaches the guest's `onExpandedChange` and a tap on an item its `onClick`.
 */
@OptIn(ExperimentalTestApi::class)
class ExposedDropdownTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private class Run(val closed: ImageBitmap, val open: ImageBitmap, val picked: ImageBitmap, val field: Rect, val menuItem: Rect)

  private fun SkikoComposeUiTest.advance(host: GuestOnHost?) {
    repeat(SETTLE) {
      mainClock.advanceTimeByFrame()
      host?.pump(mainClock.currentTime * 1_000_000)
    }
  }

  private fun SkikoComposeUiTest.run(host: GuestOnHost?): Run {
    mainClock.autoAdvance = false
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp)) {
          if (host != null) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else NativeExposedDropdownPanel()
        }
      }
    }
    advance(host)
    onAllNodesWithText("choice Apple, changes 0, expanded false").assertCountEquals(1)
    val closed = captureToImage()
    val field = onNodeWithText("Apple").fetchSemanticsNode().boundsInRoot
    // A tap on the anchor reaches `onExpandedChange` (the screen counts it) and opens the menu.
    onNodeWithText("Apple").performClick()
    advance(host)
    onAllNodesWithText("choice Apple, changes 1, expanded true").assertCountEquals(1)
    onAllNodesWithText("Cherry").assertCountEquals(1)
    val open = captureToImage()
    val menuItem = onNodeWithText("Banana").fetchSemanticsNode().boundsInRoot
    // A tap on an item reaches its `onClick`, which picks it and closes the menu.
    onNodeWithText("Banana").performClick()
    advance(host)
    onAllNodesWithText("choice Banana, changes 1, expanded false").assertCountEquals(1)
    onAllNodesWithText("Cherry").assertCountEquals(0)
    return Run(closed, open, captureToImage(), field, menuItem)
  }

  @Test fun anExposedDropdownDrawsTheSamePixelsAndItsTapsReachTheGuest() {
    var native: Run? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { native = run(null) }
    var guest: Run? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { guest = run(guestOnHost { GuestExposedDropdownPanel() }.also { hosts += it }) }
    val n = native!!
    val g = guest!!
    // The menu is a popup: a native image of the field alone would equal a guest one that drew no menu, so the native one must differ.
    // (Compared below the field: the status line above it changes with the state, which would pass this check on its own.)
    assertTrue(differingBelow(n.closed, n.open, n.field.bottom.toInt() + 1) > 0, "the native open menu is drawn below the field")
    for ((step, images) in listOf("closed" to (n.closed to g.closed), "open" to (n.open to g.open), "picked" to (n.picked to g.picked))) {
      saveImage("ms4-17h/exposed-$step-native.png", images.first)
      saveImage("ms4-17h/exposed-$step-guest.png", images.second)
      assertEquals(0, differingPixels(images.first, images.second, "ms4-17h/exposed-$step-diff.png"), "the $step state: pixels that differ between native Compose and the guest")
    }
    // The menu's anchor width and position: as natively (the same rectangles), and the anchor's own width, from its left edge, below the field.
    assertEquals(n.field, g.field, "the field's bounds")
    assertEquals(n.menuItem, g.menuItem, "an item's bounds in the open menu")
    assertEquals(g.field.width, g.menuItem.width, "the open menu is as wide as its anchor")
    assertEquals(g.field.left, g.menuItem.left, "the open menu starts at its anchor's left edge")
    assertTrue(g.menuItem.top >= g.field.bottom - 1f, "the open menu is below its anchor: item ${g.menuItem}, field ${g.field}")
    assertNotEquals(g.field.top, g.menuItem.top)
  }

  private fun differingBelow(a: ImageBitmap, b: ImageBitmap, fromY: Int): Int {
    val pa = a.toPixelMap()
    val pb = b.toPixelMap()
    var count = 0
    for (y in fromY until pa.height) for (x in 0 until pa.width) if (pa[x, y] != pb[x, y]) count++
    return count
  }

  private class NestedRun(val shots: List<ImageBitmap>, val menus: List<Rect>, val anchors: List<Rect>)

  private fun SkikoComposeUiTest.nested(host: GuestOnHost?): NestedRun {
    mainClock.autoAdvance = false
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp)) {
          if (host != null) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else NativeExposedDropdownNestedPanel()
        }
      }
    }
    advance(host)
    onAllNodesWithText("A Apple false, B Red false").assertCountEquals(1)
    val shots = mutableListOf(captureToImage())
    val anchorA = onNodeWithText("Apple", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    // A tap on the padded field (anchor in a Column, after padding) reaches the box's onExpandedChange.
    onNodeWithText("Apple", useUnmergedTree = true).performClick()
    advance(host)
    onAllNodesWithText("A Apple true, B Red false").assertCountEquals(1)
    shots += captureToImage()
    val menuA = onNodeWithText("Banana").fetchSemanticsNode().boundsInRoot
    onNodeWithText("Banana").performClick()
    advance(host)
    onAllNodesWithText("A Banana false, B Red false").assertCountEquals(1)
    // (A SecondaryEditable anchor carries Compose's own description, "Toggle drop-down menu", in place of the icon's.)
    // Found by a test tag, not by Compose's "Toggle drop-down menu" description: on hosted CI (2026-12-12) the native run found no node
    // with it, though it is there locally; cause unconfirmed (likely the string resource loading off the test clock).
    val anchorB = onNodeWithTag("dropB", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    // A tap on the trailing icon (SecondaryEditable anchor, in the field's slot) opens the box's menu.
    onNodeWithTag("dropB", useUnmergedTree = true).performClick()
    advance(host)
    onAllNodesWithText("A Banana false, B Red true").assertCountEquals(1)
    shots += captureToImage()
    val menuB = onNodeWithText("Green").fetchSemanticsNode().boundsInRoot
    onNodeWithText("Green").performClick()
    advance(host)
    onAllNodesWithText("A Banana false, B Green false").assertCountEquals(1)
    shots += captureToImage()
    return NestedRun(shots, listOf(menuA, menuB), listOf(anchorA, anchorB))
  }

  // Compares pixels, the open menus' item bounds and the bounds of the field's text node / the icon's tagged node; NOT the
  // anchor's own tap area (the padding case cannot show that difference, KNOWN_BUGS U62).
  @Test fun anAnchorInAWrapperAndInATrailingIconAndAfterPaddingMatchesNativeInPixelsMenusAndTextBounds() {
    var native: NestedRun? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { native = nested(null) }
    var guest: NestedRun? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { guest = nested(guestOnHost { GuestExposedDropdownNestedPanel() }.also { hosts += it }) }
    val n = native!!
    val g = guest!!
    for ((i, name) in listOf("closed", "openA", "openB", "pickedB").withIndex()) {
      saveImage("ms4-17h/exposed-nested-$name-native.png", n.shots[i])
      saveImage("ms4-17h/exposed-nested-$name-guest.png", g.shots[i])
      assertEquals(0, differingPixels(n.shots[i], g.shots[i], "ms4-17h/exposed-nested-$name-diff.png"), "the $name state: pixels that differ between native Compose and the guest")
    }
    assertEquals(n.menus, g.menus, "the open menus' item bounds")
    assertEquals(n.anchors, g.anchors, "the bounds of the field's text and of the icon's description node (not the anchor's tap area)")
  }

  private fun SkikoComposeUiTest.defaults(host: GuestOnHost?): NestedRun {
    mainClock.autoAdvance = false
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp)) {
          if (host != null) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else NativeExposedDropdownDefaultsPanel()
        }
      }
    }
    advance(host)
    onAllNodesWithText("A Apple false, B Red false").assertCountEquals(1)
    val shots = mutableListOf(captureToImage())
    val anchorA = onNodeWithText("Apple", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    onNodeWithText("Apple", useUnmergedTree = true).performClick()
    advance(host)
    onAllNodesWithText("A Apple true, B Red false").assertCountEquals(1)
    shots += captureToImage()
    val menuA = onNodeWithText("Banana").fetchSemanticsNode().boundsInRoot
    onNodeWithText("Banana").performClick()
    advance(host)
    onAllNodesWithText("A Banana false, B Red false").assertCountEquals(1)
    val anchorB = onNodeWithText("Red", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    onNodeWithText("Red", useUnmergedTree = true).performClick()
    advance(host)
    onAllNodesWithText("A Banana false, B Red true").assertCountEquals(1)
    shots += captureToImage()
    val menuB = onNodeWithText("Green").fetchSemanticsNode().boundsInRoot
    onNodeWithText("Green").performClick()
    advance(host)
    onAllNodesWithText("A Banana false, B Green false").assertCountEquals(1)
    shots += captureToImage()
    return NestedRun(shots, listOf(menuA, menuB), listOf(anchorA, anchorB))
  }

  // MS4-17h2 (design §40 (5)): the box written as Compose's sample writes it (TrailingIcon, textFieldColors, ItemContentPadding,
  // menuAnchor, exposedDropdownSize): 0 differing pixels in the four states, equal item bounds, and the menu sizes follow
  // `matchAnchorWidth` (box A: the anchor's width; box B: its items' own).
  @Test fun aBoxWrittenWithTheDefaultsAsComposeSamplesWriteItMatchesNativePixelForPixel() {
    var native: NestedRun? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { native = defaults(null) }
    var guest: NestedRun? = null
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { guest = defaults(guestOnHost { GuestExposedDropdownDefaultsPanel() }.also { hosts += it }) }
    val n = native!!
    val g = guest!!
    for ((i, name) in listOf("closed", "openA", "openB", "pickedB").withIndex()) {
      saveImage("ms4-17h2/exposed-defaults-$name-native.png", n.shots[i])
      saveImage("ms4-17h2/exposed-defaults-$name-guest.png", g.shots[i])
      assertEquals(0, differingPixels(n.shots[i], g.shots[i], "ms4-17h2/exposed-defaults-$name-diff.png"), "the $name state: pixels that differ between native Compose and the guest")
    }
    assertEquals(n.menus, g.menus, "the open menus' item bounds")
    assertEquals(n.anchors, g.anchors, "the anchors' text bounds")
    // MS4-17h2 review M1: box A's non-default colours cross (the container colour and the trailing icon's colour), and are drawn.
    val pink = Color(0xFFFFE0E0)
    val green = Color(0xFF00AA00)
    for ((who, image) in listOf("native" to n.shots[0], "guest" to g.shots[0])) {
      val pixels = image.toPixelMap()
      var pinkCount = 0
      var greenCount = 0
      for (y in 0 until pixels.height) {
        for (x in 0 until pixels.width) {
          val c = pixels[x, y]
          if (c == pink) pinkCount++
          if (c == green) greenCount++
        }
      }
      assertTrue(pinkCount > 1000, "$who: box A's container is the passed colour ($pinkCount pixels)")
      assertTrue(greenCount > 0, "$who: box A's trailing icon is the passed colour ($greenCount pixels)")
    }
    assertEquals(g.anchors[0].width, g.menus[0].width, "box A (the default exposedDropdownSize): the menu is as wide as its anchor")
    assertTrue(g.menus[1].width < g.anchors[1].width, "box B (matchAnchorWidth = false): the menu is narrower than its anchor: ${g.menus[1]} vs ${g.anchors[1]}")
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }

  private companion object {
    const val SETTLE = 40
  }
}
