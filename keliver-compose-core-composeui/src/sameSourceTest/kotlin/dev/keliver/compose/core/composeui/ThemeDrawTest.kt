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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.themedraw.guest.ThemeDrawPanel as GuestThemeDrawPanel
import dev.keliver.compose.core.composeui.themedraw.native.ThemeDrawPanel as NativeThemeDrawPanel
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A theme colour in a recorded draw call (review of #576, blocking 3): `drawRect(MaterialTheme.colorScheme.primary)`, a gradient or a tint
 * of theme colours, a stroke and a path are resolved in the guest from the host's theme snapshot (a literal colour on the wire, never a
 * reference the host's draw phase cannot read), and recorded again when the theme changes. The guest's pixels equal Compose's before and
 * after the change, and the change is visible.
 */
class ThemeDrawTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(8) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  /** The panel's picture under the first scheme, then under the second (the same composition, the theme changed). */
  private fun pictures(guest: Boolean): Pair<ImageBitmap, ImageBitmap> {
    var before: ImageBitmap? = null
    var after: ImageBitmap? = null
    runComposeUiTest {
      val flow = MutableStateFlow(UiConfiguration())
      val host = if (guest) {
        guestOnHost(uiConfigurations = flow) {
          CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { GuestThemeDrawPanel() }
        }.also { hosts += it }
      } else {
        null
      }
      var scheme by mutableStateOf(lightColorScheme())
      setContent {
        MaterialTheme(colorScheme = scheme) {
          val snapshot = themeSnapshot()
          SideEffect { flow.value = UiConfiguration(theme = snapshot) }
          Box(Modifier.size(120.dp, 150.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativeThemeDrawPanel()
          }
        }
      }
      settle(host)
      before = onNodeWithTag("slot").captureToImage()
      scheme = lightColorScheme(
        primary = Color(0xFF00AA44),
        secondary = Color(0xFFAA6600),
        tertiary = Color(0xFF2244CC),
        error = Color(0xFF111111),
        surfaceVariant = Color(0xFFFFEE88),
        onSurface = Color(0xFF8800AA),
      )
      settle(host)
      after = onNodeWithTag("slot").captureToImage()
    }
    return before!! to after!!
  }

  @Test fun aThemeColourInADrawIsResolvedAndFollowsTheTheme() {
    val native = pictures(guest = false)
    val guest = pictures(guest = true)
    saveImage("theme-draw/native-before.png", native.first)
    saveImage("theme-draw/guest-before.png", guest.first)
    saveImage("theme-draw/native-after.png", native.second)
    saveImage("theme-draw/guest-after.png", guest.second)
    assertEquals(0, differingPixels(native.first, guest.first, "theme-draw/diff-before.png"), "before the theme change: pixels that differ from Compose")
    assertEquals(0, differingPixels(native.second, guest.second, "theme-draw/diff-after.png"), "after the theme change: pixels that differ from Compose")
    assertNotEquals(0, differingPixels(native.first, native.second, "theme-draw/diff-change.png"), "the theme change is visible in the picture")
  }
}
