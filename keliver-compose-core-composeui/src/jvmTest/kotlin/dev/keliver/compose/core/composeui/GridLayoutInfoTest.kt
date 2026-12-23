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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.lazy.grid.LazyGridState as GuestLazyGridState
import dev.keliver.compose.foundation.lazy.grid.rememberLazyGridState
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState as GuestStaggered
import dev.keliver.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * §45.8: a grid's `layoutInfo` as a screen reads it equals Compose's once a scroll has settled, the guest's proxy and the generated
 * host registry both real, both crossing as JSON text. Time is never read: the script is frames.
 */
class GridLayoutInfoTest {
  private class Run(val guest: () -> GuestLazyGridState, val real: () -> LazyGridState, val reports: () -> Int)

  private fun ComposeUiTest.host(read: @Composable (GuestLazyGridState) -> Unit): Run {
    lateinit var guest: GuestLazyGridState
    lateinit var real: LazyGridState
    var reports = 0
    setContent {
      guest = rememberLazyGridState()
      read(guest)
      val wire = Json.decodeFromString(RemoteObjectWire.serializer(), Json.encodeToString(RemoteObjectWire.serializer(), guest.remote.bind()))
      real = GeneratedRemoteObjects.hostLazyGridState(wire) { report ->
        reports++
        guest.onHostReport(Json.decodeFromString(RemoteReport.serializer(), Json.encodeToString(RemoteReport.serializer(), report)))
      }!!
      LazyVerticalGrid(GridCells.Fixed(3), Modifier.height(200.dp).width(150.dp), state = real) {
        items(300) { Box(Modifier.height(50.dp)) }
      }
    }
    waitForIdle()
    return Run({ guest }, { real }, { reports })
  }

  private fun ComposeUiTest.settle() {
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    waitForIdle()
  }

  private fun ComposeUiTest.scroll(run: Run, frames: Int, delta: Float) {
    repeat(frames) {
      runOnIdle { run.real().dispatchRawDelta(delta) }
      waitForIdle()
    }
  }

  private fun assertSame(run: Run, after: String) {
    val expected = run.real().layoutInfo
    val got = run.guest().layoutInfo
    assertEquals(expected.totalItemsCount, got.totalItemsCount, after)
    assertEquals(expected.viewportStartOffset, got.viewportStartOffset, after)
    assertEquals(expected.viewportEndOffset, got.viewportEndOffset, after)
    assertEquals(expected.viewportSize.width, got.viewportSize.width, after)
    assertEquals(expected.maxSpan, got.maxSpan, after)
    assertEquals(
      expected.visibleItemsInfo.map { listOf(it.index, it.offset.x, it.offset.y, it.size.width, it.size.height, it.row, it.column) },
      got.visibleItemsInfo.map { listOf(it.index, it.offset.x, it.offset.y, it.size.width, it.size.height, it.row, it.column) },
      "visible items after $after",
    )
  }

  @Test fun everyValueEqualsComposeAfterTheScrollSettles() = runComposeUiTest {
    val run = host { it.layoutInfo.visibleItemsInfo.firstOrNull()?.offset }
    for (step in listOf(10f, 33f, 70f, 120f, -45f, 400f, 5000f, -200f)) {
      scroll(run, frames = 3, delta = step)
      settle()
      assertSame(run, "after $step")
    }
  }

  @Test fun aStaggeredGridsValuesEqualComposeAfterTheScrollSettles() = runComposeUiTest {
    lateinit var guest: GuestStaggered
    lateinit var real: LazyStaggeredGridState
    setContent {
      guest = rememberLazyStaggeredGridState()
      guest.layoutInfo.visibleItemsInfo.firstOrNull()?.offset
      val wire = Json.decodeFromString(RemoteObjectWire.serializer(), Json.encodeToString(RemoteObjectWire.serializer(), guest.remote.bind()))
      real = GeneratedRemoteObjects.hostLazyStaggeredGridState(wire) { report ->
        guest.onHostReport(Json.decodeFromString(RemoteReport.serializer(), Json.encodeToString(RemoteReport.serializer(), report)))
      }!!
      LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(3), Modifier.height(200.dp).width(150.dp), state = real) {
        items(300) { Box(Modifier.height(if (it % 2 == 0) 50.dp else 80.dp)) }
      }
    }
    waitForIdle()
    for (step in listOf(10f, 70f, 500f, -45f, 5000f)) {
      repeat(3) {
        runOnIdle { real.dispatchRawDelta(step) }
        waitForIdle()
      }
      settle()
      val expected = real.layoutInfo
      val got = guest.layoutInfo
      assertEquals(expected.totalItemsCount, got.totalItemsCount)
      assertEquals(expected.viewportEndOffset, got.viewportEndOffset)
      assertEquals(
        expected.visibleItemsInfo.map { listOf(it.index, it.offset.x, it.offset.y, it.size.width, it.size.height, it.lane) },
        got.visibleItemsInfo.map { listOf(it.index, it.offset.x, it.offset.y, it.size.width, it.size.height, it.lane) },
        "visible items after $step",
      )
    }
  }

  @Test fun aFirstReadInAHandlerSeesTheSettledLayoutAndLoadMoreReportsPerRow() = runComposeUiTest {
    val run = host { }
    settle()
    assertSame(run, "an unscrolled grid")
    assertTrue(run.guest().layoutInfo.visibleItemsInfo.isNotEmpty())

    var last = -1
    val reader = host { last = it.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    settle()
    val before = reader.reports()
    scroll(reader, frames = 60, delta = 7f)
    val during = reader.reports() - before
    assertTrue(during in 1..24, "a report per row, not per frame: $during in 60 frames")
    println("MESSAGES grid load more: $during in 60 frames")
  }
}
