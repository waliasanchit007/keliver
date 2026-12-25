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

import androidx.compose.foundation.clickable as nativeClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize as nativeFillMaxSize
import androidx.compose.foundation.layout.height as nativeHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn as NativeLazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text as NativeText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyListState
import dev.keliver.compose.foundation.lazy.LazyRow
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.foundation.lazy.rememberLazyListState
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState as guestRememberPagerState
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as gdp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * An item of a lazy list, a grid or a pager keeps what it saved (`rememberSaveable`) while it is scrolled away, as in Compose, and so does
 * a guest started again from the saved state. Also what a row of scrolling costs through the real host: only the row that comes in.
 */
class LazyItemStateTest {
  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(4) {
      waitForIdle()
      Snapshot.sendApplyNotifications()
      host.pump()
    }
    waitForIdle()
  }

  private fun ComposeUiTest.mount(host: GuestOnHost) {
    setContent {
      MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { host.root.Render(null) } }
    }
    settle(host)
  }

  private fun ComposeUiTest.scrollTo(host: GuestOnHost, index: Int) {
    onNode(hasScrollToIndexAction()).performScrollToIndex(index)
    settle(host)
  }

  private fun ComposeUiTest.tap(host: GuestOnHost, text: String) {
    onNodeWithText(text).performClick()
    settle(host)
  }

  /** A row that counts its taps in saved state. */
  @Composable
  private fun Counter(index: Int) {
    var taps by rememberSaveable { mutableIntStateOf(0) }
    Text("Row $index tapped $taps", GuestModifier.height(40.gdp).clickable { taps++ })
  }

  private fun keyedList(): @Composable () -> Unit = {
    LazyColumn(GuestModifier.fillMaxSize()) {
      items(500, key = { "row-$it" }) { index -> Counter(index) }
    }
  }

  /** Compose itself, for the comparison: the same list, natively. */
  @Test fun composeKeepsARowsSavedStateWhileItIsScrolledAway() = runComposeUiTest {
    setContent {
      Box(Modifier.size(300.dp, 400.dp)) {
        NativeLazyColumn(Modifier.nativeFillMaxSize()) {
          items(500, key = { "row-$it" }) { index ->
            var taps by rememberSaveable { mutableIntStateOf(0) }
            NativeText("Row $index tapped $taps", Modifier.nativeHeight(40.dp).nativeClickable { taps++ })
          }
        }
      }
    }
    onNodeWithText("Row 2 tapped 0").performClick()
    onNode(hasScrollToIndexAction()).performScrollToIndex(300)
    waitForIdle()
    onNode(hasScrollToIndexAction()).performScrollToIndex(0)
    onNodeWithText("Row 2 tapped 1").assertExists()
  }

  /** Compose itself: a save drops the state of the rows scrolled away, from what is saved and from the running list. */
  @Test fun composeDropsARowScrolledAwayWhenItSaves() = runComposeUiTest {
    val registry = SaveableStateRegistry(null) { true }
    setContent {
      CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
        Box(Modifier.size(300.dp, 400.dp)) {
          NativeLazyColumn(Modifier.nativeFillMaxSize()) {
            items(500, key = { "row-$it" }) { index ->
              var taps by rememberSaveable { mutableIntStateOf(0) }
              NativeText("Row $index tapped $taps", Modifier.nativeHeight(40.dp).nativeClickable { taps++ })
            }
          }
        }
      }
    }
    onNodeWithText("Row 2 tapped 0").performClick()
    // The row tapped last has the focus here (not on a touch screen), and Compose keeps the focused row composed: let it be another one.
    onNodeWithText("Row 4 tapped 0").performClick()
    onNode(hasScrollToIndexAction()).performScrollToIndex(300)
    waitForIdle()
    val away = runOnIdle { registry.performSave().toString() }
    assertTrue("row-300" in away && "row-2=" !in away, away)
    onNode(hasScrollToIndexAction()).performScrollToIndex(0)
    onNodeWithText("Row 2 tapped 0").assertExists()
  }

  @Test fun aRowKeepsItsSavedStateWhileItIsScrolledAway() = runComposeUiTest {
    val host = guestOnHost(content = keyedList())
    mount(host)
    tap(host, "Row 2 tapped 0")
    onNodeWithText("Row 2 tapped 1").assertExists()
    scrollTo(host, 300)
    onNodeWithText("Row 300 tapped 0").assertExists()
    scrollTo(host, 0)
    onNodeWithText("Row 2 tapped 1").assertExists()
    onNodeWithText("Row 3 tapped 0").assertExists()
    host.close()
  }

  @Test fun aRowWithoutAKeyAndAGridItemKeepTheirSavedStateToo() = runComposeUiTest {
    val host = guestOnHost {
      LazyVerticalGrid(GridCells.Fixed(1), GuestModifier.fillMaxSize()) {
        items(500) { index -> Counter(index) }
      }
    }
    mount(host)
    tap(host, "Row 4 tapped 0")
    scrollTo(host, 300)
    onNodeWithText("Row 300 tapped 0").assertExists()
    scrollTo(host, 0)
    onNodeWithText("Row 4 tapped 1").assertExists()
    host.close()
  }

  @Test fun aPageKeepsItsSavedStateWhileItIsSwipedAway() = runComposeUiTest {
    val host = guestOnHost {
      HorizontalPager(guestRememberPagerState(pageCount = { 40 }), GuestModifier.fillMaxSize()) { page -> Counter(page) }
    }
    mount(host)
    tap(host, "Row 0 tapped 0")
    scrollTo(host, 30)
    onNodeWithText("Row 30 tapped 0").assertExists()
    scrollTo(host, 0)
    onNodeWithText("Row 0 tapped 1").assertExists()
    host.close()
  }

  /** The saved state a host keeps across process death: the rows composed now, and only those (as Compose's own list saves). */
  @Test fun aRestoredGuestHasItsRowsStateAndTheSnapshotIsBounded() = runComposeUiTest {
    val registry = SaveableStateRegistry(null) { true }
    val host = guestOnHost(saveableStateRegistry = registry, content = keyedList())
    mount(host)
    tap(host, "Row 2 tapped 0")
    tap(host, "Row 2 tapped 1")
    val saved = registry.performSave()
    assertTrue("row-2" in saved.toString(), "$saved")

    // Scrolled away at a save, the row is dropped, from the snapshot and from the running list: see composeDropsARowScrolledAwayWhenItSaves.
    scrollTo(host, 300)
    val away = registry.performSave().toString()
    assertTrue("row-300" in away && "row-2=" !in away && "row-3=" !in away, away)
    scrollTo(host, 0)
    onNodeWithText("Row 2 tapped 0").assertExists()
    host.close()

    val restored = guestOnHost(saveableStateRegistry = SaveableStateRegistry(saved) { true }, content = keyedList())
    setContent { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { restored.root.Render(null) } } }
    settle(restored)
    onNodeWithText("Row 2 tapped 2").assertExists()
    onNodeWithText("Row 3 tapped 0").assertExists()
    restored.close()
  }

  /** A list composed at [place], whose one value in [registry] is what its rows saved. Row 3 holds a list of its own. */
  private fun listAt(place: String, registry: SaveableStateRegistry): @Composable () -> Unit = {
    val state = rememberLazyListState()
    CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { KeyedRows(place, state) }
  }

  @Composable
  private fun KeyedRows(place: String, state: LazyListState) {
    key(place) {
      LazyColumn(GuestModifier.fillMaxSize(), state) {
        items(500, key = { "row-$it" }) { index ->
          Counter(index)
          if (index == 3) {
            LazyRow {
              items(5, key = { "inner-$it" }) { inner -> Counter(1000 + inner) }
            }
          }
        }
      }
    }
  }

  /** Hands out its one value under any key: what keliver-nav does for a screen saved in one place and restored in another. */
  private class AnyKey(private var value: Any?) : SaveableStateRegistry by SaveableStateRegistry(null, { true }) {
    override fun consumeRestored(key: String): Any? = value.also { value = null }
  }

  /**
   * A screen saved in its prepared composition comes back inline (keliver-nav): the list finds its value, and its rows find theirs, whose
   * keys Compose makes from the whole path to them. A list inside a row too, and through a second save there.
   */
  @Test fun rowsRestoredAtAnotherPlaceHaveTheirState() = runComposeUiTest {
    var registry = SaveableStateRegistry(null) { true }
    var shown by mutableStateOf<GuestOnHost?>(null)
    setContent { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { shown?.root?.Render(null) } } }

    var host = guestOnHost(content = listAt("prepared", registry))
    shown = host
    settle(host)
    tap(host, "Row 2 tapped 0")
    tap(host, "Row 1001 tapped 0")

    for (place in listOf("inline", "elsewhere")) {
      val saved = registry.performSave().values.single().single()
      host.close()
      registry = AnyKey(saved)
      host = guestOnHost(content = listAt(place, registry))
      shown = host
      settle(host)
      onNodeWithText("Row 2 tapped 1").assertExists()
      onNodeWithText("Row 1001 tapped 1").assertExists()
      onNodeWithText("Row 4 tapped 0").assertExists()
    }
    host.close()
  }

  /** A list moved under another registry (`movableContentOf`, a pane of another entry) saves there from then on, and keeps what it has. */
  @Test fun aListMovedToAnotherRegistrySavesThere() = runComposeUiTest {
    val first = SaveableStateRegistry(null) { true }
    val second = SaveableStateRegistry(null) { true }
    var moved by mutableStateOf(false)
    val host = guestOnHost {
      val list = remember { movableContentOf { keyedList()() } }
      if (moved) {
        CompositionLocalProvider(LocalSaveableStateRegistry provides second) { list() }
      } else {
        CompositionLocalProvider(LocalSaveableStateRegistry provides first) { list() }
      }
    }
    mount(host)
    tap(host, "Row 2 tapped 0")

    moved = true
    settle(host)
    onNodeWithText("Row 2 tapped 1").assertExists()
    tap(host, "Row 4 tapped 0")
    val saved = second.performSave().toString()
    assertTrue("row-2=" in saved && "row-4=" in saved, saved)
    assertTrue("row-" !in first.performSave().toString(), "nothing is left behind")
    scrollTo(host, 300)
    scrollTo(host, 0)
    onNodeWithText("Row 2 tapped 1").assertExists()
    onNodeWithText("Row 4 tapped 1").assertExists()
    host.close()
  }

  /** So do the rows it was restored with that nobody has scrolled to yet. */
  @Test fun aRestoredListMovedToAnotherRegistrySavesTheRowsNotSeenYetThere() = runComposeUiTest {
    val first = SaveableStateRegistry(null) { true }
    var shown by mutableStateOf<GuestOnHost?>(null)
    setContent { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { shown?.root?.Render(null) } } }
    val before = guestOnHost(content = listAt("here", first))
    shown = before
    settle(before)
    tap(before, "Row 2 tapped 0")
    val saved = first.performSave().values.single().single()
    before.close()

    val third = SaveableStateRegistry(null) { true }
    var registry by mutableStateOf<SaveableStateRegistry>(AnyKey(saved))
    val host = guestOnHost {
      val state = rememberLazyListState(initialFirstVisibleItemIndex = 300)
      CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { KeyedRows("here", state) }
    }
    shown = host
    settle(host)
    onNodeWithText("Row 300 tapped 0").assertExists()
    registry = third
    settle(host)
    assertTrue("row-2=" in third.performSave().toString(), "${third.performSave()}")
    scrollTo(host, 0)
    onNodeWithText("Row 2 tapped 1").assertExists()
    host.close()
  }

  /** One row of scrolling: the row that comes in is composed, and no other row's content runs. */
  @Test fun aRowOfScrollingComposesOnlyTheRowThatComesIn() = runComposeUiTest {
    val ran = mutableListOf<Int>()
    val host = guestOnHost {
      LazyColumn(GuestModifier.fillMaxSize()) {
        items(500, key = { it }) { index ->
          SideEffect { ran += index }
          Text("Row $index", GuestModifier.height(40.gdp))
        }
      }
    }
    mount(host)
    scrollTo(host, 1)
    ran.clear()
    val batches = host.wire.size
    scrollTo(host, 2)
    assertEquals(1, ran.size, "rows whose content ran: $ran")
    assertEquals(batches + 1, host.wire.size, "one batch: ${host.wire.drop(batches)}")
    host.close()
  }

  /** The keys of the rows that stay are known: a row of scrolling asks for the new row's, not for the whole window's. */
  @Test fun aRowOfScrollingAsksForOneKey() = runComposeUiTest {
    val asked = mutableListOf<Int>()
    val host = guestOnHost {
      LazyColumn(GuestModifier.fillMaxSize()) {
        items(
          500,
          key = {
            asked += it
            "row-$it"
          },
        ) { index -> Text("Row $index", GuestModifier.height(40.gdp)) }
      }
    }
    mount(host)
    scrollTo(host, 1)
    asked.clear()
    scrollTo(host, 2)
    assertEquals(1, asked.size, "$asked")
    host.close()
  }

  /** A key may read state: rows get their new keys, and are other rows then, as in Compose. */
  @Test fun aKeyThatReadsStateIsAskedForAgain() = runComposeUiTest {
    var version by mutableIntStateOf(0)
    val made = mutableListOf<Int>()
    val host = guestOnHost {
      LazyColumn(GuestModifier.fillMaxSize()) {
        items(500, key = { "row-$it-$version" }) { index ->
          remember { made.add(index) }
          Text("Row $index", GuestModifier.height(40.gdp))
        }
      }
    }
    mount(host)
    scrollTo(host, 1)
    for (next in 1..2) {
      made.clear()
      version = next
      settle(host)
      assertTrue((1..9).all { it in made }, "$made")
    }
    host.close()
  }
}
