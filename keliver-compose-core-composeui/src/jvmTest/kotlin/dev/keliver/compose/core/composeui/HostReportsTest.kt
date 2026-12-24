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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.clickable as guestClickable
import dev.keliver.compose.foundation.gestures.Orientation as GuestOrientation
import dev.keliver.compose.foundation.gestures.draggable as guestDraggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState as guestRememberDraggableState
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.fillMaxSize as guestFillMaxSize
import dev.keliver.compose.foundation.layout.fillMaxWidth as guestFillMaxWidth
import dev.keliver.compose.foundation.layout.height as guestHeight
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.layout.onGloballyPositioned as guestOnGloballyPositioned
import dev.keliver.compose.ui.layout.onVisibilityChanged as guestOnVisibilityChanged
import dev.keliver.compose.ui.layout.positionInRoot
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.JsonNull

/** §47: what a newer host report does to one a slow guest has not taken yet, rule by rule and with the real host and guest. */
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

  @Test fun commandsAreAcknowledgedInOneReport() {
    assertNull(acknowledgements(RemoteReport()))
    val report = RemoteReport(done = mapOf(1 to JsonNull, 2 to JsonNull), failed = mapOf(3 to "no"), cancelled = listOf(4))
    assertContentEquals(intArrayOf(4, 8, 13, 18), acknowledgements(report))
    assertContentEquals(intArrayOf(0, 4, 8, 13, 18), acknowledgements(report, 0))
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

  /** A drag there and back:the deltas each way arrive as their sum, between the start and the stop, and nothing is lost. */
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
