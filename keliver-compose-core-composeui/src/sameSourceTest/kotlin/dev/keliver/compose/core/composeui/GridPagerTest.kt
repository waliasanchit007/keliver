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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyGridState as GuestLazyGridState
import dev.keliver.compose.foundation.lazy.grid.LazyHorizontalGrid
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.foundation.lazy.grid.rememberLazyGridState as guestRememberLazyGridState
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState as GuestLazyStaggeredGridState
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import dev.keliver.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState as guestRememberLazyStaggeredGridState
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.PagerState as GuestPagerState
import dev.keliver.compose.foundation.pager.VerticalPager
import dev.keliver.compose.foundation.pager.rememberPagerState as guestRememberPagerState
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as gdp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * MS4-38: the lazy grids, the staggered grids and the pagers through their generated widgets over the
 * real protocol (the batch and event hop, the renderer's `version` path), on MS4-15's states: the
 * guest composes only a window of the items (or pages) where the host is, the host's viewport moves it,
 * a guest command (`scrollToItem`, `scrollToPage`) scrolls the host's real state, and the host's
 * fields reach the guest. Shared by the JVM and the iOS simulator.
 *
 * What these cases carry from MS4-15's review: the pager and grid fields (host to guest) and their
 * restore on the real protocol, with the generated widgets (MS4-15's `fakeHost` had no batch and
 * event hop); the grids' lazy-window channel, which `fakeHost` does not model.
 */
class GridPagerTest {
  private fun ComposeUiTest.mount(host: GuestOnHost, width: Int = 300, height: Int = 400) {
    setContent {
      MaterialTheme {
        Box(Modifier.size(width.dp, height.dp)) { host.root.Render(null) }
      }
    }
    settle(host)
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(4) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.settleUntil(host: GuestOnHost, what: String, done: () -> Boolean) {
    repeat(200) {
      if (done()) return
      settle(host)
    }
    assertTrue(done(), what)
  }

  /** The `ExtraLazyItem`s created on the host so far (the core group's widget 501): the items the guest composed. */
  private fun GuestOnHost.composedItems(): Int = created[CORE_WIRE_OFFSET + 501] ?: 0

  private fun ComposeUiTest.exists(text: String): Boolean = onAllNodesWithTextCount(text) > 0

  private fun ComposeUiTest.onAllNodesWithTextCount(text: String): Int =
    onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes(atLeastOneRootRequired = false).size

  // ---------------------------------------------------------------------------------------------
  // Lazy grids

  private fun grid(state: (GuestLazyGridState) -> Unit): @androidx.compose.runtime.Composable () -> Unit = {
    val s = guestRememberLazyGridState()
    state(s)
    LazyVerticalGrid(GridCells.Fixed(3), GuestModifier.fillMaxSize(), state = s) {
      items(600, key = { it }) { index -> Text("Cell $index", GuestModifier.height(40.gdp)) }
    }
  }

  @Test fun aGridComposesAWindowOfItemsAndFollowsTheHost() = runComposeUiTest {
    lateinit var state: GuestLazyGridState
    val host = guestOnHost(content = grid { state = it })
    mount(host)
    onNodeWithText("Cell 0").assertExists()
    val first = host.composedItems()
    assertTrue(first in 9..80, "a window of the 600 items crossed, not all of them: $first")

    // The first read observes the field (MS4-43): the host reports it as it changes.
    assertEquals(0, state.firstVisibleItemIndex)
    settle(host)
    onNode(hasScrollToIndexAction()).performScrollToIndex(300)
    settleUntil(host, "the host's viewport reached the guest's state") { state.firstVisibleItemIndex == 300 }
    settleUntil(host, "the window followed the host to cell 300") { exists("Cell 300") }

    // A guest command runs on the host's real state, and the window follows the host's report.
    CoroutineScope(Dispatchers.Unconfined + host.clock).launch { state.scrollToItem(42) }
    settleUntil(host, "the guest's command scrolled the host's state") { state.firstVisibleItemIndex == 42 }
    settleUntil(host, "the window followed the report") { exists("Cell 42") }
    host.close()
  }

  @Test fun aGridRestoresItsPositionAfterProcessDeath() = runComposeUiTest {
    val registry = SaveableStateRegistry(null) { true }
    lateinit var state: GuestLazyGridState
    val host = guestOnHost(saveableStateRegistry = registry, content = grid { state = it })
    mount(host)
    settle(host)
    onNode(hasScrollToIndexAction()).performScrollToIndex(210)
    // The screen reads nothing of the field: the host reports the settled position once it has been still.
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    settleUntil(host, "the position settled") { "210" in registry.performSave().toString() }
    val saved = registry.performSave()
    host.close()

    // A new process: the guest restores the position, and the host's new state starts there.
    lateinit var second: GuestLazyGridState
    val restored = guestOnHost(saveableStateRegistry = SaveableStateRegistry(saved) { true }, content = grid { second = it })
    assertEquals(210, second.firstVisibleItemIndex, "the field reads the restored value before the host's first report")
    setContent {
      MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { restored.root.Render(null) } }
    }
    settle(restored)
    onNodeWithText("Cell 210").assertExists()
    restored.close()
  }

  @Test fun aHorizontalGridAndAStaggeredGridCrossToo() = runComposeUiTest {
    val horizontal = guestOnHost {
      val s = guestRememberLazyGridState()
      LazyHorizontalGrid(GridCells.Fixed(2), GuestModifier.fillMaxSize(), state = s) {
        items(400, key = { it }) { index -> Text("H $index", GuestModifier.height(40.gdp)) }
      }
    }
    mount(horizontal)
    onNodeWithText("H 0").assertExists()
    assertTrue(horizontal.composedItems() in 4..80, "a window of the horizontal grid: ${horizontal.composedItems()}")
    horizontal.close()

    lateinit var state: GuestLazyStaggeredGridState
    val staggered = guestOnHost {
      state = guestRememberLazyStaggeredGridState()
      LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2), GuestModifier.fillMaxSize(), state = state) {
        items(400, key = { it }) { index -> Text("S $index", GuestModifier.height(if (index % 3 == 0) 80.gdp else 40.gdp)) }
      }
    }
    setContent { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { staggered.root.Render(null) } } }
    settle(staggered)
    onNodeWithText("S 0").assertExists()
    assertTrue(staggered.composedItems() in 4..80, "a window of the staggered grid: ${staggered.composedItems()}")
    assertEquals(0, state.firstVisibleItemIndex)
    settle(staggered)
    onNode(hasScrollToIndexAction()).performScrollToIndex(200)
    settleUntil(staggered, "the staggered host's viewport reached the guest") { state.firstVisibleItemIndex in 190..200 }
    settleUntil(staggered, "its window followed") { exists("S 200") }
    staggered.close()
  }

  /**
   * Accepted behaviour (MS4-38 review): a staggered grid has no fling prediction, so a fast fling
   * shows placeholders until the guest's window catches up with the host's report; it does catch up.
   */
  @Test fun aFastFlingInAStaggeredGridCatchesUpAfterPlaceholders() = runComposeUiTest {
    lateinit var state: GuestLazyStaggeredGridState
    val host = guestOnHost {
      state = guestRememberLazyStaggeredGridState()
      LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2), GuestModifier.fillMaxSize(), state = state) {
        items(2_000, key = { it }) { index -> Text("S $index", GuestModifier.height(if (index % 3 == 0) 80.gdp else 40.gdp)) }
      }
    }
    mount(host)
    onNode(hasScrollToIndexAction()).performTouchInput { swipeUp(startY = bottom - 5f, endY = top + 5f, durationMillis = 60) }
    waitForIdle()
    settleUntil(host, "the fling moved the guest's window far from the top") { state.firstVisibleItemIndex > 30 }
    val rested = state.firstVisibleItemIndex
    settleUntil(host, "the window caught up with where the fling rested") { exists("S $rested") }
    host.close()
  }

  // ---------------------------------------------------------------------------------------------
  // Pagers

  private fun pager(state: (GuestPagerState) -> Unit): @androidx.compose.runtime.Composable () -> Unit = {
    val s = guestRememberPagerState(pageCount = { 100 })
    state(s)
    HorizontalPager(s, GuestModifier.fillMaxSize()) { page -> Text("Page $page", GuestModifier.fillMaxSize()) }
  }

  @Test fun aPagerComposesAWindowOfPagesAndASwipeMovesIt() = runComposeUiTest {
    lateinit var state: GuestPagerState
    val host = guestOnHost(content = pager { state = it })
    mount(host)
    onNodeWithText("Page 0").assertExists()
    val first = host.composedItems()
    assertTrue(first in 1..8, "a few of the 100 pages crossed: $first")

    assertEquals(0, state.currentPage)
    settle(host)
    onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeLeft() }
    settleUntil(host, "the host's page reached the guest") { state.currentPage == 1 && state.settledPage == 1 }
    onNodeWithText("Page 1").assertExists()
    host.close()
  }

  @Test fun aPagerCommandScrollsTheHostAndTheWindowFollows() = runComposeUiTest {
    lateinit var state: GuestPagerState
    val host = guestOnHost(content = pager { state = it })
    mount(host)
    assertEquals(0, state.currentPage)
    settle(host)
    CoroutineScope(Dispatchers.Unconfined + host.clock).launch { state.scrollToPage(37) }
    settleUntil(host, "the guest's command scrolled the host's pager") { state.currentPage == 37 }
    settleUntil(host, "the window followed the report") { exists("Page 37") }
    host.close()
  }

  @Test fun aPagerRestoresItsPageAfterProcessDeath() = runComposeUiTest {
    val registry = SaveableStateRegistry(null) { true }
    lateinit var state: GuestPagerState
    val host = guestOnHost(saveableStateRegistry = registry, content = pager { state = it })
    mount(host)
    settle(host)
    CoroutineScope(Dispatchers.Unconfined + host.clock).launch { state.scrollToPage(23) }
    settleUntil(host, "the command ran on the host") { state.currentPage == 23 }
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    settleUntil(host, "the page settled") { "23" in registry.performSave().toString() }
    val saved = registry.performSave()
    host.close()

    lateinit var second: GuestPagerState
    val restored = guestOnHost(saveableStateRegistry = SaveableStateRegistry(saved) { true }, content = pager { second = it })
    assertEquals(23, second.currentPage, "the field reads the restored page before the host's first report")
    setContent { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { restored.root.Render(null) } } }
    settle(restored)
    onNodeWithText("Page 23").assertExists()
    restored.close()
  }

  @Test fun aVerticalPagerSwipesToo() = runComposeUiTest {
    lateinit var state: GuestPagerState
    val host = guestOnHost {
      val s = guestRememberPagerState(pageCount = { 10 })
      state = s
      VerticalPager(s, GuestModifier.fillMaxSize()) { page -> Text("V $page", GuestModifier.fillMaxSize()) }
    }
    mount(host)
    onNodeWithText("V 0").assertExists()
    assertEquals(0, state.currentPage)
    settle(host)
    onAllNodes(hasScrollAction()).onFirst().performTouchInput { swipeUp() }
    settleUntil(host, "the host's page reached the guest") { state.currentPage == 1 }
    onNodeWithText("V 1").assertExists()
    host.close()
  }
}
