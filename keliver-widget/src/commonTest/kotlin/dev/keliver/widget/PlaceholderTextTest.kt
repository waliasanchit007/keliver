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
@file:OptIn(KeliverFrameWidgetApi::class)

package dev.keliver.widget

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaceholderTextTest {
  @Test fun aLineIsExactlyTheLengthAskedFor() {
    for (length in 0..60) assertEquals(length, PlaceholderText.line(length).length, "length $length")
    assertEquals("", PlaceholderText.line(-3))
  }

  @Test fun groupsOfFourFigureSpacesAreJoinedByASpace() {
    val line = PlaceholderText.line(14)
    val figure = PlaceholderText.FigureSpace
    assertEquals("$figure$figure$figure$figure $figure$figure$figure$figure $figure$figure$figure$figure", line)
  }

  @Test fun aLineNeverEndsInTheJoiningSpace() {
    for (length in 1..60) assertFalse(PlaceholderText.line(length).endsWith(" "), "length $length")
  }

  @Test fun theOnlyCharactersAreTheFigureSpaceAndTheJoiningSpace() {
    assertTrue(PlaceholderText.line(50).all { it == PlaceholderText.FigureSpace || it == ' ' })
  }
}
