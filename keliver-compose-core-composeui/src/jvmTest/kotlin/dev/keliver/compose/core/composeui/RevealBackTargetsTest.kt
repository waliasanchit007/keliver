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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The hit test of the shell's back buttons ([RevealBackTargets]) on real layout coordinates: only the displayed entry's marks count
 * (a hidden entry stays composed with the places it had), a target is clipped to the container, and a finger that moved past the
 * touch slop is no tap, even if it comes back.
 */
@OptIn(ExperimentalTestApi::class)
class RevealBackTargetsTest {
  private val slop = 8f
  private val shown = Any()
  private val hidden = Any()

  /** A 100x100 container with a 60x60 target at (50, 10), which sticks out 10 px past the container's right edge. */
  private fun withTargets(block: (RevealBackTargets) -> Unit) = runComposeUiTest {
    var container: LayoutCoordinates? = null
    var target: LayoutCoordinates? = null
    setContent {
      Box(Modifier.size(100.dp).onGloballyPositioned { container = it }.clip(RectangleShape)) {
        Box(Modifier.offset(50.dp, 10.dp).size(60.dp).onGloballyPositioned { target = it })
      }
    }
    waitForIdle()
    val targets = RevealBackTargets()
    targets.container = container
    targets.set(Any(), shown, target)
    block(targets)
  }

  private fun change(id: Long, at: Offset, pressed: Boolean, was: Boolean) =
    PointerInputChange(PointerId(id), 0L, at, pressed, 0L, at, was, false)

  private fun RevealBackTargets.tap(at: Offset, displayed: Any?, inert: Boolean = true): Boolean {
    onEvent(listOf(change(1, at, pressed = true, was = false)), inert, displayed, slop)
    return onEvent(listOf(change(1, at, pressed = false, was = true)), inert, displayed, slop)
  }

  @Test
  fun aTapOnTheDisplayedEntrysTargetIsATap() = withTargets { targets ->
    assertTrue(targets.tap(Offset(70f, 30f), shown))
  }

  @Test
  fun aTapWhereAHiddenEntrysBackButtonWasIsNoTap() = withTargets { targets ->
    // The target belongs to `shown`; `hidden` is displayed now: the stale place counts for nothing.
    assertFalse(targets.tap(Offset(70f, 30f), hidden))
    assertFalse(targets.tap(Offset(70f, 30f), null))
  }

  @Test
  fun aTapIsOnlyATapInAnInertShell() = withTargets { targets ->
    assertFalse(targets.tap(Offset(70f, 30f), shown, inert = false))
  }

  @Test
  fun aTargetIsClippedToTheContainer() = withTargets { targets ->
    // x = 105 is inside the target's own box (50..110) but outside the 100 px container.
    assertFalse(targets.tap(Offset(105f, 30f), shown))
    assertTrue(targets.tap(Offset(95f, 30f), shown))
  }

  /** A popup of the shell has a layout tree of its own, and Compose throws when its place is asked for in the container's terms. */
  @Test
  fun aBackButtonInAPopupIsNoTargetOfTheContainerAndDoesNotThrow() = runComposeUiTest {
    lateinit var container: LayoutCoordinates
    lateinit var target: LayoutCoordinates
    lateinit var inPopup: LayoutCoordinates
    setContent {
      Box(Modifier.size(100.dp).onGloballyPositioned { container = it }) {
        Box(Modifier.offset(50.dp, 10.dp).size(40.dp).onGloballyPositioned { target = it })
        Popup { Box(Modifier.size(40.dp).onGloballyPositioned { inPopup = it }) }
      }
    }
    waitForIdle()
    val targets = RevealBackTargets()
    targets.container = container
    targets.set("popup", shown, inPopup)
    targets.set("bar", shown, target)
    assertFalse(targets.tap(Offset(5f, 5f), shown), "the popup's own window hears a tap on it")
    assertTrue(targets.tap(Offset(70f, 30f), shown), "a target after it still counts")
  }

  @Test
  fun aFingerThatMovedPastTheSlopIsNoTapEvenWhenItComesBack() = withTargets { targets ->
    val start = Offset(70f, 30f)
    targets.onEvent(listOf(change(1, start, pressed = true, was = false)), true, shown, slop)
    targets.onEvent(listOf(change(1, Offset(70f, 90f), pressed = true, was = true)), true, shown, slop)
    targets.onEvent(listOf(change(1, start, pressed = true, was = true)), true, shown, slop)
    assertFalse(targets.onEvent(listOf(change(1, start, pressed = false, was = true)), true, shown, slop))
  }

  @Test
  fun aWobbleInsideTheSlopIsATap() = withTargets { targets ->
    val start = Offset(70f, 30f)
    targets.onEvent(listOf(change(1, start, pressed = true, was = false)), true, shown, slop)
    targets.onEvent(listOf(change(1, Offset(73f, 31f), pressed = true, was = true)), true, shown, slop)
    assertEquals(true, targets.onEvent(listOf(change(1, Offset(73f, 31f), pressed = false, was = true)), true, shown, slop))
  }
}
