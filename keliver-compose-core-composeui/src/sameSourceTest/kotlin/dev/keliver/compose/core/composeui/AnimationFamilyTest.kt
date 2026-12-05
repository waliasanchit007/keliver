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
import dev.keliver.compose.core.composeui.samples.guest.InfiniteOffsetPanel as GuestInfiniteOffsetPanel
import dev.keliver.compose.core.composeui.samples.guest.InfinitePanel as GuestInfinitePanel
import dev.keliver.compose.core.composeui.samples.guest.KeyframesDpColorPanel as GuestKeyframesDpColorPanel
import dev.keliver.compose.core.composeui.samples.guest.KeyframesPanel as GuestKeyframesPanel
import dev.keliver.compose.core.composeui.samples.guest.KeyframesParametersPanel as GuestKeyframesParametersPanel
import dev.keliver.compose.core.composeui.samples.guest.RepeatablePanel as GuestRepeatablePanel
import dev.keliver.compose.core.composeui.samples.guest.RepeatableParametersPanel as GuestRepeatableParametersPanel
import dev.keliver.compose.core.composeui.samples.guest.SegmentSpecPanel as GuestSegmentSpecPanel
import dev.keliver.compose.core.composeui.samples.guest.ThreeStateDefaultSpecPanel as GuestThreeStateDefaultSpecPanel
import dev.keliver.compose.core.composeui.samples.guest.ThreeStatePanel as GuestThreeStatePanel
import dev.keliver.compose.core.composeui.samples.guest.TransitionDpPanel as GuestTransitionDpPanel
import dev.keliver.compose.core.composeui.samples.guest.TransitionPanel as GuestTransitionPanel
import dev.keliver.compose.core.composeui.samples.native.InfiniteOffsetPanel as NativeInfiniteOffsetPanel
import dev.keliver.compose.core.composeui.samples.native.InfinitePanel as NativeInfinitePanel
import dev.keliver.compose.core.composeui.samples.native.KeyframesDpColorPanel as NativeKeyframesDpColorPanel
import dev.keliver.compose.core.composeui.samples.native.KeyframesPanel as NativeKeyframesPanel
import dev.keliver.compose.core.composeui.samples.native.KeyframesParametersPanel as NativeKeyframesParametersPanel
import dev.keliver.compose.core.composeui.samples.native.RepeatablePanel as NativeRepeatablePanel
import dev.keliver.compose.core.composeui.samples.native.RepeatableParametersPanel as NativeRepeatableParametersPanel
import dev.keliver.compose.core.composeui.samples.native.SegmentSpecPanel as NativeSegmentSpecPanel
import dev.keliver.compose.core.composeui.samples.native.ThreeStateDefaultSpecPanel as NativeThreeStateDefaultSpecPanel
import dev.keliver.compose.core.composeui.samples.native.ThreeStatePanel as NativeThreeStatePanel
import dev.keliver.compose.core.composeui.samples.native.TransitionDpPanel as NativeTransitionDpPanel
import dev.keliver.compose.core.composeui.samples.native.TransitionPanel as NativeTransitionPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-20b: the animation family, native Compose and the guest side by side on the test's clock, which the test
 * drives frame by frame (clock stopped). Every captured frame must be identical, and nothing may cross the bridge
 * while the host animates. The round-trip cases (docs/COMPOSE_GENERATOR_DESIGN.md §27, "Who owns each value") change
 * the guest's state twice before the guest is pumped, or mid-animation. The two PINNED DIVERGENCES (a tween or other
 * non-spring spec retargeted mid-flight) assert that some frame differs, so they fail when the divergence is fixed.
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

  private fun ComposeUiTest.compare(label: String, frames: MutableList<Pair<String, Int>>) {
    val native = onNodeWithTag("native").captureToImage()
    val guest = onNodeWithTag("guest").captureToImage()
    frames += label to differingPixels(native, guest, "ms4-20b/$label-diff.png")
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

  /**
   * H1 (review of #387), the MECHANISM, native against native: Compose's transition replaces a non-spring spec
   * with a spring (`interruptionSpec`) when the target changes while the value is moving, keeping the velocity.
   * An `Animatable` that does the same agrees with the transition at every frame but one (see
   * [assertInterruptionResidual]).
   */
  @Test fun aNativeTransitionIsAnAnimatableThatSwitchesToASpringOnInterruption() = runComposeUiTest {
    mainClock.autoAdvance = false
    val step = mutableStateOf(0)
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { NativeThreeStatePanel(step.value) }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { ThreeStateInterruptionSpringPanel(step.value) }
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
          compare("mechanism-${frames.size}-${e.ms}ms", frames)
        }
      }
    }
    println("MECHANISM native transition vs native interruption-spring Animatable (velocity kept): $frames")
    assertInterruptionResidual(frames)
  }

  /**
   * What the two mechanism tests measured (MS4-20b fix round): with the interruption spring, every frame equals the
   * transition's EXCEPT the first one after the change that is not at the very start (96 ms: 9,124 px, the same with
   * the velocity kept or zeroed). The 192 ms and 400 ms frames, where the tween retarget differs by 9,126 px, now
   * agree. So the substitution explains the lasting difference; a one-frame residual in the early frames is
   * UNEXPLAINED (the spring's own start in the transition). Pinned as measured.
   */
  private fun assertInterruptionResidual(frames: List<Pair<String, Int>>) {
    assertEquals(0, frames[0].second)
    assertEquals(0, frames[1].second)
    assertEquals(0, frames[2].second)
    assertTrue(frames[3].second > 0, "the early-frame residual is gone: $frames; the mechanism is then exact (make this an equality test)")
    assertEquals(0, frames[4].second)
    assertEquals(0, frames[5].second)
    assertEquals(0, frames[6].second)
  }

  /** The same, with the interruption spring started at ZERO velocity instead of the tween's current velocity. */
  @Test fun aNativeTransitionIsAnAnimatableThatSwitchesToASpringFromRestOnInterruption() = runComposeUiTest {
    mainClock.autoAdvance = false
    val step = mutableStateOf(0)
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { NativeThreeStatePanel(step.value) }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { ThreeStateInterruptionSpringPanel(step.value, keepVelocity = false) }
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
          compare("mechanism0-${frames.size}-${e.ms}ms", frames)
        }
      }
    }
    println("MECHANISM native transition vs native interruption-spring Animatable (zero velocity): $frames")
    assertInterruptionResidual(frames)
  }

  /** The control for the test above: the same schedule on `animateFloatAsState` (what the host runs) differs. */
  @Test fun nativeTransitionAndNativeAnimateAsStateDifferOnAMidFlightRetarget() = runComposeUiTest {
    mainClock.autoAdvance = false
    val step = mutableStateOf(0)
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { NativeThreeStatePanel(step.value) }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { ThreeStateAsStatePanel(step.value) }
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
          compare("native-self-${frames.size}-${e.ms}ms", frames)
        }
      }
    }
    println("native transition vs native animateFloatAsState after a mid-flight retarget: $frames")
    assertTrue(frames.any { it.second > 0 }, "no difference: the control no longer shows the divergence: $frames")
    assertEquals(0, frames.last().second)
  }

  /**
   * PINNED DIVERGENCE (accepted for 0.5.0; design §27): a non-spring spec (here `tween(400)`) retargeted while the
   * value is moving. The middle of the second animation differs from native's transition; the frames before the
   * change and the end frame agree. A target change that is not mid-flight agrees (the next test).
   */
  @Test fun aTweenRetargetedMidFlightDiffersFromNativeInTheMiddleOnly() = runComposeUiTest {
    val (frames, crossed) = retargetSchedule(
      { NativeThreeStatePanel(it) },
      { GuestThreeStatePanel(it) },
      midFlight,
      "tween-retarget",
    )
    val before = frames.take(2)
    val after = frames.drop(2)
    assertAllEqual(before)
    assertTrue(after.dropLast(1).any { it.second > 0 }, "the divergence this test pins is gone: $after; make it a plain equality test")
    assertEquals(0, after.last().second, "the end frames agree")
    assertEquals(0, crossed, "change batches while the host retargeted")
  }

  /** The same pin for a change back to the starting state (A to B to A). */
  @Test fun aTargetChangedBackMidFlightDiffersFromNativeInTheMiddleOnly() = runComposeUiTest {
    val (frames, _) = retargetSchedule(
      { NativeThreeStatePanel(it) },
      { GuestThreeStatePanel(it) },
      listOf(Event.Set(1), Event.At(16), Event.At(160), Event.Set(0), Event.At(96), Event.At(192), Event.At(2_000)),
      "back",
    )
    assertAllEqual(frames.take(2))
    assertTrue(frames.drop(2).dropLast(1).any { it.second > 0 }, "the divergence this test pins is gone: $frames")
    assertEquals(0, frames.last().second, "the end frames agree")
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
   * M1/H1 (b): the DEFAULT spec is a spring. A spring retargeted mid-flight keeps its velocity in both Compose's
   * transition and the host's `animate*AsState`, so the common case (no `transitionSpec`) has no divergence.
   */
  @Test fun theDefaultSpringRetargetedMidFlightMatchesNative() = runComposeUiTest {
    val (frames, crossed) = retargetSchedule(
      { NativeThreeStateDefaultSpecPanel(it) },
      { GuestThreeStateDefaultSpecPanel(it) },
      midFlight,
      "default-spring",
    )
    println("DEFAULT SPRING mid-flight retarget, guest vs native: $frames")
    assertAllEqual(frames)
    assertEquals(0, crossed, "change batches while the host retargeted")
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
