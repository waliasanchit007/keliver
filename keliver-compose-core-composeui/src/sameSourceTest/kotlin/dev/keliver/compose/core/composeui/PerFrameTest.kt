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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
import dev.keliver.compose.core.composeui.perframe.guest.PerFrameRemoteOnlyPanel as GuestPerFrameRemoteOnlyPanel
import dev.keliver.compose.core.composeui.perframe.guest.PerFrameUnobservableOffsetPanel as GuestPerFrameUnobservableOffsetPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameCurvePanel as GuestPerFrameCurvePanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameDragPanel as GuestPerFrameDragPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameOffsetPanel as GuestPerFrameOffsetPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameProgressPanel as GuestPerFrameProgressPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameDragPanel as NativePerFrameDragPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameOffsetPanel as NativePerFrameOffsetPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameProgressPanel as NativePerFrameProgressPanel
import dev.keliver.compose.perframe.PerFrameLambdaException
import dev.keliver.compose.wire.KeliverGeneratedApi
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
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)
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

  /** The frames the progress gate captures: 3 at rest, the start, then 30 frames (16 ms each) after the target changes. */
  private val progressFrames = 30

  private fun ComposeUiTest.slot(content: @Composable () -> Unit) = setContent {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
      Box(Modifier.size(200.dp, 240.dp).testTag("slot")) { content() }
    }
  }

  /**
   * The progress gate, native Compose and the guest each in its OWN session, at the window's origin, with the same frame
   * steps. Side by side in one window (native at x 0, the guest at x 200) 2 of 31 frames differed at the ring's track
   * edges, on the JVM and the iOS simulator alike: Skia shades an arc's edge pixels by where in the window it is drawn
   * (`nativeArcsTwoHundredPixelsApartDifferOnTheirOwn` below; SameSourceTest.samePixels draws its shadows in one place for
   * the same reason). The values are pinned separately: the exact forms crossed.
   */
  @Test fun aProgressBarFollowsAnAnimatedValueFrameByFrameAndSendsNothingWhileItRuns() {
    val nativeShots = mutableListOf<ImageBitmap>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val done = mutableStateOf(false)
      slot { NativePerFrameProgressPanel(done.value) }
      repeat(3) { mainClock.advanceTimeByFrame() }
      nativeShots += onNodeWithTag("slot").captureToImage()
      done.value = true
      Snapshot.sendApplyNotifications()
      repeat(progressFrames) {
        mainClock.advanceTimeByFrame()
        nativeShots += onNodeWithTag("slot").captureToImage()
      }
    }
    val guestShots = mutableListOf<ImageBitmap>()
    var batchesWhileAnimating = -1
    var wire = emptyList<String>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val done = mutableStateOf(false)
      val host = guestOnHost { GuestPerFrameProgressPanel(done.value) }.also(guests::add)
      slot { host.root.Render(null) }
      repeat(3) {
        mainClock.advanceTimeByFrame()
        pumpAt(host)
      }
      guestShots += onNodeWithTag("slot").captureToImage()
      done.value = true
      Snapshot.sendApplyNotifications()
      pumpAt(host)
      val wireAtStart = host.wire.size
      repeat(progressFrames) {
        mainClock.advanceTimeByFrame()
        pumpAt(host)
        guestShots += onNodeWithTag("slot").captureToImage()
      }
      batchesWhileAnimating = host.wire.size - wireAtStart
      wire = host.wire.toList()
    }
    // The exact forms (review of #422): the bar's `{ fill }` a pass-through, the ring's `(1f - fill).coerceIn(0f, 1f)` the
    // clamped line with slope exactly -1 and intercept exactly 1 (the snap), between its two exact bounds.
    val all = wire.joinToString("\n")
    assertTrue("{\"pass\":true}" in all, "the linear bar's form is a pass-through: $all")
    val ring = Regex("""\{"lines":\[\[1],\[-1,1],\[0]],"cuts":\[[^\]]*]}""").find(all)
    assertTrue(ring != null, "the ring's form is 1, then -1 x + 1, then 0: $all")
    println("MS4-51b gate, progress: the ring's form ${ring!!.value}")
    val frames = nativeShots.indices.map { i ->
      val label = if (i == 0) "progress-start" else "progress-${i * 16}ms"
      label to differingPixels(nativeShots[i], guestShots[i], "ms4-51b/$label-diff.png")
    }
    println("MS4-51b gate, progress: ${frames.size} frames compared, ${frames.count { it.second != 0 }} differ")
    // The frames really change (verify review of #422): native's last capture is not its first, so equal frames are not
    // two panels at rest.
    assertTrue(differingPixels(nativeShots.first(), nativeShots.last(), "ms4-51b/progress-native-moved-diff.png") > 0, "native's panel animates")
    assertAllEqual(frames)
    assertEquals(0, batchesWhileAnimating, "change batches that crossed the bridge while the host animated")
  }

  /**
   * Experiment (a) of the review of #422: native Compose against ITSELF, the same panel at x 0 and at x 200 of one window,
   * on the frames the side-by-side gate compared. A difference here is the rasteriser's, not the per-frame path's.
   */
  @Test fun nativeArcsTwoHundredPixelsApartDifferOnTheirOwn() = runComposeUiTest {
    mainClock.autoAdvance = false
    val done = mutableStateOf(false)
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { NativePerFrameProgressPanel(done.value) }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { NativePerFrameProgressPanel(done.value) }
        }
      }
    }
    repeat(3) { mainClock.advanceTimeByFrame() }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("native-start", frames)
    done.value = true
    Snapshot.sendApplyNotifications()
    repeat(progressFrames) { i ->
      mainClock.advanceTimeByFrame()
      compare("native-${(i + 1) * 16}ms", frames)
    }
    println("MS4-51b experiment (a), native against native 200 px apart: ${frames.filter { it.second != 0 }}")
    // Not exact pixel counts (they move with Skia, verify review of #422): equal at rest, different on some frames while
    // the arc moves. Recorded on the JVM and the iOS simulator 2026-12-09: 352 ms 11 px, 400 ms 33 px.
    assertEquals(0, frames.first().second, "at rest the two places draw the same pixels")
    assertTrue(frames.any { it.second != 0 }, "native Compose against itself, 200 px apart, differs on some frame: $frames")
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

  /** A debug build (its host declares `keliver.animationAudit@1`): the curve throws at its first composition. */
  @Test fun aLambdaTheHostCannotEvaluateFailsAtItsFirstCompositionWithItsMessage() {
    val e = assertFailsWith<PerFrameLambdaException> {
      guestOnHost {
        CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.ANIMATION_AUDIT_1)) { GuestPerFrameCurvePanel() }
      }.also(guests::add)
    }
    assertTrue(
      e.message!!.startsWith("Keliver: `LinearProgressIndicator(progress = { … })` reads the animated value 'fill' (animateFloatAsState), but its result is not a form"),
      e.message,
    )
  }

  /** A release build (no audit feature): the curve draws its value at rest, as native draws it at rest, and reports once. */
  @Test fun aLambdaTheHostCannotEvaluateDrawsItsValueAtRestInAReleaseBuild() {
    val reports = mutableListOf<String>()
    val oldSink = AnimationMismatches.sink
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    try {
      val host = guestOnHost { GuestPerFrameCurvePanel() }.also(guests::add)
      assertTrue(host.wire.any { "\"out\":[{\"k\":0.25}]" in it }, "the value at rest, 0.5 * 0.5, as a constant form: ${host.wire}")
      assertEquals(1, reports.count { "is not a form the host can evaluate" in it && "Drawn at its value at rest" in it }, reports.toString())
    } finally {
      AnimationMismatches.sink = oldSink
      AnimationMismatches.reset()
    }
  }

  private val debugHost = setOf(KeliverHostFeatures.ANIMATION_AUDIT_1)

  /** Runs [block] with the mismatch reports collected, and the sink restored after. */
  private fun withReports(block: (MutableList<String>) -> Unit) {
    val reports = mutableListOf<String>()
    val oldSink = AnimationMismatches.sink
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    try {
      block(reports)
    } finally {
      AnimationMismatches.sink = oldSink
      AnimationMismatches.reset()
    }
  }

  /**
   * The verify review of #422: the build is the HOST's, whatever the lambda reads. `progress = { state.progress }` reads
   * only a remote object's field (no animated value, so nothing carried the audit mark before the fix): a debug host
   * throws its own message at the composition (the widget stub passes the host's build).
   */
  @Test fun aRemoteFieldOnlyLambdaThrowsItsMessageInADebugHost() {
    val e = assertFailsWith<PerFrameLambdaException> {
      guestOnHost { CompositionLocalProvider(LocalHostFeatures provides debugHost) { GuestPerFrameRemoteOnlyPanel() } }.also(guests::add)
    }
    assertTrue("`SwipeToDismissBoxState`" in e.message!! && "not in this version" in e.message!!, e.message)
  }

  /** The same lambda in a release host: drawn at the field's value at rest (0.25), one report. */
  @Test fun aRemoteFieldOnlyLambdaDrawsAtRestAndReportsOnceInAReleaseHost() = withReports { reports ->
    val host = guestOnHost { GuestPerFrameRemoteOnlyPanel() }.also(guests::add)
    assertTrue(host.wire.any { "\"out\":[{\"k\":0.25}]" in it }, "the field's value at rest as a constant form: ${host.wire}")
    assertEquals(1, reports.count { "`SwipeToDismissBoxState`" in it && "Drawn at its value at rest" in it }, reports.toString())
  }

  /**
   * An unobservable read in `Modifier.offset { … }` (a plain counter; no animated value). A modifier is made outside a
   * composable call, so its refusal waits for the widget stub it is passed to, which throws it in a debug host.
   */
  @Test fun anUnobservableOffsetThrowsItsMessageInADebugHost() {
    val e = assertFailsWith<PerFrameLambdaException> {
      guestOnHost { CompositionLocalProvider(LocalHostFeatures provides debugHost) { GuestPerFrameUnobservableOffsetPanel() } }.also(guests::add)
    }
    assertTrue(e.message!!.startsWith("Keliver: `Modifier.offset { … }`") && "cannot observe" in e.message!!, e.message)
  }

  /** The same modifier in a release host: drawn at its value at rest, one report (from the widget stub). */
  @Test fun anUnobservableOffsetDrawsAtRestAndReportsOnceInAReleaseHost() = withReports { reports ->
    val host = guestOnHost { GuestPerFrameUnobservableOffsetPanel() }.also(guests::add)
    assertTrue(host.wire.any { "\"ctor\":\"IntOffset\"" in it && "{\"k\":1}" in it }, "the offset at rest (1, 0) as a constant form: ${host.wire}")
    assertEquals(1, reports.count { "`Modifier.offset { … }`" in it && "cannot observe" in it && "Drawn at its value at rest" in it }, reports.toString())
  }
}
