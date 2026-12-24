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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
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
import dev.keliver.compose.core.composeui.samples.guest.AnimatedContentDefaultPanel as GuestAnimatedContentDefaultPanel
import dev.keliver.compose.core.composeui.samples.guest.AnimatedContentEffectsPanel as GuestAnimatedContentEffectsPanel
import dev.keliver.compose.core.composeui.samples.guest.AnimatedContentHostStatePanel as GuestAnimatedContentHostStatePanel
import dev.keliver.compose.core.composeui.samples.guest.AnimatedContentSeveralChildrenPanel as GuestAnimatedContentSeveralChildrenPanel
import dev.keliver.compose.core.composeui.samples.guest.AnimatedContentSizePanel as GuestAnimatedContentSizePanel
import dev.keliver.compose.core.composeui.samples.guest.AnimatedContentSlidePanel as GuestAnimatedContentSlidePanel
import dev.keliver.compose.core.composeui.samples.guest.CrossfadePanel as GuestCrossfadePanel
import dev.keliver.compose.core.composeui.samples.guest.SlideContainerOffsetPanel as GuestSlideContainerOffsetPanel
import dev.keliver.compose.core.composeui.samples.guest.SlideVisibilityPanel as GuestSlideVisibilityPanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedContentDefaultPanel as NativeAnimatedContentDefaultPanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedContentEffectsPanel as NativeAnimatedContentEffectsPanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedContentHostStatePanel as NativeAnimatedContentHostStatePanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedContentSeveralChildrenPanel as NativeAnimatedContentSeveralChildrenPanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedContentSizePanel as NativeAnimatedContentSizePanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedContentSlidePanel as NativeAnimatedContentSlidePanel
import dev.keliver.compose.core.composeui.samples.native.CrossfadePanel as NativeCrossfadePanel
import dev.keliver.compose.core.composeui.samples.native.SlideContainerOffsetPanel as NativeSlideContainerOffsetPanel
import dev.keliver.compose.core.composeui.samples.native.SlideVisibilityPanel as NativeSlideVisibilityPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-20c (docs/COMPOSE_GENERATOR_DESIGN.md §36): `AnimatedContent` and `Crossfade`, native Compose and the guest side
 * by side on the test's clock, driven frame by frame (clock stopped). Every captured frame must be identical, and after
 * the batch that carries the new target nothing may cross the bridge while the host animates.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class AnimatedContentSameSourceTest {
  private val guests = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    guests.forEach { it.close() }
    guests.clear()
  }

  private val features = setOf(KeliverHostFeatures.ANIMATED_CONTENT_1)

  private fun start(features: Set<String> = this.features, guest: @Composable () -> Unit): GuestOnHost =
    guestOnHost { CompositionLocalProvider(LocalHostFeatures provides features) { guest() } }.also(guests::add)

  private fun ComposeUiTest.pumpAt(host: GuestOnHost) = host.pump(mainClock.currentTime * 1_000_000)

  private fun ComposeUiTest.mount(host: () -> GuestOnHost, native: @Composable () -> Unit) {
    setContent {
      Row {
        // Clipped: a panel that slides out of its tile would be drawn into the other one's.
        Box(Modifier.size(200.dp, 240.dp).clipToBounds().testTag("native")) { native() }
        Box(Modifier.size(200.dp, 240.dp).clipToBounds().testTag("guest")) { host().root.Render(null) }
      }
    }
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pumpAt(host())
    }
  }

  private sealed interface Event {
    class Set(val step: Int) : Event

    class At(val ms: Long) : Event
  }

  private fun ComposeUiTest.compare(label: String, frames: MutableList<Pair<String, Int>>) {
    val native = onNodeWithTag("native").captureToImage()
    val guest = onNodeWithTag("guest").captureToImage()
    frames += label to differingPixels(native, guest, "ms4-20c/$label-diff.png")
  }

  /** Runs [events] on a native and a guest panel following the same step; returns the frames and the batches after the last change. */
  private fun ComposeUiTest.schedule(
    native: @Composable (Int) -> Unit,
    guest: @Composable (Int) -> Unit,
    events: List<Event>,
    prefix: String,
  ): Pair<List<Pair<String, Int>>, Int> {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val host = start { guest(guestStep.value) }
    mount({ host }) { native(nativeStep.value) }
    val frames = mutableListOf<Pair<String, Int>>()
    compare("$prefix-start", frames)
    var wireAfterLastChange = -1
    var elapsed = 0L
    for (e in events) {
      when (e) {
        is Event.Set -> {
          nativeStep.value = e.step
          guestStep.value = e.step
          Snapshot.sendApplyNotifications()
          pumpAt(host)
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

  private fun assertAllEqual(frames: List<Pair<String, Int>>) =
    assertEquals(frames.map { it.first to 0 }, frames, "pixels that differ between native Compose and the guest, by frame")

  private val oneChange = listOf(Event.Set(1), Event.At(16), Event.At(96), Event.At(192), Event.At(304), Event.At(400), Event.At(2_000))

  /** The target changes again before the host has finished: Compose keeps the outgoing contents of both changes. */
  private val changedAgain = listOf(
    Event.Set(1),
    Event.At(16),
    Event.At(120),
    Event.Set(2),
    Event.At(16),
    Event.At(96),
    Event.At(192),
    Event.At(400),
    Event.At(2_000),
  )

  private fun check(result: Pair<List<Pair<String, Int>>, Int>) {
    assertAllEqual(result.first)
    assertEquals(0, result.second, "change batches that crossed the bridge while the host animated")
  }

  @Test fun animatedContentWithTheDefaultTransitionMatchesNative() = runComposeUiTest {
    check(schedule({ NativeAnimatedContentDefaultPanel(it) }, { GuestAnimatedContentDefaultPanel(it) }, oneChange, "default"))
  }

  @Test fun animatedContentWithSlideIntoContainerMatchesNative() = runComposeUiTest {
    check(schedule({ NativeAnimatedContentSlidePanel(it) }, { GuestAnimatedContentSlidePanel(it) }, oneChange, "slide"))
  }

  /** §48: in and out again, so the enter and the exit offsets are both compared; the lambdas are the guest's, evaluated on the host as lines. */
  private val inAndOut = oneChange + Event.Set(2) + oneChange.drop(1)

  @Test fun slidesWithOffsetLambdasMatchNative() = runComposeUiTest {
    check(schedule({ NativeSlideVisibilityPanel(it) }, { GuestSlideVisibilityPanel(it) }, inAndOut, "slide-offsets"))
  }

  @Test fun containerSlidesWithOffsetLambdasMatchNative() = runComposeUiTest {
    check(schedule({ NativeSlideContainerOffsetPanel(it) }, { GuestSlideContainerOffsetPanel(it) }, inAndOut, "slide-container-offsets"))
  }

  @Test fun animatedContentWithASizeTransformMatchesNative() = runComposeUiTest {
    check(schedule({ NativeAnimatedContentSizePanel(it) }, { GuestAnimatedContentSizePanel(it) }, oneChange, "size"))
  }

  @Test fun crossfadeMatchesNative() = runComposeUiTest {
    check(schedule({ NativeCrossfadePanel(it) }, { GuestCrossfadePanel(it) }, oneChange, "crossfade"))
  }

  @Test fun contentKeyedByAStateThatChangesAgainKeepsBothContentsLikeNative() = runComposeUiTest {
    check(schedule({ NativeAnimatedContentSlidePanel(it) }, { GuestAnimatedContentSlidePanel(it) }, changedAgain, "again-slide"))
  }

  @Test fun defaultTransitionChangedAgainMatchesNative() = runComposeUiTest {
    check(schedule({ NativeAnimatedContentDefaultPanel(it) }, { GuestAnimatedContentDefaultPanel(it) }, changedAgain, "again-default"))
  }

  @Test fun crossfadeChangedAgainMatchesNative() = runComposeUiTest {
    check(schedule({ NativeCrossfadePanel(it) }, { GuestCrossfadePanel(it) }, changedAgain, "again-crossfade"))
  }

  /**
   * The guest restarts mid-transition: the new guest's first composition shows its content at once (a restart is a new
   * composition, as in a native `key(restart)`), and nothing is left of the old transition.
   */
  @Test fun aGuestRestartedMidTransitionShowsItsContentAtOnceLikeANewComposition() = runComposeUiTest {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val restarts = mutableStateOf(0)
    val first = start { GuestAnimatedContentSlidePanel(guestStep.value) }
    val current = mutableStateOf(first)
    mount({ current.value }, { key(restarts.value) { NativeAnimatedContentSlidePanel(nativeStep.value) } })
    nativeStep.value = 1
    guestStep.value = 1
    Snapshot.sendApplyNotifications()
    pumpAt(first)
    mainClock.advanceTimeBy(120)
    pumpAt(first)
    // Restart: a new guest on the same step; the native side composes anew at that step.
    first.close()
    guests.remove(first)
    val second = start { GuestAnimatedContentSlidePanel(guestStep.value) }
    current.value = second
    restarts.value++
    Snapshot.sendApplyNotifications()
    val frames = mutableListOf<Pair<String, Int>>()
    for (at in listOf(0L, 16L, 96L, 400L)) {
      mainClock.advanceTimeBy(maxOf(at, 16))
      pumpAt(second)
      compare("restart-${at}ms", frames)
    }
    assertAllEqual(frames)
    assertTrue(second.wire.size <= 2, "the new guest sent its first batch only: ${second.wire.size}")
  }

  /**
   * H1 (review of #415): the leaving content keeps its HOST state through its exit: a column scrolled by a guest command
   * and an infinite alpha pulse. Warm-up frames first (the scroll lands), then the change.
   */
  @Test fun leavingContentKeepsItsHostStateThroughTheExitLikeNative() = runComposeUiTest {
    val events = listOf(Event.At(100), Event.At(200), Event.Set(1), Event.At(16), Event.At(96), Event.At(192), Event.At(304), Event.At(400), Event.At(2_000))
    check(schedule({ NativeAnimatedContentHostStatePanel(it) }, { GuestAnimatedContentHostStatePanel(it) }, events, "host-state"))
  }

  /**
   * KNOWN DIFFERENCE pinned (KNOWN_BUGS U53, review of #415 M3): the target changes back (A to B to A) while the first exit
   * runs. Native reuses the leaving A, scroll position and all; the guest composes a NEW A (new widgets, so new host nodes:
   * unscrolled, then scrolled again by its own command), so frames after the change back differ. Before it they agree.
   */
  @Test fun aChangeBackMidExitBuildsANewAWhereNativeReusesTheLeavingOne() = runComposeUiTest {
    val events = listOf(Event.At(100), Event.At(200), Event.Set(1), Event.At(16), Event.At(120), Event.Set(0), Event.At(16), Event.At(96), Event.At(192), Event.At(400), Event.At(2_000))
    val (frames, _) = schedule({ NativeAnimatedContentHostStatePanel(it) }, { GuestAnimatedContentHostStatePanel(it) }, events, "host-state-back")
    assertAllEqual(frames.take(5))
    assertTrue(frames.drop(5).any { it.second > 0 }, "the frames after the change back no longer differ (U53 is closed?): $frames")
  }

  /**
   * M3 (review of #415), a KNOWN DIFFERENCE pinned (KNOWN_BUGS U53): the guest composes only the current content, so its
   * effects start and dispose when the TARGET changes, and A to B to A composes a new A in the guest. Native keeps the
   * leaving A alive and reuses it on the way back. If this test fails, the difference was closed: update U53.
   */
  @Test fun theGuestRestartsAContentThatIsChosenAgainMidExitWhereNativeReusesIt() = runComposeUiTest {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val nativeStarts = mutableIntStateOf(0)
    val nativeDisposes = mutableIntStateOf(0)
    val guestStarts = mutableIntStateOf(0)
    val guestDisposes = mutableIntStateOf(0)
    val host = start { GuestAnimatedContentEffectsPanel(guestStep.value, guestStarts, guestDisposes) }
    mount({ host }) { NativeAnimatedContentEffectsPanel(nativeStep.value, nativeStarts, nativeDisposes) }
    fun step(value: Int, afterMs: Long) {
      nativeStep.value = value
      guestStep.value = value
      Snapshot.sendApplyNotifications()
      pumpAt(host)
      mainClock.advanceTimeBy(afterMs)
      pumpAt(host)
    }
    step(1, 120)
    // The target changed: native's A is still on screen (its exit runs), the guest's A is already disposed.
    assertEquals(0, nativeDisposes.intValue, "native disposes A when its exit is over")
    assertEquals(1, guestDisposes.intValue, "the guest disposes A when the target changes")
    step(0, 16)
    assertEquals(2, nativeStarts.intValue, "native reuses A: only A and B started")
    assertEquals(3, guestStarts.intValue, "the guest composes a new A")
    mainClock.advanceTimeBy(2_000)
    pumpAt(host)
  }

  @Test fun aHostWithoutTheFeatureLaysTheContentOutAsAnAnimatedContentDoes() = runComposeUiTest {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val host = start(features = emptySet()) { GuestAnimatedContentSeveralChildrenPanel(guestStep.value) }
    mount({ host }) { NativeAnimatedContentSeveralChildrenPanel(nativeStep.value) }
    guestStep.value = 1
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    mainClock.advanceTimeBy(16)
    pumpAt(host)
    val atOnce = onNodeWithTag("guest").captureToImage()
    nativeStep.value = 1
    mainClock.advanceTimeBy(5_000)
    val settled = onNodeWithTag("native").captureToImage()
    assertEquals(0, differingPixels(settled, atOnce, "ms4-20c/nofeature-diff.png"))
  }
}
