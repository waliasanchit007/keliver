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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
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

    // Scrolled away, the row leaves the snapshot but not the running list: a save takes nothing from the guest.
    scrollTo(host, 300)
    val away = registry.performSave().toString()
    assertTrue("row-300" in away && "row-2=" !in away && "row-3=" !in away, away)
    scrollTo(host, 0)
    onNodeWithText("Row 2 tapped 2").assertExists()
    host.close()

    val restored = guestOnHost(saveableStateRegistry = SaveableStateRegistry(saved) { true }, content = keyedList())
    setContent { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { restored.root.Render(null) } } }
    settle(restored)
    onNodeWithText("Row 2 tapped 2").assertExists()
    onNodeWithText("Row 3 tapped 0").assertExists()
    restored.close()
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
}
