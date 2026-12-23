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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.lazy.LazyListState as GuestLazyListState
import dev.keliver.compose.foundation.lazy.LazyListStateWire
import dev.keliver.compose.remote.RemoteReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * §45.8: what a screen reads of a list's state is what real Compose says once a scroll has settled, and the host reports a field
 * only while a composition reads it. The host's list is Compose's own `LazyColumn` (rows of 50 dp in a 200 dp viewport) driven by a
 * scripted scroll (a fixed delta per frame, no clock); the guest's `LazyListState` is the one the generated stub sends, its wire crossing
 * as JSON, its report coming back as JSON, through the generated host's own `ReportListFields`. Time is never read: the script is frames.
 */
class ListScrollPositionsTest {
  /** What one run counted. */
  private class Run(val guest: GuestLazyListState, val real: () -> LazyListState, val reports: () -> Int, val viewportReports: () -> Int)

  private fun ComposeUiTest.host(guest: GuestLazyListState, count: Int = 100, read: @Composable (GuestLazyListState) -> Unit): Run {
    lateinit var real: LazyListState
    var reports = 0
    var viewports = 0
    setContent {
      read(guest)
      // The guest's binding records what is read; the wire carries it to the host and the report comes back, both as JSON text.
      guest.remote.bind()
      val wire = Json.decodeFromString(LazyListStateWire.serializer(), Json.encodeToString(LazyListStateWire.serializer(), guest.wire))
      real = rememberLazyListState()
      val host = rememberLazyHost(real)
      LazyColumn(Modifier.height(200.dp), state = real) { items(count) { Box(Modifier.height(50.dp)) } }
      ReportLazyViewport(host) { first, last, offset ->
        viewports++
        guest.onHostViewport(first, last, offset)
      }
      ReportListFields(wire.fields, real) { report ->
        reports++
        guest.remote.onHostReport(Json.decodeFromString(RemoteReport.serializer(), Json.encodeToString(RemoteReport.serializer(), report)))
      }
    }
    waitForIdle()
    return Run(guest, { real }, { reports }, { viewports })
  }

  /** A scroll of [frames] frames of [delta] px each, one idle wait per frame (what a drag delivers). */
  private fun ComposeUiTest.scroll(run: Run, frames: Int, delta: Float) {
    repeat(frames) {
      runOnIdle { run.real().dispatchRawDelta(delta) }
      waitForIdle()
    }
  }

  @Test fun theOffsetAndCanScrollBackwardAreNeverStaleForAReader() = runComposeUiTest {
    val guest = GuestLazyListState()
    // The usual pattern: a shadow under the top bar, a scroll-to-top button.
    var shadow = false
    val run = host(guest) { shadow = it.firstVisibleItemIndex > 0 || it.firstVisibleItemScrollOffset > 0 }
    assertEquals(false, shadow)
    // Inside item 0: 20 px. The viewport events (first and last item) say nothing; the reader's field does.
    scroll(run, frames = 1, delta = 20f)
    assertEquals(20, run.real().firstVisibleItemScrollOffset)
    assertEquals(20, guest.firstVisibleItemScrollOffset)
    assertTrue(shadow, "the shadow shows once the list left its top, inside the first item")
    assertTrue(guest.canScrollBackward)
    // Back to the very top, inside item 0.
    scroll(run, frames = 1, delta = -20f)
    assertEquals(0, guest.firstVisibleItemScrollOffset)
    assertEquals(false, guest.canScrollBackward)
    assertEquals(false, shadow, "and gone when it came back")
  }

  @Test fun everyValueAReaderSeesEqualsComposeAfterTheScrollSettles() = runComposeUiTest {
    val guest = GuestLazyListState()
    val run = host(guest) {
      it.firstVisibleItemScrollOffset
      it.canScrollBackward
      it.canScrollForward
      it.isScrollInProgress
      it.layoutInfo
    }
    for (step in listOf(10f, 33f, 70f, 120f, -45f, 400f, 5000f, -200f)) {
      scroll(run, frames = 3, delta = step)
      val real = run.real()
      assertEquals(real.firstVisibleItemScrollOffset, guest.firstVisibleItemScrollOffset, "offset after $step")
      assertEquals(real.canScrollBackward, guest.canScrollBackward, "canScrollBackward after $step")
      assertEquals(real.canScrollForward, guest.canScrollForward, "canScrollForward after $step")
      assertEquals(false, guest.isScrollInProgress, "isScrollInProgress after $step")
      val expected = real.layoutInfo
      val got = guest.layoutInfo
      assertEquals(expected.totalItemsCount, got.totalItemsCount)
      assertEquals(expected.viewportStartOffset, got.viewportStartOffset)
      assertEquals(expected.viewportEndOffset, got.viewportEndOffset)
      assertEquals(expected.viewportSize.width, got.viewportSize.width)
      assertEquals(expected.viewportSize.height, got.viewportSize.height)
      assertEquals(expected.beforeContentPadding, got.beforeContentPadding)
      assertEquals(expected.afterContentPadding, got.afterContentPadding)
      assertEquals(
        expected.visibleItemsInfo.map { Triple(it.index, it.offset, it.size) },
        got.visibleItemsInfo.map { Triple(it.index, it.offset, it.size) },
        "visible items after $step",
      )
      // A list that gives no key has Compose's internal `DefaultLazyKey(index)`: the guest's stand-in is the index itself.
      assertEquals(expected.visibleItemsInfo.map { it.index }, got.visibleItemsInfo.map { it.key }, "keys (the index when the list gives none)")
    }
    // The end: a "load more near the end" reads the last visible index against the total.
    scroll(run, frames = 2, delta = 100_000f)
    assertEquals(false, guest.canScrollForward)
    assertEquals(99, guest.layoutInfo.visibleItemsInfo.last().index)
    assertEquals(100, guest.layoutInfo.totalItemsCount)
  }

  @Test fun aListNobodyReadsReportsNothingAndSendsTheWireItAlwaysDid() = runComposeUiTest {
    val guest = GuestLazyListState()
    val run = host(guest) { }
    assertNull(guest.wire.fields, "no field was read: no remote wire")
    scroll(run, frames = 60, delta = 7f)
    assertEquals(0, run.reports(), "no reader, no report")
    assertNull(guest.wire.fields)
  }

  @Test fun messagesPerScrollWithoutAReaderAreTheViewportReportsOnly() = runComposeUiTest {
    // 60 frames of 7 px: 420 px, past 8 rows of 50 dp.
    val without = host(GuestLazyListState()) { }
    scroll(without, frames = 60, delta = 7f)
    assertEquals(0, without.reports())
    println("MESSAGES no reader: 0 field reports and ${without.viewportReports()} viewport reports in 60 frames")
  }

  @Test fun aReaderOfTheOffsetGetsAtMostOneReportPerFrame() = runComposeUiTest {
    val guest = GuestLazyListState()
    val run = host(guest) { it.firstVisibleItemScrollOffset }
    val before = run.reports()
    scroll(run, frames = 60, delta = 7f)
    val during = run.reports() - before
    assertTrue(during in 1..60, "at most one report per frame: $during in 60 frames")
    println("MESSAGES offset reader: $during field reports and ${run.viewportReports()} viewport reports in 60 frames")
  }

  @Test fun aReaderOfTheLayoutGetsAtMostOneReportPerFrameToo() = runComposeUiTest {
    val guest = GuestLazyListState()
    val run = host(guest) { it.layoutInfo }
    val before = run.reports()
    scroll(run, frames = 60, delta = 7f)
    val during = run.reports() - before
    assertTrue(during in 1..60, "at most one report per frame: $during in 60 frames")
    println("MESSAGES layout reader: $during field reports and ${run.viewportReports()} viewport reports in 60 frames")
  }
}
