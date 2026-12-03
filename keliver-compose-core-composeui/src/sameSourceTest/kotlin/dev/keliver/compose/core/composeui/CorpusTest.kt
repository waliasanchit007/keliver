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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.core.composeui.samples.guest.generatedIconCorpus as guestIconCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpus as nativeCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedIconCorpus as nativeIconCorpus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-05a, the oracle over the generated corpus: every sample of the generated same-source corpus
 * (keliver-compose-generator's CorpusEmit.kt: per lock entry of the core group, an all-defaults and an
 * all-explicit call, and each remote object created) is rendered natively on Compose and as a guest
 * through the real protocol into the generated host renderers; the two images must not differ in one
 * pixel. One parameterised test (the corpus is a list, not a method per sample), shared by the JVM and
 * the iOS simulator like [SameSourceTest].
 *
 * A sample that differs is never hidden: it goes into [KNOWN_DIFFERENCES] with the widget and a reason,
 * and each is a follow-up. The test fails on a difference not listed there, and on a listed one that now
 * renders equal (the list may only shrink).
 */
@OptIn(ExperimentalTestApi::class)
class CorpusTest {
  private class Outcome(val pixels: Int, val drew: Boolean, val nativeHash: Int)

  @Test fun everySampleRendersTheSamePixelsAsNativeCompose() {
    if (!corpusEnabled()) return println("corpus: skipped on this platform (the nightly runs it; KELIVER_IOS_CORPUS=1)")
    val native = nativeCorpus + nativeIconCorpus
    val guest = guestCorpus + guestIconCorpus
    assertEquals(native.map { it.id }, guest.map { it.id }, "the two generated copies list the same samples in the same order")
    val results = mutableListOf<Pair<String, String>>()
    val blank = mutableListOf<String>()
    val nativeHashes = mutableMapOf<String, Int>()
    for (i in native.indices) {
      val id = native[i].id
      val outcome = try {
        val o = differences(i, native[i], guest[i])
        if (!o.drew) blank += id
        nativeHashes[id] = o.nativeHash
        if (o.pixels == 0) "equal" else "${o.pixels} differing pixels"
      } catch (e: Throwable) {
        "failed: ${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(160)}"
      }
      results += id to outcome
    }
    writeArtifact("corpus/results.txt", results.joinToString("\n") { "${it.first}: ${it.second}" }.encodeToByteArray())
    writeArtifact("corpus/blank.txt", blank.joinToString("\n").encodeToByteArray())
    val unexpected = results.filter { it.second != "equal" && it.first !in KNOWN_DIFFERENCES }.map { "${it.first}: ${it.second}" }
    val nowEqual = results.filter { it.second == "equal" && it.first in KNOWN_DIFFERENCES }.map { it.first }
    val unknown = KNOWN_DIFFERENCES.keys.filter { id -> native.none { it.id == id } }
    // H2b: an explicit sample must look different from its defaults sample, or its arguments are not observable
    // (a host that dropped them all would still match). The exceptions are listed, with why.
    val unobserved = native.map { it.id }.filter { it.endsWith("#explicit") }.filter { explicit ->
      val defaults = explicit.removeSuffix("#explicit") + "#defaults"
      nativeHashes[defaults] != null && nativeHashes[defaults] == nativeHashes[explicit]
    }
    println("corpus: ${results.size} samples, ${results.count { it.second == "equal" }} equal, ${KNOWN_DIFFERENCES.size} known differences, ${blank.size} draw nothing, ${unobserved.size} explicit samples look like their defaults")
    assertEquals(emptyList(), unexpected, "samples that differ between native Compose and the generated guest, and are not in the known-differences list")
    assertEquals(emptyList(), nowEqual, "known differences that now render equal: remove them from the list")
    assertEquals(emptyList(), unknown, "known differences that name no sample")
    // A sample that draws nothing proves nothing: the exact list is asserted, so a new one cannot slip in
    // and a fixed one must leave the list.
    assertEquals(EXPECTED_BLANK.keys.sorted(), blank.sorted(), "the samples that draw nothing on the native side (EXPECTED_BLANK, with why)")
    assertEquals(UNOBSERVABLE.keys.sorted(), unobserved.sorted(), "explicit samples that look like their defaults sample (UNOBSERVABLE, with why)")
  }

  /** The oracle sees a difference: a native sample against a guest sample of another mode must not match. */
  @Test fun theOracleSeesADifference() {
    if (!corpusEnabled()) return
    val native = nativeCorpus
    val guest = guestCorpus
    val a = native.indexOfFirst { it.id.startsWith("Box(") && it.id.endsWith("#defaults") && "contentAlignment" in it.id }
    val b = guest.indexOfFirst { it.id.startsWith("Box(") && it.id.endsWith("#explicit") && "contentAlignment" in it.id }
    assertTrue(a >= 0 && b >= 0, "the Box samples exist")
    assertTrue(differences(a, native[a], guest[b]).pixels > 0, "a different guest sample must differ from the native one")
  }

  /**
   * MS4-05a's host-fault canary: a host whose renderer drops one property must make the corpus FAIL on
   * exactly the samples that set it. Each fault runs the samples of its widget (plus a Box and a Spacer
   * as controls, which the fault does not touch): the samples that set the property differ, the rest
   * stay equal. If a fault went unseen, the samples could not see a host bug.
   */
  @Test fun aHostThatDropsAPropertyMakesTheCorpusFail() {
    if (!corpusEnabled()) return
    val native = nativeCorpus
    val guest = guestCorpus
    for ((fault, widget, setsIt) in FAULTS) {
      val indices = native.indices.filter { i -> native[i].id.startsWith("$widget(") || native[i].id.startsWith("Box(") || native[i].id.startsWith("Spacer(") }
      val differing = indices.filter { i -> differences(i, native[i], guest[i], fault).pixels != 0 }.map { native[it].id }
      val seen = differing.filter { it.startsWith("$widget(") }
      assertTrue(setsIt.all { s -> seen.any { s in it } }, "$fault: the corpus must see the fault in $setsIt, saw $seen")
      assertEquals(emptyList(), differing.filter { !it.startsWith("$widget(") }, "$fault: the controls (a Box and a Spacer) are not affected by it")
    }
  }

  private fun differences(index: Int, native: CorpusEntry, guest: CorpusEntry, fault: HostFault? = null): Outcome {
    var outcome = Outcome(0, true, 0)
    runComposeUiTest {
      // The test's clock drives every frame, so an infinite animation cannot keep it from idling.
      mainClock.autoAdvance = false
      val host = guestOnHost(fault = fault) { guest.content() }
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
        // Each side runs SETTLE frames, so a finite animation (a focus border, a ripple) has ended when it is captured.
        repeat(SETTLE) { mainClock.advanceTimeByFrame() }
        val nativeImage = onNodeWithTag("slot").captureToImage()
        showGuest = true
        repeat(SETTLE) {
          mainClock.advanceTimeByFrame()
          host.pump(mainClock.currentTime * 1_000_000)
        }
        val guestImage = onNodeWithTag("slot").captureToImage()
        val pixels = if (nativeImage.width to nativeImage.height != guestImage.width to guestImage.height) {
          -1
        } else {
          differingPixels(nativeImage, guestImage, "corpus/$index-diff.png")
        }
        outcome = Outcome(pixels, drewSomething(nativeImage), nativeImage.toPixelMap().buffer.contentHashCode())
        if (pixels != 0) {
          saveImage("corpus/$index-native.png", nativeImage)
          saveImage("corpus/$index-guest.png", guestImage)
        }
      } finally {
        host.close()
      }
    }
    return outcome
  }

  /** More than one colour in the image. */
  private fun drewSomething(image: ImageBitmap): Boolean {
    val map = image.toPixelMap()
    val first = map[0, 0]
    for (y in 0 until image.height) for (x in 0 until image.width) if (map[x, y] != first) return true
    return false
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }

  private companion object {
    const val SETTLE = 40

    /**
     * The corpus's known differences (see [CorpusTest]): a sample id (`<declaration>#<mode>`) → what was
     * seen and the widget it belongs to. Each is a follow-up. None have been recorded yet.
     */
    val KNOWN_DIFFERENCES: Map<String, String> = mapOf()

    /** The samples whose native image is one colour (nothing drawn), each with why. Asserted exactly. */
    val EXPECTED_BLANK: Map<String, String> = mapOf()

    /** The explicit samples whose native image equals their defaults sample's, each with why. Asserted exactly. */
    val UNOBSERVABLE: Map<String, String> = mapOf()

    /** The canary's faults: the fault, the widget it is in, and the explicit-sample parts that set the property. */
    val FAULTS: List<Triple<HostFault, String, List<String>>> = listOf(
      Triple(HostFault.TextIgnoresColor, "Text", listOf("#explicit")),
      Triple(HostFault.SurfaceIgnoresContentColor, "Surface", listOf("#explicit")),
    )
  }
}
