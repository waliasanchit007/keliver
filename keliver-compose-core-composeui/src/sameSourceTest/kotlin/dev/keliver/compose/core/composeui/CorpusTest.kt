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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpus as nativeCorpus
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-05a, the oracle over the generated corpus: every sample of the generated same-source corpus
 * (keliver-compose-generator's CorpusEmit.kt: per lock entry of the core group, an all-defaults and an
 * all-explicit call, and each remote object created) is rendered natively on Compose and as a guest
 * through the real protocol into the generated host renderers; the two images must not differ in one
 * pixel. One parameterised test (the corpus is a list, not a method per sample), shared by the JVM and
 * the iOS simulator like [SameSourceTest].
 *
 * A sample that differs is never hidden: it goes into [knownDifferences] with the widget and a reason,
 * and each is a follow-up. The test fails on a difference not listed there, and on a listed one that now
 * renders equal (the list may only shrink).
 */
@OptIn(ExperimentalTestApi::class)
class CorpusTest {
  /**
   * What the corpus found: a sample id (`<declaration>#<mode>`) → why it differs (or fails). Each is a
   * follow-up for its widget; the line says what was seen.
   */
  private val knownDifferences: Map<String, String> = KNOWN_DIFFERENCES

  @Test fun everySampleRendersTheSamePixelsAsNativeCompose() {
    val native = nativeCorpus
    val guest = guestCorpus
    assertEquals(native.map { it.id }, guest.map { it.id }, "the two generated copies list the same samples in the same order")
    val results = mutableListOf<Pair<String, String>>()
    for (i in native.indices) {
      val id = native[i].id
      val outcome = try {
        val pixels = differences(i, native[i], guest[i])
        if (pixels == 0) "equal" else "$pixels differing pixels"
      } catch (e: Throwable) {
        "failed: ${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(160)}"
      }
      results += id to outcome
    }
    writeArtifact("corpus/results.txt", results.joinToString("\n") { "${it.first}: ${it.second}" }.encodeToByteArray())
    val unexpected = results.filter { it.second != "equal" && it.first !in knownDifferences }.map { "${it.first}: ${it.second}" }
    val nowEqual = results.filter { it.second == "equal" && it.first in knownDifferences }.map { it.first }
    val unknown = knownDifferences.keys.filter { id -> native.none { it.id == id } }
    assertEquals(emptyList(), unexpected, "samples that differ between native Compose and the generated guest, and are not in the known-differences list")
    assertEquals(emptyList(), nowEqual, "known differences that now render equal: remove them from the list")
    assertEquals(emptyList(), unknown, "known differences that name no sample")
    println("corpus: ${results.size} samples, ${results.count { it.second == "equal" }} equal, ${knownDifferences.size} known differences")
  }

  private fun differences(index: Int, native: CorpusEntry, guest: CorpusEntry): Int {
    var pixels = 0
    runComposeUiTest {
      // The test's clock drives every frame, so an infinite animation cannot keep it from idling.
      mainClock.autoAdvance = false
      val host = guestOnHost { guest.content() }
      try {
        var showGuest by mutableStateOf(false)
        setContent {
          Theme {
            Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
              if (showGuest) {
                Box(Modifier.testTag("guest")) { host.root.Render(null) }
              } else {
                native.content()
              }
            }
          }
        }
        repeat(4) { mainClock.advanceTimeByFrame() }
        val nativeImage = onNodeWithTag("slot").captureToImage()
        showGuest = true
        repeat(4) {
          mainClock.advanceTimeByFrame()
          host.pump(mainClock.currentTime * 1_000_000)
        }
        val guestImage = onNodeWithTag("slot").captureToImage()
        pixels = if (nativeImage.width to nativeImage.height != guestImage.width to guestImage.height) {
          -1
        } else {
          differingPixels(nativeImage, guestImage, "corpus/${index}-diff.png")
        }
        if (pixels != 0) {
          saveImage("corpus/$index-native.png", nativeImage)
          saveImage("corpus/$index-guest.png", guestImage)
        }
      } finally {
        host.close()
      }
    }
    return pixels
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}

/** The corpus's known differences (see [CorpusTest]): none have been recorded yet. */
private val KNOWN_DIFFERENCES: Map<String, String> = mapOf()
