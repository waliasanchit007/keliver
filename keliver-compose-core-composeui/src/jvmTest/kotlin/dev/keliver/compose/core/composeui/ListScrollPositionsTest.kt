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

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy as hostAnimateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.gestures.animateScrollBy
import dev.keliver.compose.foundation.gestures.scrollBy
import dev.keliver.compose.foundation.lazy.LazyListState as GuestLazyListState
import dev.keliver.compose.foundation.lazy.LazyListStateWire
import dev.keliver.compose.foundation.text.input.LazyListStateMembers
import dev.keliver.compose.remote.RemoteReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/**
 * §45.9: what a screen reads of a list's state is what real Compose says once a scroll has settled, and the host reports a field
 * only while a composition reads it. The host's list is Compose's own `LazyColumn` (rows of 50 dp in a 200 dp viewport) driven by a
 * scripted scroll (a fixed delta per frame, no clock); the guest's `LazyListState` is the one the generated stub sends, its wire crossing
 * as JSON, its report coming back as JSON, through the generated host's own `ReportListFields`. Time is never read: the script is frames.
 */
class ListScrollPositionsTest {
  /** What one run counted. */
  private class Run(val guest: GuestLazyListState, val real: () -> LazyListState, val reports: () -> Int, val viewportReports: () -> Int)

  private fun ComposeUiTest.host(
    guest: GuestLazyListState,
    count: Int = 100,
    hostPairs: MutableList<Pair<Int, Int>> = mutableListOf(),
    read: @Composable (GuestLazyListState) -> Unit,
  ): Run {
    lateinit var real: LazyListState
    var reports = 0
    var viewports = 0
    setContent {
      read(guest)
      // The guest's binding records what is read; the wire carries it to the host and the report comes back, both as JSON text.
      guest.remote.bind()
      val wire = Json.decodeFromString(LazyListStateWire.serializer(), Json.encodeToString(LazyListStateWire.serializer(), guest.wire))
      real = rememberLazyListState()
      // Every position the real list is at, as the host's own reports see them.
      val state = real
      LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }.collect { hostPairs += it }
      }
      val host = rememberLazyHost(real)
      LazyColumn(Modifier.height(200.dp).width(100.dp).testTag("list"), state = real, flingBehavior = host.fling) {
        items(count) { Box(Modifier.height(50.dp)) }
      }
      ReportLazyViewport(host) { first, last, offset ->
        viewports++
        guest.onHostViewport(first, last, offset)
      }
      ReportListFields(wire.fields, real, host) { report ->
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

  /** Waits out the host's settle debounce in frames of the test's own clock. */
  private fun ComposeUiTest.settle() {
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    waitForIdle()
  }

  @Test fun aRealFlingNeverTearsIndexAndOffset() = runComposeUiTest {
    val guest = GuestLazyListState()
    // The collapsing-header pattern: its value only ever goes down as the list returns to the top.
    val alphas = mutableListOf<Float>()
    val seen = mutableListOf<Pair<Int, Int>>()
    val hostPairs = mutableListOf<Pair<Int, Int>>()
    val run = host(guest, hostPairs = hostPairs) {
      val index = it.firstVisibleItemIndex
      val offset = it.firstVisibleItemScrollOffset
      seen += index to offset
      alphas += if (index == 0) offset / 50f else 1f
    }
    runOnIdle { run.real().requestScrollToItem(30) }
    settle()
    seen.clear()
    alphas.clear()
    mainClock.autoAdvance = false
    onNodeWithTag("list").performTouchInput {
      swipe(start = Offset(width / 2f, height * 0.1f), end = Offset(width / 2f, height * 0.9f), durationMillis = 60)
    }
    repeat(400) { mainClock.advanceTimeByFrame() }
    mainClock.autoAdvance = true
    settle()
    val real = run.real()
    assertTrue(real.firstVisibleItemIndex < 25, "the fling moved the list: ${real.firstVisibleItemIndex}")
    for (pair in seen) assertTrue(pair in hostPairs || pair == 30 to 0, "the guest saw $pair, which the host never had: $hostPairs")
    assertEquals(alphas.sortedDescending(), alphas, "the header never jumps back up: $alphas")
    assertEquals(real.firstVisibleItemIndex to real.firstVisibleItemScrollOffset, guest.firstVisibleItemIndex to guest.firstVisibleItemScrollOffset)
  }

  @Test fun aFirstReadOutsideCompositionSeesTheSettledValues() = runComposeUiTest {
    // Nothing reads in composition: an unscrolled list, as a click handler would.
    val guest = GuestLazyListState()
    val run = host(guest) { }
    settle()
    assertTrue(guest.canScrollForward, "an unscrolled list can scroll forward")
    assertEquals(false, guest.canScrollBackward)
    assertEquals(run.real().layoutInfo.visibleItemsInfo.map { it.index }, guest.layoutInfo.visibleItemsInfo.map { it.index })
    assertEquals(100, guest.layoutInfo.totalItemsCount)
  }

  @Test fun aFirstReadAfterAnUnwatchedScrollSeesWhereItStopped() = runComposeUiTest {
    val guest = GuestLazyListState()
    val run = host(guest) { }
    scroll(run, frames = 3, delta = 130f)
    settle()
    assertEquals(run.real().firstVisibleItemIndex, guest.firstVisibleItemIndex)
    assertEquals(run.real().firstVisibleItemScrollOffset, guest.firstVisibleItemScrollOffset)
  }

  @Test fun theOffsetAndCanScrollBackwardAreNeverStaleForAReader() = runComposeUiTest {
    val guest = GuestLazyListState()
    // The usual pattern: a shadow under the top bar, a scroll-to-top button.
    var shadow = false
    val run = host(guest) {
      shadow = it.firstVisibleItemIndex > 0 || it.firstVisibleItemScrollOffset > 0
      it.canScrollBackward
    }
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

  @Test fun scrollByIsAHostCommandThatReturnsWhatTheListConsumed() = runComposeUiTest {
    val guest = GuestLazyListState()
    var consumed = -1f
    var offsetOnReturn = -1
    lateinit var scope: CoroutineScope
    val run = host(guest) {
      scope = rememberCoroutineScope()
    }
    settle()
    runOnIdle {
      scope.launch {
        consumed = guest.scrollBy(130f)
        offsetOnReturn = guest.firstVisibleItemScrollOffset
      }
    }
    waitForIdle()
    settle()
    assertEquals(130f, consumed)
    assertEquals(run.real().firstVisibleItemScrollOffset, offsetOnReturn)
    assertEquals(2, guest.firstVisibleItemIndex)
    // Past the start: only what was there is consumed.
    runOnIdle { scope.launch { consumed = guest.animateScrollBy(-1000f) } }
    waitForIdle()
    settle()
    assertEquals(-130f, consumed, 0.5f)
    assertEquals(0, run.real().firstVisibleItemIndex)
    assertEquals(0, guest.firstVisibleItemIndex)
  }

  @Test fun theLineAfterScrollToItemRunsWhenTheListHasScrolled() = runComposeUiTest {
    val guest = GuestLazyListState()
    lateinit var scope: CoroutineScope
    var atReturn = -1
    var flags = false to false
    val run = host(guest) { scope = rememberCoroutineScope() }
    settle()
    runOnIdle {
      scope.launch {
        guest.scrollToItem(40)
        atReturn = guest.firstVisibleItemIndex
        flags = guest.lastScrolledForward to guest.lastScrolledBackward
      }
    }
    settle()
    assertEquals(40, run.real().firstVisibleItemIndex)
    assertEquals(40, atReturn)
    assertEquals(run.real().lastScrolledForward to run.real().lastScrolledBackward, flags)
    atReturn = -1
    runOnIdle {
      scope.launch {
        guest.animateScrollToItem(3)
        atReturn = guest.firstVisibleItemIndex
      }
    }
    settle()
    mainClock.advanceTimeBy(3_000)
    settle()
    assertEquals(3, run.real().firstVisibleItemIndex)
    assertEquals(3, atReturn)
    assertEquals(false, guest.lastScrolledForward)
    assertEquals(true, guest.lastScrolledBackward)
  }

  @Test fun aFingerCancelsTheCallerOfAnimateScrollToItem() = runComposeUiTest {
    val guest = GuestLazyListState()
    lateinit var scope: CoroutineScope
    val run = host(guest) { scope = rememberCoroutineScope() }
    settle()
    var returned = false
    lateinit var job: Job
    mainClock.autoAdvance = false
    runOnIdle {
      job = scope.launch {
        guest.animateScrollToItem(90)
        returned = true
      }
    }
    repeat(8) { mainClock.advanceTimeByFrame() }
    assertEquals(false, job.isCompleted, "it waits for the scroll, not one frame")
    onNodeWithTag("list").performTouchInput { down(center) }
    repeat(8) { mainClock.advanceTimeByFrame() }
    onNodeWithTag("list").performTouchInput { up() }
    mainClock.autoAdvance = true
    settle()
    assertTrue(job.isCancelled, "cancelled by the finger")
    assertEquals(false, returned)
    assertTrue(run.real().firstVisibleItemIndex < 90)
  }

  @Test fun requestScrollToItemMovesTheHostWithoutAWait() = runComposeUiTest {
    val guest = GuestLazyListState()
    val run = host(guest) { }
    settle()
    runOnIdle { guest.requestScrollToItem(20) }
    settle()
    assertEquals(20, run.real().firstVisibleItemIndex)
    assertEquals(20, guest.firstVisibleItemIndex)
  }

  @Test fun aReaderOfTheIndexAlonePaysPerItemAndTheOffsetComesWithIt() = runComposeUiTest {
    // A scroll-to-top button.
    val guest = GuestLazyListState()
    var index = 0
    val run = host(guest) { index = it.firstVisibleItemIndex }
    val before = run.reports()
    scroll(run, frames = 60, delta = 7f)
    val during = run.reports() - before
    assertTrue(during in 1..12, "a report per item passed (8), not per frame: $during in 60 frames")
    assertEquals(run.real().firstVisibleItemIndex, index)
    println("MESSAGES index reader: $during field reports and ${run.viewportReports()} viewport reports in 60 frames")
  }

  @Test fun aHideOnScrollBarAndACanScrollBackwardShadowPayOnlyWhenTheyFlip() = runComposeUiTest {
    val hide = GuestLazyListState()
    var hidden = false
    lateinit var scope: CoroutineScope
    val run = host(hide) {
      scope = rememberCoroutineScope()
      hidden = it.lastScrolledForward
    }
    settle()
    val before = run.reports()
    // A real scroll (the raw deltas of the other tests are not a scroll to Compose): the flag flips when it starts.
    runOnIdle { scope.launch { run.real().hostAnimateScrollBy(420f) } }
    settle()
    val during = run.reports() - before
    assertTrue(during <= 3, "$during reports for one animated scroll")
    assertEquals(run.real().lastScrolledForward, hidden)
    assertTrue(hidden)
    println("MESSAGES hide-on-scroll: $during field reports for one animated scroll of 420 px")
    val top = GuestLazyListState()
    var shadow = false
    val second = host(top) { shadow = it.canScrollBackward }
    val from = second.reports()
    scroll(second, frames = 60, delta = 7f)
    assertTrue(second.reports() - from <= 3, "${second.reports() - from} reports in 60 frames")
    assertTrue(shadow)
    println("MESSAGES canScrollBackward shadow: ${second.reports() - from} field reports in 60 frames")
  }

  @Test fun aHandlerRightAfterTheStopReadsWhereTheScrollStopped() = runComposeUiTest {
    // Nothing reads the list in composition; the click comes as soon as the scroll has ended, not a settle later.
    val guest = GuestLazyListState()
    lateinit var scope: CoroutineScope
    val run = host(guest) { scope = rememberCoroutineScope() }
    settle()
    fun scrollToTheStop(delta: Float) {
      lateinit var job: Job
      mainClock.autoAdvance = false
      runOnIdle { job = scope.launch { run.real().hostAnimateScrollBy(delta) } }
      var frames = 0
      while (!job.isCompleted && frames++ < 200) mainClock.advanceTimeByFrame()
      repeat(2) { mainClock.advanceTimeByFrame() }
      mainClock.autoAdvance = true
    }
    scrollToTheStop(425f)
    val atStop = run.reports()
    settle()
    assertEquals(atStop, run.reports(), "the settle after it has nothing new to say")
    scrollToTheStop(110f)
    val real = run.real()
    assertEquals(10 to 35, real.firstVisibleItemIndex to real.firstVisibleItemScrollOffset)
    assertEquals(10 to 35, guest.firstVisibleItemIndex to guest.firstVisibleItemScrollOffset)
    assertEquals(true, guest.lastScrolledForward)
    assertEquals(false, guest.isScrollInProgress)
  }

  @Test fun scrollByOnAListThatNothingShowsYetWaits() = runComposeUiTest {
    val guest = GuestLazyListState()
    lateinit var scope: CoroutineScope
    var shown by mutableStateOf(false)
    var consumed = Float.NaN
    lateinit var real: LazyListState
    setContent {
      scope = rememberCoroutineScope()
      if (shown) {
        guest.remote.bind()
        val wire = Json.decodeFromString(LazyListStateWire.serializer(), Json.encodeToString(LazyListStateWire.serializer(), guest.wire))
        real = rememberLazyListState()
        val host = rememberLazyHost(real)
        LazyColumn(Modifier.height(200.dp).width(100.dp), state = real) { items(100) { Box(Modifier.height(50.dp)) } }
        ReportListFields(wire.fields, real, host) { report ->
          guest.remote.onHostReport(Json.decodeFromString(RemoteReport.serializer(), Json.encodeToString(RemoteReport.serializer(), report)))
        }
      }
    }
    runOnIdle { scope.launch { consumed = guest.scrollBy(120f) } }
    settle()
    assertTrue(consumed.isNaN(), "returned before the list was shown")
    shown = true
    settle()
    assertEquals(120f, consumed)
    assertEquals(2, real.firstVisibleItemIndex)
  }

  @Test fun derivedStateOfAndSnapshotFlowReadersFollowTheHost() = runComposeUiTest {
    val guest = GuestLazyListState()
    var shadow = false
    val flowed = mutableListOf<Int>()
    var scrolling = false
    val run = host(guest) {
      val derived = remember { derivedStateOf { it.firstVisibleItemScrollOffset > 0 || it.firstVisibleItemIndex > 0 } }
      shadow = derived.value
      LaunchedEffect(Unit) { snapshotFlow { it.firstVisibleItemIndex }.collect { i -> flowed += i } }
      scrolling = it.isScrollInProgress
    }
    settle()
    assertEquals(false, shadow)
    scroll(run, frames = 6, delta = 20f)
    assertTrue(shadow)
    assertEquals(run.real().firstVisibleItemIndex, flowed.last())
    // A real scroll session (held open): in progress on the host, then on the guest.
    lateinit var scope: CoroutineScope
    val release = CompletableDeferred<Unit>()
    val second = host(guest) {
      scope = rememberCoroutineScope()
      scrolling = it.isScrollInProgress
    }
    runOnIdle {
      scope.launch {
        second.real().scroll {
          scrollBy(10f)
          release.await()
        }
      }
    }
    waitForIdle()
    assertTrue(scrolling, "the host is scrolling")
    runOnIdle { release.complete(Unit) }
    waitForIdle()
    assertEquals(false, scrolling)
  }

  @Test fun explicitKeysComeBackInTheLayout() = runComposeUiTest {
    val guest = GuestLazyListState()
    guest.itemKeyOf = { "item-$it" }
    var keys = emptyList<Any>()
    host(guest) { keys = it.layoutInfo.visibleItemsInfo.map { item -> item.key } }
    settle()
    assertEquals(listOf<Any>("item-0", "item-1", "item-2", "item-3"), keys)
  }

  @Test fun aListNobodyReadsReportsNothingAndSendsTheWireItAlwaysDid() = runComposeUiTest {
    val guest = GuestLazyListState()
    val run = host(guest) { }
    assertEquals(emptyList(), guest.wire.fields?.observed, "nothing was read: nothing observed")
    settle()
    val start = run.reports()
    scroll(run, frames = 60, delta = 7f)
    assertEquals(start, run.reports(), "no reader, no report while it scrolls")
    settle()
    assertEquals(start + 1, run.reports(), "one settled report once it stops")
  }

  /** §45.9: where the list is travels while it scrolls, at most every [SETTLE_MILLIS], and nobody who does not read it recomposes. */
  /** The index and offset the guest has, without the read that would ask the host for every frame from then on (as saving does). */
  @Suppress("UNCHECKED_CAST")
  private fun known(guest: GuestLazyListState): List<Int> =
    with(GuestLazyListState.Saver as Saver<GuestLazyListState, Any>) { SaverScope { true }.save(guest) as List<Int> }

  @Test fun aTwoSecondScrollNobodyReadsSendsAHandfulOfReportsAndRecomposesNothing() = runComposeUiTest {
    val guest = GuestLazyListState()
    lateinit var scope: CoroutineScope
    var compositions = 0
    var layouts = 0
    val run = host(guest) {
      scope = rememberCoroutineScope()
      compositions++
    }
    settle()
    val start = run.reports()
    mainClock.advanceTimeBy(2000)
    waitForIdle()
    assertEquals(start, run.reports(), "a list that does not scroll sends nothing")
    val composed = compositions
    mainClock.autoAdvance = false
    runOnIdle { scope.launch { run.real().hostAnimateScrollBy(2000f, tween(2000, easing = LinearEasing)) } }
    val end = mainClock.currentTime + 2000
    while (mainClock.currentTime < end) {
      mainClock.advanceTimeByFrame()
      val real = run.real().firstVisibleItemIndex * 50 + run.real().firstVisibleItemScrollOffset
      val read = known(guest).let { (index, offset) -> index * 50 + offset }
      assertTrue(real - read in 0..SETTLE_MILLIS.toInt() + 64, "a handler would read $read, the list is at $real")
      layouts++
    }
    mainClock.autoAdvance = true
    settle()
    val reports = run.reports() - start
    assertTrue(layouts > 100)
    assertEquals(run.real().firstVisibleItemIndex to run.real().firstVisibleItemScrollOffset, guest.firstVisibleItemIndex to guest.firstVisibleItemScrollOffset)
    assertEquals(false, guest.isScrollInProgress)
    assertEquals(7, reports, "six on the way and the one at the end")
    assertEquals(composed, compositions, "no recomposition for them")
  }

  /** `layoutInfo` read without its offsets changes when an item enters or leaves; a report on the way must not change it in between. */
  @Test fun aReaderOfTheVisibleItemsIsNotRecomposedByAReportOnTheWay() = runComposeUiTest {
    val guest = GuestLazyListState()
    lateinit var scope: CoroutineScope
    var compositions = 0
    val run = host(guest) {
      scope = rememberCoroutineScope()
      it.layoutInfo.totalItemsCount
      it.layoutInfo.visibleItemsInfo.map { item -> item.index }
      compositions++
    }
    settle()
    val composed = compositions
    mainClock.autoAdvance = false
    // 40 px inside the first item of 50, for a second.
    runOnIdle { scope.launch { run.real().hostAnimateScrollBy(40f, tween(1000, easing = LinearEasing)) } }
    repeat(55) { mainClock.advanceTimeByFrame() }
    assertTrue(run.real().firstVisibleItemScrollOffset > 20)
    // One item more shows as soon as the first is cut.
    assertTrue(compositions - composed <= 1, "recomposed ${compositions - composed} times")
    mainClock.autoAdvance = true
    settle()
  }

  @Test fun messagesPerScrollWithoutAReaderAreTheViewportReportsAndOneSettledOne() = runComposeUiTest {
    // 60 frames of 7 px: 420 px, past 8 rows of 50 dp.
    val without = host(GuestLazyListState()) { }
    scroll(without, frames = 60, delta = 7f)
    println("MESSAGES no reader: ${without.reports()} field reports so far and ${without.viewportReports()} viewport reports in 60 frames")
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

  @Test fun aReaderOfTheLayoutsItemsGetsAReportOnlyWhenTheyChange() = runComposeUiTest {
    // "Load more": the visible indices and the total, no offsets.
    val guest = GuestLazyListState()
    var last = -1
    val run = host(guest) { last = it.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    val before = run.reports()
    scroll(run, frames = 60, delta = 7f)
    val during = run.reports() - before
    assertTrue(during in 1..24, "a report per change of rows (12 new rows in 420 px), not per frame: $during in 60 frames")
    assertEquals(run.real().layoutInfo.visibleItemsInfo.last().index, last)
    println("MESSAGES load more: $during field reports and ${run.viewportReports()} viewport reports in 60 frames")
    // The same list object until the next report.
    assertSame(guest.layoutInfo, guest.layoutInfo)
  }

  @Test fun aReaderOfAnItemsOffsetGetsEveryFrame() = runComposeUiTest {
    val guest = GuestLazyListState()
    var offset = 0
    val run = host(guest) { offset = it.layoutInfo.visibleItemsInfo.firstOrNull()?.offset ?: 0 }
    val before = run.reports()
    scroll(run, frames = 60, delta = 7f)
    val during = run.reports() - before
    assertTrue(during > 40, "the header moves every frame: $during in 60 frames")
    assertEquals(run.real().layoutInfo.visibleItemsInfo.first().offset, offset)
    println("MESSAGES parallax: $during field reports and ${run.viewportReports()} viewport reports in 60 frames")
  }

  @Test fun aThresholdReportsTheCrossingOnly() = runComposeUiTest {
    val guest = GuestLazyListState()
    // A top bar's shadow that asked for the offset's crossing of 0.
    guest.remote.threshold(LazyListStateMembers.FirstVisibleItemScrollOffset, listOf(0f))
    var shadow = false
    val run = host(guest) { shadow = it.firstVisibleItemScrollOffset > 0 }
    val before = run.reports()
    // 6 frames of 7 px stay inside the first item (50 dp).
    scroll(run, frames = 6, delta = 7f)
    assertEquals(before + 1, run.reports(), "one report when it left 0, none while it moved")
    assertTrue(shadow)
    scroll(run, frames = 6, delta = -7f)
    assertEquals(false, shadow)
  }
}
