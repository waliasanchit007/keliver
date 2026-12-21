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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
import dev.keliver.compose.core.composeui.perframe.guest.PerFrameRemoteOnlyPanel as GuestPerFrameRemoteOnlyPanel
import dev.keliver.compose.core.composeui.perframe.guest.PerFrameUnobservableOffsetPanel as GuestPerFrameUnobservableOffsetPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameCurvePanel as GuestPerFrameCurvePanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameDragPanel as GuestPerFrameDragPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameOffsetPanel as GuestPerFrameOffsetPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameProgressPanel as GuestPerFrameProgressPanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameSwipePanel as GuestPerFrameSwipePanel
import dev.keliver.compose.core.composeui.samples.guest.PerFrameTriplePanel as GuestPerFrameTriplePanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameDragPanel as NativePerFrameDragPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameOffsetPanel as NativePerFrameOffsetPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameProgressPanel as NativePerFrameProgressPanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameSwipePanel as NativePerFrameSwipePanel
import dev.keliver.compose.core.composeui.samples.native.PerFrameTriplePanel as NativePerFrameTriplePanel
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
/** The marker's fitted intercept in [PerFrameTest.aSwipeDrivesItsBarAndMarkerFrameByFrameAndSendsNothingWhileItRuns], by platform. */
internal expect val markerInterceptPin: Float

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
   * Slice 2a (design §37.1) ended slice 1's refusal of every remote field: a field its class does not list as per-frame is
   * an ordinary observed read, a constant of the form that a host report re-probes. In a debug host nothing throws, and
   * nothing is reported in a release host.
   */
  @Test fun aRemoteFieldThatIsNotPerFrameIsAConstantOfTheForm() = withReports { reports ->
    for (features in listOf(debugHost, emptySet())) {
      val host = guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { GuestPerFrameRemoteOnlyPanel() } }.also(guests::add)
      assertTrue(host.wire.any { "\"out\":[{\"k\":0.25}]" in it }, "the field's value as a constant form: ${host.wire}")
    }
    assertEquals(emptyList(), reports)
  }

  /** [swipeRun]'s frames: the finger moves 12 px a frame for [swipeFrames] frames, then the box settles. */
  private val swipeFrames = 10
  private val settleFrames = 30

  private class SwipeRun(val shots: List<ImageBitmap>, val batchesWhileMoving: Int, val wire: List<String>)

  /**
   * [PerFrameSwipePanel][NativePerFrameSwipePanel] alone in its session (as the progress gate, so the bars' pixels are drawn
   * at the same place): the animated bar's target changes, a finger drags the box, lets go, and the box settles. The
   * guest's batches are counted from the drag's start: the drag and the settle must send none.
   */
  private fun swipeRun(guest: Boolean, triple: Boolean = false): SwipeRun {
    val shots = mutableListOf<ImageBitmap>()
    var batches = -1
    var wire = emptyList<String>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val done = mutableStateOf(false)
      // The panel's layer block (design §37.4) is a recorded draw: the host declares it, as a production host does (a release host:
      // the audit feature is not declared).
      val host = if (guest) {
        guestOnHost {
          CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.RECORDED_DRAW_1)) {
            if (triple) GuestPerFrameTriplePanel(done.value) else GuestPerFrameSwipePanel(done.value)
          }
        }.also(guests::add)
      } else {
        null
      }
      slot {
        if (host != null) {
          host.root.Render(null)
        } else if (triple) {
          NativePerFrameTriplePanel(done.value)
        } else {
          NativePerFrameSwipePanel(done.value)
        }
      }
      fun frame() {
        mainClock.advanceTimeByFrame()
        if (host != null) pumpAt(host)
      }
      repeat(3) { frame() }
      shots += onNodeWithTag("slot").captureToImage()
      done.value = true
      Snapshot.sendApplyNotifications()
      if (host != null) pumpAt(host)
      val atStart = host?.wire?.size ?: 0
      onNodeWithTag("slot").performTouchInput { down(Offset(20f, 24f)) }
      repeat(swipeFrames) {
        onNodeWithTag("slot").performTouchInput { moveBy(Offset(12f, 0f)) }
        frame()
        shots += onNodeWithTag("slot").captureToImage()
      }
      onNodeWithTag("slot").performTouchInput { up() }
      repeat(settleFrames) {
        frame()
        shots += onNodeWithTag("slot").captureToImage()
      }
      batches = (host?.wire?.size ?: 0) - atStart
      wire = host?.wire?.toList().orEmpty()
    }
    return SwipeRun(shots, batches, wire)
  }

  /**
   * MS4-51b slice 2a's gate (design §37.1): `progress = { state.progress }` and `Modifier.offset { IntOffset(
   * state.requireOffset().roundToInt(), 0) }` on a `SwipeToDismissBoxState`, with a bar following an animated value on the
   * same screen. The fields crossed once as inputs of version-2 forms; the host reads its own state each frame, while the
   * finger drags and while the box settles, and nothing crosses the bridge meanwhile.
   */
  @Test fun aSwipeDrivesItsBarAndMarkerFrameByFrameAndSendsNothingWhileItRuns() {
    val native = swipeRun(guest = false)
    val guest = swipeRun(guest = true)
    val all = guest.wire.joinToString("\n")
    assertTrue(Regex("""\{"v":2,"in":\{"remote":\{"obj":"[^"]+","cls":9,"m":1}},"out":\[\{"pass":true}]""").containsMatchIn(all), "progress: a v2 pass-through of member 1: $all")
    // The marker's intercept is pinned exactly, per platform ([markerInterceptPin]): 0 on the JVM and 2.9802337E-8 on the iOS
    // simulator, where the guest probes in Kotlin/Native and its `Float.roundToInt()` steps one ULP below 0.5. The slice-1
    // rounded fit reads the intercept from that step; the host's evaluation, in the same arithmetic, rounds as native does.
    val marker = Regex("""\{"v":2,"in":\{"remote":\{"obj":"[^"]+","cls":9,"m":9}},"out":\[\{"lines":\[\[1,([^\]]+)]],"r":true},\{"k":0}],"ctor":"IntOffset"""").find(all)
    assertTrue(marker != null, "the marker: a v2 IntOffset form of member 9, a rounded pass-through in x and 0 in y: $all")
    assertEquals(markerInterceptPin, marker!!.groupValues[1].toFloat(), "the marker's fitted intercept, exactly (per platform)")
    println("MS4-51b slice 2a gate, swipe: the marker's form ${marker.value}")
    assertTrue("{\"v\":1,\"in\":{\"anim\":" in all, "the animated bar's form stays version 1: $all")
    // Design §37.4: `{ state.progress * fill }` is ONE version-2 form over the swipe's progress (a remote field, `in`) and the animated
    // fill (`in2`): a product of two pass-throughs. The layer block `{ translationX = progress * fill * 160f; alpha = progress * fill }`
    // is one `Layer:` form over the same two inputs, in the block's commands (its setters in the order of `PerFrameLayerForm.SETTERS`).
    val product = Regex("""\{"v":2,"in":\{"remote":\{"obj":"[^"]+","cls":9,"m":1}},"in2":\{"anim":[^\n]*?"out":\[\{"prod":\[\{"pass":true},\{"pass":true}]}]""")
    assertTrue(product.containsMatchIn(all), "progress * fill: a v2 product of two pass-throughs with in2: $all")
    val layer = Regex("""Layer:alpha,translationX""").containsMatchIn(all) && """\"out\":[{\"prod\":[{\"pass\":true},{\"pass\":true}]},{\"prod\":[{\"lines\":[[160,0]]},{\"pass\":true}]}]""" in all
    assertTrue(layer, "the layer block: one Layer: form over two inputs (alpha a product of two pass-throughs, translationX 160x times y): $all")
    // Design §37.4, the shifted product: `{ 1f - state.progress * fill }` and `graphicsLayer { alpha = 1f - state.progress * fill }` are
    // version-2 forms over the same two inputs, `1 + -1 * (x * y)`: native's `1f - p * q`, bit for bit.
    val fade = Regex("""\{"v":2,"in":\{"remote":\{"obj":"[^"]+","cls":9,"m":1}},"in2":\{"anim":[^\n]*?"out":\[\{"sprod":\[1,-1,\{"pass":true},\{"pass":true}]}]""")
    assertTrue(fade.containsMatchIn(all), "1f - progress * fill: a v2 shifted product of two pass-throughs: $all")
    assertTrue(Regex("""Layer:alpha[^\n]*?"out":\[\{"sprod":\[1,-1,\{"pass":true},\{"pass":true}]}]""").containsMatchIn(all), "alpha = 1f - progress * fill: a Layer: form with a shifted product: $all")
    val frames = native.shots.indices.map { i ->
      val label = when {
        i == 0 -> "swipe-start"
        i <= swipeFrames -> "swipe-drag-$i"
        else -> "swipe-settle-${(i - swipeFrames) * 16}ms"
      }
      label to differingPixels(native.shots[i], guest.shots[i], "ms4-51b2a/$label-diff.png")
    }
    println("MS4-51b slice 2a gate, swipe: ${frames.size} frames compared, ${frames.count { it.second != 0 }} differ")
    assertTrue(differingPixels(native.shots[1], native.shots[swipeFrames], "ms4-51b2a/swipe-native-moved-diff.png") > 0, "native's panel follows the finger")
    assertAllEqual(frames)
    assertEquals(0, guest.batchesWhileMoving, "change batches that crossed the bridge while the finger dragged and the box settled")
  }

  /**
   * Design §37.4 (D) and (E): three host values (the swipe's progress, two animated values) in one lambda and one layer block, and
   * `Modifier.offset {}` over two of them. The same drag and settle as the swipe gate: 0 differing pixels against native Compose, and
   * nothing crosses the bridge while the finger drags and the box settles.
   */
  @Test fun threeHostValuesAndAnOffsetOverTwoFollowTheSwipeFrameByFrameAndSendNothingWhileItRuns() {
    val native = swipeRun(guest = false, triple = true)
    val guest = swipeRun(guest = true, triple = true)
    val all = guest.wire.joinToString("\n")
    val bar = Regex("""\{"v":2,"in":\{"remote":\{"obj":"[^"]+","cls":9,"m":1}},"in2":\{"anim":[^\n]*?"in3":\{"anim":[^\n]*?"out":\[\{"prod3":\[\{"pass":true},\{"pass":true},\{"pass":true}]}]""")
    assertTrue(bar.containsMatchIn(all), "progress * fill * grow: a v2 product of three pass-throughs with in2 and in3: $all")
    // The layer block: translationX over the first two (a product with 100x), scaleX and scaleY the THIRD alone, alpha a shifted product over the first and third.
    assertTrue("Layer:alpha,translationX,scaleX,scaleY" in all, "one Layer: form with four setters over three inputs: $all")
    assertTrue("""\"on\":[0,2]""" in all && """\"z\":{\"pass\":true}""" in all, "alpha over inputs 0 and 2 (on), scale the third alone (z): $all")
    assertTrue("\"rnd\":" in all && "\"ctor\":\"IntOffset\"" in all, "the offset over two values: a rounded product (rnd): $all")
    val frames = native.shots.indices.map { i ->
      val label = when {
        i == 0 -> "triple-start"
        i <= swipeFrames -> "triple-drag-$i"
        else -> "triple-settle-${(i - swipeFrames) * 16}ms"
      }
      label to differingPixels(native.shots[i], guest.shots[i], "ms4-51b/$label-diff.png")
    }
    println("MS4-51b three values gate: ${frames.size} frames compared, ${frames.count { it.second != 0 }} differ")
    assertTrue(differingPixels(native.shots[1], native.shots[swipeFrames], "ms4-51b/triple-native-moved-diff.png") > 0, "native's panel follows the finger")
    assertAllEqual(frames)
    assertEquals(0, guest.batchesWhileMoving, "change batches that crossed the bridge while the finger dragged and the box settled")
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
