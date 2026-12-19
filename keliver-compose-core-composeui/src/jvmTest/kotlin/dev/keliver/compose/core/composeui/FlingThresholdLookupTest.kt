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
package dev.keliver.compose.core.composeui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * #497: the host finds the guest's threshold by the NEAREST table distance within [FLING_DISTANCE_TOLERANCE], not by bit-identical
 * floats: Kotlin/JS (production guests, QuickJS) does not round `Float` arithmetic to 32 bits, so its distance between two computed
 * anchors can differ from the host's by a few ulps. Here the guest's side is built with `Double` arithmetic (what JS does), the host's
 * with `Float`, from anchors that are not whole pixels.
 */
class FlingThresholdLookupTest {
  private val unit = 55.55f

  /** Distances as the JS guest computes them (doubles, narrowed only when sent) and as the host computes them (floats). */
  private fun guestDistances(): List<Float> {
    val a = (unit.toDouble() * 1.1f.toDouble())
    val b = (unit.toDouble() * 2.7f.toDouble())
    val c = (unit.toDouble() * 3.3f.toDouble())
    return listOf((b - a).toFloat(), (c - b).toFloat())
  }

  private fun hostDistances(): List<Float> {
    val a = unit * 1.1f
    val b = unit * 2.7f
    val c = unit * 3.3f
    return listOf(b - a, c - b)
  }

  @Test fun theGuestsDoubleArithmeticDiffersFromTheHostsFloatArithmeticOnThisInput() {
    // The premise of the other tests: without it they would pass for any lookup.
    assertNotEquals(guestDistances().map { it.toRawBits() }, hostDistances().map { it.toRawBits() }, "${guestDistances()} vs ${hostDistances()}")
  }

  @Test fun aDistanceAFewUlpsOffFindsTheGuestsThresholdNotTheDefault() {
    val table = listOf(0f to 0f) + guestDistances().mapIndexed { i, d -> d to (i + 1) * 10f }
    for ((i, d) in hostDistances().withIndex()) {
      assertEquals((i + 1) * 10f, flingThreshold(table, d), "the host's distance $d for the guest's ${guestDistances()[i]}")
    }
    // 0 is in the table too (the settle's own question for the first anchor).
    assertEquals(0f, flingThreshold(table, 0f))
  }

  @Test fun aDistanceTheTableDoesNotHaveGetsComposesDefaultHalf() {
    val table = listOf(0f to 0f, 100f to 25f, 200f to 50f)
    assertEquals(75f, flingThreshold(table, 150f), "no entry within the tolerance")
    assertEquals(25f, flingThreshold(table, 100.001f), "100.001 is within 1e-4 of 100")
    assertEquals(50f, flingThreshold(emptyList(), 100f), "an empty table")
  }
}
