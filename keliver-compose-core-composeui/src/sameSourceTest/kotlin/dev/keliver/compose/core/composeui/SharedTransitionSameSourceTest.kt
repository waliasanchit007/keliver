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
import dev.keliver.compose.animation.AnimatedVisibility
import dev.keliver.compose.animation.AnimatedVisibilityScope
import dev.keliver.compose.animation.BoundsTransform
import dev.keliver.compose.animation.SharedTransitionLayout
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.composeui.samples.guest.SharedElementContentPanel as GuestSharedElementContentPanel
import dev.keliver.compose.core.composeui.samples.guest.SharedElementNestedPanel as GuestSharedElementNestedPanel
import dev.keliver.compose.core.composeui.samples.guest.SharedElementObjectKeyPanel as GuestSharedElementObjectKeyPanel
import dev.keliver.compose.core.composeui.samples.guest.SharedElementOneSidedPanel as GuestSharedElementOneSidedPanel
import dev.keliver.compose.core.composeui.samples.guest.SharedElementSiblingsPanel as GuestSharedElementSiblingsPanel
import dev.keliver.compose.core.composeui.samples.native.SharedElementContentPanel as NativeSharedElementContentPanel
import dev.keliver.compose.core.composeui.samples.native.SharedElementNestedPanel as NativeSharedElementNestedPanel
import dev.keliver.compose.core.composeui.samples.native.SharedElementObjectKeyPanel as NativeSharedElementObjectKeyPanel
import dev.keliver.compose.core.composeui.samples.native.SharedElementOneSidedPanel as NativeSharedElementOneSidedPanel
import dev.keliver.compose.core.composeui.samples.native.SharedElementSiblingsPanel as NativeSharedElementSiblingsPanel
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-48 slice 1 (docs/COMPOSE_GENERATOR_DESIGN.md §42): `SharedTransitionLayout` and `Modifier.sharedElement`, native Compose and
 * the guest side by side on the test's clock, driven frame by frame (clock stopped), as `AnimatedContentSameSourceTest`. Every
 * captured frame must be identical (the host runs Compose's own lookahead, matching and overlay), and after the batch that
 * carries the new target nothing may cross the bridge while the host animates.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)
class SharedTransitionSameSourceTest {
  private val guests = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    guests.forEach { it.close() }
    guests.clear()
  }

  private val features = setOf(KeliverHostFeatures.ANIMATED_CONTENT_1, KeliverHostFeatures.SHARED_TRANSITION_1)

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
    frames += label to differingPixels(native, guest, "ms4-48/$label-diff.png")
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

  private val oneChange = listOf(Event.Set(1), Event.At(0), Event.At(16), Event.At(96), Event.At(192), Event.At(304), Event.At(400), Event.At(2_000))

  /** The target changes again before the host has finished: Compose retargets the bounds animation (its own code). */
  private val changedAgain = listOf(
    Event.Set(1),
    Event.At(16),
    Event.At(120),
    Event.Set(2),
    Event.At(0),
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

  @Test fun twoSiblingAnimatedVisibilitiesShareAnElementLikeNative() = runComposeUiTest {
    check(schedule({ NativeSharedElementSiblingsPanel(it) }, { GuestSharedElementSiblingsPanel(it) }, oneChange, "siblings"))
  }

  @Test fun anAnimatedContentListToDetailSharesAnElementLikeNative() = runComposeUiTest {
    check(schedule({ NativeSharedElementContentPanel(it) }, { GuestSharedElementContentPanel(it) }, oneChange, "content"))
  }

  /** The scope is one step up the chain (an `AnimatedVisibility` in between): the guest and the host count the chain alike. */
  @Test fun anElementThatNamesAScopeTwoLevelsUpSharesLikeNative() = runComposeUiTest {
    check(schedule({ NativeSharedElementNestedPanel(it) }, { GuestSharedElementNestedPanel(it) }, oneChange, "nested"))
  }

  @Test fun aPlainObjectKeyMatchesByBeingTheSameObjectLikeNative() = runComposeUiTest {
    check(schedule({ NativeSharedElementObjectKeyPanel(it) }, { GuestSharedElementObjectKeyPanel(it) }, oneChange, "object-key"))
  }

  @Test fun aKeyOnOneSideOnlyMatchesNothingLikeNative() = runComposeUiTest {
    check(schedule({ NativeSharedElementOneSidedPanel(it) }, { GuestSharedElementOneSidedPanel(it) }, oneChange, "one-sided"))
  }

  @Test fun theTargetChangedMidTransitionRetargetsLikeNativeInSiblings() = runComposeUiTest {
    check(schedule({ NativeSharedElementSiblingsPanel(it) }, { GuestSharedElementSiblingsPanel(it) }, changedAgain, "again-siblings"))
  }

  @Test fun theTargetChangedMidTransitionRetargetsLikeNativeInAnimatedContent() = runComposeUiTest {
    check(schedule({ NativeSharedElementContentPanel(it) }, { GuestSharedElementContentPanel(it) }, changedAgain, "again-content"))
  }

  /**
   * The guest restarts mid-transition: the new guest's first composition shows its content at once (a restart is a new composition,
   * as in a native `key(restart)`), and nothing is left of the old transition.
   */
  @Test fun aGuestRestartedMidTransitionShowsItsContentAtOnceLikeANewComposition() = runComposeUiTest {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val restarts = mutableStateOf(0)
    val first = start { GuestSharedElementSiblingsPanel(guestStep.value) }
    val current = mutableStateOf(first)
    mount({ current.value }, { key(restarts.value) { NativeSharedElementSiblingsPanel(nativeStep.value) } })
    nativeStep.value = 1
    guestStep.value = 1
    Snapshot.sendApplyNotifications()
    pumpAt(first)
    mainClock.advanceTimeBy(120)
    pumpAt(first)
    first.close()
    guests.remove(first)
    val second = start { GuestSharedElementSiblingsPanel(guestStep.value) }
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

  /** A host without the feature lays the content out in a `Box` with nothing shared: at rest the screen is native's at rest. */
  @Test fun aHostWithoutTheFeatureDrawsTheContentAtRestLikeNative() = runComposeUiTest {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val host = start(features = setOf(KeliverHostFeatures.ANIMATED_CONTENT_1)) { GuestSharedElementContentPanel(guestStep.value) }
    mount({ host }) { NativeSharedElementContentPanel(nativeStep.value) }
    guestStep.value = 1
    nativeStep.value = 1
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    mainClock.advanceTimeBy(5_000)
    pumpAt(host)
    val frames = mutableListOf<Pair<String, Int>>()
    compare("no-feature-settled", frames)
    assertAllEqual(frames)
  }

  /**
   * The control: the frames above are only evidence when native Compose really moves the element. A guest on a host that does not
   * declare the feature shares nothing, so its middle frames must DIFFER from native's.
   */
  @Test fun theControlWithoutTheFeatureDiffersFromNativeMidTransition() = runComposeUiTest {
    mainClock.autoAdvance = false
    val nativeStep = mutableStateOf(0)
    val guestStep = mutableStateOf(0)
    val host = start(features = setOf(KeliverHostFeatures.ANIMATED_CONTENT_1)) { GuestSharedElementSiblingsPanel(guestStep.value) }
    mount({ host }) { NativeSharedElementSiblingsPanel(nativeStep.value) }
    nativeStep.value = 1
    guestStep.value = 1
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val frames = mutableListOf<Pair<String, Int>>()
    var elapsed = 0L
    for (at in listOf(96L, 192L)) {
      mainClock.advanceTimeBy(at - elapsed)
      elapsed = at
      pumpAt(host)
      compare("control-${at}ms", frames)
    }
    assertTrue(frames.all { it.second > 0 }, "a guest that shares nothing draws other middle frames than native: $frames")
  }

  // ---- the error cases (design §42.2 and §42.3, the debug/release rule of §37) ------------------------------------------------

  /** A scope captured in one `AnimatedVisibility` and used in a sibling is not an ancestor of the widget it is applied to. */
  @Composable
  private fun GuestCapturedScopePanel() {
    SharedTransitionLayout(GuestModifier.guestSize(100.guestDp, 100.guestDp)) {
      var captured: AnimatedVisibilityScope? = null
      AnimatedVisibility(visible = true) { captured = this }
      AnimatedVisibility(visible = true) {
        GuestBox(GuestModifier.sharedElement(rememberSharedContentState("k"), captured!!).guestSize(10.guestDp).background(GuestColor.Red))
      }
    }
  }

  @Composable
  private fun GuestCustomBoundsTransformPanel() {
    SharedTransitionLayout(GuestModifier.guestSize(100.guestDp, 100.guestDp)) {
      AnimatedVisibility(visible = true) {
        GuestBox(
          GuestModifier.sharedElement(
            rememberSharedContentState("k"),
            this,
            boundsTransform = BoundsTransform { _, _ -> error("never run") },
          ).guestSize(10.guestDp).background(GuestColor.Red),
        )
      }
    }
  }

  private fun reportsOf(block: () -> Unit): List<String> {
    val reports = mutableListOf<String>()
    val oldSink = AnimationMismatches.sink
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    try {
      block()
    } finally {
      AnimationMismatches.sink = oldSink
      AnimationMismatches.reset()
    }
    return reports
  }

  @Test fun aScopeThatIsNotAnAncestorIsRefusedDebugThrowsReleaseReportsOnce() = runComposeUiTest {
    val reports = reportsOf { start { GuestCapturedScopePanel() } }
    assertEquals(1, reports.count { "does not enclose" in it }, "release reports once and goes on: $reports")
    val failure = runCatching {
      start(features + KeliverHostFeatures.ANIMATION_AUDIT_1) { GuestCapturedScopePanel() }
    }.exceptionOrNull()
    assertTrue(failure != null && "does not enclose" in failure.message.orEmpty(), "debug throws the message: $failure")
  }

  @Test fun aBoundsTransformOfTheGuestsOwnIsRefusedUntilSliceTwo() = runComposeUiTest {
    val reports = reportsOf { start { GuestCustomBoundsTransformPanel() } }
    assertEquals(1, reports.count { "boundsTransform of its own" in it }, "reported once: $reports")
    val failure = runCatching {
      start(features + KeliverHostFeatures.ANIMATION_AUDIT_1) { GuestCustomBoundsTransformPanel() }
    }.exceptionOrNull()
    assertTrue(failure != null && "boundsTransform of its own" in failure.message.orEmpty(), "debug throws the message: $failure")
  }
}
