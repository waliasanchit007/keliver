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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.ownicons.guest.OwnIconsPanel as GuestPanel
import dev.keliver.compose.core.composeui.ownicons.native.OwnIconsPanel as NativePanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An app's own icons (docs/COMPOSE_GENERATOR_DESIGN.md §54): five shapes as tools export them (a plain fill; strokes with a cap and
 * join; two paths with alpha; groups with a rotation and a clip; a gradient with `autoMirror`), drawn as they are, tinted, faded,
 * through a painter and in the theme's colours. `ownicons/guest/ExportedIcons.kt` differs from `ownicons/native/ExportedIcons.kt`
 * in its package and imports only, and the guest's pixels equal Compose's.
 */
@OptIn(ExperimentalTestApi::class)
class OwnIconsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.picture(host: GuestOnHost?, density: Float, direction: LayoutDirection): ImageBitmap {
    setContent {
      CompositionLocalProvider(LocalDensity provides Density(density), LocalLayoutDirection provides direction) {
        MaterialTheme(colorScheme = lightColorScheme()) {
          Box(Modifier.size(320.dp, 280.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativePanel()
          }
        }
      }
    }
    repeat(PUMPS) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
    return onNodeWithTag("slot").captureToImage()
  }

  private fun same(name: String, density: Float, direction: LayoutDirection): ImageBitmap {
    var native: ImageBitmap? = null
    runComposeUiTest { native = picture(null, density, direction) }
    var guest: ImageBitmap? = null
    runComposeUiTest {
      val host = guestOnHost(density = density.toDouble()) { GuestPanel() }
      hosts += host
      guest = picture(host, density, direction)
    }
    saveImage("own-icons/$name-native.png", native!!)
    saveImage("own-icons/$name-guest.png", guest!!)
    assertEquals(0, differingPixels(native!!, guest!!, "own-icons/$name-diff.png"), "$name: pixels that differ between native Compose and the guest")
    return guest!!
  }

  @Test fun exportedIconsAreTheSameNativelyAndAsAGuest() {
    val picture = same("ltr", 1f, LayoutDirection.Ltr)
    val pixels = picture.toPixelMap()
    var drawn = 0
    val background = pixels[pixels.width - 1, pixels.height - 1]
    for (y in 0 until pixels.height) for (x in 0 until pixels.width) if (pixels[x, y] != background) drawn++
    assertTrue(drawn > 5_000, "the icons are drawn at all: $drawn pixels")
  }

  @Test fun theyMirrorInARightToLeftLayout() {
    same("rtl", 1f, LayoutDirection.Rtl)
  }

  @Test fun theyAreTheSameAtAnotherDensity() {
    same("density-2.625", 2.625f, LayoutDirection.Ltr)
  }

  private companion object {
    const val PUMPS = 8
  }
}
