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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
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
import dev.keliver.compose.core.composeui.drawingtypes.guest.DrawingPanel as GuestDrawingPanel
import dev.keliver.compose.core.composeui.drawingtypes.native.DrawingPanel as NativeDrawingPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-51c (docs/COMPOSE_GENERATOR_DESIGN.md §45.6): drawing, layers and the draw scope's extension functions, written with Compose's own
 * names and classes (`Stroke(4f)`, `StrokeCap.Round`, `Brush.linearGradient`, `BlendMode.SrcIn`, `ColorFilter.tint`, `graphicsLayer { shape = CircleShape }`,
 * a `fun DrawScope.helper()` called inside a block, `inset`, `translate`, `rotate`, `withTransform`). `drawingtypes/guest/DrawingPanel.kt` differs
 * from `drawingtypes/native/DrawingPanel.kt` in its imports only, and the guest's pixels equal Compose's.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class DrawingTypesTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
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
    MaterialTheme(colorScheme = lightColorScheme(), content = content)
  }

  private companion object {
    const val PUMPS = 8
  }

  private fun ComposeUiTest.picture(host: GuestOnHost?): ImageBitmap {
    setContent {
      Theme {
        Box(Modifier.size(200.dp, 360.dp).testTag("slot")) {
          if (host != null) host.root.Render(null) else NativeDrawingPanel()
        }
      }
    }
    settle(host)
    return onNodeWithTag("slot").captureToImage()
  }

  @Test fun theDrawingIsTheSameNativelyAndAsAGuest() {
    var native: ImageBitmap? = null
    runComposeUiTest { native = picture(null) }
    var guest: ImageBitmap? = null
    runComposeUiTest {
      val host = guestOnHost {
        CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) { GuestDrawingPanel() }
      }
      hosts += host
      guest = picture(host)
    }
    saveImage("ms4-51c/drawing-native.png", native!!)
    saveImage("ms4-51c/drawing-guest.png", guest!!)
    assertEquals(0, differingPixels(native!!, guest!!, "ms4-51c/drawing-diff.png"), "pixels that differ between native Compose and the guest")
  }
}
