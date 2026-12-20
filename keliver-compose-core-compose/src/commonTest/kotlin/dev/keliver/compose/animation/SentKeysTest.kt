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
import kotlin.test.assertFailsWith

/** MS4-20c (review of #415, M4): the collision check holds a bounded set of keys, and still catches a collision. */
class SentKeysTest {
  @Test fun aCounterThatChangesForEverHoldsABoundedSet() {
    val keys = SentKeys()
    for (i in 0 until 10_000) keys.check("i:$i", i, "AnimatedContent")
    assertEquals(SENT_KEYS_LIMIT, keys.size)
  }

  @Test fun twoDifferentKeysWithOneWireKeyAreRefused() {
    val keys = SentKeys()
    keys.check("o:K:x", "first", "AnimatedContent")
    assertFailsWith<IllegalArgumentException> { keys.check("o:K:x", "second", "AnimatedContent") }
  }

  @Test fun theSameKeyAgainIsNotACollisionAndStaysRemembered() {
    val keys = SentKeys()
    keys.check("i:1", 1, "Crossfade")
    for (i in 2..SENT_KEYS_LIMIT) keys.check("i:$i", i, "Crossfade")
    keys.check("i:1", 1, "Crossfade")
    keys.check("i:${SENT_KEYS_LIMIT + 1}", SENT_KEYS_LIMIT + 1, "Crossfade")
    // Key 1 was used last-but-one, so key 2 was the one dropped.
    assertFailsWith<IllegalArgumentException> { keys.check("i:1", 99, "Crossfade") }
    keys.check("i:2", 2, "Crossfade")
    assertEquals(SENT_KEYS_LIMIT, keys.size)
  }
}
