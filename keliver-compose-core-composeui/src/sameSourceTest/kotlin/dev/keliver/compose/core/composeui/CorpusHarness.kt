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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

/**
 * One corpus sample rendered natively and as a guest (through the real protocol into the generated host
 * renderers), in one 360 x 640 dp slot: the differing pixels (-1 when the sizes differ), whether the native
 * picture drew anything, both pictures' hashes and both UNMERGED semantics trees ([SemanticsOracle]).
 */
internal class PairOutcome(
  val pixels: Int,
  val drew: Boolean,
  val nativeHash: Int,
  val guestHash: Int,
  val nativeSemantics: String,
  val guestSemantics: String,
)

/** Each side runs this many frames, so a finite animation (a focus border, a ripple) has ended when it is captured. */
internal const val CORPUS_SETTLE = 40

/** The slot, and the window, in dp (density 1). */
internal const val CORPUS_SLOT_WIDTH = 360
internal const val CORPUS_SLOT_HEIGHT = 640

/**
 * Renders [native] and then [guest] (MS4-05a's CorpusTest harness, shared by the generated corpus and
 * Google's samples, MS4-05b). The test's clock drives every frame, so an infinite animation cannot keep it
 * from idling. Differing pictures are written under `<artifacts>/<index>-*.png`.
 */
@OptIn(ExperimentalTestApi::class)
internal fun renderPair(index: Int, native: CorpusEntry, guest: CorpusEntry, fault: HostFault? = null, artifacts: String = "corpus"): PairOutcome {
  var outcome: PairOutcome? = null
  // MS4-18: the window is the slot (360 x 640 at density 1) and the whole scene is captured, so an overlay a sample opens
  // (a dialog, a sheet, a menu: a layer of the scene, placed in the window, not inside the slot's node) is compared too.
  // For a sample without one the picture is the slot's, as before.
  runSkikoComposeUiTest(size = Size(CORPUS_SLOT_WIDTH.toFloat(), CORPUS_SLOT_HEIGHT.toFloat()), density = Density(1f)) {
    mainClock.autoAdvance = false
    val host = guestOnHost(fault = fault) { guest.content() }
    try {
      var showGuest by mutableStateOf(false)
      setContent {
        CorpusTheme {
          Box(Modifier.size(CORPUS_SLOT_WIDTH.dp, CORPUS_SLOT_HEIGHT.dp).testTag("slot")) {
            // The same wrapper on both sides: the root of what the semantics oracle compares. The guest's box fills the slot
            // as the slot itself does for the native sample: a popup (DropdownMenu) is placed against the layout it is
            // anchored in, so a wrap-content box would move it.
            Box(Modifier.fillMaxSize().testTag(SemanticsOracle.CONTENT_TAG)) {
              if (showGuest) host.root.Render(null) else native.content()
            }
          }
        }
      }
      repeat(CORPUS_SETTLE) { mainClock.advanceTimeByFrame() }
      val nativeImage = captureToImage()
      val nativeSemantics = SemanticsOracle.describe(onNodeWithTag(SemanticsOracle.CONTENT_TAG, useUnmergedTree = true).fetchSemanticsNode())
      showGuest = true
      repeat(CORPUS_SETTLE) {
        mainClock.advanceTimeByFrame()
        host.pump(mainClock.currentTime * 1_000_000)
      }
      val guestImage = captureToImage()
      val guestSemantics = SemanticsOracle.describe(onNodeWithTag(SemanticsOracle.CONTENT_TAG, useUnmergedTree = true).fetchSemanticsNode())
      val pixels = if (nativeImage.width to nativeImage.height != guestImage.width to guestImage.height) {
        -1
      } else {
        differingPixels(nativeImage, guestImage, "$artifacts/$index-diff.png")
      }
      outcome = PairOutcome(
        pixels,
        drewSomething(nativeImage),
        nativeImage.toPixelMap().buffer.contentHashCode(),
        guestImage.toPixelMap().buffer.contentHashCode(),
        nativeSemantics,
        guestSemantics,
      )
      if (pixels != 0) {
        saveImage("$artifacts/$index-native.png", nativeImage)
        saveImage("$artifacts/$index-guest.png", guestImage)
      }
    } finally {
      host.close()
    }
  }
  return outcome!!
}

/** More than one colour in the image. */
private fun drewSomething(image: ImageBitmap): Boolean {
  val map = image.toPixelMap()
  val first = map[0, 0]
  for (y in 0 until image.height) for (x in 0 until image.width) if (map[x, y] != first) return true
  return false
}

@Composable
internal fun CorpusTheme(content: @Composable () -> Unit) {
  MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
}
