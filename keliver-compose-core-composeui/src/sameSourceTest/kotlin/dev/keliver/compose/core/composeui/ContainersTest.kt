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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.runSkikoComposeUiTest
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.M3DrawerCommands as GuestM3DrawerCommands
import dev.keliver.compose.core.composeui.samples.guest.M3DrawerItemIcons as GuestM3DrawerItemIcons
import dev.keliver.compose.core.composeui.samples.guest.M3DrawerItemPlain as GuestM3DrawerItemPlain
import dev.keliver.compose.core.composeui.samples.guest.M3DrawerItemStyled as GuestM3DrawerItemStyled
import dev.keliver.compose.core.composeui.samples.guest.M3PullToRefresh as GuestM3PullToRefresh
import dev.keliver.compose.core.composeui.samples.guest.M3PullToRefreshBranching as GuestM3PullToRefreshBranching
import dev.keliver.compose.core.composeui.samples.guest.M3PullToRefreshIndicator as GuestM3PullToRefreshIndicator
import dev.keliver.compose.core.composeui.samples.guest.M3ScaffoldComplete as GuestM3ScaffoldComplete
import dev.keliver.compose.core.composeui.samples.guest.M3SnackbarBeforeItsHost as GuestM3SnackbarBeforeItsHost
import dev.keliver.compose.core.composeui.samples.guest.M3SnackbarCommands as GuestM3SnackbarCommands
import dev.keliver.compose.core.composeui.samples.guest.M3SnackbarDismissed as GuestM3SnackbarDismissed
import dev.keliver.compose.core.composeui.samples.guest.M3SwipeToDismiss as GuestM3SwipeToDismiss
import dev.keliver.compose.core.composeui.samples.guest.M3SwipeToDismissCallback as GuestM3SwipeToDismissCallback
import dev.keliver.compose.core.composeui.samples.guest.M3SwipeToDismissInitial as GuestM3SwipeToDismissInitial
import dev.keliver.compose.core.composeui.samples.native.M3DrawerCommands as NativeM3DrawerCommands
import dev.keliver.compose.core.composeui.samples.native.M3DrawerItemIcons as NativeM3DrawerItemIcons
import dev.keliver.compose.core.composeui.samples.native.M3DrawerItemPlain as NativeM3DrawerItemPlain
import dev.keliver.compose.core.composeui.samples.native.M3DrawerItemStyled as NativeM3DrawerItemStyled
import dev.keliver.compose.core.composeui.samples.native.M3PullToRefresh as NativeM3PullToRefresh
import dev.keliver.compose.core.composeui.samples.native.M3PullToRefreshBranching as NativeM3PullToRefreshBranching
import dev.keliver.compose.core.composeui.samples.native.M3PullToRefreshIndicator as NativeM3PullToRefreshIndicator
import dev.keliver.compose.core.composeui.samples.native.M3ScaffoldComplete as NativeM3ScaffoldComplete
import dev.keliver.compose.core.composeui.samples.native.M3SnackbarBeforeItsHost as NativeM3SnackbarBeforeItsHost
import dev.keliver.compose.core.composeui.samples.native.M3SnackbarCommands as NativeM3SnackbarCommands
import dev.keliver.compose.core.composeui.samples.native.M3SnackbarDismissed as NativeM3SnackbarDismissed
import dev.keliver.compose.core.composeui.samples.native.M3SwipeToDismiss as NativeM3SwipeToDismiss
import dev.keliver.compose.core.composeui.samples.native.M3SwipeToDismissCallback as NativeM3SwipeToDismissCallback
import dev.keliver.compose.core.composeui.samples.native.M3SwipeToDismissInitial as NativeM3SwipeToDismissInitial
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-18, core's containers (drawers, snackbar, swipe to dismiss, pull to refresh): each gate drives the real widget the
 * generated renderer draws, through the guest's state handle, in the same steps as the native sample.
 */
@OptIn(ExperimentalTestApi::class)
class ContainersTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  /** The steps of [M3DrawerCommands]: closed on entry, opened by the page's `open()`, closed by the drawer item's `close()`. */
  private fun ComposeUiTest.drawerSteps(host: GuestOnHost?): List<String> {
    val steps = mutableListOf<String>()
    settle(host)
    steps += "start: ${observeDrawer()}"
    onNodeWithText("Open").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "after open(): ${observeDrawer()}"
    onNodeWithText("Close").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "after close(): ${observeDrawer()}"
    return steps
  }

  @Test fun aDrawerStateCommandDrivesTheRealDrawerAndItsValueComesBack() {
    val expected = listOf(
      "start: drawer: Closed, body shown: false",
      "after open(): drawer: Open, body shown: true",
      "after close(): drawer: Closed, body shown: false",
    )
    val native = mutableListOf<String>()
    runComposeUiTest {
      setContent { Theme { NativeM3DrawerCommands() } }
      native += drawerSteps(null)
    }
    assertEquals(expected, native, "the native sample's steps")
    val guest = mutableListOf<String>()
    runComposeUiTest {
      val host = guestOnHost { GuestM3DrawerCommands() }.also { hosts += it }
      setContent { Theme { Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } } }
      guest += drawerSteps(host)
    }
    assertEquals(expected, guest, "the guest's steps, through the generated ModalNavigationDrawer and the host's real DrawerState")
  }

  /** The steps of [M3SnackbarCommands]: nothing shown, `showSnackbar` (with an action) shows the real snackbar, the action's tap comes back as the result. */
  private fun ComposeUiTest.snackbarSteps(host: GuestOnHost?): List<String> {
    val steps = mutableListOf<String>()
    fun shown(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    settle(host)
    steps += "start: ${if (shown("result: none")) "none" else "?"}, snackbar shown: ${shown("Saved")}"
    onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "after showSnackbar(): snackbar shown: ${shown("Saved")}, action shown: ${shown("Undo")}"
    onNodeWithText("Undo").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "after the action: ${listOf("result: ActionPerformed", "result: Dismissed", "result: none").first { shown(it) }}"
    return steps
  }

  @Test fun aSnackbarHostStateCommandShowsTheRealSnackbarAndTheResultComesBack() {
    val expected = listOf(
      "start: none, snackbar shown: false",
      "after showSnackbar(): snackbar shown: true, action shown: true",
      "after the action: result: ActionPerformed",
    )
    val native = mutableListOf<String>()
    runComposeUiTest {
      setContent { Theme { NativeM3SnackbarCommands() } }
      native += snackbarSteps(null)
    }
    assertEquals(expected, native, "the native sample's steps")
    val guest = mutableListOf<String>()
    runComposeUiTest {
      val host = guestOnHost { GuestM3SnackbarCommands() }.also { hosts += it }
      setContent { Theme { Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } } }
      guest += snackbarSteps(host)
    }
    assertEquals(expected, guest, "the guest's steps, through the generated SnackbarHost and the host's real SnackbarHostState")
  }

  /** The steps of `M3SnackbarBeforeItsHost`: the message waits for the host, and shows when it is composed. */
  private fun ComposeUiTest.earlySnackbarSteps(host: GuestOnHost?): List<String> {
    fun shown() = onAllNodesWithText("Early").fetchSemanticsNodes().isNotEmpty()
    val steps = mutableListOf<String>()
    settle(host)
    steps += "before the host: ${shown()}"
    onNodeWithText("Show").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "with the host: ${shown()}"
    return steps
  }

  @Test fun aSnackbarSentBeforeItsHostIsComposedShowsWhenItIs() {
    val expected = listOf("before the host: false", "with the host: true")
    val native = mutableListOf<String>()
    runComposeUiTest {
      setContent { Theme { NativeM3SnackbarBeforeItsHost() } }
      native += earlySnackbarSteps(null)
    }
    assertEquals(expected, native, "the native sample's steps")
    val guest = mutableListOf<String>()
    runComposeUiTest {
      val host = guestOnHost { GuestM3SnackbarBeforeItsHost() }.also { hosts += it }
      setContent { Theme { Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } } }
      guest += earlySnackbarSteps(host)
    }
    assertEquals(expected, guest, "the guest's steps")
  }

  /** A snackbar with a dismiss action and no action label times out; `showSnackbar` returns `Dismissed` (the clock runs past Short's 4 s). */
  private fun ComposeUiTest.dismissedSteps(host: GuestOnHost?): List<String> {
    val steps = mutableListOf<String>()
    fun shown(text: String) = onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    settle(host)
    onNodeWithText("Save").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    steps += "after showSnackbar(): snackbar shown: ${shown("Saved")}"
    mainClock.advanceTimeBy(6_000)
    settle(host)
    steps += "after the timeout: snackbar shown: ${shown("Saved")}, ${listOf("result: Dismissed", "result: ActionPerformed", "result: none").first { shown(it) }}"
    return steps
  }

  @Test fun aSnackbarThatTimesOutReturnsDismissedToTheGuest() {
    val expected = listOf("after showSnackbar(): snackbar shown: true", "after the timeout: snackbar shown: false, result: Dismissed")
    val native = mutableListOf<String>()
    runComposeUiTest {
      setContent { Theme { NativeM3SnackbarDismissed() } }
      native += dismissedSteps(null)
    }
    assertEquals(expected, native, "the native sample's steps")
    val guest = mutableListOf<String>()
    runComposeUiTest {
      val host = guestOnHost { GuestM3SnackbarDismissed() }.also { hosts += it }
      setContent { Theme { Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } } }
      guest += dismissedSteps(host)
    }
    assertEquals(expected, guest, "the guest's steps: the host's timeout comes back as Dismissed")
  }

  /** An open drawer (the scrim and the sheet over the page) draws the same pixels natively and as a guest. */
  private fun ComposeUiTest.openDrawerPicture(host: GuestOnHost?): ImageBitmap {
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (host != null) host.root.Render(null) else NativeM3DrawerCommands()
        }
      }
    }
    settle(host)
    onNodeWithText("Open").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    onNodeWithText("Drawer body").assertIsDisplayed()
    return onNodeWithTag("slot").captureToImage()
  }

  @Test fun anOpenDrawerDrawsTheSamePixelsAsNativeCompose() {
    var native: ImageBitmap? = null
    runComposeUiTest { native = openDrawerPicture(null) }
    var guest: ImageBitmap? = null
    runComposeUiTest { guest = openDrawerPicture(guestOnHost { GuestM3DrawerCommands() }.also { hosts += it }) }
    saveImage("ms4-18/open-drawer-native.png", native!!)
    saveImage("ms4-18/open-drawer-guest.png", guest!!)
    assertEquals(0, differingPixels(native!!, guest!!, "ms4-18/open-drawer-diff.png"), "pixels that differ between native Compose and the guest with the drawer open")
  }

  /** The steps of [M3SwipeToDismiss]: a swipe from the start settles on `StartToEnd`, in the state the guest reads. */
  private fun ComposeUiTest.swipeSteps(host: GuestOnHost?): List<String> {
    val steps = mutableListOf<String>()
    fun value() = listOf("Settled", "StartToEnd", "EndToStart").singleOrNull { onAllNodesWithText("swipe: $it").fetchSemanticsNodes().size == 1 } ?: "?"
    settle(host)
    steps += "start: ${value()}"
    onNodeWithText("Swipe me").performTouchInput { swipeRight() }
    settle(host)
    steps += "after swipeRight(): ${value()}"
    return steps
  }

  @Test fun aSwipeSettlesTheRealStateAndTheGuestReadsIt() {
    val expected = listOf("start: Settled", "after swipeRight(): StartToEnd")
    val native = mutableListOf<String>()
    runComposeUiTest {
      setContent { Theme { NativeM3SwipeToDismiss() } }
      native += swipeSteps(null)
    }
    assertEquals(expected, native, "the native sample's steps")
    val guest = mutableListOf<String>()
    runComposeUiTest {
      val host = guestOnHost { GuestM3SwipeToDismiss() }.also { hosts += it }
      setContent { Theme { Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } } }
      guest += swipeSteps(host)
    }
    assertEquals(expected, guest, "the guest's steps, through the generated SwipeToDismissBox and the host's real state")
  }

  /**
   * The frames and steps of [M3PullToRefresh] on one side, with the clock under the test's hand (the indicator animates):
   * the screen before a pull, with the pointer held mid-pull (the indicator follows the finger), after the release (the
   * pull crossed the threshold, so `onRefresh` reached the screen and the indicator is refreshing), and after the screen's
   * `isRefreshing = false` (the indicator is hidden). A progress node is the indicator's semantics.
   */
  private class PullRun(val steps: List<String>, val frames: List<ImageBitmap>)

  @OptIn(ExperimentalTestApi::class)
  private fun pullRun(host: GuestOnHost?, native: @Composable () -> Unit = { NativeM3PullToRefresh() }): PullRun {
    val steps = mutableListOf<String>()
    val frames = mutableListOf<ImageBitmap>()
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) {
      mainClock.autoAdvance = false
      setContent {
        Theme {
          Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
            if (host != null) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else native()
          }
        }
      }
      fun advance(n: Int) = repeat(n) {
        mainClock.advanceTimeByFrame()
        host?.pump(mainClock.currentTime * 1_000_000)
      }
      fun indicators() = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)).fetchSemanticsNodes().size
      fun refreshing() = listOf("true", "false").singleOrNull { onAllNodesWithText("refreshing: $it").fetchSemanticsNodes().size == 1 } ?: "?"
      advance(SETTLE)
      steps += "start: refreshing ${refreshing()}, indicators ${indicators()}"
      frames += captureToImage()
      // The gesture detectors run on the test clock: it runs with the events (the indicator is still, nothing loops yet).
      mainClock.autoAdvance = true
      onNodeWithTag("slot").performTouchInput {
        down(Offset(28f, 156f))
        repeat(6) { moveBy(Offset(0f, 40f), delayMillis = 50) }
      }
      mainClock.autoAdvance = false
      advance(2)
      steps += "mid-pull: refreshing ${refreshing()}"
      frames += captureToImage()
      // Back to where the finger started and up: the pull never crossed the threshold at release, so nothing refreshes.
      mainClock.autoAdvance = true
      onNodeWithTag("slot").performTouchInput {
        repeat(6) { moveBy(Offset(0f, -40f)) }
        up()
      }
      mainClock.autoAdvance = false
      advance(SETTLE)
      steps += "after a pull taken back: refreshing ${refreshing()}"
      // A full swipe down (the clock runs with the gesture, so the release has a velocity): the pull crosses the threshold.
      mainClock.autoAdvance = true
      onNodeWithText("Row 3").performTouchInput { swipeDown(startY = centerY, endY = centerY + 400f) }
      mainClock.autoAdvance = false
      advance(SETTLE)
      steps += "after the release: refreshing ${refreshing()}, indicator shown ${indicators() > 0}"
      onNodeWithText("Done").performSemanticsAction(SemanticsActions.OnClick)
      advance(SETTLE * 3)
      steps += "after isRefreshing = false: refreshing ${refreshing()}, indicator shown ${indicators() > 0}"
      frames += captureToImage()
    }
    return PullRun(steps, frames)
  }

  @Test fun aPullReachesOnRefreshAndEndingTheRefreshHidesTheIndicator() {
    val expected = listOf(
      "start: refreshing false, indicators 0",
      "mid-pull: refreshing false",
      "after a pull taken back: refreshing false",
      "after the release: refreshing true, indicator shown true",
      "after isRefreshing = false: refreshing false, indicator shown false",
    )
    val native = pullRun(null)
    assertEquals(expected, native.steps, "the native sample's steps")
    val guest = pullRun(guestOnHost { GuestM3PullToRefresh() }.also { hosts += it })
    assertEquals(expected, guest.steps, "the guest's steps, through the generated PullToRefreshBox and the host's real state")
    for ((i, name) in listOf("start", "mid-pull", "end").withIndex()) {
      saveImage("ms4-18/pull-$name-native.png", native.frames[i])
      saveImage("ms4-18/pull-$name-guest.png", guest.frames[i])
    }
    // The held pull drew an indicator: the frame differs from the one before the pull (else the comparison below proves nothing).
    assertTrue(differingPixels(native.frames[0], native.frames[1], "ms4-18/pull-moved-diff.png") > 0, "the native mid-pull frame shows the pull")
    for ((i, name) in listOf("start", "mid-pull", "end").withIndex()) {
      assertEquals(0, differingPixels(native.frames[i], guest.frames[i], "ms4-18/pull-$name-diff.png"), "$name: pixels that differ between native Compose and the guest")
    }
  }

  /**
   * MS4-18 remainder: a guest `PullToRefreshDefaults.Indicator` in the box's `indicator` slot, with its own colours. The steps and the
   * frames are the native sample's (the indicator draws with the box's real state), and the colours reached the host: the
   * coloured frames differ from the default indicator's (the MS4-31 recipe passes `color` through).
   */
  @Test fun aGuestIndicatorWithAColourDrawsTheSamePixelsAsNativeComposeAndTheColourReachesTheHost() {
    val expected = listOf(
      "start: refreshing false, indicators 0",
      "mid-pull: refreshing false",
      "after a pull taken back: refreshing false",
      "after the release: refreshing true, indicator shown true",
      "after isRefreshing = false: refreshing false, indicator shown false",
    )
    val native = pullRun(null) { NativeM3PullToRefreshIndicator() }
    assertEquals(expected, native.steps, "the native sample's steps")
    val guest = pullRun(guestOnHost { GuestM3PullToRefreshIndicator() }.also { hosts += it })
    assertEquals(expected, guest.steps, "the guest's steps, through the generated PullToRefreshDefaults.Indicator and the box's real state")
    val plain = pullRun(null)
    for ((i, name) in listOf("start", "mid-pull", "end").withIndex()) {
      saveImage("ms4-18/indicator-$name-native.png", native.frames[i])
      saveImage("ms4-18/indicator-$name-guest.png", guest.frames[i])
      assertEquals(0, differingPixels(native.frames[i], guest.frames[i], "ms4-18/indicator-$name-diff.png"), "$name: pixels that differ between native Compose and the guest")
    }
    assertTrue(differingPixels(native.frames[0], native.frames[1], "ms4-18/indicator-moved-diff.png") > 0, "the held pull shows the indicator")
    assertTrue(differingPixels(plain.frames[1], guest.frames[1], "ms4-18/indicator-colour-diff.png") > 0, "the guest's colours reached the host: its held-pull frame is not the default indicator's")
  }

  /**
   * One side of a MOVING pull, frame by frame: after each frame (the finger moves 12 px, then one frame of the clock), the branch the
   * indicator shows from the state's `distanceFraction` and the slot's picture.
   */
  private fun branchingTrace(host: GuestOnHost?, native: @Composable () -> Unit): List<Pair<String, ImageBitmap>> {
    val trace = mutableListOf<Pair<String, ImageBitmap>>()
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) {
      mainClock.autoAdvance = false
      setContent {
        Theme {
          Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
            if (host != null) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else native()
          }
        }
      }
      fun advance(n: Int) = repeat(n) {
        mainClock.advanceTimeByFrame()
        host?.pump(mainClock.currentTime * 1_000_000)
      }
      fun shown() = listOf("indicator: idle", "indicator: pulling").singleOrNull { onAllNodesWithText(it).fetchSemanticsNodes().size == 1 } ?: "?"
      advance(SETTLE)
      onNodeWithTag("slot").performTouchInput { down(Offset(28f, 156f)) }
      repeat(BRANCH_FRAMES) {
        onNodeWithTag("slot").performTouchInput { moveBy(Offset(0f, 12f)) }
        advance(1)
        trace += shown() to onNodeWithTag("slot").captureToImage()
      }
      // Release the pointer before the run ends (a drag still held when the content is disposed is Compose's own teardown failure).
      mainClock.autoAdvance = true
      onNodeWithTag("slot").performTouchInput { up() }
    }
    return trace
  }

  /** The text a custom indicator shows from the state's `distanceFraction`, before and during a held pull, on one side. */
  private fun branchingSteps(host: GuestOnHost?, native: @Composable () -> Unit): List<String> {
    val steps = mutableListOf<String>()
    runSkikoComposeUiTest(size = Size(360f, 640f), density = Density(1f)) {
      mainClock.autoAdvance = false
      setContent {
        Theme {
          Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
            if (host != null) Box(Modifier.fillMaxSize().testTag("guest")) { host.root.Render(null) } else native()
          }
        }
      }
      fun advance(n: Int) = repeat(n) {
        mainClock.advanceTimeByFrame()
        host?.pump(mainClock.currentTime * 1_000_000)
      }
      fun shown() = listOf("indicator: idle", "indicator: pulling").singleOrNull { onAllNodesWithText(it).fetchSemanticsNodes().size == 1 } ?: "?"
      advance(SETTLE)
      steps += "start: ${shown()}"
      mainClock.autoAdvance = true
      onNodeWithTag("slot").performTouchInput {
        down(Offset(28f, 156f))
        repeat(6) { moveBy(Offset(0f, 40f), delayMillis = 50) }
      }
      mainClock.autoAdvance = false
      advance(8)
      steps += "mid-pull: ${shown()}"
      // Release the pointer before the run ends (a drag still held when the content is disposed is Compose's own teardown failure).
      mainClock.autoAdvance = true
      onNodeWithTag("slot").performTouchInput { up() }
    }
    return steps
  }

  /**
   * A custom indicator that BRANCHES on the state's values. The task text expected a K7 slot error (a composable the host chooses
   * from its own state); it is none here: `PullToRefreshBox.indicator` is Compose's plain `BoxScope.() -> Unit` (K3), the guest
   * composes the slot, and a read of `distanceFraction` is an observed field of the remote state. The branch follows the real pull.
   */
  @Test fun aCustomIndicatorThatBranchesOnTheStateFollowsTheRealPull() {
    val expected = listOf("start: indicator: idle", "mid-pull: indicator: pulling")
    assertEquals(expected, branchingSteps(null) { NativeM3PullToRefreshBranching() }, "the native sample's steps")
    assertEquals(expected, branchingSteps(guestOnHost { GuestM3PullToRefreshBranching() }.also { hosts += it }) { }, "the guest's steps")
  }

  /**
   * PR #408 M1 (maintainer's ruling 2026-12-07): the branch follows the real pull WITH A LAG, because the guest reads an observed
   * field (G2 reports at most once a frame). Measured here, frame by frame during a moving pull: the frames on which native and
   * guest differ (the branch text, and the slot's pixels). KNOWN_BUGS U51 records the number; a pull that must track the finger every
   * frame uses the host's default `Indicator`, which is drawn by the host from its own state (the gate above: 0 differing pixels).
   */
  @Test fun aBranchOnAnObservedFieldLagsTheMovingPullByAtMostOneFrame() {
    val native = branchingTrace(null) { NativeM3PullToRefreshBranching() }
    val guest = branchingTrace(guestOnHost { GuestM3PullToRefreshBranching() }.also { hosts += it }) { }
    assertEquals(BRANCH_FRAMES, native.size)
    val flip = native.indexOfFirst { it.first == "indicator: pulling" }
    assertTrue(flip >= 0 && flip < BRANCH_FRAMES - 2, "the native branch flips during the pull (frame $flip)")
    val textDiffs = native.indices.count { native[it].first != guest[it].first }
    val pixelDiffs = native.indices.count { differingPixels(native[it].second, guest[it].second, "ms4-18/branch-frame-diff.png") > 0 }
    println("MS4-18 branch lag: native flips at frame $flip, guest at ${guest.indexOfFirst { it.first == "indicator: pulling" }}; frames differing: text $textDiffs, pixels $pixelDiffs of $BRANCH_FRAMES")
    assertEquals("indicator: pulling", guest.last().first, "the guest catches up")
    assertTrue(textDiffs <= 1, "the branch text lags the native one by at most one frame (measured $textDiffs)")
    assertTrue(pixelDiffs <= 1, "the picture lags the native one by at most one frame (measured $pixelDiffs)")
  }

  /** The text [M3SwipeToDismissCallback] shows after a swipe, on one side: the value `onDismiss` was called with. */
  private fun ComposeUiTest.dismissCallback(host: GuestOnHost?, left: Boolean): String {
    setContent { Theme { Box(Modifier.size(360.dp, 200.dp).testTag("slot")) { if (host != null) host.root.Render(null) else NativeM3SwipeToDismissCallback() } } }
    settle(host)
    onAllNodesWithText("dismissed: none").assertCountEquals(1)
    onNodeWithText("Swipe me").performTouchInput { if (left) swipeLeft() else swipeRight() }
    settle(host)
    return listOf("none", "StartToEnd", "EndToStart").singleOrNull { onAllNodesWithText("dismissed: $it").fetchSemanticsNodes().size == 1 } ?: "?"
  }

  /** U48: `onDismiss` reaches the guest with the value the real swipe settled on, in each direction (the enum crosses by its entry's name). */
  @Test fun aSwipePastTheThresholdCallsTheGuestsOnDismissWithTheRightValue() {
    for ((left, expected) in listOf(false to "StartToEnd", true to "EndToStart")) {
      var native = ""
      runComposeUiTest { native = dismissCallback(null, left) }
      assertEquals(expected, native, "the native sample's value (left = $left)")
      var guest = ""
      runComposeUiTest { guest = dismissCallback(guestOnHost { GuestM3SwipeToDismissCallback() }.also { hosts += it }, left) }
      assertEquals(expected, guest, "the guest's onDismiss value (left = $left), through the generated SwipeToDismissBox")
    }
  }

  /** A box whose state starts at `StartToEnd` (`rememberSwipeToDismissBoxState(initialValue)`), on one side: the state's text, and its frame. */
  private fun ComposeUiTest.initialFrame(host: GuestOnHost?, native: @Composable () -> Unit): Pair<String, ImageBitmap> {
    setContent { Theme { Box(Modifier.size(360.dp, 200.dp).testTag("slot")) { if (host != null) host.root.Render(null) else native() } } }
    settle(host)
    val value = listOf("Settled", "StartToEnd", "EndToStart").singleOrNull { onAllNodesWithText("swipe: $it").fetchSemanticsNodes().size == 1 } ?: "?"
    return value to onNodeWithTag("slot").captureToImage()
  }

  @Test fun aStateCreatedAtStartToEndStartsDismissedAndDrawsTheSameFrameAsNativeCompose() {
    var native: Pair<String, ImageBitmap>? = null
    runComposeUiTest { native = initialFrame(null) { NativeM3SwipeToDismissInitial() } }
    var guest: Pair<String, ImageBitmap>? = null
    runComposeUiTest { guest = initialFrame(guestOnHost { GuestM3SwipeToDismissInitial() }.also { hosts += it }) { } }
    var plain: Pair<String, ImageBitmap>? = null
    runComposeUiTest { plain = initialFrame(null) { NativeM3SwipeToDismiss() } }
    assertEquals("StartToEnd", native!!.first, "the native state starts at StartToEnd")
    assertEquals("StartToEnd", guest!!.first, "the guest's state reads StartToEnd")
    saveImage("ms4-18/swipe-initial-native.png", native!!.second)
    saveImage("ms4-18/swipe-initial-guest.png", guest!!.second)
    assertEquals(0, differingPixels(native!!.second, guest!!.second, "ms4-18/swipe-initial-diff.png"), "pixels that differ between native Compose and the guest")
    assertTrue(differingPixels(plain!!.second, native!!.second, "ms4-18/swipe-initial-moved-diff.png") > 0, "the dismissed box is not the settled one (its content has left)")
  }

  /** Three drawer items, as [M3DrawerItemStyled] or [M3DrawerItemPlain], on one side. */
  private fun ComposeUiTest.itemsFrame(host: GuestOnHost?, native: @Composable () -> Unit): ImageBitmap {
    setContent { Theme { Box(Modifier.size(360.dp, 240.dp).testTag("slot")) { if (host != null) host.root.Render(null) else native() } } }
    settle(host)
    return onNodeWithTag("slot").captureToImage()
  }

  /** Same pixels natively and as a guest for an item with its own shape and colours (explicit, and `colors(selectedContainerColor = …)` with the rest defaulted). */
  @Test fun aDrawerItemWithAShapeAndColoursDrawsTheSamePixelsAsNativeCompose() {
    var native: ImageBitmap? = null
    runComposeUiTest { native = itemsFrame(null) { NativeM3DrawerItemStyled() } }
    var guest: ImageBitmap? = null
    runComposeUiTest { guest = itemsFrame(guestOnHost { GuestM3DrawerItemStyled() }.also { hosts += it }) { } }
    var plain: ImageBitmap? = null
    runComposeUiTest { plain = itemsFrame(null) { NativeM3DrawerItemPlain() } }
    var guestPlain: ImageBitmap? = null
    runComposeUiTest { guestPlain = itemsFrame(guestOnHost { GuestM3DrawerItemPlain() }.also { hosts += it }) { } }
    saveImage("ms4-18/drawer-item-native.png", native!!)
    saveImage("ms4-18/drawer-item-guest.png", guest!!)
    assertEquals(0, differingPixels(native!!, guest!!, "ms4-18/drawer-item-diff.png"), "pixels that differ between native Compose and the guest")
    assertTrue(differingPixels(plain!!, native!!, "ms4-18/drawer-item-styled-diff.png") > 0, "the shape and colours show: the styled items are not the defaults")
    // Defaulting stays the host's: an item that passes nothing draws as it did before this parameter crossed.
    assertEquals(0, differingPixels(plain!!, guestPlain!!, "ms4-18/drawer-item-plain-diff.png"), "the default items: pixels that differ between native Compose and the guest")
  }

  /**
   * PR #408 M2: icon and label colours the guest did NOT pass are the host's rewritten defaults (`MaterialTheme.colorScheme.…` for
   * Compose's `NavigationDrawerTokens`): drawn, selected and unselected, they are the pixels native Compose draws.
   */
  @Test fun theRewrittenDefaultColoursOfAnItemWithAnIconDrawTheSamePixelsAsNativeCompose() {
    var native: ImageBitmap? = null
    runComposeUiTest { native = itemsFrame(null) { NativeM3DrawerItemIcons() } }
    var guest: ImageBitmap? = null
    runComposeUiTest { guest = itemsFrame(guestOnHost { GuestM3DrawerItemIcons() }.also { hosts += it }) { } }
    saveImage("ms4-18/drawer-item-icons-native.png", native!!)
    saveImage("ms4-18/drawer-item-icons-guest.png", guest!!)
    assertEquals(0, differingPixels(native!!, guest!!, "ms4-18/drawer-item-icons-diff.png"), "pixels that differ between native Compose and the guest")
  }

  /** [M3ScaffoldComplete] before and after a tap on the FAB, on one side. */
  private fun ComposeUiTest.scaffoldPictures(host: GuestOnHost?): Pair<ImageBitmap, ImageBitmap> {
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (host != null) host.root.Render(null) else NativeM3ScaffoldComplete()
        }
      }
    }
    settle(host)
    onAllNodesWithText("Added").assertCountEquals(0)
    val before = onNodeWithTag("slot").captureToImage()
    onNodeWithText("+").performSemanticsAction(SemanticsActions.OnClick)
    settle(host)
    onAllNodesWithText("Added").assertCountEquals(1)
    return before to onNodeWithTag("slot").captureToImage()
  }

  @Test fun aCompleteScaffoldDrawsTheSamePixelsBeforeAndAfterTheFabShowsASnackbar() {
    var native: Pair<ImageBitmap, ImageBitmap>? = null
    runComposeUiTest { native = scaffoldPictures(null) }
    var guest: Pair<ImageBitmap, ImageBitmap>? = null
    runComposeUiTest { guest = scaffoldPictures(guestOnHost { GuestM3ScaffoldComplete() }.also { hosts += it }) }
    for ((step, images) in listOf("before" to (native!!.first to guest!!.first), "after" to (native!!.second to guest!!.second))) {
      saveImage("ms4-18/scaffold-$step-native.png", images.first)
      saveImage("ms4-18/scaffold-$step-guest.png", images.second)
      assertEquals(0, differingPixels(images.first, images.second, "ms4-18/scaffold-$step-diff.png"), "$step the FAB tap: pixels that differ between native Compose and the guest")
    }
    assertTrue(differingPixels(native!!.first, native!!.second, "ms4-18/scaffold-moved-diff.png") > 0, "the snackbar changed the native picture")
  }

  private fun ComposeUiTest.observeDrawer(): String {
    val value = listOf("Closed", "Open").singleOrNull { onAllNodesWithText("drawer: $it").fetchSemanticsNodes().size == 1 } ?: "?"
    val shown = try {
      onNodeWithText("Drawer body").assertIsDisplayed()
      true
    } catch (e: AssertionError) {
      false
    }
    return "drawer: $value, body shown: $shown"
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(PUMPS) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }

  private companion object {
    const val PUMPS = 12
    const val SETTLE = 40
    const val BRANCH_FRAMES = 14
  }
}
