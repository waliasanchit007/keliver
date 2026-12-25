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
@file:OptIn(KeliverGeneratedApi::class, ExperimentalCoroutinesApi::class)

package dev.keliver.compose.foundation.lazy

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/**
 * What one row of scrolling costs a guest list: one composition of the list and one new row at each end of the window at most. (It was
 * four compositions, and 11 rows built and dropped: the loading strategy kept its history in snapshot state that it wrote as it read it.)
 */
class LazyWindowScrollTest {
  @BeforeTest
  @AfterTest
  fun forget() = LazyWindowSizing.forgetMeasuredViewports()

  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
  }

  private class Harness(private val scope: TestScope, content: LazyListScope.() -> Unit) {
    private val clock = BroadcastFrameClock()
    private val recomposer = Recomposer(scope.coroutineContext + clock)
    private val composition = Composition(NoNodes(), recomposer)
    private var frame = 0L
    var count = 1000
    var compositions = 0
    lateinit var window: LazyWindow

    /** Every row in a window so far, with how often it entered one: a row built, dropped and built again counts twice. */
    val built = mutableListOf<Int>()
    private var last: Set<Int> = emptySet()

    init {
      scope.backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
      composition.setContent { Screen(content) }
      settle()
    }

    @Composable
    private fun Screen(content: LazyListScope.() -> Unit) {
      val state = remember { LazyListState() }
      window = rememberLazyWindow(state, content)
      compositions++
      val now = composed.toSet()
      built += now - last
      last = now
    }

    val composed: IntRange get() = window.before until count - window.after

    fun report(first: Int, last: Int) {
      window.onViewport(first, last, 0)
      settle()
    }

    fun settle() {
      repeat(6) {
        Snapshot.sendApplyNotifications()
        scope.runCurrent()
        frame += 16_000_000L
        clock.sendFrame(frame)
        scope.runCurrent()
      }
    }

    fun close() {
      composition.dispose()
      recomposer.cancel()
    }
  }

  private fun harness(content: LazyListScope.() -> Unit = { items(1000) { } }, test: Harness.() -> Unit) = runTest {
    val harness = Harness(this, content)
    try {
      harness.test()
    } finally {
      harness.close()
    }
  }

  @Test
  fun oneRowOfScrollingIsOneCompositionAndOneNewRow() = harness {
    report(0, 9)
    for (first in 1..60) {
      compositions = 0
      built.clear()
      report(first, first + 9)
      assertEquals(1, compositions, "row $first: compositions")
      assertEquals(1, built.size, "row $first: new rows $built")
      assertTrue(composed.first <= maxOf(first - 5, 0) && composed.last >= first + 9 + 5, "row $first: $composed")
      assertTrue(composed.count() <= 45, "row $first: the window stays bounded: $composed")
    }
    for (first in 59 downTo 0) {
      compositions = 0
      built.clear()
      report(first, first + 9)
      assertEquals(1, compositions, "back to row $first: compositions")
      assertTrue(built.size <= 1, "back to row $first: new rows $built")
      assertTrue(composed.first <= maxOf(first - 5, 0) && composed.last >= first + 9 + 5, "back to row $first: $composed")
      assertTrue(composed.count() <= 45, "back to row $first: the window stays bounded: $composed")
    }
  }

  @Test
  fun aReportThatMovesNothingComposesNothing() = harness {
    report(0, 9)
    compositions = 0
    report(0, 9)
    assertEquals(0, compositions)
  }

  @Test
  fun aRowPartlyShownAtEitherEndMovesTheWindowOneRowAtATime() = harness {
    // Rows rarely line up with the viewport: its ends change in turn, 0..9, 0..10, 1..10, 1..11, …
    report(0, 9)
    built.clear()
    compositions = 0
    for (step in 0 until 20) {
      report(step, step + 10)
      report(step + 1, step + 10)
    }
    assertEquals(40, compositions, "one composition a report")
    assertEquals(20, built.size, "one new row a row: $built")
  }

  @Test
  fun aFastScrollLoadsAheadOnceAndKeepsWhatItOverlaps() = harness {
    report(0, 9)
    built.clear()
    compositions = 0
    report(8, 17)
    assertEquals(1, compositions)
    assertTrue(built.none { it < 24 }, "the rows already there stay: $built")
    assertTrue(composed.last >= 17 + 15, "loads ahead: $composed")

    // A fling far away composes there and drops the rest.
    compositions = 0
    report(500, 509)
    assertEquals(1, compositions)
    assertTrue(composed.first >= 480 && composed.last <= 530, "$composed")
  }

  @Test
  fun theContentBlockRunsOnceNotOnEveryScroll() {
    var runs = 0
    var extra by mutableIntStateOf(0)
    harness(
      content = {
        runs++
        items(1000 + extra) { }
      },
    ) {
      report(0, 9)
      for (first in 1..5) report(first, first + 9)
      assertEquals(1, runs, "the same content block, run again only for state it read")
      val items = window.items
      report(5, 14)
      assertSame(items, window.items, "nothing moved: the children are the same")

      extra = 1
      count = 1001
      settle()
      assertEquals(2, runs, "the state it read changed")
    }
  }
}
