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
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusOverlays as guestCorpusOverlays
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusPickers as guestCorpusPickers
import dev.keliver.compose.core.composeui.samples.guest.generatedIconCorpus as guestIconCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpus as nativeCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusOverlays as nativeCorpusOverlays
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusPickers as nativeCorpusPickers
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
    // Core's samples, then the optional groups' (SIZE_OPTIONS step 3: what moved out of core is sampled in the group's own file), then the icons'.
    val native = nativeCorpus + nativeCorpusPickers + nativeCorpusOverlays + nativeIconCorpus
    val guest = guestCorpus + guestCorpusPickers + guestCorpusOverlays + guestIconCorpus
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
    // A known difference excuses differing pixels only: a sample on the list that fails to render still fails.
    val unexpected = results.filter { it.second != "equal" && (it.first !in KNOWN_DIFFERENCES || it.second.startsWith("failed:")) }
      .map { "${it.first}: ${it.second}" }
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
    // MS4-18: the window is the slot (360 x 640 at density 1) and the whole scene is captured, so an overlay a sample opens
    // (a dialog, a sheet, a menu: a layer of the scene, placed in the window, not inside the slot's node) is compared too.
    // For a sample without one the picture is the slot's, as before.
    runSkikoComposeUiTest(size = Size(SLOT_WIDTH.toFloat(), SLOT_HEIGHT.toFloat()), density = Density(1f)) {
      // The test's clock drives every frame, so an infinite animation cannot keep it from idling.
      mainClock.autoAdvance = false
      val host = guestOnHost(fault = fault) { guest.content() }
      try {
        var showGuest by mutableStateOf(false)
        setContent {
          Theme {
            Box(Modifier.size(SLOT_WIDTH.dp, SLOT_HEIGHT.dp).testTag("slot")) {
              if (showGuest) {
                // The guest's box fills the slot as the slot itself does for the native sample: a popup (DropdownMenu) is placed
                // against the layout it is anchored in, so a wrap-content box would move it.
                Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) }
              } else {
                native.content()
              }
            }
          }
        }
        // Each side runs SETTLE frames, so a finite animation (a focus border, a ripple) has ended when it is captured.
        repeat(SETTLE) { mainClock.advanceTimeByFrame() }
        val nativeImage = captureToImage()
        showGuest = true
        repeat(SETTLE) {
          mainClock.advanceTimeByFrame()
          host.pump(mainClock.currentTime * 1_000_000)
        }
        val guestImage = captureToImage()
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
    const val SLOT_WIDTH = 360
    const val SLOT_HEIGHT = 640

    /**
     * MS4-16's indeterminate progress indicators run an infinite animation, so the picture depends on the phase
     * the clock is in when it is taken. The corpus draws the native copy first and the guest's through the protocol
     * afterwards, so the two are in different phases (the differing-pixel counts change from run to run: 56 to 239
     * were seen). M3Progress (same-source pair, clock paused) pins that the two draw the same picture in the same
     * phase. Follow-up: a corpus sample mode that pauses the clock (MS4-05b).
     */
    fun indeterminateProgress(): Map<String, String> = listOf(
      "CircularProgressIndicator(modifier,color,strokeWidth,trackColor,strokeCap,gapSize)#defaults",
      "CircularProgressIndicator(modifier,color,strokeWidth,trackColor,strokeCap,gapSize)#explicit",
      "LinearProgressIndicator(modifier,color,trackColor,strokeCap,gapSize)#defaults",
      "LinearProgressIndicator(modifier,color,trackColor,strokeCap,gapSize)#explicit",
    ).associateWith { "an infinite animation: native and guest are drawn in different clock phases; pinned equal with the clock paused by M3Progress (SameSourceTest)" }

    /**
     * The corpus's known differences (see [CorpusTest]): a sample id (`<declaration>#<mode>`) → what was
     * seen and the widget it belongs to. Each is a follow-up. None have been recorded yet.
     */
    val KNOWN_DIFFERENCES: Map<String, String> = indeterminateProgress() + mapOf(
      "SwipeToDismissBoxState#created" to "the guest proxy's `currentValue` reads the enum's FIRST entry (StartToEnd) before the host's first report, " +
        "while Compose's state starts Settled (the enum lists Settled last): an enum member's initial value should be the host's, not entries.first(). " +
        "Follow-up in RemoteObjectEmit (DrawerState and SheetState agree only because their first entry is the real initial value).",
    )

    /** The samples whose native image is one colour (nothing drawn), each with why. Asserted exactly. */
    val EXPECTED_BLANK: Map<String, String> = listOf(
      "AnimatedVisibility(visible,modifier,enter,exit,label,content)#explicit",
      "ColumnScope.AnimatedVisibility(visible,modifier,enter,exit,label,content)#explicit",
      "RowScope.AnimatedVisibility(visible,modifier,enter,exit,label,content)#explicit",
    ).associateWith {
      "visible = false is the opposite of the defaults sample's true, so the content is hidden: a host that ignores `visible` draws it and the sample differs. " +
        "The enter and exit transitions are not run (a follow-up: a sample that toggles visibility)"
    } + mapOf(
      "DropdownMenu(expanded,onDismissRequest,modifier,offset,scrollState,properties,shape,containerColor,tonalElevation,shadowElevation,border,content)#explicit" to
        "expanded = false is the opposite of the defaults sample's true, so the menu is closed: a host that ignores `expanded` opens it and the sample " +
        "differs. Its styling arguments are seen by OverlaysTest's open menu (MS4-18)",
      "Tab(selected,onClick,modifier,enabled,text,icon,selectedContentColor,unselectedContentColor,interactionSource)#defaults" to
        "`text` and `icon` default to null and a Tab draws no background of its own, so the tab is empty; the explicit sample passes both (MS4-18)",
    )

    /** The explicit samples whose native image equals their defaults sample's, each with why. Asserted exactly. */
    val UNOBSERVABLE: Map<String, String> = run {
      val semantic = "draws nothing: a semantics, focus, visibility or click argument; the host tests (FocusTest, PressSignalTest, the frame hooks) cover its effect"
      val layout = "the hosted box wraps a 24 x 16 dp child, so a wrap-content alignment or an aspect ratio finds no extra room to show; a sample in a larger frame is a follow-up (MS4-05b)"
      val scroll = "the content fits, so it does not scroll; a scrolling sample is a follow-up (MS4-05b)"
      val animation = "no size change happens, so the animation spec and the alignment have nothing to animate; a follow-up that changes the size"
      mapOf(
        "BasicAlertDialog(onDismissRequest,modifier,properties,content)#explicit" to "its only crossing argument is the modifier (`properties` does not cross), and the " +
          "dialog centres its content, so a padding with no background moves nothing; a follow-up with a background modifier (MS4-05b)",
        "animateContentSize(animationSpec,alignment,finishedListener)#explicit" to animation,
        "animateContentSize(animationSpec,finishedListener)#explicit" to animation,
        "aspectRatio(ratio,matchHeightConstraintsFirst)#explicit" to layout,
        "clickable(enabled,onClickLabel,role,interactionSource,onClick)#explicit" to semantic,
        "focusable(enabled,interactionSource)#explicit" to semantic,
        "horizontalScroll(state,enabled,flingBehavior,reverseScrolling)#explicit" to scroll,
        "onFirstVisible(minDurationMs,minFractionVisible,viewportBounds,callback)#explicit" to semantic,
        "onVisibilityChanged(minDurationMs,minFractionVisible,viewportBounds,callback)#explicit" to semantic,
        "selectable(selected,enabled,role,interactionSource,onClick)#explicit" to semantic,
        "toggleable(value,enabled,role,interactionSource,onValueChange)#explicit" to semantic,
        "triStateToggleable(state,enabled,role,interactionSource,onClick)#explicit" to semantic,
        "verticalScroll(state,enabled,flingBehavior,reverseScrolling)#explicit" to scroll,
        "wrapContentHeight(align,unbounded)#explicit" to layout,
        "wrapContentSize(align,unbounded)#explicit" to layout,
        "wrapContentWidth(align,unbounded)#explicit" to layout,
      )
    }

    /** The canary's faults: the fault, the widget it is in, and the explicit-sample parts that set the property. */
    val FAULTS: List<Triple<HostFault, String, List<String>>> = listOf(
      Triple(HostFault.TextIgnoresColor, "Text", listOf("#explicit")),
      Triple(HostFault.SurfaceIgnoresContentColor, "Surface", listOf("#explicit")),
    )
  }
}
