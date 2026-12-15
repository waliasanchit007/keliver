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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.AnimatedSizeAtRestPanel as GuestAnimatedSizeAtRestPanel
import dev.keliver.compose.core.composeui.samples.guest.InfiniteOffsetPanel as GuestInfiniteOffsetPanel
import dev.keliver.compose.core.composeui.samples.guest.InfinitePanel as GuestInfinitePanel
import dev.keliver.compose.core.composeui.samples.guest.KeyframesDpColorPanel as GuestKeyframesDpColorPanel
import dev.keliver.compose.core.composeui.samples.guest.KeyframesPanel as GuestKeyframesPanel
import dev.keliver.compose.core.composeui.samples.guest.KeyframesParametersPanel as GuestKeyframesParametersPanel
import dev.keliver.compose.core.composeui.samples.guest.RepeatablePanel as GuestRepeatablePanel
import dev.keliver.compose.core.composeui.samples.guest.RepeatableParametersPanel as GuestRepeatableParametersPanel
import dev.keliver.compose.core.composeui.samples.guest.SameInBAndCPanel as GuestSameInBAndCPanel
import dev.keliver.compose.core.composeui.samples.guest.SegmentSpecPanel as GuestSegmentSpecPanel
import dev.keliver.compose.core.composeui.samples.guest.StaticRoundedBoxPanel as GuestStaticRoundedBoxPanel
import dev.keliver.compose.core.composeui.samples.guest.ThreeStateAsStatePanel as GuestThreeStateAsStatePanel
import dev.keliver.compose.core.composeui.samples.guest.ThreeStateDefaultSpecPanel as GuestThreeStateDefaultSpecPanel
import dev.keliver.compose.core.composeui.samples.guest.ThreeStateDpColorPanel as GuestThreeStateDpColorPanel
import dev.keliver.compose.core.composeui.samples.guest.ThreeStatePanel as GuestThreeStatePanel
import dev.keliver.compose.core.composeui.samples.guest.TransitionDpPanel as GuestTransitionDpPanel
import dev.keliver.compose.core.composeui.samples.guest.TransitionPanel as GuestTransitionPanel
import dev.keliver.compose.core.composeui.samples.guest.TweenThenSpringPanel as GuestTweenThenSpringPanel
import dev.keliver.compose.core.composeui.samples.guest.TwoSpeedPanel as GuestTwoSpeedPanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedSizeAtRestPanel as NativeAnimatedSizeAtRestPanel
import dev.keliver.compose.core.composeui.samples.native.InfiniteOffsetPanel as NativeInfiniteOffsetPanel
import dev.keliver.compose.core.composeui.samples.native.InfinitePanel as NativeInfinitePanel
import dev.keliver.compose.core.composeui.samples.native.KeyframesDpColorPanel as NativeKeyframesDpColorPanel
import dev.keliver.compose.core.composeui.samples.native.KeyframesPanel as NativeKeyframesPanel
import dev.keliver.compose.core.composeui.samples.native.KeyframesParametersPanel as NativeKeyframesParametersPanel
import dev.keliver.compose.core.composeui.samples.native.RepeatablePanel as NativeRepeatablePanel
import dev.keliver.compose.core.composeui.samples.native.RepeatableParametersPanel as NativeRepeatableParametersPanel
import dev.keliver.compose.core.composeui.samples.native.SameInBAndCPanel as NativeSameInBAndCPanel
import dev.keliver.compose.core.composeui.samples.native.SegmentSpecPanel as NativeSegmentSpecPanel
import dev.keliver.compose.core.composeui.samples.native.StaticRoundedBoxPanel as NativeStaticRoundedBoxPanel
import dev.keliver.compose.core.composeui.samples.native.ThreeStateAsStatePanel as NativeThreeStateAsStatePanel
import dev.keliver.compose.core.composeui.samples.native.ThreeStateDefaultSpecPanel as NativeThreeStateDefaultSpecPanel
import dev.keliver.compose.core.composeui.samples.native.ThreeStateDpColorPanel as NativeThreeStateDpColorPanel
import dev.keliver.compose.core.composeui.samples.native.ThreeStatePanel as NativeThreeStatePanel
import dev.keliver.compose.core.composeui.samples.native.TransitionDpPanel as NativeTransitionDpPanel
import dev.keliver.compose.core.composeui.samples.native.TransitionPanel as NativeTransitionPanel
import dev.keliver.compose.core.composeui.samples.native.TweenThenSpringPanel as NativeTweenThenSpringPanel
import dev.keliver.compose.core.composeui.samples.native.TwoSpeedPanel as NativeTwoSpeedPanel
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-20b: the animation family, native Compose and the guest side by side on the test's clock, which the test
 * drives frame by frame (clock stopped). Every captured frame must be identical, and nothing may cross the bridge
 * while the host animates. The round-trip cases (docs/COMPOSE_GENERATOR_DESIGN.md §28, "Who owns each value") change
 * the guest's state twice before the guest is pumped, or mid-animation (a non-spring spec retargeted mid-flight
 * switches to Compose's interruption spring on the host too, MS4-20e).
 */
@OptIn(ExperimentalTestApi::class)
class AnimationFamilyTest {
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

  /** The largest per-channel difference (0 to 255) of each compared frame, by label: how big a difference is, not how many pixels have one. */
  private val maxChannel = mutableMapOf<String, Int>()

  /** The alpha channel (0 to 255) of a pixel inside the native box, by label: where an animated alpha is, to check it is mid-way (the capture has no backdrop, so alpha is the box's own). */
  private val nativeAlpha = mutableMapOf<String, Int>()

  private fun maxChannelDifference(a: ImageBitmap, b: ImageBitmap): Int {
    val pa = a.toPixelMap()
    val pb = b.toPixelMap()
    var largest = 0
    for (y in 0 until pa.height) {
      for (x in 0 until pa.width) {
        val p = pa[x, y]
        val q = pb[x, y]
        for (d in listOf(p.red - q.red, p.green - q.green, p.blue - q.blue, p.alpha - q.alpha)) largest = maxOf(largest, abs(d * 255f).roundToInt())
      }
    }
    return largest
  }

  private fun ComposeUiTest.compare(label: String, frames: MutableList<Pair<String, Int>>) {
    val native = onNodeWithTag("native").captureToImage()
    val guest = onNodeWithTag("guest").captureToImage()
    frames += label to differingPixels(native, guest, "ms4-20b/$label-diff.png")
    maxChannel[label] = maxChannelDifference(native, guest)
    nativeAlpha[label] = (native.toPixelMap()[50, 50].alpha * 255f).roundToInt()
  }

  /** Steps to each time in [times] (ms from now), pumping the guest as the host's clock does, and compares. */
  private fun ComposeUiTest.steps(host: GuestOnHost, times: List<Long>, frames: MutableList<Pair<String, Int>>, prefix: String) {
    var elapsed = 0L
    for (at in times) {
      mainClock.advanceTimeBy(at - elapsed)
      elapsed = at
      pumpAt(host)
      compare("$prefix-${at}ms", frames)
    }
  }

  private fun assertAllEqual(frames: List<Pair<String, Int>>) =
    assertEquals(frames.map { it.first to 0 }, frames, "pixels that differ between native Compose and the guest, by frame")

  private val times = listOf(16L, 96L, 192L, 304L, 400L, 2_000L)

  /** One step of a retarget schedule: the state changes to [Set.step], or the two sides are compared [At.ms] after the last change. */
  private sealed interface Event {
    class Set(val step: Int) : Event

    class At(val ms: Long) : Event
  }

  /**
   * Runs [events] on a native panel and a guest panel that follow the same `Int` state. Returns the frames compared
   * and how many change batches crossed the bridge after the first change.
   */
  private fun ComposeUiTest.retargetSchedule(
    native: @Composable (Int) -> Unit,
    guest: @Composable (Int) -> Unit,
    events: List<Event>,
    prefix: String,
    wire: (List<String>) -> Unit = {},
  ): Pair<List<Pair<String, Int>>, Int> {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val host = guestOnHost { guest(guestStep.value) }.also(guests::add)
    mount(host) { native(nativeStep.value) }
    val frames = mutableListOf<Pair<String, Int>>()
    var wireAfterLastChange = -1
    var elapsed = 0L
    for (e in events) {
      when (e) {
        is Event.Set -> {
          nativeStep.value = e.step
          guestStep.value = e.step
          Snapshot.sendApplyNotifications()
          pumpAt(host)
          // The new target is one batch; nothing may follow it while the host animates.
          wireAfterLastChange = host.wire.size
          elapsed = 0L
        }
        is Event.At -> {
          mainClock.advanceTimeBy(e.ms - elapsed)
          elapsed = e.ms
          pumpAt(host)
          compare("$prefix-${frames.size}-${e.ms}ms", frames)
        }
      }
    }
    wire(host.wire)
    return frames to host.wire.size - wireAfterLastChange
  }

  @Test fun transitionAnimatesLikeNativeAndSendsNothingWhileItRuns() = runComposeUiTest {
    mainClock.autoAdvance = false
    val native = mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestTransitionPanel(guest.value) }.also(guests::add)
    mount(host) { NativeTransitionPanel(native.value) }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("transition-start", frames)
    native.value = true
    guest.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtStart = host.wire.size
    steps(host, times, frames, "transition")
    assertAllEqual(frames)
    assertEquals(0, host.wire.size - wireAtStart, "change batches that crossed the bridge while the host animated")
    assertTrue(host.wire.any { "\"param\":\"alpha\"" in it }, "an animated reference travelled")
  }

  /** Two target changes before the guest is pumped: the guest sees only the last, as native Compose's one frame does. */
  @Test fun twoTargetChangesInOneGuestRoundTripCollapseLikeNative() = runComposeUiTest {
    mainClock.autoAdvance = false
    val native = mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestTransitionPanel(guest.value) }.also(guests::add)
    mount(host) { NativeTransitionPanel(native.value) }
    val frames = mutableListOf<Pair<String, Int>>()
    native.value = true
    guest.value = true
    native.value = false
    guest.value = false
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    steps(host, times, frames, "collapse")
    assertAllEqual(frames)
  }

  private val midFlight = listOf(
    Event.Set(1),
    Event.At(16),
    Event.At(160),
    Event.Set(2),
    Event.At(16),
    Event.At(96),
    Event.At(192),
    Event.At(400),
    Event.At(2_000),
  )

  /** Runs [midFlight] on two NATIVE panels side by side (no guest) and returns the frames compared. */
  private fun ComposeUiTest.nativeAgainstNative(
    left: @Composable (Int) -> Unit,
    right: @Composable (Int) -> Unit,
    prefix: String,
  ): List<Pair<String, Int>> {
    mainClock.autoAdvance = false
    val step = mutableStateOf(0)
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { left(step.value) }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { right(step.value) }
        }
      }
    }
    repeat(3) { mainClock.advanceTimeByFrame() }
    val frames = mutableListOf<Pair<String, Int>>()
    var elapsed = 0L
    for (e in midFlight) {
      when (e) {
        is Event.Set -> {
          step.value = e.step
          elapsed = 0L
        }
        is Event.At -> {
          mainClock.advanceTimeBy(e.ms - elapsed)
          elapsed = e.ms
          compare("$prefix-${frames.size}-${e.ms}ms", frames)
        }
      }
    }
    return frames
  }

  /**
   * H1 (review of #387), the MECHANISM, native against native: Compose's transition replaces a non-spring spec
   * with a spring (`interruptionSpec`) when the target changes while the value is moving, keeping the velocity and
   * starting at the last frame's time (`delayed(spec, playTimeNanos)`). An `Animatable` started as
   * `animateValueAsState` starts one (reading the velocity and the last frame time before it cancels the running
   * animation) that does the same agrees with the transition at EVERY frame, 96 ms included.
   */
  @Test fun aNativeTransitionIsAnAnimatableThatSwitchesToASpringOnInterruption() = runComposeUiTest {
    val frames = nativeAgainstNative({ NativeThreeStatePanel(it) }, { ThreeStateInterruptionSpringPanel(it) }, "mechanism")
    println("MECHANISM native transition vs native interruption-spring Animatable: $frames; largest channel difference $maxChannel")
    assertAllEqual(frames)
  }

  /**
   * The 96 ms residual of #387's mechanism test, SETTLED (MS4-20e): it was that model's start, not a second Compose
   * mechanism. The same rule started by `LaunchedEffect(step)` (#387's model) cancels the running `animateTo` before
   * the new body reads anything, and Animatable's cancellation resets the velocity and the last frame time, so its
   * spring starts from rest a frame later. It differs at 96 ms only (a small visible difference: the whole box, the
   * largest channel difference measured 19 of 255 in #387), and agrees from 192 ms on, where the start no longer
   * shows. The model above, which differs from this one only in how it starts, agrees at every frame.
   */
  @Test fun theInterruptionSpringStartedByALaunchedEffectDiffersAt96MsOnly() = runComposeUiTest {
    val frames = nativeAgainstNative({ NativeThreeStatePanel(it) }, { ThreeStateInterruptionSpringRestartedPanel(it) }, "restarted")
    println("RESTARTED native transition vs LaunchedEffect interruption-spring Animatable: $frames; largest channel difference $maxChannel")
    assertEquals(listOf(0, 0, 0), frames.take(3).map { it.second }, "the frames before the change and at its first frame: $frames")
    assertTrue(frames[3].second > 0, "the LaunchedEffect start no longer differs at 96 ms: $frames")
    val largest = maxChannel.entries.single { it.key == "restarted-3-96ms" }.value
    assertTrue(largest in 15..24, "the residual's largest channel difference is $largest of 255 (measured 19)")
    assertEquals(listOf(0, 0, 0), frames.drop(4).map { it.second }, "192 ms, 400 ms and 2 s: $frames")
  }

  /** The control for the mechanism: the same schedule on native `animateFloatAsState` (which keeps the tween) differs. */
  @Test fun nativeTransitionAndNativeAnimateAsStateDifferOnAMidFlightRetarget() = runComposeUiTest {
    val frames = nativeAgainstNative({ NativeThreeStatePanel(it) }, { NativeThreeStateAsStatePanel(it) }, "native-self")
    println("native transition vs native animateFloatAsState after a mid-flight retarget: $frames")
    assertTrue(frames.any { it.second > 0 }, "no difference: the control no longer shows the divergence: $frames")
    assertEquals(0, frames.last().second)
  }

  /**
   * MS4-20e (was #387's pinned divergence): a non-spring spec (here `tween(400)`) retargeted while the value is
   * moving. The host, seeing the transition mark (`"tr":<id>`), switches to the interruption spring as native does:
   * every frame agrees (16, 96, 192 and 400 ms after the change, and at rest).
   */
  @Test fun aTweenRetargetedMidFlightMatchesNative() = runComposeUiTest {
    val (frames, crossed) = retargetSchedule(
      { NativeThreeStatePanel(it) },
      { GuestThreeStatePanel(it) },
      midFlight,
      "tween-retarget",
      wire = { w -> assertTrue(w.any { Regex("\"tr\":[1-9]").containsMatchIn(it) }, "the transition's reference carries the mark: $w") },
    )
    println("TWEEN mid-flight retarget, guest vs native: $frames; largest channel difference $maxChannel")
    assertAllEqual(frames)
    assertEquals(0, crossed, "change batches while the host retargeted")
  }

  /**
   * L1 of #402's review: a SECOND interruption while the interruption spring (from the first) is still running:
   * A to B, to C at 160 ms, back to B 64 ms later. The state is still running, so the interruption spring is used again.
   */
  @Test fun aSecondInterruptionWhileTheInterruptionSpringRunsMatchesNative() = runComposeUiTest {
    val (frames, crossed) = retargetSchedule(
      { NativeThreeStatePanel(it) },
      { GuestThreeStatePanel(it) },
      listOf(
        Event.Set(1), Event.At(16), Event.At(160), Event.Set(2), Event.At(16), Event.At(64),
        Event.Set(1), Event.At(16), Event.At(96), Event.At(192), Event.At(400), Event.At(2_000),
      ),
      "second-interruption",
    )
    println("SECOND INTERRUPTION A->B->C->B, guest vs native: $frames")
    assertAllEqual(frames)
    assertEquals(0, crossed, "change batches while the host retargeted")
  }

  /**
   * M1 of #402's review, NATIVE AGAINST NATIVE (animation-core 1.12.2, Transition.kt: `updateTarget` calls
   * `_animations.fastForEach { it.resetAnimation() }` on every target-state change (line 1335), which sets `resetSnapValue`
   * to `ResetNoSnap` (1636-1637); `updateTargetValue` returns early only when `resetSnapValue == NoReset` (1710-1716), so
   * even a value whose own target is unchanged is re-created, with `isInterrupted = !isFinished` (1728)). Alpha is the same
   * in states B and C; A to B, then to C while it is mid-tween. Native's transition re-creates the alpha as the interruption
   * spring toward the same target; a value that runs on its own (what the host does) keeps its tween. They differ in the middle.
   */
  @Test fun aNativeTransitionRecreatesAValueWhoseTargetIsUnchanged() = runComposeUiTest {
    val frames = nativeAgainstNative({ NativeSameInBAndCPanel(it) }, { SameInBAndCAlphaOnItsOwnPanel(it) }, "recreate")
    println("RECREATE native transition vs native alpha on its own, A->B->C, alpha equal in B and C: $frames; largest channel difference $maxChannel")
    assertEquals(listOf(0, 0, 0), frames.take(3).map { it.second }, "before the change and at its first frame: $frames")
    assertTrue(frames.drop(3).dropLast(1).any { it.second > 0 }, "native no longer re-creates an unchanged target: $frames")
    assertEquals(0, frames.last().second, "the end frames agree")
  }

  /**
   * PINNED KNOWN DIFFERENCE (KNOWN_BUGS U47, design §28), the host's side of the test above: the same panel, guest on the
   * host against native's transition. The host runs the alpha on its own and never sees the state change (its target is
   * unchanged), so it keeps the tween where native switches to the interruption spring. The reference carries the
   * transition's target-state counter (`"seg"`) for the later host-only fix. Fails when it is fixed.
   */
  @Test fun aRunningValueWhoseTargetIsUnchangedKeepsItsTweenOnTheHost() = runComposeUiTest {
    val (frames, _) = retargetSchedule(
      { NativeSameInBAndCPanel(it) },
      { GuestSameInBAndCPanel(it) },
      midFlight,
      "unchanged-target",
      wire = { w -> assertTrue(w.any { Regex("\"seg\":[1-9]").containsMatchIn(it) }, "the reference carries the state counter: $w") },
    )
    println("UNCHANGED TARGET A->B->C, guest vs native: $frames; largest channel difference $maxChannel")
    assertEquals(listOf(0, 0, 0), frames.take(3).map { it.second }, "before the change and at its first frame: $frames")
    assertTrue(frames.drop(3).dropLast(1).any { it.second > 0 }, "the U47 difference is gone: $frames; make this an equality test")
    assertEquals(0, frames.last().second, "the end frames agree")
  }

  /** The same for a change back to the starting state (A to B to A). */
  @Test fun aTargetChangedBackMidFlightMatchesNative() = runComposeUiTest {
    val (frames, _) = retargetSchedule(
      { NativeThreeStatePanel(it) },
      { GuestThreeStatePanel(it) },
      listOf(Event.Set(1), Event.At(16), Event.At(160), Event.Set(0), Event.At(16), Event.At(96), Event.At(192), Event.At(400), Event.At(2_000)),
      "back",
    )
    println("BACK mid-flight retarget, guest vs native: $frames")
    assertAllEqual(frames)
  }

  /** MS4-20e: a transition's `Dp` and `Color` (their own interruption springs: Dp's threshold 0.1, Color's none) retargeted mid-flight. */
  @Test fun aDpAndColorTweenRetargetedMidFlightMatchesNative() = runComposeUiTest {
    val (frames, crossed) = retargetSchedule(
      { NativeThreeStateDpColorPanel(it) },
      { GuestThreeStateDpColorPanel(it) },
      midFlight,
      "dp-color-retarget",
    )
    println("DP AND COLOR mid-flight retarget, guest vs native: $frames")
    assertAllEqual(frames)
    assertEquals(0, crossed, "change batches while the host retargeted")
  }

  /**
   * MS4-20e: `animateFloatAsState` (not a transition) retargeted mid-flight KEEPS its tween, natively and on the host:
   * its reference carries no transition mark, and the frames agree with native `animateFloatAsState` (which the
   * control above shows differ from a transition's).
   */
  @Test fun anAnimateAsStateRetargetedMidFlightKeepsItsSpecLikeNative() = runComposeUiTest {
    val (frames, crossed) = retargetSchedule(
      { NativeThreeStateAsStatePanel(it) },
      { GuestThreeStateAsStatePanel(it) },
      midFlight,
      "as-state-retarget",
      wire = { w ->
        assertTrue(w.any { "\"param\":\"alpha\"" in it }, "an animated reference travelled: $w")
        assertTrue(w.none { "\"tr\"" in it }, "an animate*AsState reference carries no transition mark: $w")
      },
    )
    println("ANIMATE-AS-STATE mid-flight retarget, guest vs native: $frames")
    assertAllEqual(frames)
    assertEquals(0, crossed, "change batches while the host retargeted")
  }

  /**
   * PINNED KNOWN DIFFERENCE (KNOWN_BUGS U46, MS4-20e, design §28): a value that has SETTLED (alpha, `tween(100)`) while another value
   * of its transition still runs (colour, `tween(400)`), then retargeted. Compose's transition is still running, so
   * it starts the settled value's new animation `delayed` by its play time (`TransitionAnimationState.updateAnimation`),
   * i.e. at the last frame's time; the host runs each value on its own and starts it at the next frame. So the host is
   * one frame behind for the alpha's new tween: the 96 ms frame differs by the whole box with a largest channel
   * difference of 17 of 255, which is one 16 ms frame of a 100 ms tween over 0.4 of alpha (0.4 × 16 / 100 × 255 ≈ 16).
   * The colour, interrupted mid-flight, matches; every other frame agrees. Fails when it is fixed (the reference's
   * transition id is on the wire for that).
   */
  @Test fun aSettledValueRetargetedWhileItsTransitionStillRunsIsOneFrameLateOnTheHost() = runComposeUiTest {
    val (frames, _) = retargetSchedule(
      { NativeTwoSpeedPanel(it) },
      { GuestTwoSpeedPanel(it) },
      midFlight,
      "two-speed",
    )
    println("TWO-SPEED retarget, guest vs native: $frames; largest channel difference $maxChannel")
    assertEquals(listOf(0, 0, 0), frames.take(3).map { it.second }, "before the change and at its first frame: $frames")
    assertTrue(frames[3].second > 0, "the sibling-running difference is gone: $frames; make this an equality test")
    val largest = maxChannel.getValue("two-speed-3-96ms")
    assertTrue(largest in 10..24, "the largest channel difference at 96 ms is $largest of 255 (one frame of the tween is about 16)")
    assertEquals(listOf(0, 0, 0), frames.drop(4).map { it.second }, "192 ms, 400 ms and 2 s: $frames")
  }

  /**
   * MS4-20e: a change AFTER the value settled, into a spring: native's transition keeps the velocity of the settled
   * tween's last frame (a linear tween ends at full speed) and starts the spring with it, where `animate*AsState`
   * starts from rest. The host's transition path keeps it too.
   */
  @Test fun aSpringAfterASettledTweenMatchesNative() = runComposeUiTest {
    val (frames, _) = retargetSchedule(
      { NativeTweenThenSpringPanel(it) },
      { GuestTweenThenSpringPanel(it) },
      listOf(Event.Set(1), Event.At(16), Event.At(2_000), Event.Set(0), Event.At(16), Event.At(96), Event.At(192), Event.At(400), Event.At(3_000)),
      "tween-then-spring",
    )
    println("TWEEN THEN SPRING after settling, guest vs native: $frames; largest channel difference $maxChannel")
    assertAllEqual(frames)
  }

  /** A to B, settled, then back to A: the ordinary round trip agrees with native frame by frame. */
  @Test fun aTargetChangedBackAfterTheAnimationSettledMatchesNative() = runComposeUiTest {
    val (frames, _) = retargetSchedule(
      { NativeTransitionPanelAsInt(it) },
      { GuestTransitionPanelAsInt(it) },
      listOf(Event.Set(1), Event.At(2_000), Event.Set(0), Event.At(16), Event.At(96), Event.At(192), Event.At(400), Event.At(2_000)),
      "settled",
    )
    assertAllEqual(frames)
  }

  /**
   * M1/H1 (b), redone after the verify (rr-387): the DEFAULT spec is a spring, and the retarget now comes at 64 ms,
   * while the spring is still moving (the test checks the native value is strictly between the two states' colours
   * at that frame). Compose's `interruptionSpec` for a Float equals the default spring, so this test cannot tell
   * "the spring is kept" from "the spring is replaced by an equal one"; it shows the common case (no
   * `transitionSpec`) has no divergence mid-flight. The proof that a spring is kept is test (c) below, whose two
   * springs differ.
   */
  @Test fun theDefaultSpringRetargetedMidFlightMatchesNative() = runComposeUiTest {
    val (frames, crossed) = retargetSchedule(
      { NativeThreeStateDefaultSpecPanel(it) },
      { GuestThreeStateDefaultSpecPanel(it) },
      listOf(Event.Set(1), Event.At(16), Event.At(64), Event.Set(2), Event.At(16), Event.At(96), Event.At(192), Event.At(400), Event.At(2_000)),
      "default-spring",
    )
    val atRetarget = nativeAlpha.entries.single { it.key.endsWith("-1-64ms") && it.key.startsWith("default-spring") }.value
    println("DEFAULT SPRING mid-flight retarget at 64 ms, guest vs native: $frames; native alpha at 64 ms $atRetarget of 255 (rests: 51 and 153)")
    // The box's alpha moves from 0.2 (51) to 0.6 (153); at 64 ms it must be clearly between the two.
    assertTrue(atRetarget in 65..140, "the spring is not mid-way at the retarget: alpha $atRetarget (rest values 51 and 153)")
    assertAllEqual(frames)
    assertEquals(0, crossed, "change batches while the host retargeted")
  }

  /**
   * M3 bisect (rr-387), PINNED KNOWN DIFFERENCE (docs/KNOWN_BUGS.md, design §28): a rounded box drawn with NO layer
   * and no animation at all (`size(48.dp).background(color, RoundedCornerShape(12.dp))`) differs between native and
   * guest by 3 pixels, largest channel difference 8 of 255. So it is not from animation and not from this PR. This
   * test fails when it is fixed; the Dp panels' constant `alpha` can then go.
   */
  @Test fun aStaticRoundedBoxWithoutALayerDiffersByThreePixels() = runComposeUiTest {
    val frames = mutableListOf<Pair<String, Int>>()
    mainClock.autoAdvance = false
    val host = guestOnHost { GuestStaticRoundedBoxPanel() }.also(guests::add)
    mount(host) { NativeStaticRoundedBoxPanel() }
    compare("bisect-static", frames)
    assertEquals(u43Pixels, differingPixelSet(), "the pixels that differ (U43)")
    println("BISECT static rounded box, no layer, native vs guest: $frames; largest channel difference ${maxChannel["bisect-static"]}")
    assertTrue(frames.single().second in 1..10, "the static difference changed: $frames; if 0 it is fixed, remove the Dp panels' alpha")
    assertTrue(maxChannel.getValue("bisect-static") in 1..16, "largest channel difference ${maxChannel["bisect-static"]}")
  }

  /** The pixels (x, y) at which the "native" and "guest" slots differ: three anti-aliased edge pixels of the box's top-right and bottom-right corners. */
  private val u43Pixels = setOf(63 to 25, 61 to 59, 60 to 60)

  private fun ComposeUiTest.differingPixelSet(): Set<Pair<Int, Int>> {
    val a = onNodeWithTag("native").captureToImage().toPixelMap()
    val b = onNodeWithTag("guest").captureToImage().toPixelMap()
    return buildSet { for (y in 0 until a.height) for (x in 0 until a.width) if (a[x, y] != b[x, y]) add(x to y) }
  }

  /**
   * U43 CONTROL, PINNED (KNOWN_BUGS U43): the SAME native panel in both slots, no guest at all, differs in the SAME three
   * pixels by the same largest channel difference. So the difference is not the guest's or the host's: it is between two
   * identical native draws at the two places in the test's Row (Compose/Skia's anti-aliasing), which no renderer can fix.
   */
  @Test fun u43ControlNativeTwice() = runComposeUiTest {
    val frames = mutableListOf<Pair<String, Int>>()
    mainClock.autoAdvance = false
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { NativeStaticRoundedBoxPanel() }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { NativeStaticRoundedBoxPanel() }
        }
      }
    }
    repeat(3) { mainClock.advanceTimeByFrame() }
    compare("u43-control", frames)
    println("U43 CONTROL native twice: $frames; largest ${maxChannel["u43-control"]}")
    assertEquals(u43Pixels, differingPixelSet(), "the same three pixels as the guest's")
    assertEquals(8, maxChannel.getValue("u43-control"))
  }

  /** The same box sized by an animated `Dp` at rest: the same 3 pixels, so animation is not the cause. */
  @Test fun aRoundedBoxSizedByAnAnimatedDpAtRestDiffersByTheSameThreePixels() = runComposeUiTest {
    val frames = mutableListOf<Pair<String, Int>>()
    mainClock.autoAdvance = false
    val host = guestOnHost { GuestAnimatedSizeAtRestPanel() }.also(guests::add)
    mount(host) { NativeAnimatedSizeAtRestPanel() }
    compare("bisect-animated-at-rest", frames)
    println("BISECT animated-size-at-rest rounded box, no layer, native vs guest: $frames; largest channel difference ${maxChannel["bisect-animated-at-rest"]}")
    assertTrue(frames.single().second in 1..10, "the difference changed: $frames")
  }

  /**
   * M1 (c): a `transitionSpec` that branches on the segment's `initialState` (two springs, so no tween is swapped on
   * interruption), changed A to B and, mid-flight, B to C. Compose's segment is previous target to new target, as
   * the guest's: the frames agree.
   */
  @Test fun aSegmentDependentSpringSpecRetargetedMidFlightMatchesNative() = runComposeUiTest {
    val (frames, crossed) = retargetSchedule(
      { NativeSegmentSpecPanel(it) },
      { GuestSegmentSpecPanel(it) },
      midFlight,
      "segment",
    )
    println("SEGMENT-DEPENDENT spring spec A->B->C, guest vs native: $frames")
    assertAllEqual(frames)
    assertEquals(0, crossed, "change batches while the host retargeted")
  }

  @Test fun keyframesAnimateLikeNative() = runComposeUiTest {
    flipCase({ NativeKeyframesPanel(it) }, { GuestKeyframesPanel(it) }, times, "keyframes")
  }

  /** M2: keyframes with a delay, an `atFraction` entry and a FastOutSlowIn entry easing. */
  @Test fun keyframesDelayFractionAndEntryEasingAnimateLikeNative() = runComposeUiTest {
    flipCase({ NativeKeyframesParametersPanel(it) }, { GuestKeyframesParametersPanel(it) }, listOf(16L, 48L, 96L, 192L, 304L, 450L, 560L, 2_000L), "keyframes-parameters")
  }

  /** M2: keyframes of Dp and Color values, on the host. */
  @Test fun dpAndColorKeyframesAnimateLikeNative() = runComposeUiTest {
    flipCase({ NativeKeyframesDpColorPanel(it) }, { GuestKeyframesDpColorPanel(it) }, times, "keyframes-dp-color")
  }

  @Test fun repeatableAnimatesLikeNative() = runComposeUiTest {
    flipCase({ NativeRepeatablePanel(it) }, { GuestRepeatablePanel(it) }, listOf(16L, 100L, 200L, 250L, 400L, 600L, 2_000L), "repeatable")
  }

  /** M2: `repeatable` with Reverse, a tween delay and a FastForward start offset. */
  @Test fun repeatableReverseDelayAndFastForwardAnimateLikeNative() = runComposeUiTest {
    flipCase(
      { NativeRepeatableParametersPanel(it) },
      { GuestRepeatableParametersPanel(it) },
      listOf(16L, 60L, 100L, 160L, 240L, 330L, 480L, 700L, 2_000L),
      "repeatable-parameters",
    )
  }

  /** M2: `transition.animateDp`. */
  @Test fun aTransitionDpAnimatesLikeNative() = runComposeUiTest {
    flipCase({ NativeTransitionDpPanel(it) }, { GuestTransitionDpPanel(it) }, times, "transition-dp")
  }

  /** Flips an `expanded` flag on a native panel and a guest panel and compares them at each of [at] ms. */
  private fun ComposeUiTest.flipCase(
    native: @Composable (Boolean) -> Unit,
    guest: @Composable (Boolean) -> Unit,
    at: List<Long>,
    prefix: String,
  ) {
    mainClock.autoAdvance = false
    val nativeFlag = mutableStateOf(false)
    val guestFlag = mutableStateOf(false)
    val host = guestOnHost { guest(guestFlag.value) }.also(guests::add)
    mount(host) { native(nativeFlag.value) }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("$prefix-start", frames)
    nativeFlag.value = true
    guestFlag.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtStart = host.wire.size
    steps(host, at, frames, prefix)
    assertAllEqual(frames)
    assertEquals(0, host.wire.size - wireAtStart, "change batches that crossed the bridge while the host animated")
  }

  @Test fun anInfiniteTransitionRunsOnTheHostAndSendsNothing() = runComposeUiTest {
    infiniteCase({ NativeInfinitePanel() }, { GuestInfinitePanel() }, "infinite")
  }

  /** M2: an infinite spec with a Delay start offset. */
  @Test fun anInfiniteSpecWithADelayOffsetRunsLikeNative() = runComposeUiTest {
    infiniteCase({ NativeInfiniteOffsetPanel() }, { GuestInfiniteOffsetPanel() }, "infinite-offset")
  }

  private fun ComposeUiTest.infiniteCase(native: @Composable () -> Unit, guest: @Composable () -> Unit, prefix: String) {
    mainClock.autoAdvance = false
    val host = guestOnHost { guest() }.also(guests::add)
    mount(host) { native() }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("$prefix-start", frames)
    val wireAtStart = host.wire.size
    steps(host, listOf(16L, 100L, 160L, 200L, 400L, 500L, 800L, 1_234L, 3_000L), frames, prefix)
    assertAllEqual(frames)
    assertEquals(0, host.wire.size - wireAtStart, "change batches that crossed the bridge while the infinite transition ran")
  }

  /**
   * L4: this does NOT restart a guest: native and guest panels are both mounted 1,000 ms into the test's clock, so
   * the infinite transition starts from its initial values on each side and they agree from there. (A guest restart
   * in the product is a new composition on the host, which starts the same way.)
   */
  @Test fun anInfiniteTransitionMountedLateStartsFromItsInitialValues() = runComposeUiTest {
    mainClock.autoAdvance = false
    val mounted = mutableStateOf(false)
    val host = guestOnHost { GuestInfinitePanel() }.also(guests::add)
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { if (mounted.value) NativeInfinitePanel() }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { if (mounted.value) host.root.Render(null) }
        }
      }
    }
    mainClock.advanceTimeBy(1_000)
    mounted.value = true
    Snapshot.sendApplyNotifications()
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pumpAt(host)
    }
    val frames = mutableListOf<Pair<String, Int>>()
    steps(host, listOf(16L, 150L, 400L, 700L), frames, "late")
    assertAllEqual(frames)
  }
}

/** [NativeTransitionPanel] and [GuestTransitionPanel] on an `Int` state (0 is collapsed), for the schedule runner. */
@Composable
private fun NativeTransitionPanelAsInt(step: Int) = NativeTransitionPanel(step != 0)

@Composable
private fun GuestTransitionPanelAsInt(step: Int) = GuestTransitionPanel(step != 0)
