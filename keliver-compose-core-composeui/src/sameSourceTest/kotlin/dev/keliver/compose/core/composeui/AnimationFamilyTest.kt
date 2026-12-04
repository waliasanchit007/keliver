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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import dev.keliver.compose.core.composeui.samples.guest.InfinitePanel as GuestInfinitePanel
import dev.keliver.compose.core.composeui.samples.guest.KeyframesPanel as GuestKeyframesPanel
import dev.keliver.compose.core.composeui.samples.guest.RepeatablePanel as GuestRepeatablePanel
import dev.keliver.compose.core.composeui.samples.guest.ThreeStatePanel as GuestThreeStatePanel
import dev.keliver.compose.core.composeui.samples.guest.TransitionPanel as GuestTransitionPanel
import dev.keliver.compose.core.composeui.samples.native.InfinitePanel as NativeInfinitePanel
import dev.keliver.compose.core.composeui.samples.native.KeyframesPanel as NativeKeyframesPanel
import dev.keliver.compose.core.composeui.samples.native.RepeatablePanel as NativeRepeatablePanel
import dev.keliver.compose.core.composeui.samples.native.ThreeStateAsStatePanel as NativeThreeStateAsStatePanel
import dev.keliver.compose.core.composeui.samples.native.ThreeStatePanel as NativeThreeStatePanel
import dev.keliver.compose.core.composeui.samples.native.TransitionPanel as NativeTransitionPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-20b: the animation family, native Compose and the guest side by side on the test's clock, which the test
 * drives frame by frame (clock stopped). Every captured frame must be identical, and nothing may cross the bridge
 * while the host animates. The round-trip cases (docs/COMPOSE_GENERATOR_DESIGN.md §10, "MS4-20b: what the host
 * owns") change the guest's state twice before the guest is pumped, or mid-animation.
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

  @Test fun transitionAnimatesLikeNativeAndSendsNothingWhileItRuns() = runComposeUiTest {
    mainClock.autoAdvance = false
    var native by mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestTransitionPanel(guest.value) }.also(guests::add)
    mount(host) { NativeTransitionPanel(native) }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("transition-start", frames)
    native = true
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
    var native by mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestTransitionPanel(guest.value) }.also(guests::add)
    mount(host) { NativeTransitionPanel(native) }
    val frames = mutableListOf<Pair<String, Int>>()
    native = true
    guest.value = true
    native = false
    guest.value = false
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    steps(host, times, frames, "collapse")
    assertAllEqual(frames)
  }

  /**
   * The SAME known divergence for a change to a third state (see the next test and design §26): native Compose's
   * transition retargets differently from `animateFloatAsState`, which the host runs. Frames before the change and
   * the end frame agree; the middle of the second animation differs (about 9,100 pixels at 96 to 400 ms).
   */
  @Test fun aTargetChangedToAThirdStateMidAnimationDiffersFromNativeInTheMiddleOnly() = runComposeUiTest {
    mainClock.autoAdvance = false
    var native by mutableStateOf(0)
    val guest = mutableStateOf(0)
    val host = guestOnHost { GuestThreeStatePanel(guest.value) }.also(guests::add)
    mount(host) { NativeThreeStatePanel(native) }
    val frames = mutableListOf<Pair<String, Int>>()
    native = 1
    guest.value = 1
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    steps(host, listOf(16L, 160L), frames, "third-a")
    assertAllEqual(frames)
    native = 2
    guest.value = 2
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtSecond = host.wire.size
    val after = mutableListOf<Pair<String, Int>>()
    steps(host, listOf(16L, 96L, 192L, 400L), after, "third-b")
    assertTrue(after.any { it.second > 0 }, "the divergence this test pins is gone: $after; make it a plain equality test")
    steps(host, listOf(2_000L), after, "third-end")
    assertEquals(0, after.last().second, "the end frames agree")
    assertEquals(0, host.wire.size - wireAtSecond, "change batches while the host retargeted")
  }

  /**
   * Where the divergence below comes from: native Compose against itself. The same three-state schedule on a
   * native `updateTransition` and on a native `animateFloatAsState` (what the host runs) differs mid-flight.
   */
  @Test fun nativeTransitionAndNativeAnimateAsStateDifferOnAMidFlightRetarget() = runComposeUiTest {
    mainClock.autoAdvance = false
    var step by mutableStateOf(0)
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { NativeThreeStatePanel(step) }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { NativeThreeStateAsStatePanel(step) }
        }
      }
    }
    repeat(3) { mainClock.advanceTimeByFrame() }
    val frames = mutableListOf<Pair<String, Int>>()
    step = 1
    mainClock.advanceTimeByFrame()
    var elapsed = 16L
    for (at in listOf(160L)) {
      mainClock.advanceTimeBy(at - elapsed)
      elapsed = at
    }
    step = 2
    elapsed = 0L
    for (at in listOf(16L, 96L, 192L, 400L, 2_000L)) {
      mainClock.advanceTimeBy(at - elapsed)
      elapsed = at
      compare("native-self-${at}ms", frames)
    }
    println("native transition vs native animateFloatAsState after a mid-flight retarget: $frames")
    assertTrue(frames.any { it.second > 0 }, "no difference: the divergence is the guest's, not native's: $frames")
    assertEquals(0, frames.last().second)
  }

  /** A to B, settled, then back to A: the ordinary round trip agrees with native frame by frame. */
  @Test fun aTargetChangedBackAfterTheAnimationSettledMatchesNative() = runComposeUiTest {
    mainClock.autoAdvance = false
    var native by mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestTransitionPanel(guest.value) }.also(guests::add)
    mount(host) { NativeTransitionPanel(native) }
    val frames = mutableListOf<Pair<String, Int>>()
    native = true
    guest.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    steps(host, listOf(2_000L), frames, "settled-a")
    native = false
    guest.value = false
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    steps(host, listOf(16L, 96L, 192L, 400L, 2_000L), frames, "settled-b")
    assertAllEqual(frames)
  }

  /**
   * A KNOWN DIVERGENCE, pinned (docs/COMPOSE_GENERATOR_DESIGN.md §25): the target goes back to the state the
   * transition started from before the animation has settled (A to B to A). Native Compose's transition
   * treats that as returning to its `currentState`, and its frames differ from the host's `animate*AsState`
   * retarget in the middle of the second animation. The frames before the change and the end frame agree.
   */
  @Test fun aTargetChangedBackMidAnimationDiffersFromNativeInTheMiddleOnly() = runComposeUiTest {
    mainClock.autoAdvance = false
    var native by mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestTransitionPanel(guest.value) }.also(guests::add)
    mount(host) { NativeTransitionPanel(native) }
    val before = mutableListOf<Pair<String, Int>>()
    native = true
    guest.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    steps(host, listOf(16L, 160L), before, "back-a")
    assertAllEqual(before)
    native = false
    guest.value = false
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtSecond = host.wire.size
    val after = mutableListOf<Pair<String, Int>>()
    steps(host, listOf(96L, 192L), after, "back-b")
    assertTrue(after.any { it.second > 0 }, "the divergence this test pins is gone: $after; make it a plain equality test")
    steps(host, listOf(2_000L), after, "back-end")
    assertEquals(0, after.last().second, "the end frames agree")
    assertEquals(0, host.wire.size - wireAtSecond, "change batches while the host retargeted")
  }

  @Test fun keyframesAnimateLikeNative() = runComposeUiTest {
    mainClock.autoAdvance = false
    var native by mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestKeyframesPanel(guest.value) }.also(guests::add)
    mount(host) { NativeKeyframesPanel(native) }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("keyframes-start", frames)
    native = true
    guest.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtStart = host.wire.size
    steps(host, times, frames, "keyframes")
    assertAllEqual(frames)
    assertEquals(0, host.wire.size - wireAtStart, "change batches that crossed the bridge while the host animated")
  }

  @Test fun repeatableAnimatesLikeNative() = runComposeUiTest {
    mainClock.autoAdvance = false
    var native by mutableStateOf(false)
    val guest = mutableStateOf(false)
    val host = guestOnHost { GuestRepeatablePanel(guest.value) }.also(guests::add)
    mount(host) { NativeRepeatablePanel(native) }
    val frames = mutableListOf<Pair<String, Int>>()
    native = true
    guest.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtStart = host.wire.size
    steps(host, listOf(16L, 100L, 200L, 250L, 400L, 600L, 2_000L), frames, "repeatable")
    assertAllEqual(frames)
    assertEquals(0, host.wire.size - wireAtStart, "change batches that crossed the bridge while the host animated")
  }

  @Test fun anInfiniteTransitionRunsOnTheHostAndSendsNothing() = runComposeUiTest {
    mainClock.autoAdvance = false
    val host = guestOnHost { GuestInfinitePanel() }.also(guests::add)
    mount(host) { NativeInfinitePanel() }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("infinite-start", frames)
    val wireAtStart = host.wire.size
    steps(host, listOf(16L, 100L, 200L, 400L, 500L, 800L, 1_234L, 3_000L), frames, "infinite")
    assertAllEqual(frames)
    assertEquals(0, host.wire.size - wireAtStart, "change batches that crossed the bridge while the infinite transition ran")
  }

  /**
   * A guest restart (a new composition of the same screen) starts the infinite transition again from its initial
   * values, as a Compose process restart does: a native panel and a guest mounted late agree frame by frame from there.
   */
  @Test fun anInfiniteTransitionStartsAgainWhenTheGuestRestarts() = runComposeUiTest {
    mainClock.autoAdvance = false
    var mounted by mutableStateOf(false)
    lateinit var host: GuestOnHost
    host = guestOnHost { GuestInfinitePanel() }.also(guests::add)
    setContent {
      MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { if (mounted) NativeInfinitePanel() }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { if (mounted) host.root.Render(null) }
        }
      }
    }
    mainClock.advanceTimeBy(1_000)
    mounted = true
    Snapshot.sendApplyNotifications()
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pumpAt(host)
    }
    val frames = mutableListOf<Pair<String, Int>>()
    steps(host, listOf(16L, 150L, 400L, 700L), frames, "restart")
    assertAllEqual(frames)
  }
}
