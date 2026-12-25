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
@file:OptIn(ExperimentalTestApi::class, ExperimentalMaterial3Api::class, kotlinx.coroutines.DelicateCoroutinesApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState as HostScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column as HostColumn
import androidx.compose.foundation.layout.Row as HostRow
import androidx.compose.foundation.layout.fillMaxSize as hostFillMaxSize
import androidx.compose.foundation.layout.height as hostHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn as HostLazyColumn
import androidx.compose.foundation.lazy.LazyListState as HostLazyListState
import androidx.compose.foundation.lazy.grid.GridCells as HostGridCells
import androidx.compose.foundation.lazy.grid.LazyGridState as HostLazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid as HostLazyVerticalGrid
import androidx.compose.foundation.pager.HorizontalPager as HostHorizontalPager
import androidx.compose.foundation.pager.PagerState as HostPagerState
import androidx.compose.foundation.pager.rememberPagerState as hostRememberPagerState
import androidx.compose.foundation.verticalScroll as hostVerticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.carousel.CarouselState as HostCarouselState
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel as HostHorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState as hostRememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyGridState
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.foundation.lazy.grid.rememberLazyGridState
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.PagerState
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.carousel.CarouselState
import dev.keliver.compose.material3.carousel.HorizontalUncontainedCarousel
import dev.keliver.compose.material3.carousel.rememberCarouselState
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher

/**
 * §45.9: hoisted scroll states that leave and come back, and two that take turns in one place, are where Compose's own are.
 * Beside the guest's screen (through the real protocol) runs the same screen written in Compose, with states of its own; one script of
 * scrolls and swaps drives both. Time is never read: the script is frames.
 */
class SwappedStatesTest {
  /** The host's real states, by the guest's id (every list is `ll`: the one shown last). */
  private val reals = HashMap<String, Any?>()

  private fun probe() {
    remoteStateProbe = { id, state -> reals[id] = state }
  }

  @AfterTest fun clear() {
    remoteStateProbe = null
  }

  private fun ComposeUiTest.show(guest: GuestOnHost, compose: @Composable () -> Unit) {
    setContent {
      HostRow {
        Box(Modifier.size(200.dp, 300.dp)) { guest.root.Render(null) }
        Box(Modifier.size(200.dp, 300.dp)) { compose() }
      }
    }
    settle(guest)
  }

  private fun ComposeUiTest.sync(guest: GuestOnHost) = repeat(3) {
    Snapshot.sendApplyNotifications()
    guest.pump()
    waitForIdle()
  }

  private fun ComposeUiTest.settle(guest: GuestOnHost) {
    sync(guest)
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    sync(guest)
  }

  /** The same scroll of the guest's state (its real one on the host) and of Compose's. */
  private fun ComposeUiTest.scroll(guest: GuestOnHost, real: Any?, compose: ScrollableState, delta: Float) {
    runOnIdle {
      (real as ScrollableState).dispatchRawDelta(delta)
      compose.dispatchRawDelta(delta)
    }
    settle(guest)
  }

  @Test fun twoScrollStatesThatTakeTurnsInOnePlaceEachKeepTheirPosition() = runComposeUiTest {
    probe()
    val states = listOf(ScrollState(0), ScrollState(40))
    val composes = listOf(HostScrollState(0), HostScrollState(40))
    var tab by mutableIntStateOf(0)
    val guest = guestOnHost {
      val s = states[tab]
      s.value
      Column(GuestModifier.fillMaxSize().verticalScroll(s)) {
        repeat(30) { GuestText("row $it", GuestModifier.height(100.guestDp)) }
      }
    }
    show(guest) {
      HostColumn(Modifier.hostFillMaxSize().hostVerticalScroll(composes[tab])) { repeat(30) { Box(Modifier.hostHeight(100.dp)) } }
    }
    fun real(i: Int) = reals["ss${states[i].stateId}"] as HostScrollState
    fun same(where: String) {
      assertEquals(composes[tab].value, real(tab).value, "$where: the host's position")
      for (i in 0..1) {
        assertEquals(composes[i].value, states[i].value, "$where: value of $i")
        assertEquals(composes[i].canScrollBackward, states[i].canScrollBackward, "$where: canScrollBackward of $i")
      }
    }
    fun swapTo(i: Int, where: String) {
      tab = i
      settle(guest)
      same(where)
    }
    scroll(guest, real(0), composes[0], 120f)
    same("a scrolled")
    swapTo(1, "b shown")
    scroll(guest, real(1), composes[1], 300f)
    same("b scrolled")
    swapTo(0, "a again")
    scroll(guest, real(0), composes[0], 50f)
    same("a scrolled again")
    swapTo(1, "b again")
    // To where the other state was last reported: it must be sent all the same.
    scroll(guest, real(1), composes[1], -170f)
    same("b at a's position")
    swapTo(0, "a at the end")
    guest.close()
  }

  private fun rows(state: LazyListState): @Composable () -> Unit = {
    LazyColumn(GuestModifier.fillMaxSize(), state = state) {
      items(200) { GuestText("row $it", GuestModifier.height(50.guestDp)) }
    }
  }

  @Composable private fun HostRows(state: HostLazyListState) {
    HostLazyColumn(Modifier.hostFillMaxSize(), state = state) { items(200) { Box(Modifier.hostHeight(50.dp)) } }
  }

  private fun assertSameList(compose: HostLazyListState, state: LazyListState, where: String) {
    val real = reals["ll"] as HostLazyListState
    val expected = compose.firstVisibleItemIndex to compose.firstVisibleItemScrollOffset
    assertEquals(expected, real.firstVisibleItemIndex to real.firstVisibleItemScrollOffset, "$where: the host's position")
    assertEquals(expected, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset, "$where: the guest's reading")
    assertEquals(compose.layoutInfo.visibleItemsInfo.map { it.index }, state.layoutInfo.visibleItemsInfo.map { it.index }, "$where: items")
  }

  @Test fun aHoistedListStateThatLeavesAndComesBackStartsWhereItWas() = runComposeUiTest {
    probe()
    val state = LazyListState()
    val compose = HostLazyListState()
    var shown by mutableStateOf(true)
    val guest = guestOnHost { if (shown) rows(state)() }
    show(guest) { if (shown) HostRows(compose) }
    // A command that has run is not where the list comes back to: the user scrolled on.
    GlobalScope.launch(Dispatchers.Unconfined + guest.clock) { state.scrollToItem(3) }
    runOnIdle { compose.requestScrollToItem(3) }
    settle(guest)
    scroll(guest, reals["ll"], compose, 1880f)
    assertSameList(compose, state, "scrolled")
    assertEquals(40, compose.firstVisibleItemIndex)
    shown = false
    settle(guest)
    shown = true
    // The guest's first frame of the list already composes the rows the host will show: no placeholders.
    Snapshot.sendApplyNotifications()
    guest.pump()
    assertTrue("\"row 41\"" in guest.wire.last(), "the first window is where the list is: ${guest.wire.last().take(2000)}")
    settle(guest)
    assertSameList(compose, state, "back")
    onNodeWithText("row 41").assertIsDisplayed()
    // A request while nothing shows the list says where it will be.
    shown = false
    settle(guest)
    state.requestScrollToItem(90, 5)
    compose.requestScrollToItem(90, 5)
    assertEquals(compose.firstVisibleItemIndex to compose.firstVisibleItemScrollOffset, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)
    shown = true
    settle(guest)
    assertSameList(compose, state, "back after a request")
    guest.close()
  }

  @Test fun twoListStatesThatTakeTurnsOnOneListEachKeepTheirPosition() = runComposeUiTest {
    probe()
    val states = listOf(LazyListState(), LazyListState(20))
    val composes = listOf(HostLazyListState(), HostLazyListState(20))
    var tab by mutableIntStateOf(0)
    val guest = guestOnHost { rows(states[tab])() }
    show(guest) { HostRows(composes[tab]) }
    fun swapTo(i: Int, where: String) {
      tab = i
      settle(guest)
      assertSameList(composes[i], states[i], where)
      onNodeWithText("row ${composes[i].firstVisibleItemIndex + 1}").assertIsDisplayed()
    }
    scroll(guest, reals["ll"], composes[0], 2030f)
    assertSameList(composes[0], states[0], "a scrolled")
    swapTo(1, "b shown")
    scroll(guest, reals["ll"], composes[1], 130f)
    assertSameList(composes[1], states[1], "b scrolled")
    swapTo(0, "a again")
    scroll(guest, reals["ll"], composes[0], -520f)
    assertSameList(composes[0], states[0], "a scrolled again")
    swapTo(1, "b again")
    guest.close()
  }

  @Test fun gridAndPagerStatesThatLeaveOrTakeTurnsKeepTheirPosition() = runComposeUiTest {
    probe()
    lateinit var grids: List<LazyGridState>
    lateinit var pagers: List<PagerState>
    val composeGrids = listOf(HostLazyGridState(), HostLazyGridState())
    lateinit var composePagers: List<HostPagerState>
    var tab by mutableIntStateOf(0)
    var shown by mutableStateOf(true)
    val guest = guestOnHost {
      grids = listOf(rememberLazyGridState(), rememberLazyGridState())
      pagers = listOf(rememberPagerState { 10 }, rememberPagerState { 10 })
      Column {
        if (shown) {
          LazyVerticalGrid(GridCells.Fixed(2), GuestModifier.height(200.guestDp), state = grids[tab]) {
            items(200) { GuestText("cell $it", GuestModifier.height(50.guestDp)) }
          }
          HorizontalPager(pagers[tab], GuestModifier.height(100.guestDp)) { GuestText("page $it", GuestModifier.fillMaxSize()) }
        }
      }
    }
    show(guest) {
      composePagers = listOf(hostRememberPagerState { 10 }, hostRememberPagerState { 10 })
      HostColumn {
        if (shown) {
          HostLazyVerticalGrid(HostGridCells.Fixed(2), Modifier.hostHeight(200.dp), state = composeGrids[tab]) {
            items(200) { Box(Modifier.hostHeight(50.dp)) }
          }
          HostHorizontalPager(composePagers[tab], Modifier.hostHeight(100.dp)) { Box(Modifier.hostFillMaxSize()) }
        }
      }
    }
    fun same(where: String) {
      val grid = composeGrids[tab]
      val gridAt = grid.firstVisibleItemIndex to grid.firstVisibleItemScrollOffset
      val realGrid = reals[grids[tab].remote.id] as HostLazyGridState
      assertEquals(gridAt, realGrid.firstVisibleItemIndex to realGrid.firstVisibleItemScrollOffset, "$where: grid on the host")
      assertEquals(gridAt, grids[tab].firstVisibleItemIndex to grids[tab].firstVisibleItemScrollOffset, "$where: grid in the guest")
      val page = composePagers[tab].currentPage
      assertEquals(page, (reals[pagers[tab].remote.id] as HostPagerState).currentPage, "$where: pager on the host")
      assertEquals(page, pagers[tab].currentPage, "$where: pager in the guest")
    }
    fun scrollBoth(cells: Float, pages: Float) {
      scroll(guest, reals[grids[tab].remote.id], composeGrids[tab], cells)
      scroll(guest, reals[pagers[tab].remote.id], composePagers[tab], pages)
    }
    scrollBoth(1230f, 400f)
    same("a scrolled")
    shown = false
    settle(guest)
    shown = true
    settle(guest)
    same("a back")
    tab = 1
    settle(guest)
    same("b shown")
    scrollBoth(320f, 200f)
    same("b scrolled")
    tab = 0
    settle(guest)
    same("a again")
    guest.close()
  }

  /** [millis] of the test's clock, frame by frame: an animation runs in both screens, and what the host reports reaches the guest. */
  private fun ComposeUiTest.frames(guest: GuestOnHost, millis: Long) {
    val end = mainClock.currentTime + millis
    while (mainClock.currentTime < end) {
      Snapshot.sendApplyNotifications()
      guest.pump()
      mainClock.advanceTimeByFrame()
    }
  }

  /** Both screens scroll at one pixel a millisecond; [leave] takes the state away 1.2 seconds in, and [back] brings it again. */
  private fun ComposeUiTest.leaveMidScroll(guest: GuestOnHost, scope: CoroutineScope, real: ScrollableState, compose: ScrollableState, leave: () -> Unit, back: () -> Unit) {
    mainClock.autoAdvance = false
    val jobs = listOf(real, compose).map { s -> scope.launch { s.animateScrollBy(2000f, tween(2000, easing = LinearEasing)) } }
    frames(guest, 1200)
    assertTrue(real.isScrollInProgress && compose.isScrollInProgress, "in the middle of the scroll")
    leave()
    frames(guest, 48)
    // Compose ends a fling whose list has left; this one runs in the test's scope, so the test ends it.
    jobs.forEach { it.cancel() }
    mainClock.autoAdvance = true
    settle(guest)
    back()
    settle(guest)
  }

  /** The position travels at most every [SETTLE_MILLIS]: that much of the way, and the frames around the swap, may be missing. */
  private fun assertNear(compose: Int, actual: Int, where: String) =
    assertTrue(actual in (compose - SETTLE_MILLIS.toInt() - 64)..compose + 16, "$where: $actual, Compose is at $compose")

  @Test fun aScrollStateSwappedOutInTheMiddleOfAScrollComesBackWhereItWas() = runComposeUiTest {
    probe()
    val states = listOf(ScrollState(0), ScrollState(40))
    val composes = listOf(HostScrollState(0), HostScrollState(40))
    var tab by mutableIntStateOf(0)
    lateinit var scope: CoroutineScope
    val guest = guestOnHost {
      Column(GuestModifier.fillMaxSize().verticalScroll(states[tab])) {
        repeat(40) { GuestText("row $it", GuestModifier.height(100.guestDp)) }
      }
    }
    show(guest) {
      scope = rememberCoroutineScope()
      HostColumn(Modifier.hostFillMaxSize().hostVerticalScroll(composes[tab])) { repeat(40) { Box(Modifier.hostHeight(100.dp)) } }
    }
    fun real(i: Int) = reals["ss${states[i].stateId}"] as HostScrollState
    leaveMidScroll(guest, scope, real(0), composes[0], leave = { tab = 1 }) {
      assertEquals(40, real(1).value, "the other state is at its own place")
      tab = 0
    }
    assertNear(composes[0].value, real(0).value, "the host's position")
    assertEquals(real(0).value, states[0].value, "the guest reads where it is")
    assertEquals(false, states[0].isScrollInProgress)
    guest.close()
  }

  @Test fun aListLeftInTheMiddleOfAScrollComesBackWhereItWas() = runComposeUiTest {
    probe()
    val state = LazyListState()
    val compose = HostLazyListState()
    var shown by mutableStateOf(true)
    lateinit var scope: CoroutineScope
    val guest = guestOnHost { if (shown) rows(state)() }
    show(guest) {
      scope = rememberCoroutineScope()
      if (shown) HostRows(compose)
    }
    leaveMidScroll(guest, scope, reals["ll"] as HostLazyListState, compose, leave = { shown = false }) {
      assertEquals(false, state.isScrollInProgress, "a list nothing shows does not scroll")
      shown = true
    }
    val real = reals["ll"] as HostLazyListState
    assertNear(
      compose.firstVisibleItemIndex * 50 + compose.firstVisibleItemScrollOffset,
      real.firstVisibleItemIndex * 50 + real.firstVisibleItemScrollOffset,
      "the host's position",
    )
    assertEquals(real.firstVisibleItemIndex to real.firstVisibleItemScrollOffset, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset)
    assertEquals(false, state.isScrollInProgress)
    guest.close()
  }

  @Test fun gridAndPagerStatesLeftInTheMiddleOfAScrollComeBackWhereTheyWere() = runComposeUiTest {
    probe()
    lateinit var grid: LazyGridState
    lateinit var pager: PagerState
    val composeGrid = HostLazyGridState()
    var shown by mutableStateOf(true)
    lateinit var scope: CoroutineScope
    val guest = guestOnHost {
      grid = rememberLazyGridState()
      pager = rememberPagerState { 20 }
      Column {
        if (shown) {
          LazyVerticalGrid(GridCells.Fixed(2), GuestModifier.height(200.guestDp), state = grid) {
            items(200) { GuestText("cell $it", GuestModifier.height(50.guestDp)) }
          }
          HorizontalPager(pager, GuestModifier.height(100.guestDp)) { GuestText("page $it", GuestModifier.fillMaxSize()) }
        }
      }
    }
    show(guest) {
      scope = rememberCoroutineScope()
      if (shown) {
        HostLazyVerticalGrid(HostGridCells.Fixed(2), Modifier.hostHeight(200.dp), state = composeGrid) { items(200) { Box(Modifier.hostHeight(50.dp)) } }
      }
    }
    scope.launch { (reals[pager.remote.id] as HostPagerState).animateScrollBy(2000f, tween(2000, easing = LinearEasing)) }
    leaveMidScroll(guest, scope, reals[grid.remote.id] as HostLazyGridState, composeGrid, leave = { shown = false }) {
      assertEquals(false, grid.isScrollInProgress, "a grid nothing shows does not scroll")
      assertEquals(false, pager.isScrollInProgress, "a pager nothing shows does not scroll")
      shown = true
    }
    val real = reals[grid.remote.id] as HostLazyGridState
    assertNear(
      composeGrid.firstVisibleItemIndex / 2 * 50 + composeGrid.firstVisibleItemScrollOffset,
      real.firstVisibleItemIndex / 2 * 50 + real.firstVisibleItemScrollOffset,
      "the grid on the host",
    )
    // Pages of 200 px, 1.2 seconds at a pixel a millisecond: page 6, or the one before it.
    val page = (reals[pager.remote.id] as HostPagerState).currentPage
    assertTrue(page in 4..6, "the pager on the host: $page")
    assertEquals(page, pager.currentPage)
    guest.close()
  }

  @Test fun aCarouselStateSwappedOutInTheMiddleOfAScrollComesBackWhereItWas() = runComposeUiTest {
    probe()
    lateinit var states: List<CarouselState>
    lateinit var composes: List<HostCarouselState>
    var tab by mutableIntStateOf(0)
    lateinit var scope: CoroutineScope
    val guest = guestOnHost {
      states = listOf(rememberCarouselState { 40 }, rememberCarouselState(initialItem = 3) { 40 })
      HorizontalUncontainedCarousel(states[tab], itemWidth = 100.guestDp, modifier = GuestModifier.height(100.guestDp)) {
        GuestText("item $it", GuestModifier.fillMaxSize())
      }
    }
    show(guest) {
      scope = rememberCoroutineScope()
      composes = listOf(hostRememberCarouselState { 40 }, hostRememberCarouselState(initialItem = 3) { 40 })
      HostHorizontalUncontainedCarousel(composes[tab], itemWidth = 100.dp, modifier = Modifier.hostHeight(100.dp)) { Box(Modifier.hostFillMaxSize()) }
    }
    fun real(i: Int) = reals[states[i].remote.id] as HostCarouselState
    leaveMidScroll(guest, scope, real(0), composes[0], leave = { tab = 1 }) {
      assertEquals(3, real(1).currentItem, "the other state is at its own place")
      assertEquals(3, states[1].currentItem, "and the guest reads it there")
      tab = 0
    }
    // Items of 100 px, 1.2 seconds at a pixel a millisecond: item 12, or one before it.
    val item = real(0).currentItem
    assertTrue(item in 9..12, "the carousel on the host: $item, Compose is at ${composes[0].currentItem}")
    assertEquals(item, states[0].currentItem, "the guest reads where it is")
    assertEquals(false, states[0].isScrollInProgress)
    guest.close()
  }

  @Test fun aLateReportOfTheCarouselStateJustSwappedOutDoesNotStay() = runComposeUiTest {
    probe()
    lateinit var states: List<CarouselState>
    var tab by mutableIntStateOf(0)
    val guest = guestOnHost {
      states = listOf(rememberCarouselState { 40 }, rememberCarouselState(initialItem = 3) { 40 })
      HorizontalUncontainedCarousel(states[tab], itemWidth = 100.guestDp, modifier = GuestModifier.height(100.guestDp)) {
        GuestText("item $it", GuestModifier.fillMaxSize())
      }
    }
    show(guest) { }
    // The guest shows the other state, and before the host hears of it the first one scrolls and reports.
    tab = 1
    Snapshot.sendApplyNotifications()
    val swap = guest.takeBatch()!!
    runOnIdle { (reals[states[0].remote.id] as HostCarouselState).dispatchRawDelta(500f) }
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    waitForIdle()
    // A peek: reading `currentItem` here would ask the host for it.
    assertEquals("5", states[1].remote.peek(2).toString(), "the report was on the way when the states changed places")
    guest.applyBatch(swap)
    waitForIdle()
    settle(guest)
    assertEquals(3, (reals[states[1].remote.id] as HostCarouselState).currentItem, "the host's item")
    assertEquals(3, states[1].currentItem, "the state's own first report puts it right")
    guest.close()
  }

  @Test fun aScrollAskedBeforeTheListIsShownWaitsForIt() = runComposeUiTest {
    probe()
    val state = LazyListState()
    var shown by mutableStateOf(false)
    val guest = guestOnHost { if (shown) rows(state)() }
    show(guest) { }
    var read: Int? = null
    // As a screen does while it loads: `LaunchedEffect(Unit) { state.scrollToItem(40); … state.firstVisibleItemIndex … }`.
    val job = GlobalScope.launch(Dispatchers.Unconfined + guest.clock) {
      state.scrollToItem(40)
      read = state.firstVisibleItemIndex
    }
    settle(guest)
    assertTrue(job.isActive, "no list shows the state yet: the call waits, as Compose's")
    shown = true
    settle(guest)
    assertEquals(40, read, "the caller goes on once the list is at the item, and reads it")
    assertEquals(40, (reals["ll"] as HostLazyListState).firstVisibleItemIndex)
    onNodeWithText("row 41").assertIsDisplayed()
    guest.close()
  }

  /**
   * Two scrolls asked while the screen loads: both callers go on, and the list is where the later one said. Effects are dispatched, as on a
   * device: the test's own way, inside the frame that applies the composition, is too early for a real `scrollToItem` of rows made in it.
   */
  @Test fun ofTwoScrollsAskedBeforeTheListIsShownTheLastWins() = runComposeUiTest(effectContext = StandardTestDispatcher()) {
    probe()
    val state = LazyListState()
    var shown by mutableStateOf(false)
    val guest = guestOnHost { if (shown) rows(state)() }
    show(guest) { }
    val first = GlobalScope.launch(Dispatchers.Unconfined + guest.clock) { state.scrollToItem(40) }
    val second = GlobalScope.launch(Dispatchers.Unconfined + guest.clock) { state.scrollToItem(20) }
    settle(guest)
    shown = true
    settle(guest)
    assertEquals(20, (reals["ll"] as HostLazyListState).firstVisibleItemIndex)
    assertEquals(20, state.firstVisibleItemIndex)
    assertTrue(first.isCompleted && second.isCompleted, "neither caller is left waiting")
    guest.close()
  }

  /** An item the list does not have: the list opens at its end, and the state says so. */
  @Test fun aScrollPastTheEndAskedBeforeTheListIsShownEndsAtTheEnd() = runComposeUiTest(effectContext = StandardTestDispatcher()) {
    probe()
    val state = LazyListState()
    var shown by mutableStateOf(false)
    val guest = guestOnHost { if (shown) rows(state)() }
    show(guest) { }
    val job = GlobalScope.launch(Dispatchers.Unconfined + guest.clock) { state.scrollToItem(100_000) }
    settle(guest)
    shown = true
    settle(guest)
    val real = reals["ll"] as HostLazyListState
    assertTrue(real.firstVisibleItemIndex > 0 && !real.canScrollForward, "the host's list is at its end: ${real.firstVisibleItemIndex}")
    assertEquals(real.firstVisibleItemIndex, state.firstVisibleItemIndex)
    assertTrue(job.isCompleted)
    guest.close()
  }

  @Test fun aScrollCancelledBeforeTheListIsShownNeverRuns() = runComposeUiTest {
    probe()
    val state = LazyListState()
    var shown by mutableStateOf(false)
    val guest = guestOnHost { if (shown) rows(state)() }
    show(guest) { }
    val job = GlobalScope.launch(Dispatchers.Unconfined + guest.clock) { state.scrollToItem(40) }
    settle(guest)
    job.cancel()
    shown = true
    settle(guest)
    assertEquals(0, (reals["ll"] as HostLazyListState).firstVisibleItemIndex)
    assertEquals(0, state.firstVisibleItemIndex)
    guest.close()
  }
}
