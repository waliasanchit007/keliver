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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

/** The wire form of a shared element's key (design §42.2): typed where the guest can tell the types apart, refused where it cannot. */
class SharedTransitionWireKeyTest {
  private data class Tag(val n: Int)

  private enum class Mode { A, B }

  @Test fun keysOfDifferentKindsStayDistinct() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertNotEquals(scope.wireKey(2), scope.wireKey("2"))
    assertNotEquals(scope.wireKey(1), scope.wireKey(true))
    assertNotEquals(scope.wireKey(Mode.A), scope.wireKey(Mode.B))
  }

  /** The same expected strings on every platform (the test runs on the JVM and on JS): numbers key by value. */
  @Test fun numbersKeyByTheirValueOnEveryPlatform() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertEquals("n:2", scope.wireKey(2))
    assertEquals("n:2", scope.wireKey(2L))
    assertEquals("n:2", scope.wireKey(2.0))
    assertEquals("n:2", scope.wireKey(2f))
    assertEquals("n:2", scope.wireKey(2.toShort()))
    assertEquals("n:2", scope.wireKey(2.toByte()))
    assertEquals("n:2.5", scope.wireKey(2.5))
    assertEquals("n:2.5", scope.wireKey(2.5f))
    assertEquals("n:0.1", scope.wireKey(0.1f))
    assertEquals("n:0.1", scope.wireKey(0.1))
    assertEquals("n:-3", scope.wireKey(-3.0))
    // Chosen: negative zero is the same key as zero (its numeric value; `-0.0 == 0.0`).
    assertEquals(scope.wireKey(0), scope.wireKey(-0.0))
    assertEquals("n:0", scope.wireKey(-0.0))
  }

  /** Exponent form differs between the JVM and JS, so no such text reaches the wire: whole by integer text, the rest refused. */
  @Test fun rangeEdgesAreTheSameOnEveryPlatform() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertEquals("n:9007199254740993", scope.wireKey(9007199254740993L))
    assertEquals("n:10000000000000000", scope.wireKey(1e16))
    assertEquals("n:9500000000000000", scope.wireKey(9.5e15))
    assertEquals("n:0.001", scope.wireKey(0.001))
    assertEquals("n:9999999.5", scope.wireKey(9999999.5))
    assertNull(scope.wireKey(0.0005))
    assertNull(scope.wireKey(12345678.5))
    assertNull(scope.wireKey(1e-7))
    assertNull(scope.wireKey(1e19))
    assertNull(scope.wireKey(-1e19))
  }

  /**
   * JDK-4511638: the JDK's `Double.toString` is not always the shortest text (`2.0E23` and `8.41E21` are among the values it
   * prints with extra digits or differently from JS). Those values lie outside the range keys are sent in, so every platform
   * refuses them; the JVM and JS agree on them by construction, not by agreeing on the text.
   */
  @Test fun valuesTheJdkPrintsLongerThanShortestAreRefusedOnEveryPlatform() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertNull(scope.wireKey(2.0E23))
    assertNull(scope.wireKey(8.41E21))
    assertNull(scope.wireKey(1.0E23))
    assertNull(scope.wireKey(5.0E-324))
    assertNull(scope.wireKey(2.2250738585072014E-308))
  }

  @Test fun nanAndInfinitiesAreRefused() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertNull(scope.wireKey(Double.NaN))
    assertNull(scope.wireKey(Float.NaN))
    assertNull(scope.wireKey(Double.POSITIVE_INFINITY))
    assertNull(scope.wireKey(Float.NEGATIVE_INFINITY))
  }

  /** The host pairs elements by this string, so equal strings are one shared element. */
  @Test fun twoAndTwoPointZeroInOneLayoutAreOneSharedElement() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertEquals(scope.wireKey(2), scope.wireKey(2.0))
  }

  @Test fun objectKeysGetIdsByEquals() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertEquals(scope.wireKey(Tag(1)), scope.wireKey(Tag(1)))
    assertNotEquals(scope.wireKey(Tag(1)), scope.wireKey(Tag(2)))
  }
}
