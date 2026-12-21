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
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.LocalHostFeatures
import inventory.logic.InventoryPresenter
import inventory.logic.InventoryState
import inventory.logic.ItemPresenter
import inventory.screens.InventoryScreen
import inventory.screens.ItemScreen
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MS4-33 slice 2: the reference app's named states as checked-in goldens, on the Android emulator.
 *
 * The screens are the reference app's own files (`reference/inventory/app-0.5/.../screens/inventory.kt` and `item.kt`)
 * and its hand-owned state and presenters (`app/.../logic/`), copied by `syncAndroidGoldenSources`. Each state is reached
 * the way the app reaches it (`InventoryState.search`, `open`, `adjust`: the E1-E10 steps of EXPECTATIONS.md), drawn
 * through the guest and the real protocol into the generated host renderers in one activity window, and compared with
 * the picture and the unmerged semantics tree checked in under `src/androidGolden/assets/reference-app/`. There is no
 * native copy of an app screen to draw instead (it is written against the guest API), so the golden is a file.
 *
 * A golden is for ONE device configuration (`config.txt` beside them: API level, ABI, window pixels and density); the
 * configuration is checked FIRST and another one fails by name instead of comparing. To record or re-record (a
 * deliberate change of a screen, the theme, a renderer) run `corpus-golden.yml` with `reference_goldens=record` (CI's
 * emulator is the configuration the goldens are for), and copy the artifact's `reference-app/` over the assets folder.
 *
 * Held still: the clock is the test's (`mainClock.autoAdvance = false`, frames advanced by hand), so no cursor blinks
 * and no animation runs on its own; no touch is sent (no ripple, no focus: the search field is never focused);
 * the screens show no time, date or progress; and a state is captured only after two consecutive frames agree on
 * every pixel and on the semantics tree.
 *
 * NOT covered: the app's own `StyledText` component (a host widget of the app's group, absent from this module): the
 * stand-in draws core `Text` with its size and weight (`StyledTextStandIn.kt`). The iOS simulator is not covered either.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class ReferenceAppGoldenAndroidTest {
  private class NamedState(val name: String, val screen: String, val reach: (InventoryState) -> Unit)

  private val states = listOf(
    NamedState("inventory-list", "inventory") { }, // E1
    NamedState("inventory-search", "inventory") { it.search("bean") }, // E2
    NamedState("inventory-empty", "inventory") { it.search("zzz") }, // E3
    NamedState("item-espresso", "item") { it.open("bean-dark") }, // E5
    NamedState("item-adjusted", "item") {
      // E6: three adds
      it.open("bean-dark")
      repeat(3) { _ -> it.adjust(+1) }
    },
    NamedState("item-low-stock", "item") { it.open("bean-light") }, // E10's start: 4 on hand, reorder at 5
    NamedState("item-floor", "item") {
      // E10: five removes from 4 stop at 0, four adjustments recorded
      it.open("bean-light")
      repeat(5) { _ -> it.adjust(-1) }
    },
  )

  @Test fun theReferenceAppsNamedStatesMatchTheirGoldens() {
    val record = InstrumentationRegistry.getArguments().getString("recordGoldens") == "true"
    val config = deviceConfig()
    if (record) writeOut("config.txt", config) else checkConfiguration(config)
    val problems = mutableListOf<String>()
    for (state in states) {
      val shot = render(state)
      if (record) {
        savePng("${state.name}.png", shot.picture)
        writeOut("${state.name}.semantics.txt", shot.semantics)
        continue
      }
      val golden = asset("${state.name}.png")?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
      if (golden == null) {
        problems += "${state.name}: no checked-in golden"
        continue
      }
      val mismatch = mismatch(golden, shot.picture)
      if (mismatch != null) {
        problems += "${state.name}: $mismatch"
        savePng("${state.name}-actual.png", shot.picture)
      }
      val wanted = asset("${state.name}.semantics.txt")?.decodeToString()
      if (wanted == null) {
        problems += "${state.name}: no checked-in semantics golden"
      } else if (wanted != shot.semantics) {
        problems += "${state.name}: the semantics tree differs from the golden: ${firstDifference(wanted, shot.semantics)}"
        writeOut("${state.name}-actual.semantics.txt", shot.semantics)
      }
    }
    assertEquals("the reference app's goldens", emptyList<String>(), problems)
  }

  /**
   * The control: the comparison sees ONE pixel. The first state's own golden with one pixel changed must fail the very check
   * the test above makes ([mismatch]), also when that pixel is off by only [ROUNDING_STEP] + 1 in one channel, and so must more
   * than [ROUNDING_PIXELS] pixels off by a rounding step; two different states must differ.
   */
  @Test fun aOnePixelChangeToAGoldenFails() {
    val record = InstrumentationRegistry.getArguments().getString("recordGoldens") == "true"
    if (!record) checkConfiguration(deviceConfig())
    val shot = render(states[0])
    val other = render(states[2])
    val changed = shot.picture.copy(Bitmap.Config.ARGB_8888, true)
    val x = changed.width / 2
    val y = changed.height / 2
    val before = changed.getPixel(x, y)
    changed.setPixel(x, y, if (before == 0xFF000000.toInt()) 0xFFFFFFFF.toInt() else 0xFF000000.toInt())
    assertEquals("a copy of the picture matches itself", 0, differingPixels(shot.picture, shot.picture.copy(Bitmap.Config.ARGB_8888, false)))
    assertEquals("one changed pixel is counted as exactly one", 1, differingPixels(shot.picture, changed))
    assertTrue("the list and the empty state are different pictures", differingPixels(shot.picture, other.picture) > 0)
    if (record) return
    // And against the CHECKED-IN golden itself: the changed picture must not pass the very check the first test makes.
    val golden = asset("${states[0].name}.png")?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    assertTrue("the first state's golden is checked in", golden != null)
    assertEquals("the real picture matches the golden", null, mismatch(golden!!, shot.picture))
    assertNotEquals("the one-pixel change must NOT match the golden", null, mismatch(golden, changed))
    // The allowance is only what two runners' rounding does: one step more in one pixel, or one pixel more, fails.
    assertEquals("a rounding step in $ROUNDING_PIXELS pixels is allowed", null, mismatch(golden, golden.nudged(ROUNDING_PIXELS, ROUNDING_STEP)))
    assertNotEquals("one pixel off by one step more must NOT match", null, mismatch(golden, golden.nudged(1, ROUNDING_STEP + 1)))
    assertNotEquals("one more pixel off by a rounding step must NOT match", null, mismatch(golden, golden.nudged(ROUNDING_PIXELS + 1, ROUNDING_STEP)))
    writeOut(
      "reference-control.tsv",
      "control: ${states[0].name} with one pixel changed\tdiffer: 1 pixels\nstates ${states[0].name} and ${states[2].name}\tdiffer: ${differingPixels(shot.picture, other.picture)} pixels",
    )
  }

  private class Shot(val picture: Bitmap, val semantics: String)

  private fun render(state: NamedState): Shot {
    var shot: Shot? = null
    val inventory = InventoryState()
    state.reach(inventory)
    runAndroidComposeUiTest<ComponentActivity> {
      mainClock.autoAdvance = false
      val host = guestOnHost {
        CompositionLocalProvider(LocalHostFeatures provides CORPUS_HOST_FEATURES) {
          if (state.screen == "inventory") InventoryScreen(InventoryPresenter(inventory)) else ItemScreen(ItemPresenter(inventory))
        }
      }
      try {
        setContent {
          CorpusTheme {
            Box(Modifier.size(CORPUS_SLOT_WIDTH.dp, CORPUS_SLOT_HEIGHT.dp).testTag("slot")) {
              Box(Modifier.fillMaxSize().testTag(SemanticsOracle.CONTENT_TAG)) { host.root.Render(null) }
            }
          }
        }
        fun frame() {
          mainClock.advanceTimeByFrame()
          runOnUiThread { host.pump(mainClock.currentTime * 1_000_000) }
        }
        fun capture(): Pair<Bitmap, String> {
          waitForIdle()
          val bitmap = onNodeWithTag("slot").captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
          return bitmap to SemanticsOracle.describe(onNodeWithTag(SemanticsOracle.CONTENT_TAG, useUnmergedTree = true).fetchSemanticsNode())
        }
        repeat(CORPUS_SETTLE) { frame() }
        var last = capture()
        repeat(SETTLE_EXTRA) {
          frame()
          val next = capture()
          if (next.second == last.second && differingPixels(next.first, last.first) == 0) {
            shot = Shot(next.first, next.second)
            return@runAndroidComposeUiTest
          }
          last = next
        }
        // Never two equal frames in a row: something moves in this state, so there is no golden to take of it.
        error("${state.name}: the frame did not settle in $SETTLE_EXTRA frames (a running animation or a changing text), so it cannot be golden-tested")
      } finally {
        host.close()
      }
    }
    return shot!!
  }

  /**
   * Why [actual] does not match [golden], or null if it does. Exact, but for the emulator's rounding: the software renderer
   * (SwiftShader) rounds an anti-aliased edge by the CPU it runs on, and CI's runners differ (runs 50905922099 and 50907784569:
   * the same 3 pixels of the search field's corners, 1/255 off in red, every other pixel equal). So up to [ROUNDING_PIXELS]
   * pixels may be off by [ROUNDING_STEP] in a channel; any larger step in any pixel, or one pixel more, is a mismatch.
   */
  private fun mismatch(golden: Bitmap, actual: Bitmap): String? {
    if (golden.width != actual.width || golden.height != actual.height) return "the picture's size differs from the golden's"
    val pg = IntArray(golden.width * golden.height).also { golden.getPixels(it, 0, golden.width, 0, 0, golden.width, golden.height) }
    val pa = IntArray(actual.width * actual.height).also { actual.getPixels(it, 0, actual.width, 0, 0, actual.width, actual.height) }
    var differing = 0
    var largest = 0
    for (i in pg.indices) {
      if (pg[i] == pa[i]) continue
      differing++
      for (shift in intArrayOf(0, 8, 16, 24)) largest = maxOf(largest, abs(((pg[i] ushr shift) and 0xFF) - ((pa[i] ushr shift) and 0xFF)))
    }
    return if (largest <= ROUNDING_STEP && differing <= ROUNDING_PIXELS) null else "$differing pixels differ from the golden (by up to $largest of 255 in a channel)"
  }

  /** A copy whose first [pixels] pixels of the middle row are off by [step] in the green channel. */
  private fun Bitmap.nudged(pixels: Int, step: Int): Bitmap = copy(Bitmap.Config.ARGB_8888, true).also { copy ->
    for (x in 0 until pixels) {
      val pixel = copy.getPixel(x, height / 2)
      val green = (pixel ushr 8) and 0xFF
      copy.setPixel(x, height / 2, (pixel and 0xFFFF00FF.toInt()) or ((if (green >= step) green - step else green + step) shl 8))
    }
  }

  private fun differingPixels(a: Bitmap, b: Bitmap): Int {
    if (a.width != b.width || a.height != b.height) return -1
    val pa = IntArray(a.width * a.height).also { a.getPixels(it, 0, a.width, 0, 0, a.width, a.height) }
    val pb = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    var n = 0
    for (i in pa.indices) if (pa[i] != pb[i]) n++
    return n
  }

  private fun firstDifference(wanted: String, actual: String): String {
    val a = wanted.lines()
    val b = actual.lines()
    for (i in 0 until maxOf(a.size, b.size)) {
      if (a.getOrNull(i) != b.getOrNull(i)) return "line ${i + 1}: golden `${a.getOrNull(i)}`, actual `${b.getOrNull(i)}`"
    }
    return "(none)"
  }

  /** API level, ABI, window size and density: what a golden is only valid for (CI's emulator: api 35, x86_64, 720x1600, 320 dpi). */
  private fun deviceConfig(): String {
    val metrics = InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics
    return "api ${Build.VERSION.SDK_INT}, ${Build.SUPPORTED_ABIS.first()}, ${metrics.widthPixels}x${metrics.heightPixels} px, ${metrics.densityDpi} dpi"
  }

  /** Checked before any picture: another configuration is refused by name, not reported as pixel differences. */
  private fun checkConfiguration(actual: String) {
    val recorded = asset("config.txt")?.decodeToString()?.trim()
    check(recorded != null) { "no checked-in golden: config.txt is not in src/androidGolden/assets/reference-app (record with the workflow's reference_goldens=record)" }
    check(recorded == actual) { "the goldens were recorded for another device configuration ($recorded), this one is ($actual): no pictures were compared; run on the recorded configuration or re-record" }
  }

  /** A checked-in golden, from the test APK's assets; null if it is not there. */
  private fun asset(name: String): ByteArray? = try {
    InstrumentationRegistry.getInstrumentation().context.assets.open("reference-app/$name").use { it.readBytes() }
  } catch (_: java.io.FileNotFoundException) {
    null
  }

  private fun outDir(): File {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val given = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
    return File(if (given != null) File(given) else File(context.getExternalFilesDir(null) ?: context.filesDir, "golden"), "golden-reference-app").also { it.mkdirs() }
  }

  private fun writeOut(name: String, text: String) {
    File(outDir(), name).writeText(text)
  }

  private fun savePng(name: String, image: Bitmap) {
    File(outDir(), name).outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }

  private companion object {
    const val SETTLE_EXTRA = 20

    /** What two CI runners' rounding of an anti-aliased edge may differ by: this many of 255 in a channel, in at most this many pixels. */
    const val ROUNDING_STEP = 1
    const val ROUNDING_PIXELS = 16
  }
}
