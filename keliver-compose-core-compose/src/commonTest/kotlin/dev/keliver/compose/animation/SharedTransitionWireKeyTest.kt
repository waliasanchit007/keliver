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

  @Test fun keysOfDifferentTypesStayDistinct() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertNotEquals(scope.wireKey(2), scope.wireKey("2"))
    assertNotEquals(scope.wireKey(2), scope.wireKey(2L))
    assertNotEquals(scope.wireKey(Mode.A), scope.wireKey(Mode.B))
  }

  @Test fun aFractionalDoubleOrFloatIsRefusedNotSentUntyped() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertNull(scope.wireKey(2.5))
    assertNull(scope.wireKey(2.5f))
  }

  @Test fun anIntKeyIsAnIntOnEveryPlatform() {
    assertEquals("i:2", SharedTransitionScopeImpl(sends = true).wireKey(2))
  }

  @Test fun objectKeysGetIdsByEquals() {
    val scope = SharedTransitionScopeImpl(sends = true)
    assertEquals(scope.wireKey(Tag(1)), scope.wireKey(Tag(1)))
    assertNotEquals(scope.wireKey(Tag(1)), scope.wireKey(Tag(2)))
  }
}
