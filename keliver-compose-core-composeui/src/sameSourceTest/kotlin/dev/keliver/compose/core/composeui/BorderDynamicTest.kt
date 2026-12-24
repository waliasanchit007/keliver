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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.borderdynamic.guest.BorderDynamicPanel as GuestPanel
import dev.keliver.compose.core.composeui.borderdynamic.native.BorderDynamicPanel as NativePanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Google's `BorderSampleWithDynamicData` (a gradient border whose width, shape and brush change) with its `random()` calls replaced by
 * one fixed sequence, so both sides draw the same values: 0 differing pixels before and after every change. (The sample itself is not
 * comparable: it draws random values, and `samples.manifest` says so.)
 */
@OptIn(ExperimentalTestApi::class)
class BorderDynamicTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(PUMPS) {
      waitForIdle()
      host?.pump(mainClock.currentTime * 1_000_000)
      mainClock.advanceTimeBy(STEP_MILLIS)
    }
    waitForIdle()
  }

  /** The panel's picture at the start and after each round of clicks on the sample's three buttons. */
  private fun ComposeUiTest.pictures(host: GuestOnHost?): List<ImageBitmap> {
    setContent {
      MaterialTheme(colorScheme = lightColorScheme()) {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (host != null) host.root.Render(null) else NativePanel()
        }
      }
    }
    settle(host)
    val images = mutableListOf(onNodeWithTag("slot").captureToImage())
    repeat(ROUNDS) {
      for (button in listOf("width", "brush", "shape")) {
        onNodeWithText(button).performClick()
        settle(host)
      }
      images += onNodeWithTag("slot").captureToImage()
    }
    return images
  }

  @Test fun aGradientBorderWithChangingDataDrawsAsInCompose() {
    var native = emptyList<ImageBitmap>()
    runComposeUiTest { native = pictures(null) }
    var guest = emptyList<ImageBitmap>()
    runComposeUiTest {
      val host = guestOnHost { GuestPanel() }
      hosts += host
      guest = pictures(host)
    }
    // The clicks changed the picture (otherwise the rounds would compare one state five times).
    assertTrue(differingPixels(native[0], native[1], "border-dynamic/native-0-1.png") > 0, "a round of clicks changes the native picture")
    val differing = native.indices.map { i ->
      saveImage("border-dynamic/$i-native.png", native[i])
      saveImage("border-dynamic/$i-guest.png", guest[i])
      differingPixels(native[i], guest[i], "border-dynamic/$i-diff.png")
    }
    assertEquals(List(ROUNDS + 1) { 0 }, differing, "pixels that differ between native Compose and the guest, per round")
  }

  private companion object {
    const val PUMPS = 8
    const val STEP_MILLIS = 100L
    const val ROUNDS = 4
  }
}
