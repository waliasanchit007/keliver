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

package dev.keliver.compose.foundation.lazy.grid

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.foundation.lazy.LazyWindow
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import dev.keliver.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import dev.keliver.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import dev.keliver.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridWindow
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.LazyRuns
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** A grid's spans, evaluated in the guest for every item and sent as runs (design §56). */
class GridSpansTest {
  private fun text(line: Int, build: GridSpans.() -> Unit): String = GridSpans().apply(build).text { line }

  @Test fun spansAreRunsAndAWholeLineIsZero() {
    assertEquals("", text(3) { add(500, null) }, "no span, nothing sent")
    assertEquals("", text(3) { add(500) { GridItemSpan(1) } }, "every item takes one cell, said in full")
    assertEquals("0", text(3) { add(1) { GridItemSpan(maxLineSpan) } })
    assertEquals(
      "0,1*6,0",
      text(3) {
        add(1) { GridItemSpan(maxLineSpan) }
        add(6, null)
        add(1) { GridItemSpan(maxLineSpan) }
        add(9, null)
      },
    )
    assertEquals("2,1,2,1,2", text(4) { add(6) { GridItemSpan(if (it % 2 == 0) 2 else 1) } })
    assertEquals("5", text(3) { add(1) { GridItemSpan(5) } }, "a number no line has is sent as it is; the host's Compose keeps it to the line")
    assertFailsWith<IllegalArgumentException> { GridItemSpan(0) }
  }

  /** `maxCurrentLineSpan` is what is left of the line, by Compose's own filling. */
  @Test fun theRestOfTheLineIsCountedAsComposeFillsIt() {
    val seen = mutableListOf<Int>()
    text(4) {
      add(6) {
        seen += maxCurrentLineSpan
        GridItemSpan(listOf(1, 2, 2, 1, 1, 4)[it])
      }
    }
    // 1 2 | 2 1 1 | 4: the third does not fit after 3 cells, and starts the second line.
    assertEquals(listOf(4, 3, 1, 2, 1, 4), seen)

    seen.clear()
    text(4) {
      add(5, null)
      addSticky()
      add(2) {
        seen += maxCurrentLineSpan
        GridItemSpan(3)
      }
    }
    assertEquals(listOf(4, 1), seen, "after a sticky header, which takes its line, a new one starts")
  }

  @Test fun aLineTheGuestDoesNotKnowYetIsLargeSoAWholeLineIsOneFromTheStart() {
    assertEquals("0", text(0) { add(3) { if (it == 0) GridItemSpan(maxLineSpan) else GridItemSpan(1) } })
    val spans = GridSpans().apply { add(3) { GridItemSpan(2) } }
    spans.text { 0 }
    assertEquals(false, spans.readsLine, "a span of a number needs no answer from the host")
    val reads = GridSpans().apply { add(3) { GridItemSpan(maxOf(1, maxLineSpan / 2)) } }
    assertEquals("3*3", reads.text { 6 })
    assertEquals(true, reads.readsLine)
  }

  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
  }

  private class Harness(private val scope: TestScope, content: @Composable () -> Unit) {
    private val clock = BroadcastFrameClock()
    private val recomposer = Recomposer(scope.coroutineContext + clock)
    private val composition = Composition(NoNodes(), recomposer)
    private var frame = 0L

    init {
      scope.backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
      composition.setContent(content)
      settle()
    }

    fun settle() {
      repeat(5) {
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

  /** The count behind "a grid of 10,000 items stays cheap": one evaluation per item per content, none per scroll. */
  @Test fun tenThousandItemsAreEvaluatedOnceAndNotForAScroll() = runTest {
    // Not a `var`: Compose does not remember a lambda that captures one, and a new content block is evaluated again, as in Compose.
    val evaluated = IntArray(1)
    var wide by mutableIntStateOf(10)
    var window: LazyWindow? = null
    val harness = Harness(this) {
      window = rememberLazyGridWindow(rememberLazyGridState(), GridCells.Fixed(3)) {
        items(
          10_000,
          span = {
            evaluated[0]++
            GridItemSpan(if (it % wide == 0) maxLineSpan else 1)
          },
        ) { }
      }
    }
    try {
      val w = window!!
      assertEquals(10_000, evaluated[0])
      assertEquals("0,1*9,".repeat(999) + "0", w.spans, "a wide item in every ten: six characters each, 6 KB in all")
      assertNull(w.lanes, "Fixed says how many cells a line has")

      for (first in 20..2_000 step 20) {
        w.onViewport(first, first + 15, 0)
        harness.settle()
      }
      assertEquals(10_000, evaluated[0], "a hundred reports moved the window and evaluated nothing")

      wide = 20
      harness.settle()
      assertEquals(20_000, evaluated[0], "a span reads the state: evaluated again, once")
      assertEquals("0,1*19,".repeat(499) + "0", w.spans)
    } finally {
      harness.close()
    }
  }

  @Test fun anAdaptiveGridAsksTheHostForItsLineOnlyWhenASpanReadsIt() = runTest {
    var half by mutableStateOf(false)
    var window: LazyWindow? = null
    val harness = Harness(this) {
      window = rememberLazyGridWindow(rememberLazyGridState(), GridCells.Adaptive(100.dp)) {
        items(4, span = { if (half) GridItemSpan(maxOf(1, maxLineSpan / 2)) else GridItemSpan(2) }) { }
      }
    }
    try {
      val w = window!!
      assertEquals("2*4", w.spans)
      assertNull(w.lanes, "nothing reads the line")
      half = true
      harness.settle()
      assertNotNull(w.lanes).invoke(6)
      harness.settle()
      assertEquals("3*4", w.spans)
      w.lanes!!.invoke(4)
      harness.settle()
      assertEquals("2*4", w.spans, "the grid turned narrower")
    } finally {
      harness.close()
    }
  }

  @Test fun aStaggeredGridSendsItsTwoSpans() = runTest {
    var window: LazyWindow? = null
    val harness = Harness(this) {
      window = rememberLazyStaggeredGridWindow(rememberLazyStaggeredGridState()) {
        item(span = StaggeredGridItemSpan.FullLine) { }
        staggeredItems(List(5) { it }, span = { if (it == 3) StaggeredGridItemSpan.FullLine else StaggeredGridItemSpan.SingleLane }) { }
        items(1_000) { }
      }
    }
    try {
      assertEquals("0,1*3,0", window!!.spans)
      assertEquals(0, LazyRuns.read(window!!.spans)!!.valueAt(4, orElse = 1))
    } finally {
      harness.close()
    }
  }
}
