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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.composeui.movingdrawings.guest.MovingDrawingPanel as GuestPanel
import dev.keliver.compose.core.composeui.movingdrawings.guest.WaveformPanel as GuestWaveform
import dev.keliver.compose.core.composeui.movingdrawings.native.MovingDrawingPanel as NativePanel
import dev.keliver.compose.core.composeui.movingdrawings.native.WaveformPanel as NativeWaveform
import kotlin.math.abs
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
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class MovingDrawingGateTest {
  private val guests = mutableListOf<GuestOnHost>()
  private val reports = mutableListOf<String>()
  private val sink = AnimationMismatches.sink

  @BeforeTest fun listen() {
    AnimationMismatches.reset()
    // The panel has more animated values than an opening screen should: that report is not about drawings.
    AnimationMismatches.sink = { if ("were first composed in one composition pass" !in it) reports += it }
  }

  @AfterTest fun close() {
    guests.forEach { it.close() }
    guests.clear()
    AnimationMismatches.sink = sink
    AnimationMismatches.reset()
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

  /** As [nativeFrames], and the change batches that crossed while the values moved. */
  private fun guestFrames(changes: List<Pair<Boolean, Int>>, features: Set<String>): Pair<List<ImageBitmap>, Int> {
    val shots = mutableListOf<ImageBitmap>()
    var crossed = 0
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
        val before = host.wire.size
        repeat(frames) {
          mainClock.advanceTimeByFrame()
          pumpAt(host)
          shots += shot()
        }
        crossed += host.wire.size - before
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

  private fun compare(name: String, native: List<ImageBitmap>, guest: List<ImageBitmap>) {
    assertEquals(native.size, guest.size)
    val off = native.indices.map { it to difference(native[it], guest[it]) }.filter { it.second > ROUNDING }
    println("Moving drawings, $name: ${native.size} frames compared, ${off.size} differ")
    off.firstOrNull()?.let { (i, _) ->
      saveImage("moving-drawings/$name-$i-native.png", native[i])
      saveImage("moving-drawings/$name-$i-guest.png", guest[i])
    }
    assertEquals(emptyList(), off, "frames of $name that differ, with their largest difference of 255")
  }

  @Test fun drawingsFollowTheirAnimationsFrameByFrameAndSendNothingWhileTheyRun() {
    val changes = listOf(true to 34, false to 34)
    val native = nativeFrames(changes)
    val (guest, crossed) = guestFrames(changes, follows)
    assertTrue(difference(native[0], native[12]) > 100 && difference(native[12], native[34]) > 100, "native's panel moves")
    compare("there-and-back", native, guest)
    assertEquals(0, crossed, "change batches that crossed the bridge while the host animated")
    assertEquals(emptyList(), reports.toList(), "nothing to report")
  }

  @Test fun aTargetThatChangesOnTheWayGoesOnFromWhereTheDrawingIs() {
    // The way back is as long as a whole one: a tween's duration does not depend on the distance.
    val changes = listOf(true to 34, false to 9, true to 34)
    val (guest, crossed) = guestFrames(changes, follows)
    compare("interrupted", nativeFrames(changes), guest)
    assertEquals(0, crossed)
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
    assertTrue(later != null, "ten frames of the guest are ten frames of native's in order")
    assertTrue(difference(guest[0], guest[5]) > 100, "it moves")
    assertEquals(emptyList(), reports.toList())
  }

  private companion object {
    const val START = 4
    const val FRAMES_OF_A_WAVE = 24
    const val ROUNDING = 3
  }
}
