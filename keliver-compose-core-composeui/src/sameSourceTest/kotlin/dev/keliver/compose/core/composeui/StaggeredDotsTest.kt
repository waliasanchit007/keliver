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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.samples.guest.StaggeredDots as GuestStaggeredDots
import dev.keliver.compose.core.composeui.samples.native.StaggeredDots as NativeStaggeredDots
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-05c (KNOWN_BUGS U73): three dots scaled by three `animateFloat`s of ONE `rememberInfiniteTransition`, the 2nd and 3rd with a
 * start offset (Google's `InfiniteProgressIndicator`), native Compose and the guest side by side, each in a session of its own,
 * frame by frame on the test's clock from the first frame. Both start offset types are covered.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class StaggeredDotsTest {
  private val guests = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    guests.forEach { it.close() }
    guests.clear()
  }

  private fun shots(frames: Int, guest: Boolean, fastForward: Boolean, features: Set<String>): List<ImageBitmap> {
    val shots = mutableListOf<ImageBitmap>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val host = if (guest) {
        guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { GuestStaggeredDots(fastForward) } }.also(guests::add)
      } else {
        null
      }
      setContent {
        Box(Modifier.size(120.dp, 40.dp).testTag("slot")) {
          if (host != null) host.root.Render(null) else NativeStaggeredDots(fastForward)
        }
      }
      repeat(frames) {
        mainClock.advanceTimeByFrame()
        host?.pump(mainClock.currentTime * 1_000_000)
        shots += onNodeWithTag("slot").captureToImage()
      }
    }
    return shots
  }

  /** A host that renders recorded draw scopes (`graphicsLayer {}`), as every real host does. */
  private val withRecordedDraw = setOf(KeliverHostFeatures.RECORDED_DRAW_1)

  private fun differing(fastForward: Boolean, features: Set<String> = withRecordedDraw): List<Pair<Int, Int>> {
    val frames = 80
    val native = shots(frames, guest = false, fastForward = fastForward, features = features)
    val guest = shots(frames, guest = true, fastForward = fastForward, features = features)
    return (0 until frames).map { it to differingPixels(native[it], guest[it], "u73/ff$fastForward-$it-diff.png") }
  }

  /** Through the corpus harness, as Google's sample is drawn (a paused clock, the harness's host features). */
  @Test fun dotsThroughTheCorpusHarnessAreEqual() {
    val o = renderPair(900, CorpusEntry("dots") { NativeStaggeredDots(true) }, CorpusEntry("dots") { GuestStaggeredDots(true) }, artifacts = "u73", pausedClock = true)
    assertEquals(0, o.pixels, "differing pixels")
  }

  /** U73's cause, proven: a host that does not declare `recordedDraw@1` drops `graphicsLayer {}`, so the guest's dots are not scaled. */
  @Test fun withoutRecordedDrawTheGuestDiffers() {
    val result = differing(fastForward = true, features = emptySet())
    val most = result.maxOf { it.second }
    println("U73 without recordedDraw@1: most differing pixels in a frame = $most")
    assertTrue(most > 0, "a guest without recordedDraw@1 must differ from native Compose (the graphicsLayer scale is dropped)")
  }

  @Test fun fastForwardOffsetsStaggerTheDotsAsComposeDoes() {
    val result = differing(fastForward = true)
    println("U73 fastForward: " + result.joinToString { "${it.first}=${it.second}" })
    assertEquals(result.map { it.first to 0 }, result, "pixels that differ between native Compose and the guest, by frame (FastForward)")
  }

  @Test fun delayOffsetsStaggerTheDotsAsComposeDoes() {
    val result = differing(fastForward = false)
    println("U73 delay: " + result.joinToString { "${it.first}=${it.second}" })
    assertEquals(result.map { it.first to 0 }, result, "pixels that differ between native Compose and the guest, by frame (Delay)")
  }
}
