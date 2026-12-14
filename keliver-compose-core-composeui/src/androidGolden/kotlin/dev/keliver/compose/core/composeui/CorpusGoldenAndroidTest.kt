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
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpus as guestCorpus
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusOverlays as guestCorpusOverlays
import dev.keliver.compose.core.composeui.samples.guest.generatedCorpusPickers as guestCorpusPickers
import dev.keliver.compose.core.composeui.samples.guest.generatedIconCorpus as guestIconCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpus as nativeCorpus
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusOverlays as nativeCorpusOverlays
import dev.keliver.compose.core.composeui.samples.native.generatedCorpusPickers as nativeCorpusPickers
import dev.keliver.compose.core.composeui.samples.native.generatedIconCorpus as nativeIconCorpus
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MS4-33 slice 1, the golden screens on a real Android device or emulator: each generated corpus sample (the same
 * 1,000-odd samples MS4-05a's CorpusTest renders on the JVM and the iOS simulator) is drawn natively and then through
 * the guest (the real protocol into the generated host renderers) IN THE SAME PLACE: one activity window, one slot at
 * the same position, one run of the activity's own frame clock. The two pictures are compared pixel by pixel and the
 * two UNMERGED semantics trees by [SemanticsOracle].
 *
 * Unlike the Skiko runs this is the platform's own renderer: Android's text stack, fonts, HardwareRenderer, device
 * density, the platform's accessibility bridge. A sample whose two pictures differ here but not on the JVM is a
 * platform finding. Differences are not hidden: [EXPECTED_DIFFERENCES] lists each with its cause, the test fails on one
 * that is not listed and on a listed one that now matches (the list only shrinks), as CorpusTest's does.
 *
 * Not compared (a window of its own on Android, outside the slot): the overlays a sample opens (dialogs, sheets, menus)
 * are layers of their own windows, so the slot's picture does not contain them; their trees are compared.
 */
@OptIn(ExperimentalTestApi::class)
class CorpusGoldenAndroidTest {
  private val native = nativeCorpus + nativeCorpusPickers + nativeCorpusOverlays + nativeIconCorpus
  private val guest = guestCorpus + guestCorpusPickers + guestCorpusOverlays + guestIconCorpus

  @Test fun everySampleDrawsTheSameInPlaceAsNativeCompose() {
    assertEquals("the two generated copies list the same samples in the same order", native.map { it.id }, guest.map { it.id })
    val only = InstrumentationRegistry.getArguments().getString("corpusFilter")
    val rows = mutableListOf<String>()
    val pixelResults = mutableListOf<Pair<String, String>>()
    val semantics = mutableListOf<Pair<String, SemanticsResult>>()
    for (i in native.indices) {
      val id = native[i].id
      if (only != null && only !in id) continue
      try {
        val o = renderPairOnDevice(i, native[i], guest[i])
        pixelResults += id to (if (o.pixels == 0) "equal" else "differ")
        semantics += id to SemanticsResult(o.nativeSemantics, o.guestSemantics)
        rows += goldenLine(id, pixelVerdict(o.pixels), semanticsVerdict(SemanticsOracle.difference(o.nativeSemantics, o.guestSemantics)))
      } catch (e: Throwable) {
        val why = "failed: ${e::class.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(160)}"
        pixelResults += id to why
        rows += goldenLine(id, why, "not compared: the sample failed to render")
      }
    }
    writeText("golden.tsv", rows.joinToString("\n"))
    val failed = pixelResults.filter { it.second.startsWith("failed:") }.map { "${it.first}: ${it.second}" }
    val unexpected = pixelResults.filter { it.second == "differ" && it.first !in EXPECTED_DIFFERENCES }.map { it.first }
    val nowEqual = pixelResults.filter { it.second == "equal" && it.first in EXPECTED_DIFFERENCES }.map { it.first }
    println("golden android: ${pixelResults.size} samples, ${pixelResults.count { it.second == "equal" }} equal pixels, ${semantics.count { it.second.difference.isEmpty() }} equal semantics trees")
    if (only != null) return // a filtered run is for a look, not a verdict
    assertEquals("samples that failed to render", emptyList<String>(), failed)
    assertEquals("samples whose pixels differ between native Compose and the guest, and are not in EXPECTED_DIFFERENCES", emptyList<String>(), unexpected)
    assertEquals("expected differences that now draw equal: remove them from the list", emptyList<String>(), nowEqual)
    assertEquals("the semantics trees differ between native Compose and the guest", emptyList<String>(), checkSemantics(semantics, EXPECTED_SEMANTICS_DIFFERENCES))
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
      val host = guestOnHost(fault = fault) { guest.content() }
      try {
        var showGuest by mutableStateOf(false)
        setContent {
          CorpusTheme {
            // The same slot and wrapper as the Skiko harness (CorpusHarness.kt), in the activity's window: the native sample is
            // drawn first and the guest's in the same box at the same position.
            Box(Modifier.size(CORPUS_SLOT_WIDTH.dp, CORPUS_SLOT_HEIGHT.dp).testTag("slot")) {
              Box(Modifier.fillMaxSize().testTag(SemanticsOracle.CONTENT_TAG)) {
                if (showGuest) host.root.Render(null) else native.content()
              }
            }
          }
        }
        repeat(CORPUS_SETTLE) { mainClock.advanceTimeByFrame() }
        val nativeImage = onNodeWithTag("slot").captureToImage()
        val nativeSemantics = SemanticsOracle.describe(onNodeWithTag(SemanticsOracle.CONTENT_TAG, useUnmergedTree = true).fetchSemanticsNode())
        showGuest = true
        repeat(CORPUS_SETTLE) {
          mainClock.advanceTimeByFrame()
          host.pump(mainClock.currentTime * 1_000_000)
        }
        val guestImage = onNodeWithTag("slot").captureToImage()
        val guestSemantics = SemanticsOracle.describe(onNodeWithTag(SemanticsOracle.CONTENT_TAG, useUnmergedTree = true).fetchSemanticsNode())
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
        }
      } finally {
        host.close()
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
    /** Samples whose pixels differ on Android between native Compose and the guest, each with its probable cause. Asserted exactly. */
    val EXPECTED_DIFFERENCES: Map<String, String> = run {
      val animation = "an infinite animation (a spinning arc, a sliding bar): native and guest are drawn in different clock phases; the same five samples " +
        "are CorpusTest's known differences on the JVM and the iOS simulator, pinned equal with the clock paused by M3Progress and ContainersTest"
      val pager = "NOT on the JVM or the iOS simulator. The guest's picture has a grey placeholder block where page 2 should be and the page labels " +
        "at the wrong edge; the native one lays all three labels out in one row. Probable cause: the guest pager composes only the pages its measured viewport asks for " +
        "(LazyWindowSizing), and on the emulator (720 x 1600 px, density 2) the window has not settled, or is measured differently, after 40 frames. " +
        "A follow-up (the semantics tree shows the same: no `text=[Page 2]` node)"
      listOf(
        "PullToRefreshBox(isRefreshing,onRefresh,modifier,state,contentAlignment,indicator,content)#defaults",
        "CircularProgressIndicator(modifier,color,strokeWidth,trackColor,strokeCap,gapSize)#defaults",
        "CircularProgressIndicator(modifier,color,strokeWidth,trackColor,strokeCap,gapSize)#explicit",
        "LinearProgressIndicator(modifier,color,trackColor,strokeCap,gapSize)#defaults",
        "LinearProgressIndicator(modifier,color,trackColor,strokeCap,gapSize)#explicit",
      ).associateWith { animation } + mapOf(
        "HorizontalPager(state,modifier,contentPadding,pageSize,beyondViewportPageCount,pageSpacing,verticalAlignment,flingBehavior,userScrollEnabled,reverseLayout,key,pageNestedScrollConnection,snapPosition,overscrollEffect,pageContent)#explicit" to pager,
        "VerticalPager(state,modifier,contentPadding,pageSize,beyondViewportPageCount,pageSpacing,horizontalAlignment,flingBehavior,userScrollEnabled,reverseLayout,key,pageNestedScrollConnection,snapPosition,overscrollEffect,pageContent)#explicit" to pager,
      )
    }

    /** Samples whose semantics trees differ on Android (sample id → the oracle's exact difference text). Same cause as the pagers' pixels. */
    val EXPECTED_SEMANTICS_DIFFERENCES: Map<String, String> = mapOf(
      "HorizontalPager(state,modifier,contentPadding,pageSize,beyondViewportPageCount,pageSpacing,verticalAlignment,flingBehavior,userScrollEnabled,reverseLayout,key,pageNestedScrollConnection,snapPosition,overscrollEffect,pageContent)#explicit" to
        "line 4: native `text=[Page 2]`, guest `(node)`",
      "VerticalPager(state,modifier,contentPadding,pageSize,beyondViewportPageCount,pageSpacing,horizontalAlignment,flingBehavior,userScrollEnabled,reverseLayout,key,pageNestedScrollConnection,snapPosition,overscrollEffect,pageContent)#explicit" to
        "line 4: native `text=[Page 2]`, guest `(node)`",
    )
  }
}
