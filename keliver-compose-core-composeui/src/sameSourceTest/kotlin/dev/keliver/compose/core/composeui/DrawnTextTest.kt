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
import androidx.compose.material3.Typography
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.themedraw.guest.DrawnTextPanel as GuestDrawnTextPanel
import dev.keliver.compose.core.composeui.themedraw.native.DrawnTextPanel as NativeDrawnTextPanel
import dev.keliver.compose.ui.text.font.FontFamily as GuestFontFamily
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A text drawn in a `Canvas` with a font: one the host registered, the host theme's own, a generic one, and a line height style. The
 * guest's pixels equal Compose's, and they follow the theme when its font changes.
 */
class DrawnTextTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @BeforeTest fun register() {
    HostResources.clear()
    HostResources.registerFontFamily("Brand", FontFamily.Monospace)
  }

  @AfterTest fun closeGuests() {
    HostResources.clear()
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

  private fun typography(font: FontFamily): Typography = Typography().let { it.copy(labelSmall = it.labelSmall.copy(fontFamily = font)) }

  /** The labels under a theme with one font, then under the same theme with another. [native]: the brand's font; null draws the guest. */
  private fun pictures(native: FontFamily?): Pair<ImageBitmap, ImageBitmap> {
    var before: ImageBitmap? = null
    var after: ImageBitmap? = null
    runComposeUiTest {
      val flow = MutableStateFlow(UiConfiguration())
      val host = if (native == null) {
        guestOnHost(uiConfigurations = flow) {
          CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) {
            GuestDrawnTextPanel(GuestFontFamily.named("Brand"))
          }
        }.also { hosts += it }
      } else {
        null
      }
      var typography by mutableStateOf(typography(FontFamily.Monospace))
      setContent {
        MaterialTheme(typography = typography) {
          val snapshot = themeSnapshot()
          SideEffect { flow.value = UiConfiguration(theme = snapshot) }
          Box(Modifier.size(120.dp, 150.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativeDrawnTextPanel(native!!)
          }
        }
      }
      settle(host)
      before = onNodeWithTag("slot").captureToImage()
      typography = typography(FontFamily.Serif)
      settle(host)
      after = onNodeWithTag("slot").captureToImage()
    }
    return before!! to after!!
  }

  @Test fun aFontInADrawnTextIsTheHostsAndFollowsTheTheme() {
    val native = pictures(native = FontFamily.Monospace)
    val guest = pictures(native = null)
    val withoutTheBrand = pictures(native = FontFamily.Default)
    saveImage("drawn-text/native-before.png", native.first)
    saveImage("drawn-text/guest-before.png", guest.first)
    saveImage("drawn-text/native-after.png", native.second)
    saveImage("drawn-text/guest-after.png", guest.second)
    assertNotEquals(0, differingPixels(native.first, withoutTheBrand.first, "drawn-text/diff-brand.png"), "the brand's font is visible in the picture")
    assertNotEquals(0, differingPixels(native.first, native.second, "drawn-text/diff-change.png"), "the theme's font is visible in the picture")
    assertEquals(0, differingPixels(native.first, guest.first, "drawn-text/diff-before.png"), "pixels that differ from Compose")
    assertEquals(0, differingPixels(native.second, guest.second, "drawn-text/diff-after.png"), "after the theme's font changed: pixels that differ from Compose")
  }
}
