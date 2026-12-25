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
}
