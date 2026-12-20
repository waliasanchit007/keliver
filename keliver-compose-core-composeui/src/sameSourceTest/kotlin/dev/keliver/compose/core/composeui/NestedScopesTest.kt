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
import dev.keliver.compose.core.composeui.samples.guest.NestedScopesPanel as GuestNestedScopesPanel
import dev.keliver.compose.core.composeui.samples.native.NestedScopesPanel as NativeNestedScopesPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-17b (design §31): a navigation bar's item inside `AnimatedVisibility` and a tooltip inside a `Column` inside
 * `TooltipBox`'s `tooltip` take the nearest enclosing scope of their type, as Kotlin does: native Compose and the guest draw
 * the same pixels, the item's tap reaches the guest, and nothing is reported as missing.
 */
@OptIn(ExperimentalTestApi::class)
class NestedScopesTest {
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

  private fun SkikoComposeUiTest.pictures(host: GuestOnHost?): Pair<ImageBitmap, ImageBitmap> {
    mainClock.autoAdvance = false
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp)) {
          if (host != null) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else NativeNestedScopesPanel()
        }
      }
    }
    advance(host)
    onAllNodesWithText("Home").assertCountEquals(1)
    onAllNodesWithText("Nested tip").assertCountEquals(1)
    val before = captureToImage()
    onNodeWithText("Home").performSemanticsAction(SemanticsActions.OnClick)
    advance(host)
    onAllNodesWithText("item 0").assertCountEquals(1)
    return before to captureToImage()
  }

  @Test fun nestedScopeReceiversDrawTheSamePixelsAsNative() {
    val reports = mutableListOf<String>()
    val before = GeneratedMismatches.sink
    GeneratedMismatches.sink = { reports += it }
    GeneratedMismatches.reset()
    try {
      var native: Pair<ImageBitmap, ImageBitmap>? = null
      runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) { native = pictures(null) }
      var guest: Pair<ImageBitmap, ImageBitmap>? = null
      runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) {
        guest = pictures(guestOnHost { GuestNestedScopesPanel() }.also { hosts += it })
      }
      for ((step, images) in listOf("before" to (native!!.first to guest!!.first), "after" to (native!!.second to guest!!.second))) {
        saveImage("ms4-17b/nested-scopes-$step-native.png", images.first)
        saveImage("ms4-17b/nested-scopes-$step-guest.png", images.second)
        assertEquals(0, differingPixels(images.first, images.second, "ms4-17b/nested-scopes-$step-diff.png"), "$step the tap: pixels that differ between native Compose and the guest")
      }
      assertEquals(emptyList(), reports, "no scope-receiving widget reported a missing scope")
    } finally {
      GeneratedMismatches.sink = before
    }
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }

  private companion object {
    const val SETTLE = 40
  }
}
