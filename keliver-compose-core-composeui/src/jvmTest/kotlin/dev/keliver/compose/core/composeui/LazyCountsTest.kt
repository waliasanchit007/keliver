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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The counts a guest names around a lazy container's window: what is out of range is limited and said once, and never throws. */
class LazyCountsTest {
  private fun reported(block: () -> Unit): List<String> {
    val reports = mutableListOf<String>()
    val before = GeneratedMismatches.sink
    GeneratedMismatches.reset()
    GeneratedMismatches.sink = { reports += it }
    try {
      block()
    } finally {
      GeneratedMismatches.sink = before
      GeneratedMismatches.reset()
    }
    return reports
  }

  private val counts = listOf(
    -5 to 0,
    0 to -5,
    Int.MIN_VALUE to Int.MIN_VALUE,
    Int.MAX_VALUE to 1,
    1 to Int.MAX_VALUE,
    Int.MAX_VALUE to Int.MAX_VALUE,
    Int.MIN_VALUE to Int.MAX_VALUE,
  )

  private fun rows() = ScopedChildren().also { window -> repeat(2) { window.insert(it, ComposeUiExtraLazyItem().apply { key("k$it") }) } }

  private val containers: List<Pair<String, @Composable (Int, Int) -> Unit>> = listOf(
    "list" to { before, after ->
      val state = rememberLazyListState()
      val host = rememberLazyHost(state)
      LazyColumn(state = state) { lazyWindow(rows(), before, after, host) }
    },
    "list with headers" to { before, after ->
      val state = rememberLazyListState()
      val host = rememberLazyHost(state, shape = LazyShape().apply { sticky("0,3") })
      LazyColumn(state = state) { lazyWindow(rows(), before, after, host) }
    },
    "grid" to { before, after ->
      val state = rememberLazyGridState()
      val host = rememberLazyHost(state)
      LazyVerticalGrid(GridCells.Fixed(3), state = state) { lazyWindow(rows(), before, after, host) }
    },
    "grid with spans" to { before, after ->
      val state = rememberLazyGridState()
      val host = rememberLazyHost(state, shape = LazyShape().apply { spans("0,2147483647,2") })
      LazyVerticalGrid(GridCells.Fixed(3), state = state) { lazyWindow(rows(), before, after, host) }
    },
    "staggered grid" to { before, after ->
      val state = rememberLazyStaggeredGridState()
      val host = rememberLazyHost(state, shape = LazyShape().apply { spans("0,2147483647,2") })
      LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(3), state = state) { lazyWindow(rows(), before, after, host) }
    },
    "pager" to { before, _ ->
      val state = rememberPagerState { Int.MAX_VALUE }
      val host = rememberLazyHost(state)
      HorizontalPager(state) { page -> lazyPage(rows(), before, page, host) }
    },
  )

  @Test fun noCountThrowsInTheHost() {
    val thrown = mutableListOf<String>()
    val silent = mutableListOf<String>()
    for ((name, container) in containers) {
      for ((before, after) in counts) {
        val reports = reported {
          try {
            runComposeUiTest {
              setContent { Box(Modifier.size(300.dp, 400.dp)) { container(before, after) } }
              waitForIdle()
            }
          } catch (e: Throwable) {
            thrown += "$name $before/$after: ${e::class.simpleName}: ${e.message?.take(100)}"
          }
        }
        // A pager is told its page count by its state: only the pages before the window are named here.
        if (reports.count { "items before and after" in it } != 1 && (name != "pager" || before < 0)) silent += "$name $before/$after: $reports"
      }
    }
    assertTrue(thrown.isEmpty(), "${thrown.size} throw:\n" + thrown.joinToString("\n"))
    assertTrue(silent.isEmpty(), "${silent.size} are not said once:\n" + silent.joinToString("\n"))
  }

  @Test fun theWindowKeepsItsRowsWhateverTheCounts() {
    for ((before, after) in counts) {
      reported {
        val items = LazyItems(List(2) { null }, before, after, null)
        assertTrue(items.total >= 2, "$before/$after: ${items.total}")
        assertTrue(items.indexOf(0) >= 0 && items.indexOf(1) < items.total, "$before/$after: ${items.indexOf(0)} of ${items.total}")
      }
    }
    // What a guest may well send is as it was.
    assertEquals(emptyList(), reported { assertEquals(Int.MAX_VALUE, LazyItems(List(2) { null }, 0, Int.MAX_VALUE - 2, null).total) })
  }

  /** A grid's fling asks which item starts each line: a count too large to walk makes no prediction, and lines stay in range. */
  @Test fun aGridOfAHugeCountAnswersAFling() = runComposeUiTest {
    val shape = LazyShape().apply { spans("0,2") }
    lateinit var spanned: LazyGridState
    lateinit var plain: LazyGridState
    setContent {
      spanned = rememberLazyGridState()
      plain = rememberLazyGridState()
      Box(Modifier.size(300.dp, 400.dp)) {
        LazyVerticalGrid(GridCells.Fixed(3), state = spanned) { lazyWindow(rows(), 0, Int.MAX_VALUE - 2, rememberedHost(spanned, shape)) }
      }
      Box(Modifier.size(300.dp, 400.dp)) {
        LazyVerticalGrid(GridCells.Fixed(3), state = plain) { lazyWindow(rows(), 0, Int.MAX_VALUE - 2, rememberedHost(plain, null)) }
      }
    }
    waitForIdle()
    runOnIdle {
      assertEquals(null, GridSource(spanned, vertical = true, shape).geometry())
      val source = GridSource(plain, vertical = true)
      assertEquals(Int.MAX_VALUE, source.firstOfLine(Int.MAX_VALUE / 2))
      assertEquals((Int.MAX_VALUE - 1) / 3 + 1, source.geometry()!!.totalItems)
    }
  }

  private fun rememberedHost(state: LazyGridState, shape: LazyShape?) = LazyHost(GridSource(state, vertical = true, shape), true, shape)
}
