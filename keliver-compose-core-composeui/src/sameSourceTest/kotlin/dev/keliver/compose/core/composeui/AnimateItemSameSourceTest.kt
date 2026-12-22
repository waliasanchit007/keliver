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
import dev.keliver.compose.core.composeui.samples.guest.AnimateItemDefaultPanel as GuestAnimateItemDefaultPanel
import dev.keliver.compose.core.composeui.samples.guest.AnimateItemNullFadesPanel as GuestAnimateItemNullFadesPanel
import dev.keliver.compose.core.composeui.samples.guest.AnimateItemNullPlacementPanel as GuestAnimateItemNullPlacementPanel
import dev.keliver.compose.core.composeui.samples.guest.AnimateItemSpecsPanel as GuestAnimateItemSpecsPanel
import dev.keliver.compose.core.composeui.samples.native.AnimateItemDefaultPanel as NativeAnimateItemDefaultPanel
import dev.keliver.compose.core.composeui.samples.native.AnimateItemNullFadesPanel as NativeAnimateItemNullFadesPanel
import dev.keliver.compose.core.composeui.samples.native.AnimateItemNullPlacementPanel as NativeAnimateItemNullPlacementPanel
import dev.keliver.compose.core.composeui.samples.native.AnimateItemSpecsPanel as NativeAnimateItemSpecsPanel
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-20c (docs/COMPOSE_GENERATOR_DESIGN.md §36.2): `Modifier.animateItem(fadeInSpec, placementSpec, fadeOutSpec)` in a lazy
 * list, native Compose and the guest side by side on the test's clock, driven frame by frame (clock stopped). An item is
 * added, one removed and the rest moved; every captured frame must be identical, and after the batch that carries a change
 * nothing may cross the bridge while the host animates.
 */
@OptIn(ExperimentalTestApi::class)
class AnimateItemSameSourceTest {
  private val guests = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    guests.forEach { it.close() }
    guests.clear()
  }

  private fun ComposeUiTest.pumpAt(host: GuestOnHost) = host.pump(mainClock.currentTime * 1_000_000)

  private fun ComposeUiTest.mount(host: GuestOnHost, native: @Composable () -> Unit) {
    setContent {
      Row {
        Box(Modifier.size(200.dp, 240.dp).testTag("native")) { native() }
        Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { host.root.Render(null) }
      }
    }
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pumpAt(host)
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

  /** Frames after each change; the batches that crossed after the LAST change are returned too. */
  private fun ComposeUiTest.schedule(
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
    compare("$prefix-start", frames)
    var wireAfterChange = -1
    var batchesWhileAnimating = 0
    var elapsed = 0L
    for (e in events) {
      when (e) {
        is Event.Set -> {
          nativeStep.value = e.step
          guestStep.value = e.step
          Snapshot.sendApplyNotifications()
          pumpAt(host)
          wireAfterChange = host.wire.size
          elapsed = 0L
        }
        is Event.At -> {
          mainClock.advanceTimeBy(e.ms - elapsed)
          elapsed = e.ms
          pumpAt(host)
          compare("$prefix-${frames.size}-${e.ms}ms", frames)
          // Batches sent since the change (the guest was never asked for anything: the host runs the animation).
          if (wireAfterChange >= 0) batchesWhileAnimating = maxOf(batchesWhileAnimating, host.wire.size - wireAfterChange)
        }
      }
    }
    return frames to batchesWhileAnimating
  }

  private fun assertAllEqual(frames: List<Pair<String, Int>>) =
    assertEquals(frames.map { it.first to 0 }, frames, "pixels that differ between native Compose and the guest, by frame")

  private fun check(result: Pair<List<Pair<String, Int>>, Int>) {
    assertAllEqual(result.first)
    assertEquals(0, result.second, "change batches that crossed the bridge while the host animated")
  }

  /** Added (step 1), removed (step 2), then the rest moved (step 3), each watched until it has settled. */
  private val addRemoveMove = buildList {
    for (step in 1..3) {
      add(Event.Set(step))
      for (ms in listOf(16L, 96L, 192L, 304L, 400L, 2_000L)) add(Event.At(ms))
    }
  }

  @Test fun animateItemWithTheDefaultSpecsMatchesNative() = runComposeUiTest {
    check(schedule({ NativeAnimateItemDefaultPanel(it) }, { GuestAnimateItemDefaultPanel(it) }, addRemoveMove, "default"))
  }

  @Test fun animateItemWithThreeTweensMatchesNative() = runComposeUiTest {
    check(schedule({ NativeAnimateItemSpecsPanel(it) }, { GuestAnimateItemSpecsPanel(it) }, addRemoveMove, "specs"))
  }

  @Test fun animateItemWithNullFadesMatchesNative() = runComposeUiTest {
    check(schedule({ NativeAnimateItemNullFadesPanel(it) }, { GuestAnimateItemNullFadesPanel(it) }, addRemoveMove, "null-fades"))
  }

  @Test fun animateItemWithANullPlacementMatchesNative() = runComposeUiTest {
    check(schedule({ NativeAnimateItemNullPlacementPanel(it) }, { GuestAnimateItemNullPlacementPanel(it) }, addRemoveMove, "null-placement"))
  }

  /**
   * The explicit `null` reaches the host: the guest's panel with no fades, against native's default fades, differs while the
   * added item would be fading in (a guest that dropped the marker would send the default spec and match).
   */
  @Test fun anExplicitNullFadeIsNotTheDefaultOnTheHost() = runComposeUiTest {
    val (frames, _) = schedule(
      { NativeAnimateItemDefaultPanel(it) },
      { GuestAnimateItemNullFadesPanel(it) },
      listOf(Event.Set(1), Event.At(16), Event.At(96)),
      "null-vs-default",
    )
    assertTrue(frames.drop(1).any { it.second > 0 }, "the guest's null fades matched native's default fades: $frames")
  }
}
