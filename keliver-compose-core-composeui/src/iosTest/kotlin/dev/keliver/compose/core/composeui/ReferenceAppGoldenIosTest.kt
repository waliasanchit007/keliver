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
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import inventory.logic.InventoryState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import okio.FileSystem
import okio.Path.Companion.toPath
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import platform.Foundation.NSProcessInfo
import platform.posix.getenv

/**
 * MS4-33 slice 2, the iOS simulator twin of ReferenceAppGoldenAndroidTest: the reference app's seven named states, the app's
 * own screens and presenters (compiled from `reference/inventory`, not copied by hand), drawn through the guest and the real
 * protocol into the generated host renderers on the simulator, and compared with the pictures and semantics checked in under
 * `src/iosGolden/reference-app/`. The state list, the settle rule, the comparison (with its rounding allowance) and the
 * control are `ReferenceGolden.kt`, the file the Android test compiles too.
 *
 * Behind two switches, so no ordinary run pays for it: the corpus switch ([corpusEnabled], KELIVER_IOS_CORPUS=1) and a
 * mode, `KELIVER_IOS_REFERENCE_GOLDENS=compare` or `record` (set by `scripts/reference-golden-ios.sh`). Record writes
 * `reference-app/` (laid out as the golden folder) to the artifact directory; compare reads the golden folder, which the
 * build declares as an input of the test task.
 *
 * A golden is for ONE simulator configuration (`config.txt`: iOS version major.minor, slot size, density, renderer; the
 * runtime build and device model are information, named when pixels differ): it is checked FIRST, and another one fails by
 * name before any picture is compared.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalForeignApi::class)
class ReferenceAppGoldenIosTest {
  @Test fun theReferenceAppsNamedStatesMatchTheirGoldens() {
    val mode = mode() ?: return println("reference app goldens: skipped (the corpus switch and KELIVER_IOS_REFERENCE_GOLDENS=compare|record are both needed)")
    val record = mode == "record"
    val config = simulatorConfig()
    val note = if (record) "" else checkConfiguration(config)
    if (record) writeArtifact("reference-app/config.txt", config.encodeToByteArray())
    val problems = mutableListOf<String>()
    val exactness = mutableListOf<String>()
    for (state in REFERENCE_STATES) {
      val shot = render(state)
      if (record) {
        writePicture("reference-app/${state.name}.png", shot.picture)
        writeArtifact("reference-app/${state.name}.semantics.txt", shot.semantics.encodeToByteArray())
        continue
      }
      val golden = golden("${state.name}.png")?.let { decode(it) }
      // How close the run is, also when it passes: the pixels off and the largest step (the allowance is ROUNDING_PIXELS pixels, ROUNDING_STEP).
      if (golden != null && golden.width == shot.picture.width && golden.height == shot.picture.height) {
        val (pixels, step) = referenceDelta(golden, shot.picture)
        exactness += "${state.name}\t$pixels pixels differ, largest step $step"
      }
      val found = referenceProblems(state.name, golden, golden("${state.name}.semantics.txt")?.decodeToString(), shot, note)
      if (found.isNotEmpty()) {
        problems += found
        writePicture("reference-app-compare/${state.name}-actual.png", shot.picture)
        writeArtifact("reference-app-compare/${state.name}-actual.semantics.txt", shot.semantics.encodeToByteArray())
      }
    }
    // (not while recording, nor when no golden was found: writeArtifact cannot write an empty file, and the verdict below is what to read then)
    if (exactness.isNotEmpty()) writeArtifact("reference-app-compare/exactness.tsv", exactness.joinToString("\n").encodeToByteArray())
    assertEquals(emptyList(), problems, "the reference app's goldens")
  }

  /** The control (`referenceControl`): the comparison sees one pixel, and exactly the rounding allowance. */
  @Test fun aOnePixelChangeToAGoldenFails() {
    val mode = mode() ?: return
    val record = mode == "record"
    if (!record) checkConfiguration(simulatorConfig())
    val first = REFERENCE_STATES[0]
    val other = REFERENCE_STATES[2]
    val golden = if (record) null else golden("${first.name}.png")?.let { decode(it) }
    check(record || golden != null) { "the first state's golden is checked in: no checked-in golden" }
    val (problems, tsv) = referenceControl(first.name, render(first).picture, other.name, render(other).picture, golden)
    assertEquals(emptyList(), problems, "the control")
    if (!record) writeArtifact("reference-app-compare/reference-control.tsv", tsv.encodeToByteArray())
  }

  private fun render(state: ReferenceState): ReferenceShot {
    var shot: ReferenceShot? = null
    val inventory = InventoryState()
    state.reach(inventory)
    // The window is the slot, 360 x 640 at density 1: the whole scene is the picture, as CorpusTest's.
    runSkikoComposeUiTest(size = Size(CORPUS_SLOT_WIDTH.toFloat(), CORPUS_SLOT_HEIGHT.toFloat()), density = Density(1f)) {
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
            host.pump(mainClock.currentTime * 1_000_000)
          },
          capture = {
            val image = captureToImage()
            ReferenceShot(
              GoldenPicture(image.width, image.height, image.toPixelMap().buffer.copyOf()),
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

  /** "compare" or "record" when both switches are on; null otherwise (the test does nothing). */
  private fun mode(): String? {
    if (!corpusEnabled()) return null
    val mode = getenv("GATE_IOS_REFERENCE")?.toKString()?.takeIf { it.isNotEmpty() } ?: return null
    check(mode == "compare" || mode == "record") { "KELIVER_IOS_REFERENCE_GOLDENS must be compare or record, not '$mode'" }
    return mode
  }

  /**
   * What a golden is only valid for, one line each: the iOS version (major.minor: the OS's fonts lay out the text), the slot and
   * density the harness draws at, and the renderer (Skiko's own software raster on the simulator's CPU: no GPU, so the device
   * model does not change a pixel). A last `info:` line (the runtime's full version and build, the device model, the OS string)
   * is only information: it is NOT refused on, because a runtime's build changes with the runner image while the pixels do not;
   * it is named in the message when pixels differ.
   */
  private fun simulatorConfig(): String {
    fun env(name: String) = getenv(name)?.toKString() ?: "unknown"
    val full = env("SIMULATOR_RUNTIME_VERSION")
    return "ios ${full.split('.').take(2).joinToString(".")}\n" +
      "slot ${CORPUS_SLOT_WIDTH}x$CORPUS_SLOT_HEIGHT dp at density 1\n" +
      "renderer skiko software raster\n" +
      "info: runtime $full (${env("SIMULATOR_RUNTIME_BUILD_VERSION")}), ${env("SIMULATOR_MODEL_IDENTIFIER")}, ${NSProcessInfo.processInfo.operatingSystemVersionString}"
  }

  private fun required(config: String): String = config.lines().filterNot { it.startsWith("info:") }.joinToString("; ") { it.trim() }

  private fun info(config: String): String = config.lines().firstOrNull { it.startsWith("info:") }?.removePrefix("info:")?.trim() ?: "none recorded"

  /**
   * Checked before any picture: another iOS version, slot, density or renderer is refused by name, not reported as pixel
   * differences. Returns the note to add to a pixel mismatch: where the recorded build and model differ from this run's.
   */
  private fun checkConfiguration(actual: String): String {
    val recorded = golden("config.txt")?.decodeToString()?.trim()
    check(recorded != null) { "no checked-in golden: config.txt is not in the golden folder (record with scripts/reference-golden-ios.sh <evidence> record)" }
    check(required(recorded) == required(actual)) {
      "the goldens were recorded for another simulator configuration (${required(recorded)}), this one is (${required(actual)}): " +
        "no pictures were compared; run on the recorded configuration or re-record"
    }
    return if (info(recorded) == info(actual)) "" else " [recorded on: ${info(recorded)}; this run: ${info(actual)}]"
  }

  /** A checked-in golden (the build passes the folder: `GATE_IOS_REFERENCE_DIR`); null if it is not there. */
  private fun golden(name: String): ByteArray? {
    val dir = getenv("GATE_IOS_REFERENCE_DIR")?.toKString() ?: error("GATE_IOS_REFERENCE_DIR is not set: the build passes the golden folder")
    val path = "$dir/$name".toPath()
    return if (FileSystem.SYSTEM.exists(path)) FileSystem.SYSTEM.read(path) { readByteArray() } else null
  }

  private fun writePicture(path: String, picture: GoldenPicture) = writePng(path, picture.width, picture.height, picture.pixels)

  /** A PNG as ARGB pixels (the goldens are opaque: no premultiplication to undo). */
  private fun decode(png: ByteArray): GoldenPicture {
    val image = Image.makeFromEncoded(png)
    val bitmap = Bitmap.makeFromImage(image)
    val raw = checkNotNull(bitmap.readPixels(ImageInfo(image.width, image.height, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), image.width * 4)) { "could not read a golden's pixels" }
    val pixels = IntArray(image.width * image.height) { i ->
      (raw[i * 4 + 3].toInt() and 0xFF shl 24) or (raw[i * 4 + 2].toInt() and 0xFF shl 16) or (raw[i * 4 + 1].toInt() and 0xFF shl 8) or (raw[i * 4].toInt() and 0xFF)
    }
    return GoldenPicture(image.width, image.height, pixels)
  }
}
