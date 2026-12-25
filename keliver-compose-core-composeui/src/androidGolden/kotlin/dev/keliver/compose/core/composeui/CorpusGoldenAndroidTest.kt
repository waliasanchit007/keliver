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

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusOverlays as guestCorpusOverlays
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusPickers as guestCorpusPickers
import dev.keliver.compose.core.composeui.samples.guest.generatedIconCorpus as guestIconCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpus as nativeCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusOverlays as nativeCorpusOverlays
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusPickers as nativeCorpusPickers
import dev.keliver.compose.core.composeui.samples.native.generatedIconCorpus as nativeIconCorpus
import dev.keliver.ui.ThemeSnapshot
import dev.keliver.ui.UiConfiguration
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MS4-33 slice 1, the golden screens on a real Android device or emulator: each generated corpus sample (the same
 * 537 samples MS4-05a's CorpusTest renders on the JVM and the iOS simulator) is drawn natively and then through
 * the guest (the real protocol into the generated host renderers) IN THE SAME PLACE: one activity window, one slot at
 * the same position, one run of the activity's own frame clock. The two pictures are compared pixel by pixel and the
 * two UNMERGED semantics trees by [SemanticsOracle].
 *
 * Unlike the Skiko runs this is the platform's own renderer: Android's text stack, fonts, HardwareRenderer, device
 * density, the platform's accessibility bridge. A sample whose two pictures differ here but not on the JVM is a
 * platform finding. Differences are not hidden: [EXPECTED_DIFFERENCES] lists each with its bound and cause, and the
 * test makes CorpusTest's checks (review of #450, I1): a difference not listed, a listed one that now matches or that
 * got worse than its bound, a listed id that names no sample, a blank native picture not in [EXPECTED_BLANK], an
 * explicit sample that looks like its defaults not in [EXPECTED_UNOBSERVABLE], and a run of fewer samples than the corpus.
 *
 * NOT compared (a window of its own on Android, outside the slot): the overlays a sample opens (dialogs, sheets, menus)
 * are windows of their own, so the slot's picture does not contain them. Their rows say `not compared (own window)`,
 * they are in no pixel count and no pixel check; their semantics trees are compared. The device and its density are
 * recorded in docs/COMPOSE_GENERATOR_DESIGN.md section 43; the expected lists are for THAT configuration.
 *
 * Per-PR CI never compiles this test (no new per-PR gate): a corpus or generator change can break it and only the nightly shows it.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class CorpusGoldenAndroidTest {
  private val native = nativeCorpus + nativeCorpusPickers + nativeCorpusOverlays + nativeIconCorpus
  private val guest = guestCorpus + guestCorpusPickers + guestCorpusOverlays + guestIconCorpus

  @Test fun everySampleDrawsTheSameInPlaceAsNativeCompose() {
    assertEquals("the two generated copies list the same samples in the same order", native.map { it.id }, guest.map { it.id })
    val only = InstrumentationRegistry.getArguments().getString("corpusFilter")
    // The overlays' samples, core's Dialog and Popups, and the pickers' two dialogs (DatePickerDialog, TimePickerDialog): windows, so the
    // slot is blank.
    val overlayIds = nativeCorpusOverlays.map { it.id }.toSet() +
      nativeCorpus.map { it.id }.filter { it.startsWith("Dialog(") || it.startsWith("Popup(") } +
      nativeCorpusPickers.map { it.id }.filter { it.startsWith("DatePickerDialog(") || it.startsWith("TimePickerDialog(") }
    val rows = mutableListOf<String>()
    val failed = mutableListOf<String>()
    val compared = mutableListOf<Pair<String, Int>>()
    val blank = mutableListOf<String>()
    val nativeHashes = mutableMapOf<String, Int>()
    val semantics = mutableListOf<Pair<String, SemanticsResult>>()
    var ran = 0
    var notCompared = 0
    for (i in native.indices) {
      val id = native[i].id
      if (only != null && only !in id) continue
      ran++
      try {
        val o = renderPairOnDevice(i, native[i], guest[i])
        semantics += id to SemanticsResult(o.nativeSemantics, o.guestSemantics)
        val pixelText = if (id in overlayIds) {
          // I2 (review of #450): neither capture holds the overlay's own window, so "equal" would say nothing.
          notCompared++
          PIXELS_NOT_COMPARED
        } else {
          compared += id to o.pixels
          if (!o.drew) blank += id
          nativeHashes[id] = o.nativeHash
          pixelVerdict(o.pixels)
        }
        rows += goldenLine(id, pixelText, semanticsVerdict(SemanticsOracle.difference(o.nativeSemantics, o.guestSemantics)))
      } catch (e: Throwable) {
        val why = "failed: ${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(160)}"
        failed += "$id: $why"
        rows += goldenLine(id, why, "not compared: the sample failed to render")
      }
    }
    writeText("golden.tsv", rows.joinToString("\n"))
    // The configuration the expected lists are for (I4): they are asserted exactly, so a run says what it ran on.
    val metrics = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics
    writeText(
      "config.txt",
      "api ${android.os.Build.VERSION.SDK_INT}, abi ${android.os.Build.SUPPORTED_ABIS.first()}, ${metrics.widthPixels} x ${metrics.heightPixels} px, density ${metrics.density} (${metrics.densityDpi} dpi)",
    )
    println(
      "golden android: $ran samples, ${compared.count { it.second == 0 }} equal pixels, ${compared.count { it.second != 0 }} differ, " +
        "$notCompared not compared (own window), ${failed.size} failed, ${semantics.count { it.second.difference.isEmpty() }} equal semantics trees, " +
        "${blank.size} blank, ${EXPECTED_DIFFERENCES.size} expected pixel differences",
    )
    if (only != null) return // a filtered run is for a look, not a verdict
    // H2b: an explicit sample must look different from its defaults sample, or its arguments are not observable.
    val unobserved = compared.map { it.first }.filter { it.endsWith("#explicit") || it.endsWith("#nowrap") }.filter { sample ->
      val defaults = sample.removeSuffix("#explicit").removeSuffix("#nowrap") + "#defaults"
      nativeHashes[defaults] != null && nativeHashes[defaults] == nativeHashes[sample]
    }
    val problems = buildList {
      if (ran != native.size) add("ran $ran samples, the corpus has ${native.size}")
      if (native.size < MIN_SAMPLES) add("the corpus lists ${native.size} samples, fewer than the minimum $MIN_SAMPLES")
      addAll(failed.map { "failed to render: $it" })
      addAll(checkPixels(compared, EXPECTED_DIFFERENCES.mapValues { "<=${it.value.first}" }))
      if (EXPECTED_BLANK.keys.sorted() != blank.sorted()) add("native pictures that draw nothing: expected ${EXPECTED_BLANK.keys.sorted()}, got ${blank.sorted()}")
      if (EXPECTED_UNOBSERVABLE.keys.sorted() != unobserved.sorted()) {
        add("explicit samples that look like their defaults: expected ${EXPECTED_UNOBSERVABLE.keys.sorted()}, got ${unobserved.sorted()}")
      }
      addAll(checkSemantics(semantics, EXPECTED_SEMANTICS_DIFFERENCES))
    }
    assertEquals("the golden run's verdict", emptyList<String>(), problems)
  }

  /**
   * The control: a native sample against a guest sample of another mode must NOT match (the comparison can see a
   * difference), and a host that drops an Icon's content description draws the same pixels but a different tree.
   */
  @Test fun theControlsDiffer() {
    val a = native.indexOfFirst { it.id.startsWith("Box(") && it.id.endsWith("#defaults") && "contentAlignment" in it.id }
    val b = guest.indexOfFirst { it.id.startsWith("Box(") && it.id.endsWith("#explicit") && "contentAlignment" in it.id }
    assertTrue("the Box samples exist", a >= 0 && b >= 0)
    val pixelControl = renderPairOnDevice(a, native[a], guest[b])
    assertTrue("a different guest sample must differ from the native one", pixelControl.pixels > 0)
    val icon = native.indexOfFirst { it.id.startsWith("Icon(imageVector,") && it.id.endsWith("#explicit") }
    assertTrue("the Icon sample exists", icon >= 0)
    val semanticsControl = renderPairOnDevice(icon, native[icon], guest[icon], HostFault.IconDropsContentDescription)
    assertEquals("the fault changes no pixel of the Icon sample", 0, semanticsControl.pixels)
    val diff = SemanticsOracle.difference(semanticsControl.nativeSemantics, semanticsControl.guestSemantics)
    assertTrue("the semantics trees of the faulty host and native Compose must differ", diff.isNotEmpty())
    writeText(
      "control.tsv",
      listOf(
        goldenLine("control: ${native[a].id} (native) against ${guest[b].id} (guest)", pixelVerdict(pixelControl.pixels), semanticsVerdict(SemanticsOracle.difference(pixelControl.nativeSemantics, pixelControl.guestSemantics))),
        goldenLine("control: ${native[icon].id} against a host that drops contentDescription", pixelVerdict(semanticsControl.pixels), semanticsVerdict(diff)),
      ).joinToString("\n"),
    )
  }

  private fun renderPairOnDevice(index: Int, native: CorpusEntry, guest: CorpusEntry, fault: HostFault? = null): PairOutcome {
    var outcome: PairOutcome? = null
    runAndroidComposeUiTest<ComponentActivity> {
      mainClock.autoAdvance = false
      // The host's events to the guest are recorded (U66: a differing pager's viewport reports say which pages the host asked for).
      val tap = EventTap()
      // As renderPair (CorpusHarness.kt) and a device host do: the guest is told the window's density and its theme from the first
      // frame, and the host declares CORPUS_HOST_FEATURES plus keliver.animatedContent@1 (CorpusTest declares it for every sample;
      // MS4-33: without it AnimatedContent and Crossfade took the guest's non-animated path, which is not what a 0.5 host runs).
      // The configuration is told ONCE, in the guest's first composition, and never again (nothing recomposes the guest from outside: a
      // theme set from a SideEffect afterwards would, and could make a pager look right that answers its first report wrongly, U66).
      // The theme snapshot is read from a first frame of the window's theme, and the guest is created after it.
      val density = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.density.toDouble()
      var theme: ThemeSnapshot? = null
      var hostRef: GuestOnHost? = null
      try {
        // MS4-05c: an infinite animation (pausedClockSample) is drawn from an empty slot on both sides, as CorpusHarness.kt does.
        val pausedClock = pausedClockSample(native.id)
        var side by mutableStateOf(if (pausedClock) SIDE_NONE else SIDE_NATIVE)
        setContent {
          CorpusTheme {
            val snapshot = themeSnapshot()
            SideEffect { theme = snapshot }
            // The same slot and wrapper as the Skiko harness (CorpusHarness.kt), in the activity's window: the native sample is
            // drawn first and the guest's in the same box at the same position.
            Box(Modifier.size(CORPUS_SLOT_WIDTH.dp, CORPUS_SLOT_HEIGHT.dp).testTag("slot")) {
              Box(Modifier.fillMaxSize().testTag(SemanticsOracle.CONTENT_TAG)) {
                when (side) {
                  SIDE_NATIVE -> native.content()
                  SIDE_GUEST -> hostRef!!.root.Render(null)
                }
              }
            }
          }
        }
        mainClock.advanceTimeByFrame()
        waitForIdle()
        val host = guestOnHost(
          tap = tap,
          fault = fault,
          density = density,
          uiConfigurations = MutableStateFlow(UiConfiguration(density = density, theme = theme)),
        ) {
          CompositionLocalProvider(LocalHostFeatures provides CORPUS_HOST_FEATURES + KeliverHostFeatures.ANIMATED_CONTENT_1) { guest.content() }
        }
        hostRef = host
        // I3 (review of #450): the body of this block runs on the instrumentation thread. The guest's batches are applied
        // on the UI thread, where the host's own viewport events (LaunchedEffect) also run, as in a real host.
        fun frame(pumpGuest: Boolean) {
          mainClock.advanceTimeByFrame()
          if (pumpGuest) runOnUiThread { host.pump(mainClock.currentTime * 1_000_000) }
        }
        fun capture(): Pair<ImageBitmap, String> {
          waitForIdle()
          val image = onNodeWithTag("slot").captureToImage()
          return image to SemanticsOracle.describe(onNodeWithTag(SemanticsOracle.CONTENT_TAG, useUnmergedTree = true).fetchSemanticsNode())
        }

        // The fixed frames, then a settle loop: further frames until two consecutive captures (and trees) are identical,
        // capped. A finite settling (a pager's window growing after a viewport report) ends; an infinite animation hits the cap.
        fun settled(pumpGuest: Boolean): Pair<ImageBitmap, String> {
          repeat(CORPUS_SETTLE) { frame(pumpGuest) }
          var last = capture()
          repeat(SETTLE_EXTRA) {
            // A host event (a viewport report) can arrive while a capture waits for idle, after the last pump; the guest answers
            // it at its next frame. So the picture counts as settled only if, besides the two equal captures, no event reached
            // the guest during this round and the guest sent no batch in its frame. (U66's fix is in the product, LazyDsl.kt.)
            val events = tap.sent.size
            val batches = host.wire.size
            frame(pumpGuest)
            val next = capture()
            val quiet = tap.sent.size == events && host.wire.size == batches
            if (quiet && next.second == last.second && next.first.toPixelMap().buffer.contentEquals(last.first.toPixelMap().buffer)) return next
            last = next
          }
          // The cap was hit: a picture that never settled is not a verdict ("failed: not settled", so the run fails). Only the
          // infinite animations (the paused-clock samples) never settle by design.
          check(pausedClock || fault != null) { "not settled after $CORPUS_SETTLE + $SETTLE_EXTRA frames" }
          return last
        }
        if (pausedClock) {
          frame(pumpGuest = false)
          side = SIDE_NATIVE
        }
        val (nativeImage, nativeSemantics) = settled(pumpGuest = false)
        if (pausedClock) {
          side = SIDE_NONE
          frame(pumpGuest = false)
        }
        side = SIDE_GUEST
        val (guestImage, guestSemantics) = settled(pumpGuest = true)
        val pixels = differing(nativeImage, guestImage)
        outcome = PairOutcome(
          pixels,
          drewSomething(nativeImage),
          nativeImage.toPixelMap().buffer.contentHashCode(),
          guestImage.toPixelMap().buffer.contentHashCode(),
          nativeSemantics,
          guestSemantics,
        )
        if (pixels != 0 && fault == null) {
          savePng("$index-native.png", nativeImage)
          savePng("$index-guest.png", guestImage)
          // U66's evidence: what the host sent the guest and what the guest sent the host, for the sample that differs.
          writeText("$index-events.txt", tap.sent.joinToString("\n"))
          writeText("$index-wire.txt", host.wire.joinToString("\n"))
        }
      } finally {
        hostRef?.close()
      }
    }
    return outcome!!
  }

  private fun differing(a: ImageBitmap, b: ImageBitmap): Int {
    if (a.width != b.width || a.height != b.height) return -1
    val pa = a.toPixelMap().buffer
    val pb = b.toPixelMap().buffer
    var n = 0
    for (i in pa.indices) if (pa[i] != pb[i]) n++
    return n
  }

  private fun drewSomething(image: ImageBitmap): Boolean {
    val buffer = image.toPixelMap().buffer
    return buffer.any { it != buffer[0] }
  }

  /**
   * Where the results go: AGP's additional test output directory (the connected task copies it to
   * `build/outputs/connected_android_test_additional_output`, which survives the test app's uninstall), else the app's own files.
   */
  private fun outDir(): File {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val given = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
    return (if (given != null) File(given) else File(context.getExternalFilesDir(null) ?: context.filesDir, "golden")).also { it.mkdirs() }
  }

  private fun writeText(name: String, text: String) {
    File(outDir(), name).writeText(text)
  }

  private fun savePng(name: String, image: ImageBitmap) {
    File(outDir(), name).outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  private companion object {
    const val PIXELS_NOT_COMPARED = "not compared (own window)"

    /** Extra frames after the fixed ones, at most, for a picture to stop changing. */
    const val SETTLE_EXTRA = 20

    /** The corpus has 537 samples today; fewer than this is a corpus that failed to load, not a verdict. */
    const val MIN_SAMPLES = 500

    /**
     * Samples whose pixels differ on Android between native Compose and the guest: sample id → (the bound on differing pixels, the cause).
     * EMPTY (MS4-33, design section 43.2): the five animation phases went with MS4-05c's paused clock; the pagers' was a product bug,
     * fixed (KNOWN_BUGS U66: the lazy window ignored a first viewport report equal to what it had assumed); AnimatedContent's and
     * Crossfade's were this harness's (it did not declare keliver.animatedContent@1). Asserted: any difference, a size mismatch, a now-equal
     * listed sample and an id that names no sample each fail. A real difference gets an entry with its bound and cause, never a hidden one.
     */
    val EXPECTED_DIFFERENCES: Map<String, Pair<Int, String>> = emptyMap()

    /** Samples whose semantics trees differ on Android (sample id → the oracle's exact difference text). */
    val EXPECTED_SEMANTICS_DIFFERENCES: Map<String, String> = emptyMap()

    /** Compared samples whose native picture is one colour, each with why (the same as CorpusTest's on the Skiko platforms). */
    val EXPECTED_BLANK: Map<String, String> = listOf(
      "AnimatedVisibility(visible,modifier,enter,exit,label,content)#explicit",
      "ColumnScope.AnimatedVisibility(visible,modifier,enter,exit,label,content)#explicit",
      "RowScope.AnimatedVisibility(visible,modifier,enter,exit,label,content)#explicit",
      "Tab(selected,onClick,modifier,enabled,text,icon,selectedContentColor,unselectedContentColor,interactionSource)#defaults",
    ).associateWith { "visible = false hides the content (the opposite of the defaults sample), or a Tab with no text and no icon draws nothing: see CorpusTest.EXPECTED_BLANK" }

    /** Compared explicit samples whose native picture equals their defaults sample's (CorpusTest's UNOBSERVABLE; overlays are not compared). */
    val EXPECTED_UNOBSERVABLE: Map<String, String> = listOf(
      "LazyGridItemScope.animateItem(fadeInSpec,placementSpec,fadeOutSpec)#explicit",
      "LazyItemScope.animateItem(fadeInSpec,placementSpec,fadeOutSpec)#explicit",
      "LazyStaggeredGridItemScope.animateItem(fadeInSpec,placementSpec,fadeOutSpec)#explicit",
      "animateContentSize(animationSpec,alignment,finishedListener)#explicit",
      "animateContentSize(animationSpec,finishedListener)#explicit",
      "aspectRatio(ratio,matchHeightConstraintsFirst)#explicit",
      "clickable(enabled,onClickLabel,role,interactionSource,onClick)#explicit",
      "focusable(enabled,interactionSource)#explicit",
      "horizontalScroll(state,enabled,flingBehavior,reverseScrolling)#explicit",
      "onFirstVisible(minDurationMs,minFractionVisible,viewportBounds,callback)#explicit",
      "onVisibilityChanged(minDurationMs,minFractionVisible,viewportBounds,callback)#explicit",
      "paddingFrom(alignmentLine,before:Dp,after)#explicit",
      "paddingFrom(alignmentLine,before:TextUnit,after)#explicit",
      "paddingFromBaseline(top:Dp,bottom)#explicit",
      "paddingFromBaseline(top:TextUnit,bottom)#explicit",
      "selectable(selected,enabled,role,interactionSource,onClick)#explicit",
      "toggleable(value,enabled,role,interactionSource,onValueChange)#explicit",
      "triStateToggleable(state,enabled,role,interactionSource,onClick)#explicit",
      "verticalScroll(state,enabled,flingBehavior,reverseScrolling)#explicit",
      "wrapContentHeight(align,unbounded)#explicit",
      "wrapContentSize(align,unbounded)#explicit",
      "wrapContentWidth(align,unbounded)#explicit",
    ).associateWith { "draws nothing, or nothing to show in the slot: see CorpusTest.UNOBSERVABLE for each cause" }
  }
}
