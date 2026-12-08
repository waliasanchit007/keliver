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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.PerFrameCurvePanel as GuestPerFrameCurvePanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameDragPanel as GuestPerFrameDragPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameOffsetPanel as GuestPerFrameOffsetPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameProgressPanel as GuestPerFrameProgressPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameDragPanel as NativePerFrameDragPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameOffsetPanel as NativePerFrameOffsetPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameProgressPanel as NativePerFrameProgressPanel
import dev.keliver.compose.perframe.PerFrameLambdaException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * MS4-51b's gate (docs/COMPOSE_GENERATOR_DESIGN.md §37): per-frame value lambdas, native Compose and the guest side by
 * side, frame by frame on the test's clock (stopped). The guest's lambda crossed once as its probed form; the host
 * evaluates it each frame against its own run of the animation. Every captured frame must be identical (the forms here
 * are bitwise, or rounded lines whose exact values never come within the tolerance of a half on these frames), nothing
 * may cross the bridge while the input moves, and a change of guest state the lambda reads crosses once.
 */
@OptIn(ExperimentalTestApi::class)
class PerFrameTest {
  private val guests = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    guests.forEach { it.close() }
    guests.clear()
  }

  private fun ComposeUiTest.pumpAt(host: GuestOnHost) = host.pump(mainClock.currentTime * 1_000_000)

  private fun ComposeUiTest.mount(host: GuestOnHost, native: @Composable () -> Unit) {
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { native() }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { host.root.Render(null) }
        }
      }
    }
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pumpAt(host)
    }
  }

  private fun ComposeUiTest.compare(label: String, frames: MutableList<Pair<String, Int>>) {
    val native = onNodeWithTag("native").captureToImage()
    val guest = onNodeWithTag("guest").captureToImage()
    frames += label to differingPixels(native, guest, "ms4-51b/$label-diff.png")
  }

  /** Every frame (16 ms) from the change to [untilMs], pumping the guest as the host's clock does, compared. */
  private fun ComposeUiTest.everyFrame(host: GuestOnHost, untilMs: Long, frames: MutableList<Pair<String, Int>>, prefix: String) {
    var at = 0L
    while (at < untilMs) {
      mainClock.advanceTimeByFrame()
      at += 16
      pumpAt(host)
      compare("$prefix-${at}ms", frames)
    }
  }

  private fun assertAllEqual(frames: List<Pair<String, Int>>) =
    assertEquals(frames.map { it.first to 0 }, frames, "pixels that differ between native Compose and the guest, by frame")

  @Test fun aProgressBarFollowsAnAnimatedValueFrameByFrameAndSendsNothingWhileItRuns() = runComposeUiTest {
    mainClock.autoAdvance = false
    val native = mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestPerFrameProgressPanel(guest.value) }.also(guests::add)
    mount(host) { NativePerFrameProgressPanel(native.value) }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("progress-start", frames)
    assertTrue(host.wire.any { "\"pass\":true" in it }, "the linear bar's form is a pass-through: ${host.wire}")
    assertTrue(host.wire.any { "\"lines\"" in it }, "the ring's form is a clamped line")
    native.value = true
    guest.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtStart = host.wire.size
    everyFrame(host, 480, frames, "progress")
    println("MS4-51b gate, progress: ${frames.size} frames compared, ${frames.count { it.second != 0 }} differ")
    assertAllEqual(frames)
    assertEquals(0, host.wire.size - wireAtStart, "change batches that crossed the bridge while the host animated")
  }

  @Test fun anOffsetFollowsAnAnimatedValueFrameByFrameAndSendsNothingWhileItRuns() = runComposeUiTest {
    mainClock.autoAdvance = false
    val native = mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestPerFrameOffsetPanel(guest.value) }.also(guests::add)
    mount(host) { NativePerFrameOffsetPanel(native.value) }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("offset-start", frames)
    assertTrue(host.wire.any { "\"ctor\":\"IntOffset\"" in it && "\"r\":true" in it }, "an IntOffset form with a rounded line")
    native.value = true
    guest.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtStart = host.wire.size
    everyFrame(host, 480, frames, "offset")
    // Back again, so both directions are compared.
    native.value = false
    guest.value = false
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireBack = host.wire.size
    everyFrame(host, 480, frames, "offset-back")
    println("MS4-51b gate, offset: ${frames.size} frames compared, ${frames.count { it.second != 0 }} differ")
    assertAllEqual(frames)
    assertEquals(1, wireBack - wireAtStart, "only the new target crossed (one batch), nothing while the host animated")
    assertEquals(0, host.wire.size - wireBack, "change batches that crossed the bridge while the host animated back")
  }

  @Test fun anOffsetThatReadsGuestStateFollowsItsChangeFromTheNextFrame() = runComposeUiTest {
    mainClock.autoAdvance = false
    val native = mutableStateOf(false)
    val guest = mutableStateOf(false)
    val nativeDrag = mutableStateOf(40f)
    val guestDrag = mutableStateOf(40f)
    val host = guestOnHost { GuestPerFrameDragPanel(guest.value, guestDrag) }.also(guests::add)
    mount(host) { NativePerFrameDragPanel(native.value, nativeDrag) }
    val frames = mutableListOf<Pair<String, Int>>()
    native.value = true
    guest.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtStart = host.wire.size
    everyFrame(host, 160, frames, "drag40")
    assertEquals(0, host.wire.size - wireAtStart, "nothing crossed while the host animated")
    // The guest state the lambda reads changes mid-animation: the guest re-probes once, and the host takes the new
    // form from the next frame, as native Compose re-places the box at its next frame.
    for ((step, d) in listOf(100f, 7.5f, 160f).withIndex()) {
      nativeDrag.value = d
      guestDrag.value = d
      Snapshot.sendApplyNotifications()
      val before = host.wire.size
      pumpAt(host)
      assertEquals(1, host.wire.size - before, "a change of the guest state crossed as one batch (step $step)")
      val after = host.wire.size
      everyFrame(host, 96, frames, "drag$d")
      assertEquals(0, host.wire.size - after, "nothing crossed while the host animated (step $step)")
    }
    everyFrame(host, 240, frames, "drag-end")
    println("MS4-51b gate, offset reading guest state: ${frames.size} frames compared, ${frames.count { it.second != 0 }} differ")
    assertAllEqual(frames)
  }

  @Test fun aLambdaTheHostCannotEvaluateFailsAtItsFirstCompositionWithItsMessage() {
    val e = assertFailsWith<PerFrameLambdaException> { guestOnHost { GuestPerFrameCurvePanel() }.also(guests::add) }
    assertTrue(
      e.message!!.startsWith("Keliver: `LinearProgressIndicator(progress = { … })` reads the animated value 'fill' (animateFloatAsState), but its result is not a form"),
      e.message,
    )
  }
}
