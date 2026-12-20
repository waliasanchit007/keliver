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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.gestures.guest.AnchoredReadGate as GuestAnchoredReadGate
import dev.keliver.compose.core.composeui.gestures.native.AnchoredReadGate as NativeAnchoredReadGate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * U64 (17) (design §41.4): the host reports an `AnchoredDraggableState`'s offset and velocity only once the guest has read them. The
 * events the host sends to the guest are counted frame by frame (one report is [REPORT_EVENTS]: eleven words and the handle) over a
 * drag of ten frames, a hold, the release and the settle, against native Compose's final reading.
 */
@OptIn(ExperimentalTestApi::class)
class AnchoredReadGateTest {
  private val guests = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    guests.forEach { it.close() }
    guests.clear()
  }

  private class Run(val eventsPerFrame: List<Int>, val lines: List<String>)

  private val dragFrames = 10
  private val holdFrames = 8
  private val settleFrames = 30

  /**
   * One session: three frames at rest, then a finger drags 12 px a frame for [dragFrames] frames, holds for [holdFrames], lets go, and the
   * state settles for [settleFrames]. The screen reads `offset` from the start ([readFromStart]) or from frame [readAtFrame] (counted
   * from the first drag frame; -1: never).
   */
  private fun run(guest: Boolean, readFromStart: Boolean = false, readAtFrame: Int = -1): Run {
    val perFrame = mutableListOf<Int>()
    val lines = mutableListOf<String>()
    runComposeUiTest {
      mainClock.autoAdvance = false
      val read = mutableStateOf(readFromStart)
      var line = ""
      val tap = EventTap()
      val host = if (guest) guestOnHost(tap = tap) { GuestAnchoredReadGate(read.value) { line = it } }.also(guests::add) else null
      setContent {
        MaterialTheme {
          Box(Modifier.size(200.dp, 48.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativeAnchoredReadGate(read.value) { line = it }
          }
        }
      }
      fun frame(index: Int) {
        if (index == readAtFrame) {
          read.value = true
          Snapshot.sendApplyNotifications()
        }
        val before = tap.sent.size
        mainClock.advanceTimeByFrame()
        host?.pump(mainClock.currentTime * 1_000_000)
        perFrame += tap.sent.size - before
        lines += line
      }
      repeat(3) {
        mainClock.advanceTimeByFrame()
        host?.pump(mainClock.currentTime * 1_000_000)
      }
      var index = 0
      onNodeWithTag("slot").performTouchInput { down(Offset(20f, 24f)) }
      repeat(dragFrames) {
        onNodeWithTag("slot").performTouchInput { moveBy(Offset(12f, 0f)) }
        frame(index++)
      }
      repeat(holdFrames) { frame(index++) }
      onNodeWithTag("slot").performTouchInput { up() }
      repeat(settleFrames) { frame(index++) }
    }
    println("MS4-47 read gate (guest=$guest readFromStart=$readFromStart readAtFrame=$readAtFrame): events per frame $perFrame")
    return Run(perFrame, lines)
  }

  private fun Run.reports(frames: IntRange): Int = frames.sumOf { eventsPerFrame[it] } / REPORT_EVENTS

  private val dragRange = 0 until dragFrames
  private val holdRange = dragFrames until dragFrames + holdFrames

  /** (1) A screen that reads only `currentValue` gets no per-frame report; its values still arrive on the events they used. */
  @Test fun aStateWhoseOffsetIsNeverReadSendsNoPerFrameReport() {
    val native = run(guest = false)
    val guest = run(guest = true)
    val inDrag = guest.reports(dragRange)
    val total = guest.reports(guest.eventsPerFrame.indices)
    println("MS4-47 read gate, unread: $inDrag reports in the $dragFrames-frame drag, $total in all ${guest.eventsPerFrame.size} frames")
    assertTrue(inDrag <= 2, "reports in a drag of $dragFrames frames when nothing read the offset: $inDrag (was one a frame)")
    assertTrue(total <= 6, "reports over the drag, the hold and the settle: $total (was one on each frame the state moved)")
    assertEquals(native.lines.last(), guest.lines.last(), "the settled value comes back")
    assertEquals("Open", guest.lines.last())
  }

  /** (2) A screen that reads `offset` from the start gets the reports, one a frame while the finger drags, and the offset is the host's. */
  @Test fun aStateWhoseOffsetIsReadFromTheStartReportsEveryFrameOfTheDrag() {
    val native = run(guest = false, readFromStart = true)
    val guest = run(guest = true, readFromStart = true)
    val framesWithAReport = dragRange.count { guest.eventsPerFrame[it] >= REPORT_EVENTS }
    println("MS4-47 read gate, read from the start: reports on $framesWithAReport of $dragFrames drag frames")
    // The touch slop swallows the first frames of the drag; every later frame moves the box.
    assertTrue(framesWithAReport >= dragFrames - 3, "frames of the drag with a report: $framesWithAReport")
    assertEquals(native.lines.last(), guest.lines.last(), "settled reading")
    // The first reported value is current: with the finger held, the guest's reading is native's.
    assertEquals(native.lines[dragFrames + holdFrames - 1], guest.lines[dragFrames + holdFrames - 1], "the held offset")
  }

  /** (3) A state read only after the drag has started: the first report after the read carries the current offset (no stale frame). */
  @Test fun aStateReadAfterTheDragHasStartedGetsTheCurrentOffsetOnTheNextReport() {
    val readAt = dragFrames // the finger is held still from here on
    val native = run(guest = false, readAtFrame = readAt)
    val guest = run(guest = true, readAtFrame = readAt)
    val firstReport = holdRange.firstOrNull { guest.eventsPerFrame[it] >= REPORT_EVENTS }
    println("MS4-47 read gate, read at frame $readAt (finger held): first report at frame $firstReport")
    assertTrue(firstReport != null && firstReport - readAt <= 4, "frames from the first read to the first report: $firstReport")
    // After that report the guest's reading is the host's, though the finger has not moved since the read.
    val at = firstReport!! + 1
    assertEquals(native.lines[at], guest.lines[at], "the offset one frame after the first report, the finger held")
    assertEquals(native.lines.last(), guest.lines.last(), "settled reading")
  }

  /**
   * (4) A state first read while the finger is still MOVING (frame 5 of 10): until the host's first report the guest presents the
   * current value's anchor (KNOWN_BUGS U64 (17)); the first report arrives within 4 frames and carries the host's offset, not an anchor.
   * The printed lines show each frame's native and guest readings.
   */
  @Test fun aStateFirstReadWhileTheFingerMovesPresentsTheHostsOffsetOnTheFirstReport() {
    val readAt = 5
    val native = run(guest = false, readAtFrame = readAt)
    val guest = run(guest = true, readAtFrame = readAt)
    val firstReport = (readAt until dragFrames + holdFrames).firstOrNull { guest.eventsPerFrame[it] >= REPORT_EVENTS }
    println("MS4-47 read gate, read at frame $readAt (finger moving): first report at frame $firstReport")
    for (i in readAt until dragFrames + 2) println("  frame $i native=${native.lines[i]} guest=${guest.lines[i]}")
    assertTrue(firstReport != null && firstReport - readAt <= 4, "frames from the first read to the first report: $firstReport")
    // The frame the first report arrives, the guest presents the offset the host had at the frame before (one round trip), not an anchor.
    val at = firstReport!!
    assertTrue(
      guest.lines[at] == native.lines[at] || guest.lines[at] == native.lines[at - 1],
      "first reported offset ${guest.lines[at]} vs host ${native.lines[at - 1]} / ${native.lines[at]}",
    )
    assertEquals(native.lines[dragFrames + holdFrames - 1], guest.lines[dragFrames + holdFrames - 1], "the held offset")
    assertEquals(native.lines.last(), guest.lines.last(), "settled reading")
  }

  private companion object {
    /** One snapshot: eleven words (kind, three value ids, offset and velocity as two words each, animating, applied anchors, flags) and the handle. */
    const val REPORT_EVENTS = 12
  }
}
