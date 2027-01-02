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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.composeui.movingdrawings.guest.DraggedPanel as GuestDragged
import dev.keliver.compose.core.composeui.movingdrawings.guest.MovingDrawingPanel as GuestPanel
import dev.keliver.compose.core.composeui.movingdrawings.guest.TwoWaysPanel as GuestTwoWays
import dev.keliver.compose.core.composeui.movingdrawings.guest.WaveformPanel as GuestWaveform
import dev.keliver.compose.core.composeui.movingdrawings.native.DraggedPanel as NativeDragged
import dev.keliver.compose.core.composeui.movingdrawings.native.MovingDrawingPanel as NativePanel
import dev.keliver.compose.core.composeui.movingdrawings.native.TwoWaysPanel as NativeTwoWays
import dev.keliver.compose.core.composeui.movingdrawings.native.WaveformPanel as NativeWaveform
import dev.keliver.compose.perframe.DrawingBudget
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * docs/MOVING_DRAWINGS.md: a recorded drawing that reads an animated value, native Compose and the guest frame by frame on the test's
 * (stopped) clock. Every frame must look the same, and nothing may cross the bridge while the value moves.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)
class MovingDrawingGateTest {
  private val guests = mutableListOf<GuestOnHost>()
  private val reports = mutableListOf<String>()
  private val guestSink = AnimationMismatches.sink
  private val sink = GeneratedMismatches.sink

  @BeforeTest fun listen() {
    AnimationMismatches.reset()
    GeneratedMismatches.reset()
    // Once the host has composed it says the guest's reports itself (Animation.kt): a test that listens to the guest alone hears nothing.
    // The panel has more animated values than an opening screen should: that report is not about drawings.
    GeneratedMismatches.sink = { if ("were first composed in one composition pass" !in it) reports += it }
    AnimationMismatches.sink = { GeneratedMismatches.report(it) }
    // Frame by frame with native: the drawing must know how it follows in the frame of the change. The shipped budget has its own test.
    DrawingBudget.perFrame = Int.MAX_VALUE
  }

  @AfterTest fun close() {
    DrawingBudget.perFrame = DrawingBudget.PER_FRAME
    guests.forEach { it.close() }
    guests.clear()
    AnimationMismatches.sink = guestSink
    GeneratedMismatches.sink = sink
    AnimationMismatches.reset()
    GeneratedMismatches.reset()
  }

  private val follows = setOf(KeliverHostFeatures.RECORDED_DRAW_1, KeliverHostFeatures.RECORDED_DRAW_2, KeliverHostFeatures.ANIMATION_AUDIT_1)

  private fun ComposeUiTest.pumpAt(host: GuestOnHost) = host.pump(mainClock.currentTime * 1_000_000)

  private fun ComposeUiTest.slot(content: @Composable () -> Unit) = setContent {
    MaterialTheme(colorScheme = lightColorScheme()) {
      Box(Modifier.size(200.dp, 240.dp).testTag("slot")) { content() }
    }
  }

  private fun ComposeUiTest.shot() = onNodeWithTag("slot").captureToImage()

  /** The first frame at rest, then one for each frame after each of [changes] (the new state, and for how many frames). */
  private fun nativeFrames(changes: List<Pair<Boolean, Int>>): List<ImageBitmap> {
    val shots = mutableListOf<ImageBitmap>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val moved = mutableStateOf(false)
      slot { NativePanel(moved.value) }
      repeat(START) { mainClock.advanceTimeByFrame() }
      shots += shot()
      for ((to, frames) in changes) {
        moved.value = to
        Snapshot.sendApplyNotifications()
        repeat(frames) {
          mainClock.advanceTimeByFrame()
          shots += shot()
        }
      }
    }
    return shots
  }

  /** As [nativeFrames], and in which frames after a change batches crossed. */
  private fun guestFrames(changes: List<Pair<Boolean, Int>>, features: Set<String>): Pair<List<ImageBitmap>, List<Int>> {
    val shots = mutableListOf<ImageBitmap>()
    val crossed = mutableListOf<Int>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val moved = mutableStateOf(false)
      val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { GuestPanel(moved.value) } }.also(guests::add)
      slot { host.root.Render(null) }
      repeat(START) {
        mainClock.advanceTimeByFrame()
        pumpAt(host)
      }
      shots += shot()
      for ((to, frames) in changes) {
        moved.value = to
        Snapshot.sendApplyNotifications()
        pumpAt(host)
        repeat(frames) { i ->
          val before = host.wire.size
          mainClock.advanceTimeByFrame()
          pumpAt(host)
          shots += shot()
          if (host.wire.size > before) crossed += i
        }
      }
      host.close()
      waitForIdle()
    }
    return shots to crossed
  }

  /** The largest difference of any channel, of 255: an edge's shade may be off by a rounding, a moved edge is off by far more. */
  private fun difference(a: ImageBitmap, b: ImageBitmap): Int {
    val pa = a.toPixelMap()
    val pb = b.toPixelMap()
    var most = 0f
    for (y in 0 until a.height) {
      for (x in 0 until a.width) {
        val p = pa[x, y]
        val q = pb[x, y]
        if (p != q) most = maxOf(most, abs(p.red - q.red), abs(p.green - q.green), maxOf(abs(p.blue - q.blue), abs(p.alpha - q.alpha)))
      }
    }
    return (most * 255).roundToInt()
  }

  /**
   * [ways]: the frames after each change. How a drawing follows is worked out after the change, in the guest's next frames, so a way may
   * begin up to [MOST_LATE] frames after native's. It shows the last frame before until then, and is as late for all of the way. Frames
   * in [resized] are not compared: the new size is on its way to the guest. Returns how late each way was.
   */
  private fun compare(
    name: String,
    native: List<ImageBitmap>,
    guest: List<ImageBitmap>,
    ways: List<IntRange> = listOf(native.indices),
    resized: List<IntRange> = emptyList(),
  ): List<Int> {
    assertEquals(native.size, guest.size)
    fun off(way: IntRange, late: Int) = way.mapNotNull { i ->
      if (resized.any { i in it.first..it.last + late }) return@mapNotNull null
      (i to difference(native[max(i - late, way.first - 1).coerceAtLeast(0)], guest[i])).takeIf { it.second > ROUNDING }
    }
    val lates = ways.map { way -> (0..MOST_LATE).firstOrNull { off(way, it).isEmpty() } }
    val off = ways.filterIndexed { k, _ -> lates[k] == null }.flatMap { off(it, 0) }
    println("Moving drawings, $name: ${native.size} frames compared, ${off.size} differ, each way sets off so many frames late: $lates")
    off.firstOrNull()?.let { (i, _) ->
      saveImage("moving-drawings/$name-$i-native.png", native[i])
      saveImage("moving-drawings/$name-$i-guest.png", guest[i])
    }
    assertEquals(emptyList(), off, "frames of $name that differ, with their largest difference of 255")
    return lates.filterNotNull()
  }

  /** The frames after the first, one range for each change. */
  private fun ways(changes: List<Pair<Boolean, Int>>): List<IntRange> {
    var next = 1
    return changes.map { (_, frames) -> (next until next + frames).also { next += frames } }
  }

  @Test fun drawingsFollowTheirAnimationsFrameByFrameAndSendNothingWhileTheyRun() {
    val changes = listOf(true to 34, false to 34)
    val native = nativeFrames(changes)
    val (guest, crossed) = guestFrames(changes, follows)
    assertTrue(difference(native[0], native[12]) > 100 && difference(native[12], native[34]) > 100, "native's panel moves")
    assertEquals(0, compare("there-and-back", native, guest, ways(changes))[1], "back it knows already how it follows")
    assertTrue(crossed.all { it <= MOST_LATE }, "change batches crossed the bridge while the host animated, in these frames: $crossed")
    assertEquals(emptyList(), reports.toList(), "nothing to report")
  }

  @Test fun aTargetThatChangesOnTheWayGoesOnFromWhereTheDrawingIs() {
    // The way back is as long as a whole one: a tween's duration does not depend on the distance.
    val changes = listOf(true to 34, false to 9, true to 34)
    val (guest, crossed) = guestFrames(changes, follows)
    assertEquals(listOf(0, 0), compare("interrupted", nativeFrames(changes), guest, ways(changes)).drop(1))
    assertTrue(crossed.all { it <= MOST_LATE }, "$crossed")
  }

  /** What a 0.5.0 host does, and why the feature is asked for: the first frame after the change is the last one already. */
  @Test fun aHostThatDoesNotFollowDrawsTheTargetAtOnce() {
    val (guest, _) = guestFrames(listOf(true to 34), follows - KeliverHostFeatures.RECORDED_DRAW_2)
    assertEquals(0, difference(guest[2], guest[34]))
    compare("at-rest", nativeFrames(listOf(true to 34)).slice(listOf(0, 34)), guest.slice(listOf(0, 34)))
    assertTrue(reports.isNotEmpty() && reports.all { "jumps to the target" in it }, "$reports")
  }

  @Test fun anInfiniteAnimationMovesADrawingAndSendsNothing() {
    val native = mutableListOf<ImageBitmap>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      slot { NativeWaveform() }
      repeat(FRAMES_OF_A_WAVE) {
        mainClock.advanceTimeByFrame()
        native += shot()
      }
    }
    val guest = mutableListOf<ImageBitmap>()
    var crossed = -1
    runComposeUiTest {
      mainClock.autoAdvance = false
      val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides follows) { GuestWaveform() } }.also(guests::add)
      slot { host.root.Render(null) }
      repeat(START) {
        mainClock.advanceTimeByFrame()
        pumpAt(host)
      }
      val before = host.wire.size
      repeat(10) {
        mainClock.advanceTimeByFrame()
        pumpAt(host)
        guest += shot()
      }
      crossed = host.wire.size - before
      host.close()
      waitForIdle()
    }
    assertEquals(0, crossed)
    // The guest's animation starts some frames later than native's (the size comes back first), and then keeps its pace.
    val later = (0..START + 2).firstOrNull { d -> guest.indices.all { difference(native[it + START - d + 2], guest[it]) <= ROUNDING } }
    assertEquals(LATER, later, "ten frames of the guest are ten frames of native's in order, this many frames later")
    assertTrue(difference(guest[0], guest[5]) > 100, "it moves")
    assertEquals(emptyList(), reports.toList())
  }

  /**
   * The budget an app has: nothing on the page waits, so a drawing sets off some frames after its target changed. It shows its last
   * recording until then, ends where native does, and sends nothing more once it is on its way.
   */
  @Test fun withTheShippedBudgetADrawingSetsOffLaterAndEndsWhereNativeDoes() {
    DrawingBudget.perFrame = DrawingBudget.PER_FRAME
    val native = nativeFrames(listOf(true to 34))
    val guest = mutableListOf<ImageBitmap>()
    val crossedAt = mutableListOf<Int>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val moved = mutableStateOf(false)
      val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides follows) { GuestPanel(moved.value) } }.also(guests::add)
      slot { host.root.Render(null) }
      repeat(START) {
        mainClock.advanceTimeByFrame()
        pumpAt(host)
      }
      moved.value = true
      Snapshot.sendApplyNotifications()
      pumpAt(host)
      repeat(100) { i ->
        val before = host.wire.size
        mainClock.advanceTimeByFrame()
        pumpAt(host)
        if (host.wire.size > before) crossedAt += i
        guest += shot()
      }
      host.close()
      waitForIdle()
    }
    val late = reports.count { "was not known within" in it }
    println("Moving drawings, the shipped budget: of eight drawings of one page $late jump, recordings crossed at frames $crossedAt")
    assertTrue(crossedAt.isNotEmpty() && crossedAt.last() <= 12, "recordings crossed at frames $crossedAt")
    assertTrue(difference(native[0], guest[0]) <= ROUNDING, "the last recording stays on screen")
    assertTrue(difference(native.last(), guest.last()) <= ROUNDING, "it ends where native does")
    // Eight drawings that change together are more than the first ten frames hold; the ones that jump say so.
    assertTrue(late == reports.size && late in 1..6, "$reports")
  }

  /** What [native] and [guest] show after each step of [drive], which advances the clock with `frame` and captures with `shot`. */
  private fun both(native: @Composable () -> Unit, guest: @Composable () -> Unit, drive: ComposeUiTest.(frame: () -> Unit, shot: () -> Unit) -> Unit): Pair<List<ImageBitmap>, List<ImageBitmap>> {
    fun session(onGuest: Boolean): List<ImageBitmap> {
      val shots = mutableListOf<ImageBitmap>()
      runComposeUiTest {
        mainClock.autoAdvance = false
        val host = if (onGuest) guestOnHost { CompositionLocalProvider(LocalHostFeatures provides follows) { guest() } }.also(guests::add) else null
        slot { if (host != null) host.root.Render(null) else native() }
        val frame = {
          mainClock.advanceTimeByFrame()
          if (host != null) pumpAt(host)
        }
        repeat(START) { frame() }
        drive(frame) { shots += shot() }
        host?.close()
        waitForIdle()
      }
      return shots
    }
    return session(false) to session(true)
  }

  /** There a tween, back a bouncy spring under a `coerceAtLeast`; and on the second way there the drawing gets another size. */
  @Test fun aTransitionWithTwoSpecsAndANewSizeOnTheWay() {
    val moved = mutableStateOf(false)
    val wide = mutableStateOf(false)
    val (native, guest) = both({ NativeTwoWays(moved.value, wide.value) }, { GuestTwoWays(moved.value, wide.value) }) { frame, shot ->
      shot()
      for (to in listOf(true, false, true)) {
        // The guest composes the change before the host's next frame, where native composes it in that frame.
        moved.value = to
        Snapshot.sendApplyNotifications()
        guests.lastOrNull()?.pump(mainClock.currentTime * 1_000_000)
        repeat(if (to) 8 else 60) {
          frame()
          shot()
        }
        if (to) {
          wide.value = !wide.value
          Snapshot.sendApplyNotifications()
          // The new size goes to the guest and its recording comes back: until then the drawing is the one for the old size.
          repeat(24) {
            frame()
            shot()
          }
        }
      }
      // For the other session, which starts at rest too.
      moved.value = false
      wide.value = false
    }
    assertTrue(difference(native[0], native[8]) > 100, "it moves")
    compare("two-ways", native, guest, ways = listOf(1..32, 33..92, 93..124), resized = listOf(9..12, 101..104))
    assertEquals(emptyList(), reports.toList())
  }

  @Test fun aDrawingThatReadsAGestureFollowsTheFinger() {
    var crossed = 0
    val (native, guest) = both({ NativeDragged() }, { GuestDragged() }) { frame, shot ->
      onNodeWithTag("slot").performTouchInput { down(Offset(20f, 24f)) }
      val before = guests.lastOrNull()?.wire?.size ?: 0
      repeat(12) {
        onNodeWithTag("slot").performTouchInput { moveBy(Offset(12f, 0f)) }
        frame()
        shot()
      }
      onNodeWithTag("slot").performTouchInput { up() }
      repeat(30) {
        frame()
        shot()
      }
      crossed = (guests.lastOrNull()?.wire?.size ?: 0) - before
    }
    assertTrue(difference(native[0], native[11]) > 100, "it moves")
    compare("dragged", native, guest)
    assertEquals(0, crossed, "change batches that crossed while the finger moved and the state settled")
    assertEquals(emptyList(), reports.toList())
  }

  private companion object {
    const val START = 4
    const val FRAMES_OF_A_WAVE = 24
    const val LATER = 2
    const val MOST_LATE = 2
    const val ROUNDING = 3
  }
}
