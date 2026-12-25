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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.composeui.gestures.guest.DragCancelled as GuestDragCancelled
import dev.keliver.compose.core.composeui.gestures.guest.DragReadout as GuestDragReadout
import dev.keliver.compose.core.composeui.gestures.guest.DragRecorder as GuestDragRecorder
import dev.keliver.compose.core.composeui.gestures.guest.DragSettles as GuestDragSettles
import dev.keliver.compose.core.composeui.gestures.guest.NestedScrollHost as GuestNestedScrollHost
import dev.keliver.compose.core.composeui.gestures.guest.ReversedDragRecorder as GuestReversedDragRecorder
import dev.keliver.compose.core.composeui.gestures.guest.RightwardPan as GuestRightwardPan
import dev.keliver.compose.core.composeui.gestures.guest.ShimmerDragCancelled as GuestShimmerDragCancelled
import dev.keliver.compose.core.composeui.gestures.guest.TransformRecorder as GuestTransformRecorder
import dev.keliver.compose.core.composeui.gestures.guest.ZoomInPager as GuestZoomInPager
import dev.keliver.compose.core.composeui.gestures.native.DragCancelled as NativeDragCancelled
import dev.keliver.compose.core.composeui.gestures.native.DragReadout as NativeDragReadout
import dev.keliver.compose.core.composeui.gestures.native.DragRecorder as NativeDragRecorder
import dev.keliver.compose.core.composeui.gestures.native.DragSettles as NativeDragSettles
import dev.keliver.compose.core.composeui.gestures.native.NestedScrollHost as NativeNestedScrollHost
import dev.keliver.compose.core.composeui.gestures.native.ReversedDragRecorder as NativeReversedDragRecorder
import dev.keliver.compose.core.composeui.gestures.native.RightwardPan as NativeRightwardPan
import dev.keliver.compose.core.composeui.gestures.native.TransformRecorder as NativeTransformRecorder
import dev.keliver.compose.core.composeui.gestures.native.ZoomInPager as NativeZoomInPager
import dev.keliver.compose.ui.input.nestedscroll.HostNestedScrollConnection
import dev.keliver.compose.ui.input.nestedscroll.KeliverGuestNestedScrollConnection
import dev.keliver.compose.ui.input.nestedscroll.NestedScrollConnection as GuestNestedScrollConnection
import dev.keliver.compose.ui.input.nestedscroll.NestedScrollSource as GuestNestedScrollSource
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * MS4-47 (design §41): `Modifier.draggable` with `rememberDraggableState`. The gesture is Compose's own on the host;
 * each delta, the start and the stop cross to the guest as an event (payload words, then the handle) and call the guest's
 * lambdas. The same injected drag, against native Compose and against the guest on the host, gives the same sequence of
 * reports, to the bit, in the same order.
 */
@OptIn(ExperimentalTestApi::class)
class GestureStatesTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    repeat(3) {
      waitForIdle()
      host?.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.drag(host: GuestOnHost?, from: Offset, to: Offset) {
    onNodeWithTag("slot").performTouchInput {
      down(from)
      moveTo(Offset((from.x + to.x) / 2, (from.y + to.y) / 2))
      moveTo(to)
      up()
    }
    settle(host)
  }

  private fun ComposeUiTest.nativeLog(content: @androidx.compose.runtime.Composable (MutableList<String>) -> Unit, from: Offset, to: Offset): List<String> {
    val log = mutableListOf<String>()
    setContent { MaterialTheme { Box(Modifier.size(200.dp).testTag("slot")) { content(log) } } }
    waitForIdle()
    drag(null, from, to)
    return log
  }

  private fun ComposeUiTest.guestLog(content: @androidx.compose.runtime.Composable (MutableList<String>) -> Unit, from: Offset, to: Offset, tap: EventTap? = null): List<String> {
    val log = mutableListOf<String>()
    val host = guestOnHost(tap) { content(log) }.also { hosts += it }
    setContent { MaterialTheme { Box(Modifier.size(200.dp).testTag("slot")) { host.root.Render(null) } } }
    settle(host)
    drag(host, from, to)
    return log
  }

  @Test fun aHorizontalDragGivesTheGuestTheDeltasNativeComposeGives() = runComposeUiTest {
    val from = Offset(20f, 100f)
    val to = Offset(180f, 100f)
    val native = nativeLog({ NativeDragRecorder(it) }, from, to)
    val guest = guestLog({ GuestDragRecorder(it) }, from, to)
    assertTrue(native.count { it.startsWith("delta") } >= 2, "the drag produced deltas: $native")
    assertTrue(native.any { it.startsWith("start") } && native.any { it.startsWith("stop") }, "and a start and a stop: $native")
    assertEquals(native.filter { it.startsWith("delta") }, guest.filter { it.startsWith("delta") }, "the same deltas, bit for bit")
    assertEquals(native.filter { it.startsWith("start") }, guest.filter { it.startsWith("start") }, "the same start position")
    assertEquals(native.filter { it.startsWith("stop") }, guest.filter { it.startsWith("stop") }, "the same release velocity")
    assertEquals(native, guest, "and in the same order")
  }

  @Test fun aReversedVerticalDragWithDeltasOnlyGivesTheSameDeltas() = runComposeUiTest {
    val from = Offset(100f, 20f)
    val to = Offset(100f, 170f)
    val native = nativeLog({ NativeReversedDragRecorder(it) }, from, to)
    val guest = guestLog({ GuestReversedDragRecorder(it) }, from, to)
    assertTrue(native.isNotEmpty() && native.all { it.startsWith("delta") }, "deltas only: $native")
    assertTrue(native.all { it.removePrefix("delta ").toFloat() < 0f }, "reversed: a drag down is negative: $native")
    assertEquals(native, guest)
  }

  @Test fun aDragAcrossAMovementTheWrongWayGivesNothing() = runComposeUiTest {
    // A horizontal draggable ignores a vertical drag, natively and in the guest.
    val native = nativeLog({ NativeDragRecorder(it) }, Offset(100f, 20f), Offset(100f, 170f))
    val guest = guestLog({ GuestDragRecorder(it) }, Offset(100f, 20f), Offset(100f, 170f))
    assertEquals(emptyList(), native)
    assertEquals(native, guest)
  }

  @Test fun eachReportIsOneEventOnTheModifierEventChannel() = runComposeUiTest {
    val tap = EventTap()
    val guest = guestLog({ GuestDragRecorder(it) }, Offset(20f, 100f), Offset(180f, 100f), tap)
    val deltas = guest.count { it.startsWith("delta") }
    assertEquals(deltas + 2, tap.sent.size, "one event a delta, the start and the stop")
    // The start: the kind, four words, the handle. A delta and the stop: the kind, two words, the handle.
    assertEquals(listOf(6) + List(deltas + 1) { 4 }, tap.sent.map { it.args.size })
    assertTrue(tap.sent.all { it.tag.value == -1000 }, "every report travels on the modifier-event channel, its tag negated")
  }

  @Test fun theTextThatFollowsTheDragDrawsTheSameAsNative() = runComposeUiTest {
    var showGuest by mutableStateOf(false)
    val host = guestOnHost { GuestDragReadout() }.also { hosts += it }
    setContent {
      MaterialTheme {
        Box(Modifier.size(200.dp, 240.dp).testTag("slot")) {
          if (showGuest) Box(Modifier.testTag("guest")) { host.root.Render(null) } else NativeDragReadout()
        }
      }
    }
    waitForIdle()
    val from = Offset(20f, 60f)
    val to = Offset(150f, 60f)
    drag(null, from, to)
    val nativeImage = onNodeWithTag("slot").captureToImage()
    showGuest = true
    settle(host)
    drag(host, from, to)
    val guestImage = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-47/drag-readout-native.png", nativeImage)
    saveImage("ms4-47/drag-readout-guest.png", guestImage)
    assertEquals(0, differingPixels(nativeImage, guestImage, "ms4-47/drag-readout-diff.png"), "pixels that differ between native Compose and the guest after the same drag")
  }

  // ---- transformable (§41, slice 2) ----------------------------------------------------------------------------------

  private fun ComposeUiTest.pinch() {
    onNodeWithTag("slot").performTouchInput {
      pinch(Offset(70f, 100f), Offset(40f, 100f), Offset(130f, 100f), Offset(170f, 110f))
    }
  }

  @Test fun aPinchGivesTheGuestTheChangesNativeComposeGives() = runComposeUiTest {
    val nativeLog = mutableListOf<String>()
    val guestLog = mutableListOf<String>()
    var showGuest by mutableStateOf(false)
    val host = guestOnHost { GuestTransformRecorder(guestLog) }.also { hosts += it }
    setContent {
      MaterialTheme {
        Box(Modifier.size(200.dp).testTag("slot")) { if (showGuest) host.root.Render(null) else NativeTransformRecorder(nativeLog) }
      }
    }
    waitForIdle()
    pinch()
    waitForIdle()
    showGuest = true
    settle(host)
    pinch()
    settle(host)
    fun changes(log: List<String>) = log.filter { it.startsWith("t ") }
    fun progress(log: List<String>) = log.filter { it.startsWith("progress") }.distinct()
    assertTrue(changes(nativeLog).size >= 2, "the pinch produced changes: $nativeLog")
    assertEquals(changes(nativeLog), changes(guestLog), "the same zoom, pan and rotation changes, bit for bit and in order")
    // isTransformInProgress (a guest frame late, so only its sequence is compared): false, then true during the gesture, then false.
    assertEquals(listOf("progress false", "progress true"), progress(nativeLog), "native: $nativeLog")
    // The guest sees the gesture's start and end in one frame (the events of a short pinch are delivered together), so a recomposition
    // may never observe `true` (KNOWN_BUGS U64 (7)): what must hold is that it starts false and is false again once the pinch is over.
    assertEquals("progress false", progress(guestLog).first(), "the guest starts with no transformation: $guestLog")
    assertEquals("progress false", guestLog.last { it.startsWith("progress") }, "and it is over when the pinch is: $guestLog")
  }

  // ---- transformable(canPan) (§49) --------------------------------------------------------------------------------------

  /** One finger from [from] to [to] in small steps, as a person moves it. */
  private fun ComposeUiTest.oneFinger(host: GuestOnHost?, from: Offset, to: Offset) {
    onNodeWithTag("slot").performTouchInput { swipe(from, to, durationMillis = 200) }
    settle(host)
  }

  /** The photo viewer's gestures: a swipe while not zoomed, a pinch, then the same swipe while zoomed. */
  private fun ComposeUiTest.photoViewer(log: MutableList<String>, host: GuestOnHost?): List<String> {
    setContent {
      MaterialTheme { Box(Modifier.size(200.dp).testTag("slot")) { if (host != null) host.root.Render(null) else NativeZoomInPager(log) } }
    }
    settle(host)
    oneFinger(host, Offset(180f, 100f), Offset(20f, 100f))
    log += "after the swipe"
    pinch()
    settle(host)
    log += "after the pinch"
    oneFinger(host, Offset(180f, 100f), Offset(20f, 100f))
    return log.fold(emptyList()) { all, line -> if (line.startsWith("page") && line == all.lastOrNull { it.startsWith("page") }) all else all + line }
  }

  @Test fun aPictureThatIsNotZoomedLeavesTheFingerToThePagerAndAZoomedOneTakesIt() {
    var native = emptyList<String>()
    runComposeUiTest { native = photoViewer(mutableListOf(), null) }
    assertEquals(listOf("page 0", "page 1", "after the swipe"), native.take(3), "native: the pager took the swipe: $native")
    val zoomed = native.drop(native.indexOf("after the pinch") + 1)
    assertTrue(zoomed.isNotEmpty() && zoomed.all { it.startsWith("pan 1 ") }, "native: the zoomed picture took it: $native")
    runComposeUiTest {
      val log = mutableListOf<String>()
      val guest = photoViewer(log, guestOnHost { GuestZoomInPager(log) }.also { hosts += it })
      assertEquals(native, guest, "the same pages, zooms and pans, bit for bit and in order")
    }
  }

  @Test fun aPanAllowedInOneDirectionIsNativesInEachDirection() {
    val to = listOf(Offset(180f, 100f), Offset(20f, 100f), Offset(100f, 180f), Offset(170f, 160f), Offset(30f, 40f))
    fun ComposeUiTest.pans(log: MutableList<String>, host: GuestOnHost?): List<List<String>> {
      setContent {
        MaterialTheme { Box(Modifier.size(200.dp).testTag("slot")) { if (host != null) host.root.Render(null) else NativeRightwardPan(log) } }
      }
      settle(host)
      return to.map { end ->
        log.clear()
        oneFinger(host, Offset(100f, 100f), end)
        log.toList()
      }
    }
    var native = emptyList<List<String>>()
    runComposeUiTest { native = pans(mutableListOf(), null) }
    assertEquals(listOf(true, false, false, true, false), native.map { it.isNotEmpty() }, "native pans to the right only: $native")
    runComposeUiTest {
      val log = mutableListOf<String>()
      assertEquals(native, pans(log, guestOnHost { GuestRightwardPan(log) }.also { hosts += it }))
    }
  }

  /** A bundle that sends no `canPan` (or one from before it) pans everywhere, as it did. */
  @Test fun withoutCanPanAFingerIsTaken() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = guestOnHost { GuestTransformRecorder(log) }.also { hosts += it }
    setContent { MaterialTheme { Box(Modifier.size(200.dp).testTag("slot")) { host.root.Render(null) } } }
    settle(host)
    oneFinger(host, Offset(180f, 100f), Offset(20f, 100f))
    assertTrue(log.any { it.startsWith("t ") }, "$log")
  }

  // ---- nestedScroll (§41): only host-resolved connections are sent ---------------------------------------------------

  private class Recording(val log: MutableList<String>) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
      log += "pre ${available.y} $source"
      return Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
      log += "post ${consumed.y} ${available.y} $source"
      return Offset.Zero
    }
  }

  private fun ComposeUiTest.scrollUp() {
    // The wheel: a desktop host scrolls a list by wheel (a touch drag only on a touch platform), and the connection sees it as UserInput.
    onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() }
  }

  private fun ComposeUiTest.nativeScrolls(): List<String> {
    val log = mutableListOf<String>()
    setContent { MaterialTheme { Box(Modifier.size(200.dp).testTag("slot")) { NativeNestedScrollHost(Recording(log)) } } }
    waitForIdle()
    scrollUp()
    waitForIdle()
    return log
  }

  @OptIn(KeliverGeneratedApi::class)
  @Test
  fun theGuestNamesAHostConnectionAndTheHostAppliesIt() = runComposeUiTest {
    val nativeLog = nativeScrolls()
    assertTrue(nativeLog.isNotEmpty(), "the native scroll reached its connection: $nativeLog")

    val guestLog = mutableListOf<String>()
    val registry = HostNestedScrollRegistry().also { it.register("conn", Recording(guestLog)) }
    val host = guestOnHost { GuestNestedScrollHost(HostNestedScrollConnection("conn")) }.also { hosts += it }
    setContent {
      MaterialTheme {
        CompositionLocalProvider(LocalHostNestedScrolls provides registry) {
          Box(Modifier.size(200.dp).testTag("slot")) { host.root.Render(null) }
        }
      }
    }
    settle(host)
    scrollUp()
    settle(host)
    assertEquals(nativeLog, guestLog, "the real connection, named by the guest, got the scrolls native Compose gave its own")
  }

  @OptIn(KeliverGeneratedApi::class)
  @Test
  fun aConnectionRegisteredAfterTheModifierResolvesWithoutAReport() = runComposeUiTest {
    // The canonical order (review of #429, Low 4): the parent's Modifier.nestedScroll(sb.nestedScrollConnection) composes
    // before the bar in a later slot registers the behaviour. The registry is snapshot state, so the modifier recomposes.
    val nativeLog = nativeScrolls()
    val reports = mutableListOf<String>()
    val oldSink = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
    try {
      val guestLog = mutableListOf<String>()
      val registry = HostNestedScrollRegistry()
      val host = guestOnHost { GuestNestedScrollHost(HostNestedScrollConnection("late")) }.also { hosts += it }
      setContent {
        MaterialTheme {
          CompositionLocalProvider(LocalHostNestedScrolls provides registry) {
            Box(Modifier.size(200.dp).testTag("slot")) { host.root.Render(null) }
            // Composed after the guest's modifier in the same pass (a bar in a later slot): it registers in its effect.
            androidx.compose.runtime.DisposableEffect(Unit) {
              registry.register("late", Recording(guestLog))
              onDispose { }
            }
          }
        }
      }
      settle(host)
      scrollUp()
      settle(host)
      assertEquals(nativeLog, guestLog, "the late registration reached the scroll native Compose gave its own")
      assertEquals(emptyList(), reports, "nothing was reported: the key was only late")
    } finally {
      GeneratedMismatches.sink = oldSink
      GeneratedMismatches.reset()
    }
  }

  @OptIn(KeliverGeneratedApi::class)
  @Test
  fun aKeyTheHostDoesNotKnowIsLeftOutAndReportedNotThrown() = runComposeUiTest {
    val reports = mutableListOf<String>()
    val oldSink = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
    try {
      val host = guestOnHost { GuestNestedScrollHost(HostNestedScrollConnection("nobody")) }.also { hosts += it }
      setContent { MaterialTheme { Box(Modifier.size(200.dp).testTag("slot")) { host.root.Render(null) } } }
      settle(host)
      scrollUp()
      settle(host)
      assertEquals(1, reports.count { "no connection named 'nobody'" in it && "left out" in it }, "reported once through the sink: $reports")
    } finally {
      GeneratedMismatches.sink = oldSink
      GeneratedMismatches.reset()
    }
  }

  @OptIn(ExperimentalKeliverHostFeaturesApi::class, KeliverGuestNestedScrollConnection::class, KeliverGeneratedApi::class)
  @Test
  fun aGuestObjectIsLeftOutInReleaseAndFailsInDebug() = runComposeUiTest {
    val received = mutableListOf<String>()
    val guestConnection = object : GuestNestedScrollConnection {
      override fun onPreScroll(available: Offset, source: GuestNestedScrollSource): Offset {
        received += "pre"
        return Offset.Zero
      }

      override fun onPostScroll(consumed: Offset, available: Offset, source: GuestNestedScrollSource): Offset {
        received += "post"
        return Offset.Zero
      }
    }
    val reports = mutableListOf<String>()
    val oldSink = AnimationMismatches.sink
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
    try {
      // Release (no audit feature): the composition goes on, the connection is left out, nothing reaches it, and the
      // report goes to the same channel as the per-frame refusals (#422).
      val host = guestOnHost { GuestNestedScrollHost(guestConnection) }.also { hosts += it }
      setContent { MaterialTheme { Box(Modifier.size(200.dp).testTag("slot")) { host.root.Render(null) } } }
      settle(host)
      scrollUp()
      settle(host)
      assertEquals(emptyList(), received, "the guest object received nothing")
      assertEquals(1, reports.count { "cannot work" in it && "scrollBehavior.nestedScrollConnection" in it }, "reported once through the sink: $reports")
      // Debug (the host declares keliver.animationAudit@1): the composition that writes the modifier throws.
      val failure = runCatching {
        guestOnHost {
          CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.ANIMATION_AUDIT_1)) { GuestNestedScrollHost(guestConnection) }
        }.also { hosts += it }
      }.exceptionOrNull()
      assertTrue(failure != null && "cannot work" in failure.message.orEmpty() && "scrollBehavior.nestedScrollConnection" in failure.message.orEmpty(), "debug throws the message: $failure")
      assertEquals(emptyList(), received, "and still nothing reached it")
    } finally {
      AnimationMismatches.sink = oldSink
      AnimationMismatches.reset()
    }
  }

  // ---- the callbacks' scope (review of #429, High 1) ------------------------------------------------------------------

  @Test fun aCallbackThatAwaitsAFrameRunsAsInComposeAfterTheDrag() = runComposeUiTest {
    val from = Offset(20f, 100f)
    val to = Offset(180f, 100f)
    val native = nativeLog({ NativeDragSettles(it) }, from, to)
    val guest = guestLog({ GuestDragSettles(it) }, from, to)
    assertEquals(listOf("stopped", "settled"), native, "native: the callback waited for a frame and went on")
    assertEquals(native, guest, "the guest's callback has the frame clock too")
  }

  private fun ComposeUiTest.cancelLog(guest: Boolean): List<String> {
    val log = mutableListOf<String>()
    var present by mutableStateOf(true)
    val host = if (guest) guestOnHost { GuestDragCancelled(log) { present } }.also { hosts += it } else null
    setContent {
      MaterialTheme {
        Box(Modifier.size(200.dp).testTag("slot")) { if (host != null) host.root.Render(null) else NativeDragCancelled(log) { present } }
      }
    }
    settle(host)
    onNodeWithTag("slot").performTouchInput {
      down(Offset(20f, 100f))
      moveTo(Offset(100f, 100f))
      moveTo(Offset(180f, 100f))
    }
    settle(host)
    assertEquals(listOf("started"), log.toList(), "the callback is suspended while the drag goes on")
    present = false
    settle(host)
    onNodeWithTag("slot").performTouchInput { up() }
    settle(host)
    return log
  }

  @Test fun aCallbackStillSuspendedWhenTheModifierLeavesIsCancelledAsInCompose() = runComposeUiTest {
    val native = cancelLog(guest = false)
    assertEquals(listOf("started", "cancelled"), native)
    assertEquals(native, cancelLog(guest = true))
  }

  // Shimmer builds its events in the composition (rememberModifierEvents), so a draggable chained on it has the composition's
  // scope: before, the global one, which nothing cancels.
  @Test fun aCallbackChainedOnAShimmerIsCancelledWhenTheShimmerLeaves() = runComposeUiTest {
    val log = mutableListOf<String>()
    var present by mutableStateOf(true)
    val host = guestOnHost { GuestShimmerDragCancelled(log) { present } }.also { hosts += it }
    setContent { MaterialTheme { Box(Modifier.size(200.dp).testTag("slot")) { host.root.Render(null) } } }
    settle(host)
    onNodeWithTag("slot").performTouchInput {
      down(Offset(20f, 100f))
      moveTo(Offset(100f, 100f))
      moveTo(Offset(180f, 100f))
    }
    settle(host)
    assertEquals(listOf("started"), log.toList(), "the callback is suspended while the drag goes on")
    present = false
    settle(host)
    onNodeWithTag("slot").performTouchInput { up() }
    settle(host)
    assertEquals(listOf("started", "cancelled"), log.toList())
  }
}
