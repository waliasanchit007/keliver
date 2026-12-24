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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.foundation.lazy

import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.LazyRuns
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Which sticky headers the guest composes outside its window (design §47). */
class PinnedHeadersTest {
  /** A header every 10 items: 0, 10, 20 and so on. */
  private val headers = IntArray(100) { it * 10 }

  private fun pins(range: IntRange, near: Int = 0, travel: IntRange = IntRange.EMPTY) = pinnedHeaders(headers, range, near, travel).toList()

  @Test fun theHeaderBeforeTheWindowIsThereFromTheStartHoweverFarBackItIs() {
    assertEquals(listOf(30), pins(35..50))
    assertEquals(listOf(5), pinnedHeaders(intArrayOf(5), 90_000..90_020, near = 0).toList())
    assertEquals(emptyList(), pins(0..15), "the window holds its own")
    assertEquals(listOf(20), pins(30..45), "a window that starts with a header: the one before it, as rows above it may show")
  }

  @Test fun onceTheHostReportsAFewOnEachSideAreThereToo() {
    assertEquals(listOf(310, 320, 330, 340) + listOf(380, 390, 400, 410), pins(345..375, near = 4))
    assertEquals(listOf(950, 960, 970, 980, 990), pins(985..989, near = 4), "no more than there are")
  }

  @Test fun aFlingPinsTheHeadersItPasses() {
    // The host is at item 25 (header 20 is stuck) and will rest at 200.
    val out = pins(195..215, near = 4, travel = 25..25)
    assertEquals((2..19).map { it * 10 } + listOf(220, 230, 240, 250), out)
    // Back to the top from 205.
    assertEquals((2..20).map { it * 10 }, pins(0..15, near = 4, travel = 205..205))
  }

  @Test fun aFlingOverMoreSectionsThanTheBoundKeepsItsTwoEnds() {
    val out = pins(900..915, near = 4, travel = 5..5)
    assertEquals((0..7).map { it * 10 }, out.take(8), "where the fling starts")
    assertEquals(PINNED_ON_THE_WAY + 2 * PINNED_NEAR, out.size, "bounded: $out")
    assertTrue(890 in out && 920 in out, "and where it ends: $out")
    assertEquals(out.sorted(), out)
    val back = pins(0..15, near = 4, travel = 905..905)
    assertEquals((83..90).map { it * 10 }, back.takeLast(8), "the same backwards")
    assertEquals(PINNED_ON_THE_WAY + PINNED_NEAR, back.size)
  }

  private fun sections(window: LazyWindow, count: Int) = window.update {
    repeat(count) {
      stickyHeader { }
      items(9) { }
    }
  }

  /** The window as the generated list uses it: what is sent, and when. */
  @Test fun theWindowFollowsAPredictedFlingAndAnInstantCommandPinsNothingOnTheWay() {
    var command: ScrollCommand? = null
    val window = LazyWindow(0, { command }, { _, _, _ -> }, viewports = MeasuredViewports())
    fun pinned() = LazyRuns.readPositions(window.pinned)!!.toList()
    sections(window, 100)
    assertEquals("0,10*99", window.sticky, "a hundred headers in seven characters")

    window.onViewport(25, 34, 0)
    sections(window, 100)
    window.onViewport(400, 409, -1)
    sections(window, 100)
    assertTrue((20..390 step 10).count { it in pinned() } >= PINNED_ON_THE_WAY, "on the way from 25 to 400: ${pinned()}")
    assertTrue(20 in pinned(), "the header stuck as the fling starts: ${pinned()}")
    assertEquals("0,10*99", window.sticky)

    window.onViewport(400, 409, 0)
    sections(window, 100)
    assertTrue(pinned().size <= 2 * PINNED_NEAR, "at rest: ${pinned()}")

    command = ScrollCommand(id = 7, index = 900, offset = 0, animated = false)
    sections(window, 100)
    assertTrue(pinned().size <= 2 * PINNED_NEAR, "an instant scroll passes nothing: ${pinned()}")
  }

  @Test fun aListWithoutHeadersSendsNothing() {
    val window = LazyWindow(0, { null }, { _, _, _ -> }, viewports = MeasuredViewports())
    window.update { items(10_000) { } }
    assertEquals(listOf("", "", ""), listOf(window.sticky, window.pinned, window.spans))
    window.onViewport(5_000, 5_010, 0)
    window.update { items(10_000) { } }
    assertEquals(listOf("", "", ""), listOf(window.sticky, window.pinned, window.spans))
  }
}
