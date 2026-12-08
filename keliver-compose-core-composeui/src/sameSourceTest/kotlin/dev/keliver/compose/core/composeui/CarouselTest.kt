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
@file:OptIn(ExperimentalTestApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.CarouselPanel as GuestCarouselPanel
import dev.keliver.compose.core.composeui.samples.native.CarouselPanel as NativeCarouselPanel
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.material3.Text
import dev.keliver.compose.material3.carousel.CarouselState as GuestCarouselState
import dev.keliver.compose.material3.carousel.HorizontalUncontainedCarousel
import dev.keliver.compose.material3.carousel.rememberCarouselState as guestRememberCarouselState
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as gdp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * MS4-50b, the Material 3 carousels on `CarouselState` (a G2 remote object) and the K5 window: for each carousel the same
 * screen draws the same pixels natively and as a guest at rest and after a tap whose handler sends `scrollToItem(3)` to the
 * host's state; and over the real protocol the guest composes only a window of a long carousel, its commands reach the real
 * widget, and the host's observed fields come back. Shared by the JVM and the iOS simulator.
 */
class CarouselTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.pictures(host: GuestOnHost?, kind: Int): List<ImageBitmap> {
    setContent {
      MaterialTheme {
        Box(Modifier.size(360.dp, 200.dp).testTag("slot")) {
          if (host != null) host.root.Render(null) else NativeCarouselPanel(kind)
        }
      }
    }
    settle(host)
    onAllNodesWithText("Item 0").onFirst().assertExists()
    val rest = onNodeWithTag("slot").captureToImage()
    onAllNodesWithText("Item 0").onFirst().performClick()
    settle(host)
    // Item 3 is the carousel's first item now.
    onAllNodesWithText("Item 3").onFirst().assertExists()
    return listOf(rest, onNodeWithTag("slot").captureToImage())
  }

  private fun sameSource(kind: Int, name: String) {
    var native: List<ImageBitmap>? = null
    runComposeUiTest { native = pictures(null, kind) }
    var guest: List<ImageBitmap>? = null
    runComposeUiTest { guest = pictures(guestOnHost { GuestCarouselPanel(kind) }.also { hosts += it }, kind) }
    assertTrue(differingPixels(native!![0], native!![1], "ms4-50b/$name-scroll-change.png") > 0, "the scroll command changed nothing")
    for ((i, step) in listOf("rest", "scrolled").withIndex()) {
      saveImage("ms4-50b/$name-$step-native.png", native!![i])
      saveImage("ms4-50b/$name-$step-guest.png", guest!![i])
      assertEquals(0, differingPixels(native!![i], guest!![i], "ms4-50b/$name-$step-diff.png"), "$name $step: pixels that differ between native Compose and the guest")
    }
  }

  @Test fun theMultiBrowseCarouselDrawsTheSamePixels() = sameSource(0, "multi-browse")

  @Test fun theUncontainedCarouselDrawsTheSamePixels() = sameSource(1, "uncontained")

  @Test fun theCenteredHeroCarouselDrawsTheSamePixels() = sameSource(2, "hero")

  @Test fun aLongCarouselIsWindowedAndItsCommandsAndFieldsCross() = runComposeUiTest {
    lateinit var state: GuestCarouselState
    val host = guestOnHost {
      state = guestRememberCarouselState { 500 }
      HorizontalUncontainedCarousel(state, itemWidth = 120.gdp, modifier = GuestModifier.height(80.gdp)) { i -> Text("Item $i") }
    }.also { hosts += it }
    setContent { MaterialTheme { Box(Modifier.size(360.dp, 200.dp)) { host.root.Render(null) } } }
    settle(host)
    onAllNodesWithText("Item 0").onFirst().assertExists()
    val first = host.composedItems()
    assertTrue(first in 3..60, "a window of the 500 items crossed, not all of them: $first")

    // The first read observes the field (MS4-43): the host reports it as it changes.
    assertEquals(0, state.currentItem)
    assertEquals(false, state.canScrollBackward)
    settle(host)

    // A guest command runs on the host's real state, and the window follows the host's report.
    CoroutineScope(Dispatchers.Unconfined + host.clock).launch { state.scrollToItem(400) }
    settleUntil(host, "the command scrolled the host's carousel") { state.currentItem == 400 }
    settleUntil(host, "the window followed the host to item 400") { exists("Item 400") }
    assertEquals(true, state.canScrollBackward)

    CoroutineScope(Dispatchers.Unconfined + host.clock).launch { state.animateScrollToItem(10) }
    settleUntil(host, "the animated command reached the host's carousel") { state.currentItem == 10 }
    settleUntil(host, "the window followed back to item 10") { exists("Item 10") }
  }

  private fun GuestOnHost.composedItems(): Int = created[CORE_WIRE_OFFSET + 501] ?: 0

  private fun ComposeUiTest.exists(text: String): Boolean =
    onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes(atLeastOneRootRequired = false).isNotEmpty()

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(8) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.settleUntil(host: GuestOnHost, what: String, done: () -> Boolean) {
    repeat(200) {
      if (done()) return
      settle(host)
    }
    assertTrue(done(), what)
  }
}
