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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.keliver.compose.core.composeui.lazyheaders.guest.SectionedGrid as GuestSectionedGrid
import dev.keliver.compose.core.composeui.lazyheaders.guest.SectionedList as GuestSectionedList
import dev.keliver.compose.core.composeui.lazyheaders.guest.SectionedRow as GuestSectionedRow
import dev.keliver.compose.core.composeui.lazyheaders.guest.SpanColumns as GuestSpanColumns
import dev.keliver.compose.core.composeui.lazyheaders.guest.SpanGrid as GuestSpanGrid
import dev.keliver.compose.core.composeui.lazyheaders.guest.SpanStaggered as GuestSpanStaggered
import dev.keliver.compose.core.composeui.lazyheaders.native.SectionedGrid as NativeSectionedGrid
import dev.keliver.compose.core.composeui.lazyheaders.native.SectionedList as NativeSectionedList
import dev.keliver.compose.core.composeui.lazyheaders.native.SectionedRow as NativeSectionedRow
import dev.keliver.compose.core.composeui.lazyheaders.native.SpanColumns as NativeSpanColumns
import dev.keliver.compose.core.composeui.lazyheaders.native.SpanGrid as NativeSpanGrid
import dev.keliver.compose.core.composeui.lazyheaders.native.SpanStaggered as NativeSpanStaggered
import dev.keliver.compose.foundation.lazy.LazyListState as GuestLazyListState
import dev.keliver.compose.foundation.lazy.grid.GridCells as GuestGridCells
import dev.keliver.compose.foundation.lazy.grid.LazyGridState as GuestLazyGridState
import dev.keliver.compose.foundation.lazy.grid.rememberLazyGridState as guestRememberLazyGridState
import dev.keliver.compose.ui.unit.dp as gdp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Sticky headers and grid spans (design §56): the same source through the guest and the wire, and natively, side by side; the texts
 * each shows, and where, are the same.
 */
class LazyHeadersAndSpansTest {
  private fun ComposeUiTest.pair(tap: EventTap? = null, guest: @Composable () -> Unit, native: @Composable () -> Unit): GuestOnHost {
    val host = guestOnHost(tap, content = guest)
    setContent {
      MaterialTheme {
        Row {
          Box(Modifier.size(300.dp, 400.dp).testTag("guest")) { host.root.Render(null) }
          Box(Modifier.size(300.dp, 400.dp).testTag("native")) { native() }
        }
      }
    }
    settle(host)
    return host
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(6) {
      waitForIdle()
      Snapshot.sendApplyNotifications()
      host.pump()
    }
    waitForIdle()
  }

  /** The texts in view under [tag], and where each is in its box (its whole bounds, not the part in view). */
  private fun ComposeUiTest.shown(tag: String, prefix: String = ""): Map<String, Rect> {
    val box = onNodeWithTag(tag).fetchSemanticsNode().positionInRoot
    return onAllNodes(hasAnyAncestor(hasTestTag(tag)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
      .fetchSemanticsNodes(atLeastOneRootRequired = false)
      .filter { !it.boundsInRoot.isEmpty }
      .associate { it.config.getOrNull(SemanticsProperties.Text)!!.joinToString() to Rect(it.positionInRoot - box, it.size.toSize()) }
      .filterKeys { it.startsWith(prefix) }
  }

  private fun ComposeUiTest.assertSame(what: String, expected: String) {
    val native = shown("native")
    assertTrue(native.keys.any { it.startsWith(expected) }, "$what: the native one shows $expected: ${native.keys}")
    assertEquals(native.entries.map { "$it" }.sorted().joinToString("\n"), shown("guest").entries.map { "$it" }.sorted().joinToString("\n"), what)
  }

  /** The same scroll on both, each side's own command. */
  private fun ComposeUiTest.scrollBoth(host: GuestOnHost, guest: suspend () -> Unit, native: suspend () -> Unit) {
    CoroutineScope(Dispatchers.Unconfined + host.clock).launch { guest() }
    CoroutineScope(Dispatchers.Unconfined).launch { native() }
    settle(host)
  }

  private fun EventTap.viewports(): List<List<Int>> = sent.filter { it.args.size == 3 }.map { e -> e.args.map { it.jsonPrimitive.int } }

  // ---------------------------------------------------------------------------------------------
  // Sticky headers

  @Test fun aHeaderSticksWhereComposesDoes() = runComposeUiTest {
    val guestState = GuestLazyListState()
    val nativeState = LazyListState()
    var sections by mutableIntStateOf(100)
    val host = pair(
      guest = { GuestSectionedList(guestState, sections, rows = 9, top = 0) },
      native = { NativeSectionedList(nativeState, sections, rows = 9, top = 0) },
    )
    assertSame("at the top", "Header 0 at 1")
    for ((index, offset) in listOf(5 to 0, 5 to 15, 11 to 0, 10 to 25, 556 to 7, 1_000 to 0, 3 to 0, 0 to 0)) {
      scrollBoth(host, { guestState.scrollToItem(index, offset) }, { nativeState.scrollToItem(index, offset) })
      assertSame("at $index + $offset", "Header ${maxOf(0, (index - 1) / 10)} ")
    }
    // The sections change under the list: the headers move with them.
    scrollBoth(host, { guestState.scrollToItem(556) }, { nativeState.scrollToItem(556) })
    sections = 40
    settle(host)
    assertSame("fewer sections", "Header 39")
    host.close()
  }

  @Test fun aHeaderSticksUnderContentPaddingAndInARow() = runComposeUiTest {
    val guestState = GuestLazyListState()
    val nativeState = LazyListState()
    val guestRow = GuestLazyListState()
    val nativeRow = LazyListState()
    var row by mutableStateOf(false)
    val host = pair(
      guest = { if (row) GuestSectionedRow(guestRow, 50, 7) else GuestSectionedList(guestState, 50, rows = 9, top = 30) },
      native = { if (row) NativeSectionedRow(nativeRow, 50, 7) else NativeSectionedList(nativeState, 50, rows = 9, top = 30) },
    )
    for ((index, offset) in listOf(0 to 10, 6 to 0, 10 to 30, 256 to 5)) {
      scrollBoth(host, { guestState.scrollToItem(index, offset) }, { nativeState.scrollToItem(index, offset) })
      assertSame("padding, at $index + $offset", "Header ${maxOf(0, (index - 1) / 10)} ")
    }
    row = true
    settle(host)
    for ((index, offset) in listOf(0 to 0, 5 to 20, 7 to 30, 205 to 0)) {
      scrollBoth(host, { guestRow.scrollToItem(index, offset) }, { nativeRow.scrollToItem(index, offset) })
      assertSame("row, at $index + $offset", "Header ${index / 8}")
    }
    host.close()
  }

  /**
   * The reason the guest composes headers outside its window. Both lists take the same fling, finger by finger; the guest answers only
   * once in eight frames. On every frame the headers in view are the native ones, in their places, while the rows under them may still
   * be placeholders.
   */
  @Test fun aFastFlingNeverShowsAMissingOrAWrongHeader() = runComposeUiTest {
    val tap = EventTap()
    val guestState = GuestLazyListState()
    val nativeState = LazyListState()
    val host = pair(
      tap,
      guest = { GuestSectionedList(guestState, 300, rows = 9, top = 0) },
      native = { NativeSectionedList(nativeState, 300, rows = 9, top = 0) },
    )
    fun fling(direction: Int, what: String) {
      val stuck = mutableSetOf<String>()
      var framesWithPlaceholders = 0
      mainClock.autoAdvance = false
      tap.hold = true
      onRoot().performTouchInput {
        val start = if (direction < 0) 390f else 10f
        down(0, Offset(150f, start))
        down(1, Offset(450f, start))
        repeat(6) {
          updatePointerBy(0, Offset(0f, direction * 60f))
          updatePointerBy(1, Offset(0f, direction * 60f))
          move(delayMillis = 10)
        }
        up(0)
        up(1)
      }
      var still = 0
      var frame = 0
      var last = shown("native")
      while (still < 20 && frame < 2_000) {
        mainClock.advanceTimeByFrame()
        if (++frame % 8 == 0) {
          tap.release()
          Snapshot.sendApplyNotifications()
          host.pump()
          tap.hold = true
        }
        val native = shown("native")
        val headers = native.filterKeys { it.startsWith("Header") }
        assertEquals(headers, shown("guest", "Header"), "$what, frame $frame")
        stuck += headers.minBy { it.value.top }.key
        if (shown("guest", "Row").size < native.size - headers.size - 1) framesWithPlaceholders++
        still = if (native == last) still + 1 else 0
        last = native
      }
      println("sticky fling $what: $frame frames, ${stuck.size} headers stuck in turn, $framesWithPlaceholders frames with placeholders")
      // iOS slows a fling down sooner than the desktop does: about 9 headers there, 12 here.
      assertTrue(stuck.size > 5, "$what passes many headers: $stuck")
      assertTrue(framesWithPlaceholders > 5, "$what outruns the guest's window, or this proves nothing: $framesWithPlaceholders")
      tap.release()
      mainClock.autoAdvance = true
      settle(host)
      assertSame("$what, at rest", "Header")
    }
    fling(-1, "down the list")
    // From the middle: a fling that meets the top of the list ends there.
    scrollBoth(host, { guestState.scrollToItem(1_500) }, { nativeState.scrollToItem(1_500) })
    assertSame("in the middle", "Header 150")
    fling(1, "back up")
    host.close()
  }

  @Test fun aGridsHeaderTakesItsLineAndSticks() = runComposeUiTest {
    lateinit var guestState: GuestLazyGridState
    val nativeState = LazyGridState()
    val host = pair(
      guest = {
        guestState = guestRememberLazyGridState()
        GuestSectionedGrid(guestState, sections = 60, cells = 14)
      },
      native = { NativeSectionedGrid(nativeState, sections = 60, cells = 14) },
    )
    assertSame("at the top", "Header 0")
    // A section is a header and 14 cells, the first of them wide: 6 lines.
    for ((index, offset) in listOf(4 to 0, 4 to 25, 13 to 10, 456 to 0, 460 to 15, 0 to 0)) {
      scrollBoth(host, { guestState.scrollToItem(index, offset) }, { nativeState.scrollToItem(index, offset) })
      assertSame("at $index + $offset", "Header ${index / 15}")
    }
    host.close()
  }

  // ---------------------------------------------------------------------------------------------
  // Spans

  @Test fun spansFillTheLinesAsComposesDoAndCrossAgainOnlyWhenTheyChange() = runComposeUiTest {
    lateinit var guestState: GuestLazyGridState
    val nativeState = LazyGridState()
    var wide by mutableIntStateOf(3)
    val host = pair(
      guest = {
        guestState = guestRememberLazyGridState()
        GuestSpanGrid(guestState, GuestGridCells.Fixed(5), items = 700, wide = wide)
      },
      native = { NativeSpanGrid(nativeState, GridCells.Fixed(5), items = 700, wide = wide) },
    )
    fun sent(runs: String) = host.wire.count { runs in it }
    assertSame("at the top", "Title")
    assertEquals(1, sent("0,2*3,1*4,2*3"))
    for (index in listOf(8, 300, 703, 0)) {
      scrollBoth(host, { guestState.scrollToItem(index) }, { nativeState.scrollToItem(index) })
      assertSame("at $index", "Cell")
    }
    scrollBoth(host, { guestState.scrollToItem(703) }, { nativeState.scrollToItem(703) })
    assertSame("the last lines: the rest of a line, and half of one", "Half")
    assertEquals(1, sent("0,2*3,1*4,2*3"), "a scroll does not send them again")

    wide = 1
    settle(host)
    assertSame("the spans changed", "Half")
    assertEquals(1, sent("0,2,1*6,2"), "sent once more")
    scrollBoth(host, { guestState.scrollToItem(0) }, { nativeState.scrollToItem(0) })
    assertSame("the spans changed, at the top", "Title")
    host.close()
  }

  /** `Adaptive`: the guest cannot know the line; the host tells it, once, because a span asks. */
  @Test fun anAdaptiveGridsSpansAreRightOnceTheHostSaidItsLine() = runComposeUiTest {
    val tap = EventTap()
    lateinit var guestState: GuestLazyGridState
    val nativeState = LazyGridState()
    val host = pair(
      tap,
      guest = {
        guestState = guestRememberLazyGridState()
        GuestSpanGrid(guestState, GuestGridCells.Adaptive(45.gdp), items = 20, wide = 2)
      },
      native = { NativeSpanGrid(nativeState, GridCells.Adaptive(45.dp), items = 20, wide = 2) },
    )
    assertSame("six cells to a line, half of them for the last", "Half")
    assertEquals(listOf(6), tap.sent.mapNotNull { (it.args.singleOrNull() as? JsonPrimitive)?.intOrNull }, "the host told its line once")
    host.close()
  }

  @Test fun aHorizontalGridAndAStaggeredOneSpanToo() = runComposeUiTest {
    lateinit var guestState: GuestLazyGridState
    val nativeState = LazyGridState()
    var staggered by mutableStateOf(false)
    val host = pair(
      guest = {
        guestState = guestRememberLazyGridState()
        if (staggered) GuestSpanStaggered(300) else GuestSpanColumns(guestState, 300)
      },
      native = { if (staggered) NativeSpanStaggered(300) else NativeSpanColumns(nativeState, 300) },
    )
    assertSame("columns, at the start", "Cell 0")
    scrollBoth(host, { guestState.scrollToItem(151) }, { nativeState.scrollToItem(151) })
    assertSame("columns, further", "Cell 151")
    staggered = true
    settle(host)
    assertSame("staggered", "Title")
    host.close()
  }

  /** The fling's prediction counts lines as the spans make them: the window the guest composes is the one the grid stops at. */
  @Test fun aFlingInAGridWithSpansReportsWhereItWillComeToRest() = runComposeUiTest {
    val tap = EventTap()
    lateinit var guestState: GuestLazyGridState
    val nativeState = LazyGridState()
    val host = pair(
      tap,
      guest = {
        guestState = guestRememberLazyGridState()
        GuestSectionedGrid(guestState, sections = 300, cells = 14)
      },
      native = { NativeSectionedGrid(nativeState, sections = 300, cells = 14) },
    )
    val before = tap.viewports().size
    mainClock.autoAdvance = false
    onRoot().performTouchInput {
      down(0, Offset(150f, 390f))
      down(1, Offset(450f, 390f))
      repeat(6) {
        updatePointerBy(0, Offset(0f, -60f))
        updatePointerBy(1, Offset(0f, -60f))
        move(delayMillis = 10)
      }
      up(0)
      up(1)
    }
    repeat(3) { mainClock.advanceTimeByFrame() }
    val predicted = tap.viewports().drop(before).last()
    mainClock.autoAdvance = true
    settle(host)
    val rest = tap.viewports().last()
    assertEquals(-1, predicted[2], "the prediction says it is one: $predicted")
    assertTrue(rest[0] > 100, "it travels: $rest")
    assertTrue(abs(predicted[0] - rest[0]) <= 4, "predicted $predicted, at rest $rest")
    assertSame("at rest", "Header")
    host.close()
  }
}
