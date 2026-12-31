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
import dev.keliver.compose.core.composeui.gestures.guest.AnchoredCarousel as GuestAnchoredCarousel
import dev.keliver.compose.core.composeui.gestures.guest.AnchoredFlingPanel as GuestAnchoredFlingPanel
import dev.keliver.compose.core.composeui.gestures.guest.AnchoredFlingThree as GuestAnchoredFlingThree
import dev.keliver.compose.core.composeui.gestures.guest.AnchoredFollowPanel as GuestAnchoredFollowPanel
import dev.keliver.compose.core.composeui.gestures.native.AnchoredCarousel as NativeAnchoredCarousel
import dev.keliver.compose.core.composeui.gestures.native.AnchoredFlingPanel as NativeAnchoredFlingPanel
import dev.keliver.compose.core.composeui.gestures.native.AnchoredFlingThree as NativeAnchoredFlingThree
import dev.keliver.compose.core.composeui.gestures.native.AnchoredFollowPanel as NativeAnchoredFollowPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-47 remainder's gates (design §41.4): an `AnchoredDraggableState`'s offset as a per-frame input (a drag-following
 * `Modifier.offset { }`, a progress bar), the fling thresholds, and `animateToWithDecay`. Native Compose and the guest each in its OWN
 * session at the window's origin, with the same frame steps (as the swipe gate of MS4-51b), every frame compared; the guest's batches are
 * counted while the finger drags and the state settles.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class AnchoredPerFrameTest {
  private val guests = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    guests.forEach { it.close() }
    guests.clear()
  }

  private class Run(val shots: List<ImageBitmap>, val batches: Int, val wire: List<String>)

  /**
   * [content] in a session of its own; [steps] drives it (calling `frame()` to advance a frame and `shot()` to capture one) after
   * three frames at rest. The guest's batches count from the end of the rest frames.
   */
  private fun run(guest: Boolean, content: @Composable () -> Unit, guestContent: @Composable () -> Unit, steps: ComposeUiTest.(frame: () -> Unit, shot: () -> Unit) -> Unit): Run {
    val shots = mutableListOf<ImageBitmap>()
    var batches = -1
    var wire = emptyList<String>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val host = if (guest) guestOnHost { guestContent() }.also(guests::add) else null
      setContent {
        MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
          Box(Modifier.size(200.dp, 240.dp).testTag("slot")) { if (host != null) host.root.Render(null) else content() }
        }
      }
      val frame = {
        mainClock.advanceTimeByFrame()
        if (host != null) host.pump(mainClock.currentTime * 1_000_000)
      }
      val shot = { shots += onNodeWithTag("slot").captureToImage() }
      repeat(3) { frame() }
      shot()
      val atStart = host?.wire?.size ?: 0
      steps(frame, shot)
      batches = (host?.wire?.size ?: 0) - atStart
      wire = host?.wire?.toList().orEmpty()
    }
    return Run(shots, batches, wire)
  }

  private fun assertSameFrames(name: String, native: Run, guest: Run) {
    assertEquals(native.shots.size, guest.shots.size)
    val frames = native.shots.indices.map { i -> "$name-$i" to differingPixels(native.shots[i], guest.shots[i], "ms4-47r/$name-$i-diff.png") }
    println("MS4-47 remainder gate, $name: ${frames.size} frames compared, ${frames.count { it.second != 0 }} differ")
    assertEquals(frames.map { it.first to 0 }, frames, "$name: pixels that differ between native Compose and the guest, by frame")
  }

  private val dragFrames = 10
  private val settleFrames = 30

  private val followSteps: ComposeUiTest.(() -> Unit, () -> Unit) -> Unit = { frame, shot ->
    onNodeWithTag("slot").performTouchInput { down(Offset(20f, 24f)) }
    repeat(dragFrames) {
      onNodeWithTag("slot").performTouchInput { moveBy(Offset(12f, 0f)) }
      frame()
      shot()
    }
    onNodeWithTag("slot").performTouchInput { up() }
    repeat(settleFrames) {
      frame()
      shot()
    }
  }

  /**
   * The offset as a per-frame input: a box that sits at `state.requireOffset()`, a bar on `progress(Closed, Open)` and a marker on
   * half the offset, while a finger drags the box over the Closed-to-Open anchors and while it settles (a release past the half way).
   */
  @Test fun aDragFollowingVisualFollowsTheHostsOffsetEveryFrameAndSendsNothingWhileItRuns() {
    val native = run(false, { NativeAnchoredFollowPanel() }, { GuestAnchoredFollowPanel() }, followSteps)
    val guest = run(true, { NativeAnchoredFollowPanel() }, { GuestAnchoredFollowPanel() }, followSteps)
    val all = guest.wire.joinToString("\n")
    // The forms crossed: the state's offset is member 4 of class 1005 (the hand-written AnchoredDraggableState), a v2 remote input.
    val forms = Regex("""\{"v":2,"in":\{"remote":\{"obj":"[^"]+","cls":1005,"m":4}}""").findAll(all).count()
    println("MS4-47 remainder gate, follow: $forms v2 forms of the offset crossed")
    assertTrue(forms >= 3, "the box, the bar and the marker each follow the offset as a version-2 form of member 4: $all")
    assertTrue(differingPixels(native.shots[1], native.shots[dragFrames], "ms4-47r/follow-native-moved-diff.png") > 0, "native's box follows the finger")
    assertSameFrames("follow", native, guest)
    assertEquals(0, guest.batches, "change batches that crossed the bridge while the finger dragged and the state settled")
  }

  /** Nine cards on one offset, most of them bent outside the usual range: every card follows the finger, as in native Compose. */
  @Test fun everyCardOfACarouselFollowsTheFinger() {
    val steps: ComposeUiTest.(() -> Unit, () -> Unit) -> Unit = { frame, shot ->
      onNodeWithTag("slot").performTouchInput { down(Offset(190f, 24f)) }
      repeat(dragFrames) {
        onNodeWithTag("slot").performTouchInput { moveBy(Offset(-17f, 0f)) }
        frame()
        shot()
      }
      onNodeWithTag("slot").performTouchInput { up() }
      repeat(settleFrames) {
        frame()
        shot()
      }
    }
    val native = run(false, { NativeAnchoredCarousel() }, { GuestAnchoredCarousel() }, steps)
    val declared = setOf(KeliverHostFeatures.RECORDED_DRAW_1, KeliverHostFeatures.ANIMATION_AUDIT_1)
    val guest = run(true, { NativeAnchoredCarousel() }, { CompositionLocalProvider(LocalHostFeatures provides declared) { GuestAnchoredCarousel() } }, steps)
    assertTrue(differingPixels(native.shots[1], native.shots[dragFrames], "ms4-47r/carousel-native-moved-diff.png") > 0, "native's cards follow the finger")
    assertSameFrames("carousel", native, guest)
  }

  /** A drag that ends slowly (a velocity under 125 dp/s) is settled by the positional threshold: here a quarter of the distance. */
  @Test fun aPositionalThresholdSettlesLikeNative() {
    val steps: ComposeUiTest.(() -> Unit, () -> Unit) -> Unit = { frame, shot ->
      // The whole gesture in ONE input scope (the events then carry their own times; across scopes they share one, and the release
      // velocity is 0, which the follow gate relies on). The release velocity is about 60 px/s: under the 125 dp/s threshold, so the
      // positional one decides. The box is at about 60 px (70 less the touch slop, and 8 more): past a quarter of 160 (40), short of
      // the default half (80).
      onNodeWithTag("slot").performTouchInput {
        down(Offset(20f, 24f))
        moveBy(Offset(70f, 0f))
        repeat(8) { moveBy(Offset(1f, 0f)) }
        up()
      }
      repeat(settleFrames) {
        frame()
        shot()
      }
    }
    val native = run(false, { NativeAnchoredFlingPanel(false) }, { GuestAnchoredFlingPanel(false) }, steps)
    val guest = run(true, { NativeAnchoredFlingPanel(false) }, { GuestAnchoredFlingPanel(false) }, steps)
    assertTrue(differingPixels(native.shots.first(), native.shots.last(), "ms4-47r/fling-native-opened-diff.png") > 0, "native settled at Open (the quarter threshold), not back at Closed")
    assertSameFrames("fling", native, guest)
    assertEquals(0, guest.batches, "change batches while the finger dragged and the box settled")
  }

  /**
   * #497: three anchors at computed, non-integer pixels (0, 61.105, 149.985), a threshold of 0.3 of the distance, and a slow drag that
   * crosses the middle anchor. The settle asks about the middle-to-last distance (89 px: 26.7 px past the middle anchor opens it; the
   * default half, 44.5, would not), which proves the table carries the distances Compose 1.12.2 asks about (the neighbouring ones and 0)
   * and that a lookup at the guest's own non-integer distances finds them. The same drag with a threshold of one half settles at the
   * middle anchor instead, so the answer is the guest's, not the default.
   */
  @Test fun threeNonIntegerAnchorsSettleLikeNativeAfterADragPastTheMiddleAnchor() {
    val steps: ComposeUiTest.(() -> Unit, () -> Unit) -> Unit = { frame, shot ->
      onNodeWithTag("slot").performTouchInput {
        down(Offset(20f, 24f))
        // About 35 px past the middle anchor at release (the touch slop is not part of the offset): between 26.7 and 44.5.
        moveBy(Offset(106f, 0f))
        repeat(8) { moveBy(Offset(1f, 0f)) }
        up()
      }
      repeat(settleFrames) {
        frame()
        shot()
      }
    }
    val native = run(false, { NativeAnchoredFlingThree(0.3f) }, { GuestAnchoredFlingThree(0.3f) }, steps)
    val guest = run(true, { NativeAnchoredFlingThree(0.3f) }, { GuestAnchoredFlingThree(0.3f) }, steps)
    val half = run(false, { NativeAnchoredFlingThree(0.5f) }, { GuestAnchoredFlingThree(0.5f) }, steps)
    assertTrue(differingPixels(native.shots.last(), half.shots.last(), "ms4-47r/fling-three-native-vs-half-diff.png") > 0, "a threshold of 0.3 settles past the one of 0.5 (at the last anchor, not the middle one)")
    assertSameFrames("fling-three", native, guest)
    assertEquals(0, guest.batches, "change batches while the finger dragged and the box settled")
  }

  /** `animateToWithDecay(Open, 2000f)`: a velocity high enough to reach the target decays there (the host's `exponentialDecay()`). */
  @Test fun animateToWithDecaySettlesLikeNative() {
    val native = runDecay(guest = false)
    val guest = runDecay(guest = true)
    assertTrue(differingPixels(native.shots.first(), native.shots.last(), "ms4-47r/decay-native-opened-diff.png") > 0, "native decayed to Open")
    // The command starts on the host a guest frame or two after the native run starts (it crosses the bridge, as `animateTo`'s does:
    // §41.2), so the frames in between differ by that lag; once the decay has ended, the settled frames are identical.
    val frames = native.shots.indices.map { i -> differingPixels(native.shots[i], guest.shots[i], "ms4-47r/decay-$i-diff.png") }
    println("MS4-47 remainder gate, decay: ${frames.size} frames compared, ${frames.count { it != 0 }} differ (the command's start lag), the last ${frames.reversed().takeWhile { it == 0 }.size} identical")
    assertEquals(0, frames.last(), "settled at Open: identical")
    assertTrue(frames.reversed().takeWhile { it == 0 }.size >= 18, "the decay has ended and the frames are identical from frame 12 on: $frames")
  }

  private fun runDecay(guest: Boolean): Run {
    val decay = mutableStateOf(false)
    return run(
      guest,
      { NativeAnchoredFlingPanel(decay.value) },
      { GuestAnchoredFlingPanel(decay.value) },
    ) { frame, shot ->
      decay.value = true
      Snapshot.sendApplyNotifications()
      repeat(settleFrames) {
        frame()
        shot()
      }
    }
  }
}
