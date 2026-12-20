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
package dev.keliver.compose.material3

import dev.keliver.compose.material3.pulltorefresh.PullToRefreshDefaults
import dev.keliver.compose.ui.graphics.Shape
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * MS4-45c (rv-417 M1, design §39): `PullToRefreshDefaults.shape` and `.indicatorShape` are plain vals in Compose, so the guest's are too:
 * this file compiles only if they read OUTSIDE composition (a non-composable function, as `remember {}` or `drawBehind {}` would).
 */
class ConstantDefaultsTest {
  @Suppress("DEPRECATION") // `shape` is deprecated in Compose (use `indicatorShape`), and the guest's carries the warning.
  private fun readOutsideComposition(): List<Shape> = listOf(PullToRefreshDefaults.shape, PullToRefreshDefaults.indicatorShape)

  @Test fun constantShapesReadOutsideComposition() {
    val shapes = readOutsideComposition()
    assertEquals(2, shapes.size)
    shapes.forEach { assertNotNull(it) }
  }
}
