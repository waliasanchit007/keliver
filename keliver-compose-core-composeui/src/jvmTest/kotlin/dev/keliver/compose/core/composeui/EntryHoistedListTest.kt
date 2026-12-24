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

import androidx.compose.foundation.ScrollState as HostScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState as HostLazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState as HostLazyGridState
import androidx.compose.foundation.pager.PagerState as HostPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyGridState
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.foundation.lazy.grid.rememberLazyGridState
import dev.keliver.compose.foundation.lazy.rememberLazyListState
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.PagerState
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.nav.ExperimentalKeliverNavApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A prepared entry is kept from one item to the next, and an app's screen is ordinary Compose: a scroll state hoisted above
 * `if (loading) … else LazyColumn` belongs to the item, so the next item starts at the top, as an entry of its own would.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverNavApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)
class EntryHoistedListTest {
  private val reals = HashMap<String, Any?>()

  @AfterTest fun clear() {
    remoteStateProbe = null
  }

  /** What the detail screen has loaded: the items of these ids. */
  private var loaded by mutableStateOf(setOf<Int>())

  private fun ComposeUiTest.settle(rig: RevealRig) {
    rig.sync(this)
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    rig.sync(this)
  }

  /** Item 7 loads and is scrolled by [scroll] pixels, back, item 8 loads: [check] is asked at each step. */
  private fun visits(detail: @Composable (RevealRoute.Detail?) -> Unit, id: () -> String, check: ComposeUiTest.(step: String, scrolled: Boolean) -> Unit) = runComposeUiTest {
    remoteStateProbe = { key, state -> reals[key] = state }
    val rig = RevealRig(marked = false, detail = { _, route -> detail(route) })
    try {
      rig.start(this)
      rig.nav.navigate(RevealRoute.Detail(7))
      settle(rig)
      loaded = setOf(7)
      settle(rig)
      check("item 7", false)
      runOnIdle { (reals[id()] as ScrollableState).dispatchRawDelta(370f) }
      settle(rig)
      check("item 7 scrolled", true)
      rig.nav.pop()
      settle(rig)
      rig.nav.navigate(RevealRoute.Detail(8))
      settle(rig)
      check("item 8 loading", false)
      loaded = setOf(7, 8)
      settle(rig)
      check("item 8", false)
      onNodeWithText("row 0 of 8").assertIsDisplayed()
    } finally {
      rig.host.close()
    }
  }

  private fun listVisits(always: Boolean) {
    lateinit var state: LazyListState
    visits(
      { route ->
        val list = rememberLazyListState()
        state = list
        if (!always && route?.id !in loaded) {
          GuestText("loading")
        } else {
          LazyColumn(GuestModifier.height(200.guestDp), state = list) {
            items(100) { GuestText("row $it of ${route?.id}", GuestModifier.height(50.guestDp)) }
          }
        }
      },
      { "ll" },
    ) { step, scrolled ->
      assertEquals(if (scrolled) 7 to 20 else 0 to 0, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset, "$step: the guest's reading")
      if (!step.endsWith("loading")) {
        val real = reals["ll"] as HostLazyListState
        assertEquals(if (scrolled) 7 to 20 else 0 to 0, real.firstVisibleItemIndex to real.firstVisibleItemScrollOffset, "$step: the host's position")
      }
    }
  }

  @Test fun aListStateHoistedAboveALoadingScreenOpensTheNextItemAtTheTop() = listVisits(always = false)

  @Test fun aListThatIsAlwaysShownOpensTheNextItemAtTheTop() = listVisits(always = true)

  private fun columnVisits(always: Boolean) {
    lateinit var state: ScrollState
    visits(
      { route ->
        val scroll = rememberScrollState()
        state = scroll
        if (!always && route?.id !in loaded) {
          GuestText("loading")
        } else {
          Column(GuestModifier.height(200.guestDp).verticalScroll(scroll)) {
            repeat(30) { GuestText("row $it of ${route?.id}", GuestModifier.height(50.guestDp)) }
          }
        }
      },
      { "ss${state.stateId}" },
    ) { step, scrolled ->
      assertEquals(if (scrolled) 370 else 0, state.value, "$step: the guest's reading")
      if (!step.endsWith("loading")) assertEquals(if (scrolled) 370 else 0, (reals["ss${state.stateId}"] as HostScrollState).value, "$step: the host's position")
    }
  }

  @Test fun aScrollStateHoistedAboveALoadingScreenOpensTheNextItemAtTheTop() = columnVisits(always = false)

  @Test fun aColumnThatIsAlwaysShownOpensTheNextItemAtTheTop() = columnVisits(always = true)

  /** A product's photos: item 8's open at the first one, not at the photo item 7 was left at. */
  private fun photoVisits(always: Boolean) {
    lateinit var state: PagerState
    visits(
      { route ->
        val photos = rememberPagerState { 6 }
        state = photos
        if (!always && route?.id !in loaded) {
          GuestText("loading")
        } else {
          // In a column: the entry gives its root the whole width.
          Column {
            HorizontalPager(photos, GuestModifier.width(200.guestDp).height(200.guestDp)) { GuestText("row $it of ${route?.id}") }
          }
        }
      },
      { state.remote.id },
    ) { step, scrolled ->
      // 370 pixels of pages of 200: nearest to page 2.
      assertEquals(if (scrolled) 2 else 0, state.currentPage, "$step: the guest's reading")
      if (!step.endsWith("loading")) assertEquals(if (scrolled) 2 else 0, (reals[state.remote.id] as HostPagerState).currentPage, "$step: the host's page")
    }
  }

  @Test fun aPhotoPagerHoistedAboveALoadingScreenOpensTheNextProductAtItsFirstPhoto() = photoVisits(always = false)

  @Test fun aPhotoPagerThatIsAlwaysShownOpensTheNextProductAtItsFirstPhoto() = photoVisits(always = true)

  @Test fun aGridStateHoistedAboveALoadingScreenOpensTheNextItemAtTheTop() {
    lateinit var state: LazyGridState
    visits(
      { route ->
        val grid = rememberLazyGridState()
        state = grid
        if (route?.id !in loaded) {
          GuestText("loading")
        } else {
          LazyVerticalGrid(GridCells.Fixed(2), GuestModifier.height(200.guestDp), state = grid) {
            items(100) { GuestText("row $it of ${route?.id}", GuestModifier.height(50.guestDp)) }
          }
        }
      },
      { state.remote.id },
    ) { step, scrolled ->
      val expected = if (scrolled) 14 to 20 else 0 to 0
      assertEquals(expected, state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset, "$step: the guest's reading")
      if (!step.endsWith("loading")) {
        val real = reals[state.remote.id] as HostLazyGridState
        assertEquals(expected, real.firstVisibleItemIndex to real.firstVisibleItemScrollOffset, "$step: the host's position")
      }
    }
  }
}
