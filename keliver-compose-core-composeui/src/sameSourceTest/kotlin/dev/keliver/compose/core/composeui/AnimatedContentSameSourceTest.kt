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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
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
import dev.keliver.compose.core.composeui.samples.guest.AnimatedContentSizePanel as GuestAnimatedContentSizePanel
import dev.keliver.compose.core.composeui.samples.guest.AnimatedContentSlidePanel as GuestAnimatedContentSlidePanel
import dev.keliver.compose.core.composeui.samples.guest.CrossfadePanel as GuestCrossfadePanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedContentDefaultPanel as NativeAnimatedContentDefaultPanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedContentSizePanel as NativeAnimatedContentSizePanel
import dev.keliver.compose.core.composeui.samples.native.AnimatedContentSlidePanel as NativeAnimatedContentSlidePanel
import dev.keliver.compose.core.composeui.samples.native.CrossfadePanel as NativeCrossfadePanel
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
        Box(Modifier.size(200.dp, 240.dp).testTag("native")) { native() }
        Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { host().root.Render(null) }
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

  @Test fun aHostWithoutTheFeatureShowsTheTargetContentAtOnce() = runComposeUiTest {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val host = start(features = emptySet()) { GuestAnimatedContentDefaultPanel(guestStep.value) }
    mount({ host }) { NativeAnimatedContentDefaultPanel(nativeStep.value) }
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
