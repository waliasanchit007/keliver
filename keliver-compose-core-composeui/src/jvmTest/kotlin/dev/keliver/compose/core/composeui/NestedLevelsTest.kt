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
import kotlin.test.assertTrue

/** Every kind StackLevelsIosTest measures nests as asked and draws: the measurement measures the kind, not a refusal. */
class NestedLevelsTest {
  @Test fun everyKindNestsAndDraws() {
    val failures = mutableListOf<String>()
    for (kind in NestedLevels.kinds.keys) {
      val drawn = runCatching { NestedLevels.draw(kind, 12) }
        .onFailure { failures += "$kind threw $it" }
        .getOrNull() ?: continue
      println("nested-levels: $kind: ${drawn.nodesPerLevel} nodes and ${drawn.elementsPerLevel} elements per level")
      if (drawn.refused != null) failures += "$kind refused: ${drawn.refused}"
      if (!drawn.markerShown) failures += "$kind: the deepest level did not draw"
    }
    assertTrue(failures.isEmpty(), failures.joinToString("\n"))
  }
}
