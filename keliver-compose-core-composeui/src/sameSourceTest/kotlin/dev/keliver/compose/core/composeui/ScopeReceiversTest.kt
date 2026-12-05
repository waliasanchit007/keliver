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
import dev.keliver.compose.core.composeui.samples.guest.ScopeReceiversPanel as GuestScopeReceiversPanel
import dev.keliver.compose.core.composeui.samples.native.ScopeReceiversPanel as NativeScopeReceiversPanel
import dev.keliver.compose.material3.SegmentedButton as GuestSegmentedButton
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-17b (docs/COMPOSE_GENERATOR_DESIGN.md §31): widgets that are extensions of their parent's scope (the segmented buttons
 * on their rows' scopes, NavigationBarItem on NavigationBar's RowScope) draw the same pixels natively and as a guest, before
 * and after a tap on a segment, a toggle and an item; each tap reaches the guest once (its text follows). A guest that calls
 * one where no enclosing slot gives its scope gets nothing drawn and one report (an enclosing one: NestedScopesTest).
 */
@OptIn(ExperimentalTestApi::class)
class ScopeReceiversTest {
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
          if (host != null) host.root.Render(null) else NativeScopeReceiversPanel()
        }
      }
    }
    settle(host)
    onAllNodesWithText("segment 0, bold false, italic true, item 0").assertCountEquals(1)
    val before = onNodeWithTag("slot").captureToImage()
    onNodeWithText("Month").performClick()
    settle(host)
    onNodeWithText("Bold").performClick()
    settle(host)
    onNodeWithText("Italic").performClick()
    settle(host)
    onNodeWithText("Search").performClick()
    settle(host)
    onAllNodesWithText("segment 2, bold true, italic false, item 1").assertCountEquals(1)
    return before to onNodeWithTag("slot").captureToImage()
  }

  @Test fun scopeReceivingWidgetsDrawTheSamePixelsBeforeAndAfterTaps() {
    var native: Pair<ImageBitmap, ImageBitmap>? = null
    runComposeUiTest { native = pictures(null) }
    var guest: Pair<ImageBitmap, ImageBitmap>? = null
    runComposeUiTest { guest = pictures(guestOnHost { GuestScopeReceiversPanel() }.also { hosts += it }) }
    for ((step, images) in listOf("before" to (native!!.first to guest!!.first), "after" to (native!!.second to guest!!.second))) {
      saveImage("ms4-17b/scope-receivers-$step-native.png", images.first)
      saveImage("ms4-17b/scope-receivers-$step-guest.png", images.second)
      assertEquals(0, differingPixels(images.first, images.second, "ms4-17b/scope-receivers-$step-diff.png"), "$step the taps: pixels that differ between native Compose and the guest")
    }
  }

  /**
   * A guest may keep its row's scope and call a segmented button inside another container (Kotlin allows `with(scope)`);
   * the host's button gets the inner container's scope as its direct parent's, and takes the nearest enclosing row scope.
   */
  @Test fun aScopeReceivingWidgetInsideAnotherContainerTakesTheNearestEnclosingScope() = runComposeUiTest {
    val reports = mutableListOf<String>()
    val before = GeneratedMismatches.sink
    GeneratedMismatches.sink = { reports += it }
    GeneratedMismatches.reset()
    try {
      val host = guestOnHost {
        dev.keliver.compose.material3.SingleChoiceSegmentedButtonRow {
          val row = this
          dev.keliver.compose.material3.Text("inside")
          dev.keliver.compose.foundation.layout.Box {
            with(row) {
              GuestSegmentedButton(
                selected = true,
                onClick = {},
                shape = dev.keliver.compose.material3.SegmentedButtonDefaults.itemShape(index = 0, count = 1),
              ) { dev.keliver.compose.material3.Text("Lost") }
            }
          }
        }
      }.also { hosts += it }
      setContent { Theme { host.root.Render(null) } }
      settle(host)
      settle(host)
      onAllNodesWithText("inside").assertCountEquals(1)
      // The host's button takes the nearest enclosing row scope (the chain, §31), as Kotlin resolves `with(row)`: it draws.
      onAllNodesWithText("Lost").assertCountEquals(1)
      assertEquals(emptyList(), reports, "reports: $reports")
    } finally {
      GeneratedMismatches.sink = before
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
