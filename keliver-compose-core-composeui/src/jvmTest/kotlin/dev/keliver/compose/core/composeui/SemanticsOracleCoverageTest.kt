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

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * MS4-05b (M3 of the review): every key of Compose's `SemanticsProperties` and `SemanticsActions` is either
 * compared by [SemanticsOracle] or in its ignored list with a reason, asserted exactly. A property a new Compose
 * adds fails here until someone decides; a stale ignored entry fails too. JVM only: it enumerates the keys by reflection.
 */
class SemanticsOracleCoverageTest {
  private fun keysOf(holder: Any): List<String> = holder.javaClass.methods
    .filter { it.parameterCount == 0 && SemanticsPropertyKey::class.java.isAssignableFrom(it.returnType) }
    .map { (it.invoke(holder) as SemanticsPropertyKey<*>).name }
    .distinct()
    .sorted()

  @Test fun everySemanticsPropertyIsComparedOrIgnoredWithAReason() {
    val all = keysOf(SemanticsProperties)
    assertEquals(
      all,
      (SemanticsOracle.COMPARED_NAMES + SemanticsOracle.IGNORED.keys).distinct().sorted(),
      "SemanticsProperties keys vs the oracle's compared + ignored lists (SemanticsOracle.kt)",
    )
    assertEquals(emptyList<String>(), SemanticsOracle.COMPARED_NAMES.filter { it in SemanticsOracle.IGNORED }, "a key is compared or ignored, not both")
    assertEquals(emptySet<String>(), SemanticsOracle.IGNORED.filterValues { it.isBlank() }.keys, "every ignored key has a reason")
  }

  @Test fun everySemanticsActionIsListedOrIgnoredWithAReason() {
    val all = keysOf(SemanticsActions)
    assertEquals(
      all,
      (SemanticsOracle.ACTION_NAMES + SemanticsOracle.IGNORED_ACTIONS.keys).distinct().sorted(),
      "SemanticsActions keys vs the oracle's listed + ignored lists (SemanticsOracle.kt)",
    )
    assertEquals(emptySet<String>(), SemanticsOracle.IGNORED_ACTIONS.filterValues { it.isBlank() }.keys, "every ignored action has a reason")
  }
}
