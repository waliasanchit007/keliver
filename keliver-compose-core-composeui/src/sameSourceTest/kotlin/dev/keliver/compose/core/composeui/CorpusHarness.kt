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

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.LocalSystemTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.SystemTheme
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.ui.UiConfiguration
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Renders [native] and then [guest] (MS4-05a's CorpusTest harness, shared by the generated corpus and
 * Google's samples, MS4-05b). The test's clock drives every frame, so an infinite animation cannot keep it
 * from idling. Differing pictures are written under `<artifacts>/<index>-*.png`.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, InternalComposeUiApi::class)
internal fun renderPair(
  index: Int,
  native: CorpusEntry,
  guest: CorpusEntry,
  fault: HostFault? = null,
  artifacts: String = "corpus",
  features: Set<String> = emptySet(),
  /** MS4-05c: draw both sides at the same frame of an infinite animation, see [pausedClockSample]. */
  pausedClock: Boolean = pausedClockSample(native.id),
  /** The window's density, which the guest is told too (`UiConfiguration.density`), as a device's host does (MS4-05c: U66 is at density 2). */
  density: Float = 1f,
  /** The density the guest is told; a device's host tells it the window's. A test that passes another one shows what the guest does with it. */
  guestDensity: Float = density,
): PairOutcome {
  var outcome: PairOutcome? = null
  // MS4-18: the window is the slot (360 x 640 at density 1) and the whole scene is captured, so an overlay a sample opens
  // (a dialog, a sheet, a menu: a layer of the scene, placed in the window, not inside the slot's node) is compared too.
  // For a sample without one the picture is the slot's, as before.
  runSkikoComposeUiTest(size = Size(CORPUS_SLOT_WIDTH * density, CORPUS_SLOT_HEIGHT * density), density = Density(density)) {
    mainClock.autoAdvance = false
    // The host tells the guest its theme, as a real host does (`keliver.themeSnapshot@1`): a guest read of a theme value (a theme
    // shape printed in a string, `luminance()`) is then the host's, not the baseline's. It is sent from the content's first frame.
    val configurations = MutableStateFlow(UiConfiguration(density = guestDensity.toDouble()))
    val host = guestOnHost(fault = fault, uiConfigurations = configurations) {
      // The host features the product host declares for the sample: CORPUS_HOST_FEATURES (keliver.recordedDraw@1, which every real host
      // declares; MS4-05c, U73) PLUS the sample's extras (MS4-20c, §36.1: AnimatedContent and Crossfade take the host's animated path only
      // on a host that declares keliver.animatedContent@1). ONE provider, so an extra can never replace the base set.
      CompositionLocalProvider(LocalHostFeatures provides CORPUS_HOST_FEATURES + features) { guest.content() }
    }
    try {
      // 0: nothing (only in the paused-clock mode, before and between the two sides), 1: native, 2: the guest.
      var side by mutableStateOf(if (pausedClock) SIDE_NONE else SIDE_NATIVE)
      setContent {
        // The system's theme is pinned (a developer's Mac may be dark, CI is not), and the guest is told it as a host tells it.
        CompositionLocalProvider(LocalSystemTheme provides SystemTheme.Light) {
          val dark = isSystemInDarkTheme()
          CorpusTheme {
            val theme = themeSnapshot()
            SideEffect { configurations.value = UiConfiguration(darkMode = dark, density = guestDensity.toDouble(), theme = theme) }
            Box(Modifier.size(CORPUS_SLOT_WIDTH.dp, CORPUS_SLOT_HEIGHT.dp).testTag("slot")) {
              // The same wrapper on both sides: the root of what the semantics oracle compares. The guest's box fills the slot
              // as the slot itself does for the native sample: a popup (DropdownMenu) is placed against the layout it is
              // anchored in, so a wrap-content box would move it.
              Box(Modifier.fillMaxSize().testTag(SemanticsOracle.CONTENT_TAG)) {
                when (side) {
                  SIDE_NATIVE -> native.content()
                  SIDE_GUEST -> host.root.Render(null)
                }
              }
            }
          }
        }
      }
      if (pausedClock) {
        // An infinite animation starts when its widget is first composed, so each side is shown for the same number of
        // frames from an empty slot: both are captured at the same frame of the loop (as SameSourceTest's M3Progress
        // does by hand). The guest's content is already on the host (guestOnHost pumped it); nothing of it is drawn
        // until it is shown, so its animation starts with its own first frame.
        mainClock.advanceTimeByFrame()
        side = SIDE_NATIVE
      }
      repeat(CORPUS_SETTLE) { mainClock.advanceTimeByFrame() }
      val nativeImage = captureToImage()
      val nativeSemantics = everyWindowsSemantics()
      if (pausedClock) {
        side = SIDE_NONE
        mainClock.advanceTimeByFrame()
      }
      side = SIDE_GUEST
      repeat(CORPUS_SETTLE) {
        mainClock.advanceTimeByFrame()
        host.pump(mainClock.currentTime * 1_000_000)
      }
      val guestImage = captureToImage()
      val guestSemantics = everyWindowsSemantics()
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

/**
 * The sample's semantics below its wrapper, then those of every window over the screen (a dialog, a sheet, a menu, a tooltip: a root of
 * its own beside the screen's), in the order they were opened. Below the wrapper alone a sample that only opens a window describes nothing.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.everyWindowsSemantics(): String {
  val sample = onNodeWithTag(SemanticsOracle.CONTENT_TAG, useUnmergedTree = true).fetchSemanticsNode()
  val windows = onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().filter { it.root !== sample.root }
  return SemanticsOracle.describe(sample) + windows.joinToString("") { "-- a window --\n" + SemanticsOracle.describe(it) }
}

/** More than one colour in the image. */
private fun drewSomething(image: ImageBitmap): Boolean {
  val map = image.toPixelMap()
  val first = map[0, 0]
  for (y in 0 until image.height) for (x in 0 until image.width) if (map[x, y] != first) return true
  return false
}
