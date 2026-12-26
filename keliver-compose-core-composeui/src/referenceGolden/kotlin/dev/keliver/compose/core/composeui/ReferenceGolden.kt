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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.LocalHostFeatures
import inventory.logic.InventoryPresenter
import inventory.logic.InventoryState
import inventory.logic.ItemPresenter
import inventory.screens.InventoryScreen
import inventory.screens.ItemScreen
import kotlin.math.abs

/*
 * MS4-33 slice 2: what the reference app's golden screens share on every platform (the Android emulator's
 * ReferenceAppGoldenAndroidTest and the iOS simulator's ReferenceAppGoldenIosTest compile this one file): the seven named
 * states and how each is reached, the settle rule, the comparison with its rounding allowance, the control and the
 * verdict text. A platform supplies only how to draw a state, read a picture and write a file.
 */

/** One named state of the reference app: [screen] is "inventory" or "item", [reach] does what EXPECTATIONS.md's step does. */
internal class ReferenceState(val name: String, val screen: String, val reach: (InventoryState) -> Unit)

internal val REFERENCE_STATES: List<ReferenceState> = listOf(
  ReferenceState("inventory-list", "inventory") { }, // E1
  ReferenceState("inventory-search", "inventory") { it.search("bean") }, // E2
  ReferenceState("inventory-empty", "inventory") { it.search("zzz") }, // E3
  ReferenceState("item-espresso", "item") { it.open("bean-dark") }, // E5
  ReferenceState("item-adjusted", "item") {
    // E6: three adds
    it.open("bean-dark")
    repeat(3) { _ -> it.adjust(+1) }
  },
  ReferenceState("item-low-stock", "item") { it.open("bean-light") }, // E10's start: 4 on hand, reorder at 5
  ReferenceState("item-floor", "item") {
    // E10: five removes from 4 stop at 0, four adjustments recorded
    it.open("bean-light")
    repeat(5) { _ -> it.adjust(-1) }
  },
)

/** The screen a state shows, as the app's presenters feed it (the app's own files, not a copy of their logic). */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun ReferenceScreen(state: ReferenceState, inventory: InventoryState) {
  CompositionLocalProvider(LocalHostFeatures provides CORPUS_HOST_FEATURES) {
    if (state.screen == "inventory") InventoryScreen(InventoryPresenter(inventory)) else ItemScreen(ItemPresenter(inventory))
  }
}

/** After the [CORPUS_SETTLE] frames, a state may take this many more to show two consecutive frames that agree. */
internal const val REFERENCE_SETTLE_EXTRA = 20

/**
 * What two runners' rounding of an anti-aliased edge may differ by: this many of 255 in a channel, in at most this many
 * pixels. The same on every platform (Android's is measured: runs 50905922099 and 50907784569, 3 pixels 1/255 off).
 */
internal const val ROUNDING_STEP = 1
internal const val ROUNDING_PIXELS = 16

/** How far a second kind of runner's golden of a state (`<state>.runner2.png`) may be from the first, in any channel of any pixel. */
internal const val RUNNER_STEP = 3

/** A picture as ARGB ints, row by row. */
internal class GoldenPicture(val width: Int, val height: Int, val pixels: IntArray) {
  init {
    require(pixels.size == width * height) { "a $width x $height picture has ${width * height} pixels, not ${pixels.size}" }
  }

  /** A copy whose first [count] pixels of the middle row are off by [step] in the green channel. */
  fun nudged(count: Int, step: Int): GoldenPicture {
    val copy = pixels.copyOf()
    for (x in 0 until count) {
      val i = (height / 2) * width + x
      val green = (copy[i] ushr 8) and 0xFF
      copy[i] = (copy[i] and 0xFFFF00FF.toInt()) or ((if (green >= step) green - step else green + step) shl 8)
    }
    return GoldenPicture(width, height, copy)
  }

  /** A copy whose middle pixel is turned to black (white if it was black): one pixel, as far from the original as can be. */
  fun withMiddlePixelChanged(): GoldenPicture {
    val copy = pixels.copyOf()
    val i = (height / 2) * width + width / 2
    copy[i] = if (copy[i] == 0xFF000000.toInt()) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()
    return GoldenPicture(width, height, copy)
  }
}

/** A state's picture and its unmerged semantics tree (SemanticsOracle's text). */
internal class ReferenceShot(val picture: GoldenPicture, val semantics: String)

/** How many pixels differ; -1 when the sizes do. */
internal fun pictureDifferences(a: GoldenPicture, b: GoldenPicture): Int {
  if (a.width != b.width || a.height != b.height) return -1
  var n = 0
  for (i in a.pixels.indices) if (a.pixels[i] != b.pixels[i]) n++
  return n
}

/**
 * Why [actual] does not match [golden], or null if it does. Exact, but for a runner's rounding: up to [ROUNDING_PIXELS]
 * pixels may be off by [ROUNDING_STEP] in a channel; any larger step in any pixel, or one pixel more, is a mismatch.
 */
internal fun referenceMismatch(golden: GoldenPicture, actual: GoldenPicture): String? {
  if (golden.width != actual.width || golden.height != actual.height) return "the picture's size differs from the golden's"
  val (differing, largest) = referenceDelta(golden, actual)
  return if (largest <= ROUNDING_STEP && differing <= ROUNDING_PIXELS) null else "$differing pixels differ from the golden (by up to $largest of 255 in a channel)"
}

/**
 * Of a state's [goldens] (the first, and one for each other kind of runner whose rounding was recorded) the one [actual]
 * matches; the first if it matches none, so that its differences are the ones reported.
 */
internal fun goldenFor(goldens: List<GoldenPicture>, actual: GoldenPicture): GoldenPicture? =
  goldens.firstOrNull { referenceMismatch(it, actual) == null } ?: goldens.firstOrNull()

/**
 * Why [second] is no other runner's rounding of [first], or null if it is: a picture left over from before a re-recording
 * would let the old screen pass.
 */
internal fun secondRunnerProblem(name: String, first: GoldenPicture, second: GoldenPicture): String? = when {
  first.width != second.width || first.height != second.height -> "$name: the second runner's golden has another size: delete it"
  referenceDelta(first, second).second > RUNNER_STEP -> "$name: the second runner's golden is another picture (more than $RUNNER_STEP of 255 off): delete it"
  else -> null
}

/** How many pixels differ and by how much in the worst channel (the sizes must agree). What a run reports even when it passes. */
internal fun referenceDelta(golden: GoldenPicture, actual: GoldenPicture): Pair<Int, Int> {
  var differing = 0
  var largest = 0
  for (i in golden.pixels.indices) {
    val g = golden.pixels[i]
    val a = actual.pixels[i]
    if (g == a) continue
    differing++
    for (shift in intArrayOf(0, 8, 16, 24)) largest = maxOf(largest, abs(((g ushr shift) and 0xFF) - ((a ushr shift) and 0xFF)))
  }
  return differing to largest
}

internal fun firstSemanticsDifference(wanted: String, actual: String): String {
  val a = wanted.lines()
  val b = actual.lines()
  for (i in 0 until maxOf(a.size, b.size)) {
    if (a.getOrNull(i) != b.getOrNull(i)) return "line ${i + 1}: golden `${a.getOrNull(i)}`, actual `${b.getOrNull(i)}`"
  }
  return "(none)"
}

/**
 * The settle rule: [frame] advances the platform's clock by one frame and pumps the guest, [capture] takes the picture and the
 * semantics. A state is taken only after [CORPUS_SETTLE] frames and then two consecutive captures that agree on every pixel and
 * on the semantics; one that never does (something moves, a text changes) fails, because there is no golden to take of it.
 */
internal fun settle(name: String, frame: () -> Unit, capture: () -> ReferenceShot): ReferenceShot {
  repeat(CORPUS_SETTLE) { frame() }
  var last = capture()
  repeat(REFERENCE_SETTLE_EXTRA) {
    frame()
    val next = capture()
    if (next.semantics == last.semantics && pictureDifferences(next.picture, last.picture) == 0) return next
    last = next
  }
  error("$name: the frame did not settle in $REFERENCE_SETTLE_EXTRA frames (a running animation or a changing text), so it cannot be golden-tested")
}

/** The verdicts of one state against its checked-in files: the problems, in the words the workflow's script greps. */
internal fun referenceProblems(name: String, golden: GoldenPicture?, wantedSemantics: String?, shot: ReferenceShot, note: String = ""): List<String> {
  val problems = mutableListOf<String>()
  if (golden == null) {
    problems += "$name: no checked-in golden"
  } else {
    // [note]: what differs about the run's environment besides what is refused on (a build, a device model), said with the pixels.
    referenceMismatch(golden, shot.picture)?.let { problems += "$name: $it$note" }
  }
  if (wantedSemantics == null) {
    problems += "$name: no checked-in semantics golden"
  } else if (wantedSemantics != shot.semantics) {
    problems += "$name: the semantics tree differs from the golden: ${firstSemanticsDifference(wantedSemantics, shot.semantics)}"
  }
  return problems
}

/**
 * The control: the comparison sees ONE pixel. [first] and [other] are two states' pictures; [golden] is the first one's
 * checked-in golden (null while recording). Returns the problems (empty: the control holds) and the control.tsv text.
 *  - a copy matches itself, a changed pixel is counted as exactly one, two different states differ;
 *  - against the golden: the real picture matches, the one-pixel change does not, and the allowance is exactly
 *    [ROUNDING_PIXELS] pixels off by [ROUNDING_STEP] (one step more in one pixel, or one more pixel, fails).
 */
internal fun referenceControl(firstName: String, first: GoldenPicture, otherName: String, other: GoldenPicture, golden: GoldenPicture?): Pair<List<String>, String> {
  val problems = mutableListOf<String>()
  val changed = first.withMiddlePixelChanged()
  if (pictureDifferences(first, GoldenPicture(first.width, first.height, first.pixels.copyOf())) != 0) problems += "a copy of the picture does not match itself"
  if (pictureDifferences(first, changed) != 1) problems += "one changed pixel is not counted as exactly one"
  val states = pictureDifferences(first, other)
  if (states <= 0) problems += "the two states $firstName and $otherName are not different pictures"
  if (golden != null) {
    if (referenceMismatch(golden, first) != null) problems += "the real picture does not match the golden"
    if (referenceMismatch(golden, changed) == null) problems += "the one-pixel change MATCHES the golden"
    if (referenceMismatch(golden, golden.nudged(ROUNDING_PIXELS, ROUNDING_STEP)) != null) problems += "a rounding step in $ROUNDING_PIXELS pixels is not allowed"
    if (referenceMismatch(golden, golden.nudged(1, ROUNDING_STEP + 1)) == null) problems += "one pixel off by one step more MATCHES"
    if (referenceMismatch(golden, golden.nudged(ROUNDING_PIXELS + 1, ROUNDING_STEP)) == null) problems += "one more pixel off by a rounding step MATCHES"
  }
  val tsv = "control: $firstName with one pixel changed\tdiffer: 1 pixels\nstates $firstName and $otherName\tdiffer: $states pixels"
  return problems to tsv
}
