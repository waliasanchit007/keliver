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
import androidx.compose.material3.LocalContentColor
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
import dev.keliver.compose.core.composeui.themedraw.guest.ContentColorPanel as GuestContentColorPanel
import dev.keliver.compose.core.composeui.themedraw.native.ContentColorPanel as NativeContentColorPanel
import dev.keliver.ui.UiConfiguration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * `LocalContentColor.current` in a recorded draw is the colour where the widget is, as in Compose (review of #576, blocking 1): inside a
 * Button, a Surface, a Card, a top bar, at the root, and under a `CompositionLocalProvider(LocalContentColor provides …)` the host puts
 * around the screen (a guest screen has no `provides` for it; the host's providers are what reaches the guest's widgets). The guest's
 * pixels equal Compose's, before and after a theme change, which is also visible.
 */
class ContentColorDrawTest {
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

  private fun pictures(guest: Boolean, provided: Color?): Pair<ImageBitmap, ImageBitmap> {
    var before: ImageBitmap? = null
    var after: ImageBitmap? = null
    runComposeUiTest {
      val flow = MutableStateFlow(UiConfiguration())
      val host = if (guest) {
        guestOnHost(uiConfigurations = flow) {
          CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { GuestContentColorPanel() }
        }.also { hosts += it }
      } else {
        null
      }
      var scheme by mutableStateOf(lightColorScheme())
      setContent {
        MaterialTheme(colorScheme = scheme) {
          val snapshot = themeSnapshot()
          SideEffect { flow.value = UiConfiguration(theme = snapshot) }
          val place: @androidx.compose.runtime.Composable () -> Unit = {
            Box(Modifier.size(220.dp, 330.dp).testTag("slot")) {
              if (host != null) host.root.Render(null) else NativeContentColorPanel()
            }
          }
          if (provided == null) place() else CompositionLocalProvider(LocalContentColor provides provided) { place() }
        }
      }
      settle(host)
      before = onNodeWithTag("slot").captureToImage()
      scheme = lightColorScheme(
        primary = Color(0xFF00AA44),
        onPrimary = Color(0xFFFFEE00),
        secondaryContainer = Color(0xFF445566),
        onSecondaryContainer = Color(0xFFFFCC00),
        surface = Color(0xFF223344),
        onSurface = Color(0xFFFF8800),
        surfaceContainerHighest = Color(0xFF334455),
      )
      settle(host)
      after = onNodeWithTag("slot").captureToImage()
    }
    return before!! to after!!
  }

  private fun compare(provided: Color?, name: String) {
    val native = pictures(guest = false, provided)
    val guest = pictures(guest = true, provided)
    saveImage("content-color/$name-native-before.png", native.first)
    saveImage("content-color/$name-guest-before.png", guest.first)
    saveImage("content-color/$name-native-after.png", native.second)
    saveImage("content-color/$name-guest-after.png", guest.second)
    assertEquals(0, differingPixels(native.first, guest.first, "content-color/$name-diff-before.png"), "$name, before the theme change: pixels that differ from Compose")
    assertEquals(0, differingPixels(native.second, guest.second, "content-color/$name-diff-after.png"), "$name, after the theme change: pixels that differ from Compose")
    assertNotEquals(0, differingPixels(native.first, native.second, "content-color/$name-diff-change.png"), "$name: the theme change is visible")
  }

  @Test fun contentColorInADrawIsTheColourWhereTheWidgetIs() = compare(provided = null, name = "where-it-is")

  @Test fun aProvidedContentColourReachesTheDrawToo() = compare(provided = Color(0xFF3366CC), name = "provided")
}
