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

package dev.keliver.compose.wire

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The run-length text of sticky headers, pinned items and grid spans: what goes in comes out, and nothing a reader is given throws. */
class LazyRunsTest {
  @Test fun positionsGoRound() {
    for (positions in listOf(intArrayOf(), intArrayOf(0), intArrayOf(5), intArrayOf(0, 1, 2, 3), intArrayOf(0, 12, 24, 36, 40, 1_000_000))) {
      assertContentEquals(positions, LazyRuns.readPositions(LazyRuns.positionsText(positions)))
    }
    assertEquals("0,12*3,4", LazyRuns.positionsText(intArrayOf(0, 12, 24, 36, 40)))
  }

  @Test fun spansGoRoundAndTheImpliedLastRunIsNotSent() {
    val writer = LazyRuns.Writer().apply {
      add(1, 3)
      add(LazyRuns.FULL_LINE)
      add(2)
      add(2)
      add(1, 5)
    }
    val text = writer.build(implied = 1)
    assertEquals("1*3,0,2*2", text)
    val runs = assertNotNull(LazyRuns.read(text))
    assertEquals(listOf(1, 1, 1, 0, 2, 2, 1, 1), (0..7).map { runs.valueAt(it, orElse = 1) })
    assertEquals(1, runs.valueAt(-1, orElse = 1))
    assertEquals(6, runs.size)
    assertEquals(3, runs.runs)
    assertEquals("", LazyRuns.Writer().apply { add(1, 10_000) }.build(implied = 1), "a grid without spans sends nothing")
  }

  @Test fun whatIsNotThisFormIsNullAndNeverThrows() {
    for (text in listOf(" ", ",", "1,", ",1", "a", "1*", "*2", "1*0", "-1", "+1", "1*-2", "1*2*3", "99999999999", "1*2147483647,1", "{\"v\":2}", "1;2")) {
      assertNull(LazyRuns.read(text), "read \"$text\"")
      assertNull(LazyRuns.readPositions(text), "positions \"$text\"")
    }
    assertNull(LazyRuns.readPositions("3,0"), "positions ascend")
    assertNull(LazyRuns.readPositions("2147483647,1"), "past the last index")
    assertNull(LazyRuns.readPositions("1*2000000000"), "too many to expand")
    // Two billion values in one run are two numbers: nothing is expanded.
    assertEquals(2_000_000_000, LazyRuns.read("1*2000000000")?.size)
  }

  @Test fun stickyHeadersAreCappedOnTheRunsBeforeAnyIsExpanded() {
    val sticky = LazyRuns.MAX_STICKY_POSITIONS
    // A million headers in a dozen bytes: refused by arithmetic on the run, for sticky headers and (one past the cap) for any positions.
    assertNull(LazyRuns.readPositions("0,1*999999", sticky))
    assertEquals(1_000_000, LazyRuns.readPositions("0,1*999999")?.size, "pinned items keep the larger cap")
    assertNull(LazyRuns.readPositions("0,1*1000000"))
    assertEquals(sticky, LazyRuns.readPositions("0,1*${sticky - 1}", sticky)?.size)
    assertNull(LazyRuns.readPositions("0,1*$sticky", sticky))
    assertNull(LazyRuns.readPositions("1*${LazyRuns.MAX_POSITIONS + 1}", Int.MAX_VALUE), "a limit never passes MAX_POSITIONS")
    // Refusals of the run itself, before anything is expanded.
    assertNull(LazyRuns.readPositions("0*2", sticky), "a repeated first position")
    assertNull(LazyRuns.readPositions("5,0*3", sticky), "a repeated position")
    assertNull(LazyRuns.readPositions("3000*900000", Int.MAX_VALUE), "past the last index, on the run")
    // Honest texts read as before.
    assertContentEquals(intArrayOf(0), LazyRuns.readPositions("0", sticky))
    assertContentEquals(intArrayOf(3, 13, 23), LazyRuns.readPositions("3,10*2", sticky))
  }

  /** Past the cap the first headers are kept, never none: 30 years of daily headers (10,950) keeps its first 10,000. */
  @Test fun pastTheStickyCapTheFirstHeadersAreKept() {
    val sticky = LazyRuns.MAX_STICKY_POSITIONS
    var cuts = 0
    val daily = LazyRuns.readFirstPositions("0,5*10949", sticky) { cuts++ }!!
    assertEquals(sticky, daily.size)
    assertEquals(5 * (sticky - 1), daily.last())
    assertEquals(1, cuts)
    // A million headers in a dozen bytes expands only the ones kept.
    assertEquals(sticky, LazyRuns.readFirstPositions("0,1*999999999", sticky) { cuts++ }?.size)
    assertEquals(2, cuts)
    // Within the cap nothing is cut; a text that does not ascend is still refused whole.
    assertContentEquals(intArrayOf(3, 13, 23), LazyRuns.readFirstPositions("3,10*2", sticky) { cuts++ })
    assertNull(LazyRuns.readFirstPositions("5,0*3", sticky) { cuts++ })
    assertNull(LazyRuns.readFirstPositions("3000*900000", sticky) { cuts++ }, "past the last index, on the run")
    assertEquals(2, cuts)
  }
}
