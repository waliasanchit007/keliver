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
@file:OptIn(ExperimentalTestApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.composeui.gestures.guest.AnchoredReadGate as GuestAnchoredReadGate
import dev.keliver.compose.foundation.ScrollState as GuestScrollState
import dev.keliver.compose.foundation.ScrollStateMembers
import dev.keliver.compose.foundation.ScrollStateWords
import dev.keliver.compose.foundation.clickable as guestClickable
import dev.keliver.compose.foundation.gestures.Orientation as GuestOrientation
import dev.keliver.compose.foundation.gestures.draggable as guestDraggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState as guestRememberDraggableState
import dev.keliver.compose.foundation.gestures.rememberTransformableState as guestRememberTransformableState
import dev.keliver.compose.foundation.gestures.transformable as guestTransformable
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column as GuestColumn
import dev.keliver.compose.foundation.layout.fillMaxSize as guestFillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth as guestFillMaxWidth
import dev.keliver.compose.foundation.layout.height as guestHeight
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.layout.onGloballyPositioned as guestOnGloballyPositioned
import dev.keliver.compose.ui.layout.onSizeChanged as guestOnSizeChanged
import dev.keliver.compose.ui.layout.onVisibilityChanged as guestOnVisibilityChanged
import dev.keliver.compose.ui.layout.positionInRoot
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.protocol.Event
import dev.keliver.widget.EventReport
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/** §57: what a newer host report does to one a slow guest has not taken yet, rule by rule and with the real host and guest. */
class HostReportsTest {
  private fun delta(value: Float) = IntArray(3).also { it.putExact(1, value) }

  @Test fun deltasThatGoTheSameWayAreAddedUp() {
    assertEquals(4.75f, DragDeltas.merge(delta(1.5f), delta(3.25f))!!.exact(1))
    assertEquals(-4.75f, DragDeltas.merge(delta(-1.5f), delta(-3.25f))!!.exact(1))
    assertEquals(2f, DragDeltas.merge(delta(0f), delta(2f))!!.exact(1))
    assertEquals(3, DragDeltas.merge(delta(1f), delta(1f))!!.size, "a delta report like any other")
  }

  /** `(offset + delta).coerceIn(0f, max)` past the end and back: the sum would lose the clamp. */
  @Test fun deltasThatTurnBackAreNot() {
    assertNull(DragDeltas.merge(delta(50f), delta(-50f)))
    assertNull(DragDeltas.merge(delta(-1f), delta(2f)))
  }

  @Test fun aStartAndAStopAreNeverMerged() {
    val started = IntArray(5).also { it[0] = DRAG_STARTED }
    val stopped = delta(3f).also { it[0] = DRAG_STOPPED }
    assertNull(DragDeltas.merge(started, delta(1f)))
    assertNull(DragDeltas.merge(delta(1f), stopped))
    assertNull(DragDeltas.merge(stopped, delta(1f)))
    assertNull(DragDeltas.merge(stopped, stopped))
  }

  /** Zooms multiply, pans and rotations add up, across a turn too; whether a pinch is in progress is never merged. */
  @Test fun twoChangesOfAPinchAreOne() {
    val merged = Transforms.merge(transformWords(2f, 3f, -4f, 10f), transformWords(0.75f, -5f, 1.5f, -2.5f))
    assertContentEquals(transformWords(1.5f, -2f, -2.5f, 7.5f), merged)
    val change = transformWords(2f, 3f, -4f, 10f)
    val progress = intArrayOf(TRANSFORM_PROGRESS, 1)
    assertNull(Transforms.merge(change, progress))
    assertNull(Transforms.merge(progress, change))
    assertNull(Transforms.merge(progress, progress))
    assertNull(Transforms.merge(change, change.copyOf(8)), "words this host does not write")
  }

  private fun snapshot(settled: Int = 0, offset: Int = 0, flags: Int = 0) = intArrayOf(1, 0, settled, 0, 0, offset, 0, 0, 0, 1, flags)

  @Test fun anAnchoredSnapshotIsReplacedUnlessASettledValueWouldBeLost() {
    val newer = snapshot(offset = 9, flags = 1)
    assertContentEquals(newer, AnchoredSnapshots.merge(snapshot(offset = 5, flags = 1), newer))
    assertContentEquals(newer, AnchoredSnapshots.merge(snapshot(), newer), "the newer one says more")
    assertNull(AnchoredSnapshots.merge(snapshot(settled = 0), snapshot(settled = 1)), "each value it settled at arrives")
    assertNull(AnchoredSnapshots.merge(newer, snapshot(flags = 2)), "an offset the newer one leaves out is not lost")
    assertNull(AnchoredSnapshots.merge(intArrayOf(0, 4), newer), "acknowledgements are never replaced")
    assertNull(AnchoredSnapshots.merge(newer, intArrayOf(0, 4)))
  }

  /** Two reports of a scroll state that wait together: one, with the newest of each field, and no field lost. */
  @Test fun aScrollStatesFieldsAreTheNewestOfEach() {
    val older = intArrayOf(ScrollStateWords.field(ScrollStateMembers.VALUE, 10), ScrollStateWords.field(ScrollStateMembers.FLAGS, 4))
    val newer = intArrayOf(ScrollStateWords.field(ScrollStateMembers.VALUE, 11), ScrollStateWords.field(ScrollStateMembers.MAX_VALUE, 90))
    assertContentEquals(intArrayOf(older[1]) + newer, ScrollStateFields.merge(older, newer))
    assertContentEquals(newer, ScrollStateFields.merge(intArrayOf(older[0]), newer))
  }

  @Test fun commandsAreAcknowledgedInOneReport() {
    assertNull(acknowledgements(RemoteReport()))
    val report = RemoteReport(done = mapOf(1 to JsonNull, 2 to JsonNull), failed = mapOf(3 to "no"), cancelled = listOf(4))
    assertContentEquals(intArrayOf(4, 8, 13, 18), acknowledgements(report))
    assertContentEquals(intArrayOf(0, 4, 8, 13, 18), acknowledgements(report, 0))
  }

  @Test fun anInteractionStateIsOneReport() {
    val reports = mutableListOf<List<Any>>()
    val alone = mutableListOf<Int>()
    lateinit var sink: (Int) -> Unit
    sink = { value ->
      if (!EventReport.take(alone, value, { events, _ -> reports += events })) alone += value
    }
    val reporter = InteractionReporter()
    reporter.bind(sink, handle = 3, mask = 1, ack = 0)
    reporter.state(1)
    reporter.leave()
    assertEquals(listOf(listOf<Any>(-2, 3), listOf<Any>(-1, 3)), reports)
    assertEquals(emptyList(), alone)
  }

  // ---- the real host and guest, the guest too slow to take a report while the finger moves -----------------------------------

  private fun ComposeUiTest.show(host: GuestOnHost, scroll: ScrollState? = null) {
    val box = Modifier.size(200.dp).testTag("slot")
    setContent {
      MaterialTheme {
        Box(if (scroll == null) box else box.verticalScroll(scroll)) { host.root.Render(null) }
      }
    }
    waitForIdle()
    host.pump()
    waitForIdle()
  }

  private fun ComposeUiTest.scrollBy(scroll: ScrollState, frames: Int, delta: Float = 1f) = repeat(frames) {
    runOnIdle { scroll.dispatchRawDelta(delta) }
    waitForIdle()
  }

  /** Sixty scrolled frames while the guest is busy: it takes ONE position, the newest, not sixty. */
  @Test fun aSlowGuestTakesTheNewestPositionOnly() = runComposeUiTest {
    val tap = EventTap()
    val tops = mutableListOf<Float>()
    val host = guestOnHost(tap) {
      GuestBox(GuestModifier.guestFillMaxWidth().guestHeight(2000.guestDp).guestOnGloballyPositioned { tops += it.positionInRoot().y })
    }
    val scroll = ScrollState(0)
    show(host, scroll)
    tops.clear()
    tap.hold = true
    scrollBy(scroll, 60)
    tap.release()
    assertEquals(listOf(-60f), tops)
    host.close()
  }

  /** What was scrolled before a click is known when the click runs, and what came after it is not. */
  @Test fun aClickSeesThePositionItWasMadeAt() = runComposeUiTest {
    val tap = EventTap()
    val log = mutableListOf<String>()
    val host = guestOnHost(tap) {
      GuestBox(
        GuestModifier.guestFillMaxWidth().guestHeight(2000.guestDp)
          .guestOnGloballyPositioned { log += "at ${it.positionInRoot().y}" }
          .guestClickable { log += "click" },
      )
    }
    val scroll = ScrollState(0)
    show(host, scroll)
    log.clear()
    tap.hold = true
    scrollBy(scroll, 5)
    onNodeWithTag("slot").performTouchInput {
      down(Offset(50f, 50f))
      up()
    }
    waitForIdle()
    scrollBy(scroll, 5)
    tap.release()
    assertEquals(listOf("at -5.0", "click", "at -10.0"), log)
    host.close()
  }

  /** A drag's start and stop are never replaced, so like a click they keep what was reported before and after them apart. */
  @Test fun aDragsStartSeesThePositionItWasMadeAt() = runComposeUiTest {
    val tap = EventTap()
    val log = mutableListOf<String>()
    val host = guestOnHost(tap) {
      GuestBox(
        GuestModifier.guestFillMaxWidth().guestHeight(2000.guestDp)
          .guestOnGloballyPositioned { log += "at ${it.positionInRoot().y}" }
          .guestDraggable(
            state = guestRememberDraggableState { log += "delta" },
            orientation = GuestOrientation.Horizontal,
            startDragImmediately = true,
            onDragStarted = { log += "start" },
            onDragStopped = { log += "stop" },
          ),
      )
    }
    val scroll = ScrollState(0)
    show(host, scroll)
    log.clear()
    tap.hold = true
    scrollBy(scroll, 5)
    onNodeWithTag("slot").performTouchInput {
      down(Offset(50f, 50f))
      moveBy(Offset(8f, 0f))
      up()
    }
    waitForIdle()
    scrollBy(scroll, 5)
    tap.release()
    assertEquals(listOf("at -5.0", "start", "delta", "stop", "at -10.0"), log)
    host.close()
  }

  /** A position waits; a later frame changes the size and the position: the size comes first, as in Compose's own frame. */
  @Test fun aSizeArrivesBeforeTheNewerPositionOfItsFrame() = runComposeUiTest {
    val tap = EventTap()
    val log = mutableListOf<String>()
    val host = guestOnHost(tap) {
      GuestBox(
        GuestModifier.guestFillMaxWidth().guestHeight(2000.guestDp)
          .guestOnSizeChanged { log += "${it.width} wide" }
          .guestOnGloballyPositioned { log += "at ${it.positionInRoot().y}, ${it.size.width} wide" },
      )
    }
    val scroll = ScrollState(0)
    var width by mutableStateOf(200)
    setContent { MaterialTheme { Box(Modifier.size(width.dp, 200.dp).verticalScroll(scroll)) { host.root.Render(null) } } }
    waitForIdle()
    host.pump()
    waitForIdle()
    log.clear()
    tap.hold = true
    scrollBy(scroll, 1)
    runOnIdle { width = 150 }
    waitForIdle()
    scrollBy(scroll, 1)
    tap.release()
    assertEquals(listOf("150 wide", "at -2.0, 150 wide"), log)
    host.close()
  }

  /**
   * A scroll and a drag that report in the same frames, two frames, then a click of a second finger, then two frames more: on each side
   * of the click the guest gets one position and one delta, the newest and the sum, and none crosses it.
   */
  @Test fun aScrollAndADragOfOneFrameStayOnTheirSideOfAClick() = runComposeUiTest {
    val tap = EventTap()
    val log = mutableListOf<String>()
    val host = guestOnHost(tap) {
      GuestColumn(
        GuestModifier.guestFillMaxWidth().guestHeight(2000.guestDp)
          .guestOnGloballyPositioned { log += "at ${it.positionInRoot().y}" },
      ) {
        GuestBox(
          GuestModifier.guestFillMaxWidth().guestHeight(100.guestDp).guestDraggable(
            state = guestRememberDraggableState { log += "by $it" },
            orientation = GuestOrientation.Horizontal,
            startDragImmediately = true,
            onDragStarted = { log += "start" },
          ),
        )
        GuestBox(GuestModifier.guestFillMaxWidth().guestHeight(100.guestDp).guestClickable { log += "click" })
      }
    }
    val scroll = ScrollState(0)
    show(host, scroll)
    log.clear()
    tap.hold = true
    onNodeWithTag("slot").performTouchInput { down(0, Offset(20f, 50f)) }
    waitForIdle()
    mainClock.autoAdvance = false
    fun frames() = repeat(2) {
      runOnIdle { scroll.dispatchRawDelta(1f) }
      onNodeWithTag("slot").performTouchInput { moveBy(0, Offset(8f, 0f)) }
      mainClock.advanceTimeByFrame()
    }
    frames()
    onNodeWithTag("slot").performTouchInput {
      down(1, Offset(100f, 150f))
      up(1)
    }
    mainClock.advanceTimeByFrame()
    frames()
    mainClock.autoAdvance = true
    waitForIdle()
    tap.release()
    val click = log.indexOf("click")
    assertEquals(listOf("at -2.0", "by 16.0", "start"), log.take(click).sorted(), "before the click: $log")
    assertEquals(listOf("at -4.0", "by 16.0"), log.drop(click + 1).sorted(), "after it: $log")
    host.close()
  }

  /** A pinch while the guest is busy: its changes arrive as one, the zooms multiplied, the pans and rotations added up. */
  @Test fun aSlowGuestTakesAPinchAsOneChange() = runComposeUiTest {
    val tap = EventTap()
    var changes = 0
    var scale = 1f
    var pan = Offset.Zero
    var rotation = 0f
    val host = guestOnHost(tap) {
      GuestBox(
        GuestModifier.guestFillMaxSize().guestTransformable(
          guestRememberTransformableState { zoomChange, panChange, rotationChange ->
            changes++
            scale *= zoomChange
            pan += panChange
            rotation += rotationChange
          },
        ),
      )
    }
    show(host)
    fun pinched(hold: Boolean): List<Float> {
      changes = 0
      scale = 1f
      pan = Offset.Zero
      rotation = 0f
      tap.hold = hold
      onNodeWithTag("slot").performTouchInput {
        pinch(Offset(70f, 100f), Offset(40f, 100f), Offset(130f, 100f), Offset(170f, 110f))
      }
      waitForIdle()
      tap.release()
      return listOf(scale, pan.x, pan.y, rotation)
    }
    val quick = pinched(hold = false)
    assertTrue(changes > 5, "a guest that keeps up gets every change: $changes")
    val slow = pinched(hold = true)
    // Two at most: the "in progress" that Compose says a frame after the first change is never passed.
    assertTrue(changes in 1..2, "changes a slow guest gets: $changes")
    for (i in quick.indices) assertEquals(quick[i], slow[i], absoluteTolerance = 0.001f, "of $quick and $slow, $i")
    host.close()
  }

  // ---- a report of a kind this guest does not know (a newer host's) ----------------------------------------------------------

  /** What the guest says when the host's last report of [args] arguments comes twice more, as a kind it does not know. */
  private fun saidOfANewerKind(args: Int, guest: @Composable () -> Unit, gesture: ComposeUiTest.() -> Unit = {}): List<String> {
    val said = mutableListOf<String>()
    val sink = AnimationMismatches.sink
    try {
      runComposeUiTest {
        val tap = EventTap()
        val host = guestOnHost(tap, content = guest)
        show(host)
        gesture()
        waitForIdle()
        val known = tap.sent.last { it.tag.value < 0 && it.args.size == args }
        // Only now: a host renderer that decodes an animation points the sink at the host's own channel.
        AnimationMismatches.reset()
        AnimationMismatches.sink = { said += it }
        repeat(2) { tap.deliver(Event(known.id, known.tag, listOf(JsonPrimitive(-1 - 9)) + known.args.drop(1))) }
        host.close()
      }
    } finally {
      AnimationMismatches.sink = sink
      AnimationMismatches.reset()
    }
    return said
  }

  private fun assertSaidOnce(what: String, said: List<String>) {
    assertEquals(1, said.size, "said of $what: $said")
    assertTrue(what in said.single() && "kind 9" in said.single(), said.single())
  }

  @Test fun aReportOfAnUnknownKindIsSaidOnceAndLeftOut() {
    val log = mutableListOf<String>()
    var dragged = emptyList<String>()
    val drag = saidOfANewerKind(
      args = 4,
      guest = {
        GuestBox(
          GuestModifier.guestFillMaxSize().guestDraggable(
            state = guestRememberDraggableState { log += "delta" },
            orientation = GuestOrientation.Horizontal,
            startDragImmediately = true,
            onDragStopped = { log += "stop" },
          ),
        )
      },
    ) {
      onNodeWithTag("slot").performTouchInput {
        down(Offset(20f, 100f))
        moveBy(Offset(8f, 0f))
        up()
      }
      waitForIdle()
      dragged = log.toList()
    }
    assertSaidOnce("Modifier.draggable", drag)
    assertEquals("stop", dragged.last())
    assertEquals(dragged, log, "the unknown reports called nothing")

    val pinch = saidOfANewerKind(
      args = 10,
      guest = { GuestBox(GuestModifier.guestFillMaxSize().guestTransformable(guestRememberTransformableState { _, _, _ -> })) },
    ) {
      onNodeWithTag("slot").performTouchInput {
        pinch(Offset(70f, 100f), Offset(40f, 100f), Offset(130f, 100f), Offset(170f, 110f))
      }
    }
    assertSaidOnce("Modifier.transformable", pinch)

    val anchored = saidOfANewerKind(args = 12, guest = { GuestAnchoredReadGate(readOffset = true) {} })
    assertSaidOnce("Modifier.anchoredDraggable", anchored)
  }

  /** A scroll state's word is a field, so the fields beside an unknown one are still read. */
  @Test fun aScrollStatesUnknownFieldIsSaidOnceAndTheOthersAreRead() {
    val said = mutableListOf<String>()
    val sink = AnimationMismatches.sink
    AnimationMismatches.reset()
    AnimationMismatches.sink = { said += it }
    try {
      val state = GuestScrollState(0)
      repeat(2) { state.onHostWords(intArrayOf(8 * 5 + 7, ScrollStateWords.field(ScrollStateMembers.VALUE, 12))) }
      assertEquals(12, state.remote.peek(ScrollStateMembers.VALUE)!!.jsonPrimitive.int)
    } finally {
      AnimationMismatches.sink = sink
      AnimationMismatches.reset()
    }
    assertEquals(1, said.size, "$said")
    assertTrue("ScrollState" in said.single() && "kind 7" in said.single(), said.single())
  }

  /** A drag there and back: the deltas each way arrive as their sum, between the start and the stop, and nothing is lost. */
  @Test fun aSlowGuestTakesEveryPixelOfADragThereAndBack() = runComposeUiTest {
    val tap = EventTap()
    val log = mutableListOf<String>()
    val deltas = mutableListOf<Float>()
    val host = guestOnHost(tap) {
      GuestBox(
        GuestModifier.guestFillMaxSize().guestDraggable(
          state = guestRememberDraggableState {
            deltas += it
            log += "delta"
          },
          orientation = GuestOrientation.Horizontal,
          startDragImmediately = true,
          onDragStarted = { log += "start" },
          onDragStopped = { log += "stop" },
        ),
      )
    }
    show(host)
    tap.hold = true
    onNodeWithTag("slot").performTouchInput {
      down(Offset(20f, 100f))
      repeat(10) { moveBy(Offset(8f, 0f)) }
      repeat(5) { moveBy(Offset(-8f, 0f)) }
      up()
    }
    waitForIdle()
    tap.release()
    assertEquals(listOf("start", "delta", "delta", "stop"), log)
    assertEquals(listOf(80f, -40f), deltas)
    host.close()
  }

  /** An element that came into view and left while the guest was busy was seen: both changes arrive. */
  @Test fun aVisibilityChangeIsNeverDropped() = runComposeUiTest {
    val tap = EventTap()
    val seen = mutableListOf<Boolean>()
    val host = guestOnHost(tap) {
      GuestBox(GuestModifier.guestFillMaxWidth().guestHeight(50.guestDp).guestOnVisibilityChanged(minDurationMs = 0) { seen += it })
    }
    var offset by mutableStateOf(5000)
    setContent { MaterialTheme { Box(Modifier.size(200.dp).offset(y = offset.dp)) { host.root.Render(null) } } }
    fun settle() = repeat(3) {
      waitForIdle()
      host.pump()
    }
    settle()
    seen.clear()
    tap.hold = true
    for (y in listOf(0, 5000)) {
      offset = y
      settle()
      waitForIdle()
    }
    tap.release()
    assertEquals(listOf(true, false), seen)
    host.close()
  }
}
