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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** What the host makes of a guest's sticky headers, pins and spans (design §56), and of texts it cannot read. */
class LazyShapeTest {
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

  @Test fun aTextThisHostCannotReadIsReportedAndCountsAsNone() {
    val shape = LazyShape()
    val reports = reported {
      repeat(2) {
        shape.sticky("3,x")
        shape.pinned("5,0")
        shape.spans("v2:0,1")
      }
    }
    assertEquals(3, reports.size, "each said once: $reports")
    assertFalse(shape.sticks)
    assertFalse(shape.spans)
    assertEquals(1, shape.spanAt(7))
    assertEquals(listOf(0, 4, 8), shape.lineStarts(total = 10, lanes = 4)!!.toList())
    assertEquals(listOf(0, 1, 2), LazyItems(List(3) { null }, 0, 0, shape).let { items -> List(items.size, items::indexOf) })
  }

  @Test fun theGuestsChildrenAreThePinsAroundTheWindow() {
    val shape = LazyShape().apply { pinned("3,10,30,10") } // 3, 13, 43, 53
    val items = LazyItems(List(4 + 10) { null }, before = 20, after = 70, shape)
    assertEquals(100, items.total)
    assertEquals(listOf(3, 13) + (20..29) + listOf(43, 53), List(items.size, items::indexOf))

    // Pins the window holds, or more of them than children: a frame of another list, or a guest's mistake.
    for (wrong in listOf(0 to 14, 40 to 14, 20 to 3)) {
      val reports = reported {
        val all = LazyItems(List(wrong.second) { null }, before = wrong.first, after = 0, shape)
        assertEquals(wrong.first + wrong.second, all.total, "every child is a row")
        assertEquals(List(wrong.second) { wrong.first + it }, List(all.size, all::indexOf))
      }
      assertEquals(1, reports.size, "$wrong: $reports")
    }
  }

  @Test fun headersAreDeclaredBetweenRunsOfItems() {
    val out = mutableListOf<String>()
    fun declared(sticky: String, total: Int): String {
      out.clear()
      LazyItems(List(total) { null }, 0, 0, LazyShape().apply { sticky(sticky) }).declare({ from, n -> out += "$from+$n" }, { out += "H$it" })
      return out.joinToString(" ")
    }
    assertEquals("H0 1+4 H5 6+4", declared("0,5", 10))
    assertEquals("0+2 H2 H3 4+1", declared("2,1", 5))
    assertEquals("0+2 H2", declared("2", 3))
    assertEquals("0+3", declared("", 3))
    // A frame holds a list's first rows only, and names headers it has not: nothing to report.
    assertEquals(emptyList(), reported { assertEquals("H0 1+2", declared("0,10*50", 3)) })
  }

  @Test fun linesAreFilledAsComposeFillsThem() {
    val shape = LazyShape().apply {
      sticky("0,6")
      spans("1,2,1*2,3,1*2,2")
    }
    // Of 3 cells: header 0 | 1 (2) 2 | 3, then 4 (3) alone | 5 | header 6 | 7 (2) 8 | 9 ...
    assertEquals(listOf(0, 1, 3, 4, 5, 6, 7, 9), shape.lineStarts(total = 12, lanes = 3)!!.toList())
    // A span wider than the line is the line; one cell to a line is one item.
    assertEquals(List(12) { it }, shape.lineStarts(total = 12, lanes = 1)!!.toList())
  }

  @Test fun theStuckHeaderIsNotARowOfTheViewport() {
    fun laid(index: Int, offset: Int) = LazyLaid(index, index, offset, 40, "k$index", null)
    fun List<LazyLaid>.text() = joinToString(" ") { "${it.index}@${it.offset}" }
    val shape = LazyShape().apply { sticky("0,10,10") }
    // Header 0 is stuck over rows 5 to 7.
    assertEquals("5@-10 6@30 7@70", inPlace(listOf(laid(0, 0), laid(5, -10), laid(6, 30), laid(7, 70)), first = 5, spacing = 0, shape).text())
    // Header 10 begins to stick: it is the first item, and would be at -15.
    assertEquals("10@-15 11@25 12@65", inPlace(listOf(laid(10, 0), laid(11, 25), laid(12, 65)), first = 10, spacing = 0, shape).text())
    // Rows in the content padding are rows; so is a header that has not begun to stick.
    val padded = listOf(laid(3, -60), laid(4, -20), laid(5, 20))
    assertEquals("3@-60 4@-20 5@20", inPlace(padded, first = 5, spacing = 0, shape).text())
    val top = listOf(laid(0, 0), laid(1, 40))
    assertEquals("0@0 1@40", inPlace(top, first = 0, spacing = 0, shape).text())
    val none = LazyShape()
    assertEquals(padded, inPlace(padded, first = 5, spacing = 0, none))
  }

  /** A guest's texts a host cannot read cost the sticking and the spans, not a row of the list. */
  @Test fun aListWithUnreadableTextsShowsEveryRow() = runComposeUiTest {
    val shape = LazyShape()
    val window = ScopedChildren()
    var last = -1
    val reports = reported {
      shape.sticky("?")
      shape.pinned("?")
      repeat(3) { window.insert(it, ComposeUiExtraLazyItem().apply { key("k$it") }) }
      setContent {
        val state = rememberLazyListState()
        val host = rememberLazyHost(state, shape = shape)
        Box(Modifier.size(300.dp, 400.dp)) { LazyColumn(state = state) { lazyWindow(window, 0, 2, host) } }
        ReportLazyViewport(host) { _, lastIndex, _ -> last = lastIndex }
      }
      waitForIdle()
    }
    assertEquals(4, last, "the three rows and the two placeholders after them")
    assertEquals(2, reports.size, "$reports")
  }
}
