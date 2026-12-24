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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.treehouse.composeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The content under a back swipe loses its gesture ([cancelledByBackSwipe]). Runs on the JVM and on the iOS simulator, with
 * Compose's own touch injection; the swipe itself (UIKit's recognizer) is told by hand. ci/ios.sh's P3b swipes for real.
 */
class BackSwipeCancelTest {
  private val callbacks = BackCallbacks {}
  private var clicks = 0
  private var dragged = 0f
  private var dragsEnded = 0
  private val pager = PagerState(currentPage = 1) { 3 }

  @Composable
  private fun Content() {
    Column(Modifier.size(400.dp).cancelledByBackSwipe(callbacks)) {
      Box(Modifier.testTag("row").fillMaxWidth().height(100.dp).clickable { clicks++ })
      Box(
        Modifier.testTag("slider").fillMaxWidth().height(100.dp).draggable(
          state = rememberDraggableState { dragged += it },
          orientation = Orientation.Horizontal,
          onDragStopped = { dragsEnded++ },
        ),
      )
      HorizontalPager(pager, Modifier.testTag("pager").fillMaxWidth().height(100.dp)) { Box(Modifier.size(400.dp)) }
    }
  }

  /** A finger from the leading edge of [tag] inward, [then] what happens once it has moved, and up again, all of it inside [tag]. */
  private fun ComposeUiTest.swipe(tag: String, then: () -> Unit) {
    fun touch(block: TouchInjectionScope.() -> Unit) = onNodeWithTag(tag).performTouchInput(block)
    touch { down(Offset(1f, centerY)) }
    repeat(3) { touch { moveBy(Offset(width / 10f, 0f)) } }
    waitForIdle()
    then()
    repeat(3) { touch { moveBy(Offset(width / 10f, 0f)) } }
    touch { up() }
    waitForIdle()
  }

  @Test fun aRowUnderABackSwipeIsNotClicked() = runComposeUiTest {
    setContent { Content() }
    swipe("row") {}
    assertEquals(1, clicks, "without a back swipe, Compose clicks a row a finger slid along: the case this is about")
    swipe("row") { callbacks.swipeBegan() }
    assertEquals(1, clicks)
    // The next touch is the content's again.
    onNodeWithTag("row").performTouchInput {
      down(center)
      up()
    }
    waitForIdle()
    assertEquals(2, clicks)
  }

  @Test fun aSliderUnderABackSwipeLetsGo() = runComposeUiTest {
    setContent { Content() }
    var before = 0f
    swipe("slider") {
      before = dragged
      callbacks.swipeBegan()
    }
    assertTrue(before > 0f, "it was dragged before the swipe began")
    assertEquals(before, dragged)
    assertEquals(1, dragsEnded)
  }

  @Test fun aPagerUnderABackSwipeStaysOnItsPage() = runComposeUiTest {
    setContent { Content() }
    swipe("pager") { callbacks.swipeBegan() }
    assertEquals(1, pager.currentPage)
    assertEquals(0f, pager.currentPageOffsetFraction)
    swipe("pager") {}
    assertEquals(0, pager.currentPage, "and without one it turns")
  }
}
