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
import inventory.logic.InventoryState
import java.io.File
import org.junit.Assert.assertEquals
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
 * The state list, the settle rule, the comparison with its rounding allowance and the control are `ReferenceGolden.kt`
 * (`src/referenceGolden`), the same file the iOS simulator's ReferenceAppGoldenIosTest compiles.
 *
 * A golden is for ONE device configuration (`config.txt` beside them: API level, ABI, window pixels and density); the
 * configuration is checked FIRST and another one fails by name instead of comparing. To record or re-record (a
 * deliberate change of a screen, the theme, a renderer) run `corpus-golden.yml` with `reference_goldens=record` (CI's
 * emulator is the configuration the goldens are for), and copy the artifact's `reference-app/` over the assets folder.
 *
 * The emulator's software renderer rounds the edges of letters in one of two ways, most likely by the machine the job gets
 * (each repeats itself to the byte). Where that goes past the allowance, the second way's picture is checked in as
 * `<state>.runner2.png`, and a run must match one of the two (`matched.tsv` says which). Delete them when re-recording: one
 * that is another picture fails by name. docs/REFERENCE_APP.md, "Two machines", says how to make a new one.
 *
 * Held still: the clock is the test's (`mainClock.autoAdvance = false`, frames advanced by hand), so no cursor blinks
 * and no animation runs on its own; no touch is sent (no ripple, no focus: the search field is never focused);
 * the screens show no time, date or progress; and a state is captured only after two consecutive frames agree on
 * every pixel and on the semantics tree.
 *
 * NOT covered: the app's own `StyledText` component (a host widget of the app's group, absent from this module): the
 * stand-in draws core `Text` with its size and weight (`StyledTextStandIn.kt`).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class ReferenceAppGoldenAndroidTest {
  @Test fun theReferenceAppsNamedStatesMatchTheirGoldens() {
    val record = InstrumentationRegistry.getArguments().getString("recordGoldens") == "true"
    val config = deviceConfig()
    if (record) writeOut("config.txt", config) else checkConfiguration(config)
    val problems = mutableListOf<String>()
    val matches = mutableListOf<String>()
    for (state in REFERENCE_STATES) {
      val shot = render(state)
      if (record) {
        savePng("${state.name}.png", shot.picture)
        writeOut("${state.name}.semantics.txt", shot.semantics)
        continue
      }
      val goldens = goldens(state)
      if (goldens.size > 1) secondRunnerProblem(state.name, goldens[0], goldens[1])?.let { problems += it }
      val matched = when (goldens.indexOfFirst { referenceMismatch(it, shot.picture) == null }) {
        -1 -> "no golden"
        0 -> "the golden"
        else -> "runner2"
      }
      matches += "${state.name}\t$matched"
      val found = referenceProblems(state.name, goldenFor(goldens, shot.picture), asset("${state.name}.semantics.txt")?.decodeToString(), shot)
      if (found.isNotEmpty()) {
        problems += found
        savePng("${state.name}-actual.png", shot.picture)
        writeOut("${state.name}-actual.semantics.txt", shot.semantics)
      }
    }
    if (!record) writeOut("matched.tsv", matches.joinToString("\n"))
    assertEquals("the reference app's goldens", emptyList<String>(), problems)
  }

  /**
   * The control: the comparison sees ONE pixel. The first state's own golden with one pixel changed must fail the very check
   * the test above makes, also when that pixel is off by only [ROUNDING_STEP] + 1 in one channel, and so must more
   * than [ROUNDING_PIXELS] pixels off by a rounding step; two different states must differ (`referenceControl`).
   */
  @Test fun aOnePixelChangeToAGoldenFails() {
    val record = InstrumentationRegistry.getArguments().getString("recordGoldens") == "true"
    if (!record) checkConfiguration(deviceConfig())
    val first = REFERENCE_STATES[0]
    val other = REFERENCE_STATES[2]
    val picture = render(first).picture
    val golden = if (record) null else goldenFor(goldens(first), picture)
    check(record || golden != null) { "the first state's golden is checked in" }
    val (problems, tsv) = referenceControl(first.name, picture, other.name, render(other).picture, golden)
    assertEquals("the control", emptyList<String>(), problems)
    if (!record) writeOut("reference-control.tsv", tsv)
  }

  private fun render(state: ReferenceState): ReferenceShot {
    var shot: ReferenceShot? = null
    val inventory = InventoryState()
    state.reach(inventory)
    runAndroidComposeUiTest<ComponentActivity> {
      mainClock.autoAdvance = false
      val host = guestOnHost { ReferenceScreen(state, inventory) }
      try {
        setContent {
          CorpusTheme {
            Box(Modifier.size(CORPUS_SLOT_WIDTH.dp, CORPUS_SLOT_HEIGHT.dp).testTag("slot")) {
              Box(Modifier.fillMaxSize().testTag(SemanticsOracle.CONTENT_TAG)) { host.root.Render(null) }
            }
          }
        }
        shot = settle(
          state.name,
          frame = {
            mainClock.advanceTimeByFrame()
            runOnUiThread { host.pump(mainClock.currentTime * 1_000_000) }
          },
          capture = {
            waitForIdle()
            val bitmap = onNodeWithTag("slot").captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
            ReferenceShot(
              picture(bitmap),
              SemanticsOracle.describe(onNodeWithTag(SemanticsOracle.CONTENT_TAG, useUnmergedTree = true).fetchSemanticsNode()),
            )
          },
        )
      } finally {
        host.close()
      }
    }
    return shot!!
  }

  private fun picture(bitmap: Bitmap): GoldenPicture =
    GoldenPicture(bitmap.width, bitmap.height, IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) })

  private fun decode(png: ByteArray): GoldenPicture = picture(BitmapFactory.decodeByteArray(png, 0, png.size))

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

  /** The state's golden, and the second kind of runner's where its rounding goes past the allowance. */
  private fun goldens(state: ReferenceState): List<GoldenPicture> {
    val first = asset("${state.name}.png") ?: return emptyList()
    return listOfNotNull(first, asset("${state.name}.runner2.png")).map { decode(it) }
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

  private fun savePng(name: String, picture: GoldenPicture) {
    val bitmap = Bitmap.createBitmap(picture.pixels, picture.width, picture.height, Bitmap.Config.ARGB_8888)
    File(outDir(), name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
  }
}
