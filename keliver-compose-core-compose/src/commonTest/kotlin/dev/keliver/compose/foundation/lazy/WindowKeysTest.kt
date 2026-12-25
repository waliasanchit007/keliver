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
package dev.keliver.compose.foundation.lazy

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The keys a window keeps while it moves are the ones a new window would ask for. */
class WindowKeysTest {
  private fun intervals(count: Int, key: ((Int) -> Any)?) = ItemIntervals().apply {
    add(3, null) { }
    add(count, key) { }
  }

  private fun WindowKeys.shown(range: IntRange) = range.map { i -> get(i).let { listOf(it.local, it.key, it.wire, it.again) } }

  private fun fresh(intervals: ItemIntervals, range: IntRange) = WindowKeys().apply { show(intervals, range) }.shown(range)

  @Test
  fun aWindowThatMovesShowsWhatANewOneWould() {
    for (seed in 0 until 200) {
      val random = Random(seed)
      // Every so often a key that is in the list twice: which of the two is the second depends on where the window is.
      val twice = random.nextBoolean()
      val key = { i: Int -> if (twice && i % 17 == 5) "k${i + 4}" else "k$i" }
      var intervals = intervals(200, key)
      val keys = WindowKeys()
      repeat(40) {
        if (random.nextInt(10) == 0) intervals = intervals(200, key)
        val first = random.nextInt(60)
        val range = first..first + random.nextInt(-1, 25)
        keys.show(intervals, range)
        assertEquals(fresh(intervals, range), keys.shown(range), "seed $seed, $range")
      }
    }
  }

  /** Two keys that only print the same are refused, also when the second comes in by scrolling, and again when the list tries again. */
  @Test
  fun keysThatPrintTheSameAreRefusedWhenOneScrollsIn() {
    class Id(val index: Int) {
      override fun toString() = if (index == 20) "Id 15" else "Id $index"
    }
    val intervals = intervals(100, ::Id)
    val keys = WindowKeys()
    keys.show(intervals, 5..22)
    repeat(2) { assertFailsWith<IllegalArgumentException> { keys.show(intervals, 6..23) } }
    keys.show(intervals, 19..30)
    assertEquals("o:Id:Id 15", keys[23].wire)
  }
}
