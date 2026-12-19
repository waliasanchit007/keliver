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
package dev.keliver.compose.animation

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Design §42.2: a fractional key in `[1e-3, 1e7)` is sent as its `toString()`, which JS prints as the shortest text that reads
 * back as the same value. The JDK's `Double.toString` is not always the shortest (JDK-4511638); this checks, on the JVM running
 * the test, that in the range the guest sends it prints the shortest text for a sample of values (a sample, not a proof).
 */
class DoubleShortestProbeTest {
  private fun shortestDigits(d: Double): Int {
    for (n in 1..17) {
      if (BigDecimal(d).round(MathContext(n, RoundingMode.HALF_EVEN)).toDouble() == d) return n
    }
    error("no text reads back as $d")
  }

  /** The shortest text that reads back as [d], written out in full (what JS prints in this range, which is never exponent form). */
  private fun shortestText(d: Double): String =
    BigDecimal(d).round(MathContext(shortestDigits(d), RoundingMode.HALF_EVEN)).stripTrailingZeros().toPlainString()

  private fun assertShortest(d: Double) {
    assertEquals(shortestText(d), d.toString(), "Double.toString($d)")
  }

  @Test fun theJvmPrintsTheShortestTextOfNamedValues() {
    // JDK ≤ 18 could print a longer digit string than the shortest for some values (JDK-4511638). The text is compared whole,
    // so a trailing zero (`0.0020` for `0.002`) or an extra digit fails; these are values of the key range chosen for their
    // short decimal forms, plus the neighbours of the range's ends.
    val named = doubleArrayOf(
      0.001, 0.002, 0.003, 0.005, 0.0015, 0.0025, 0.02, 0.2, 0.25, 0.1, 0.3, 1.1, 2.2, 8.41, 0.1 + 0.2, 1.0E-3 * 3,
      123456.789, 1234567.5, 9999999.5, 9999999.999999998, 0.30000000000000004, 4.35, 0.07, 100.5,
    )
    for (d in named) assertShortest(d)
  }

  @Test fun theJvmPrintsTheShortestTextInTheKeyRange() {
    val rnd = Random(1)
    var checked = 0
    fun check(d: Double) {
      if (d < 1e-3 || d >= 1e7 || d == Math.floor(d)) return
      checked++
      assertShortest(d)
    }
    repeat(100_000) {
      check(Math.pow(10.0, -3.0 + rnd.nextDouble() * 10.0))
      check(Math.round(rnd.nextDouble() * 1e7 * 1000) / 1000.0)
      check(rnd.nextInt(10_000_000) / 1e6 + rnd.nextInt(7))
    }
    assertEquals(true, checked > 200_000, "sampled $checked values")
  }
}
