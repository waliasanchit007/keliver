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
@file:OptIn(ExperimentalTestApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.gestures.animateScrollBy
import dev.keliver.compose.foundation.gestures.scrollBy
import dev.keliver.compose.foundation.lazy.grid.LazyGridState as GuestLazyGridState
import dev.keliver.compose.foundation.lazy.grid.rememberLazyGridState
import dev.keliver.compose.foundation.pager.PagerState as GuestPagerState
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

/** §45.9: a pager's `layoutInfo`, and `scrollBy` on a grid and a pager, against the host's real Compose state. */
class PagerScrollTest {
  private fun wire(w: RemoteObjectWire) = Json.decodeFromString(RemoteObjectWire.serializer(), Json.encodeToString(RemoteObjectWire.serializer(), w))

  private fun report(r: RemoteReport) = Json.decodeFromString(RemoteReport.serializer(), Json.encodeToString(RemoteReport.serializer(), r))

  private fun ComposeUiTest.settle() {
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    waitForIdle()
  }

  @Test fun aPagersLayoutInfoEqualsComposesAndScrollByConsumes() = runComposeUiTest {
    lateinit var guest: GuestPagerState
    lateinit var real: PagerState
    lateinit var scope: CoroutineScope
    setContent {
      scope = rememberCoroutineScope()
      guest = rememberPagerState { 10 }
      guest.layoutInfo.visiblePagesInfo.firstOrNull()?.offset
      val w = wire(guest.remote.bind())
      real = GeneratedRemoteObjects.hostPagerState(w) { guest.onHostReport(report(it)) }!!
      HorizontalPager(state = real, modifier = Modifier.height(100.dp).width(200.dp)) { Box(Modifier.fillMaxSize()) }
    }
    waitForIdle()
    fun same(where: String) {
      val e = real.layoutInfo
      val g = guest.layoutInfo
      assertEquals(e.pageSize, g.pageSize, where)
      assertEquals(e.viewportStartOffset, g.viewportStartOffset, where)
      assertEquals(e.viewportEndOffset, g.viewportEndOffset, where)
      assertEquals(e.viewportSize.width, g.viewportSize.width, where)
      assertEquals(e.visiblePagesInfo.map { it.index to it.offset }, g.visiblePagesInfo.map { it.index to it.offset }, where)
    }
    settle()
    same("unscrolled")
    for (step in listOf(30f, 190f, 500f, -100f)) {
      runOnIdle { real.dispatchRawDelta(step) }
      waitForIdle()
      settle()
      same("after $step")
    }
    var consumed = Float.NaN
    val before = real.currentPage * real.layoutInfo.pageSize + real.currentPageOffsetFraction * real.layoutInfo.pageSize
    runOnIdle { scope.launch { consumed = guest.scrollBy(60f) } }
    settle()
    assertEquals(60f, consumed)
    assertEquals(before + 60f, real.currentPage * real.layoutInfo.pageSize + real.currentPageOffsetFraction * real.layoutInfo.pageSize, 0.5f)
  }

  /** Nothing composes over the fields: a click handler's first read of each must be Compose's (the settled report). */
  @Test fun everyFieldOfAPagerAndAGridIsRightAtTheFirstReadOutsideComposition() = runComposeUiTest {
    lateinit var guestPager: GuestPagerState
    lateinit var realPager: PagerState
    lateinit var guestGrid: GuestLazyGridState
    lateinit var realGrid: LazyGridState
    setContent {
      guestPager = rememberPagerState(initialPage = 2) { 10 }
      guestGrid = rememberLazyGridState(initialFirstVisibleItemIndex = 30, initialFirstVisibleItemScrollOffset = 7)
      val p = wire(guestPager.remote.bind())
      val g = wire(guestGrid.remote.bind())
      realPager = GeneratedRemoteObjects.hostPagerState(p) { guestPager.onHostReport(report(it)) }!!
      realGrid = GeneratedRemoteObjects.hostLazyGridState(g) { guestGrid.onHostReport(report(it)) }!!
      androidx.compose.foundation.layout.Column {
        HorizontalPager(state = realPager, modifier = Modifier.height(100.dp).width(200.dp)) { Box(Modifier.fillMaxSize()) }
        LazyVerticalGrid(GridCells.Fixed(3), Modifier.height(200.dp).width(150.dp), state = realGrid) {
          items(300) { Box(Modifier.height(50.dp)) }
        }
      }
    }
    settle()
    runOnIdle {
      val p = realPager
      val pager = listOf(
        "pageCount" to (p.pageCount to guestPager.pageCount),
        "currentPage" to (p.currentPage to guestPager.currentPage),
        "settledPage" to (p.settledPage to guestPager.settledPage),
        "targetPage" to (p.targetPage to guestPager.targetPage),
        "currentPageOffsetFraction" to (p.currentPageOffsetFraction to guestPager.currentPageOffsetFraction),
        "isScrollInProgress" to (p.isScrollInProgress to guestPager.isScrollInProgress),
        "canScrollForward" to (p.canScrollForward to guestPager.canScrollForward),
        "canScrollBackward" to (p.canScrollBackward to guestPager.canScrollBackward),
        "lastScrolledForward" to (p.lastScrolledForward to guestPager.lastScrolledForward),
        "lastScrolledBackward" to (p.lastScrolledBackward to guestPager.lastScrolledBackward),
      )
      val g = realGrid
      val grid = listOf(
        "firstVisibleItemIndex" to (g.firstVisibleItemIndex to guestGrid.firstVisibleItemIndex),
        "firstVisibleItemScrollOffset" to (g.firstVisibleItemScrollOffset to guestGrid.firstVisibleItemScrollOffset),
        "isScrollInProgress" to (g.isScrollInProgress to guestGrid.isScrollInProgress),
        "canScrollForward" to (g.canScrollForward to guestGrid.canScrollForward),
        "canScrollBackward" to (g.canScrollBackward to guestGrid.canScrollBackward),
        "lastScrolledForward" to (g.lastScrolledForward to guestGrid.lastScrolledForward),
        "lastScrolledBackward" to (g.lastScrolledBackward to guestGrid.lastScrolledBackward),
      )
      val wrong = (pager.map { "pager.${it.first}" to it.second } + grid.map { "grid.${it.first}" to it.second })
        .filter { it.second.first != it.second.second }
      assertEquals(emptyList(), wrong)
    }
  }

  @Test fun aGridsScrollByAndAnimateScrollByReturnWhatItConsumed() = runComposeUiTest {
    lateinit var guest: GuestLazyGridState
    lateinit var real: LazyGridState
    lateinit var scope: CoroutineScope
    setContent {
      scope = rememberCoroutineScope()
      guest = rememberLazyGridState()
      val w = wire(guest.remote.bind())
      real = GeneratedRemoteObjects.hostLazyGridState(w) { guest.onHostReport(report(it)) }!!
      LazyVerticalGrid(GridCells.Fixed(3), Modifier.height(200.dp).width(150.dp), state = real) {
        items(300) { Box(Modifier.height(50.dp)) }
      }
    }
    waitForIdle()
    var consumed = Float.NaN
    runOnIdle { scope.launch { consumed = guest.scrollBy(120f) } }
    settle()
    assertEquals(120f, consumed)
    consumed = Float.NaN
    runOnIdle { scope.launch { consumed = guest.animateScrollBy(-1000f) } }
    settle()
    assertEquals(-120f, consumed)
    assertEquals(0, real.firstVisibleItemIndex)
  }
}
