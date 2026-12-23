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
package dev.keliver.portal.compose.render

import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.TileMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** Review of #576: the text a kept static brush is written as makes the brush a screen's own factories make (equal descriptions). */
class BrushSourceTest {
  private val red = Color(0xFFCC0000)
  private val blue = Color(0xFF0000CC)

  @Test fun colourListsAndStopsReadLikeTheFactories() {
    assertEquals(Brush.horizontalGradient(listOf(red, blue)), BrushSource.read("Brush.horizontalGradient(listOf(Color(0xFFCC0000), Color(0xFF0000CC)))"))
    assertEquals(
      Brush.verticalGradient(0f to red, 0.5f to Color.White, 1f to blue, startY = 4f, endY = 80f, tileMode = TileMode.Mirror),
      BrushSource.read("Brush.verticalGradient(0f to Color(0xFFCC0000), 0.5f to Color.White, 1f to Color(0xFF0000CC), startY = 4f, endY = 80f, tileMode = TileMode.Mirror)"),
    )
  }

  @Test fun offsetsTileModesAndPositionalArgumentsRead() {
    assertEquals(
      Brush.linearGradient(listOf(red, blue), Offset(1f, 2f), Offset.Infinite, TileMode.Repeated),
      BrushSource.read("Brush.linearGradient(listOf(Color(0xFFCC0000), Color(0xFF0000CC)), Offset(1f, 2f), Offset.Infinite, TileMode.Repeated)"),
    )
    assertEquals(
      Brush.radialGradient(listOf(red, blue), center = Offset(10f, 20f), radius = 30f),
      BrushSource.read("Brush.radialGradient(colors = listOf(Color(0xFFCC0000), Color(0xFF0000CC)), center = Offset(10f, 20f), radius = 30.0f)"),
    )
    assertEquals(Brush.sweepGradient(listOf(red, blue)), BrushSource.read("Brush.sweepGradient(listOf(Color(0xFFCC0000), Color(0xFF0000CC)))"))
  }

  @Test fun namedArgumentsAreReadByNameNotByPlace() {
    val colors = "listOf(Color(0xFFCC0000), Color(0xFF0000CC))"
    assertEquals(
      Brush.linearGradient(listOf(red, blue), Offset(1f, 2f), Offset(3f, 4f), TileMode.Mirror),
      BrushSource.read("Brush.linearGradient(tileMode = TileMode.Mirror, end = Offset(y = 4f, x = 3f), start = Offset(y = 2f, x = 1f), colors = $colors)"),
    )
    assertEquals(
      Brush.radialGradient(listOf(red, blue), center = Offset(1f, 2f), radius = 30f),
      BrushSource.read("Brush.radialGradient(colors = $colors, Offset(1f, y = 2f), radius = 30f)"),
    )
    assertEquals(
      Brush.horizontalGradient(listOf(red, blue), startX = 1f, endX = 9f),
      BrushSource.read("Brush.horizontalGradient(endX = 9f, startX = 1f, colors = $colors)"),
    )
    assertFailsWith<IllegalArgumentException> { BrushSource.read("Brush.linearGradient($colors, Offset(x = 1f, x = 2f))") }
  }

  @Test fun anIntColourReadsNegativeToo() {
    assertEquals(SolidColor(Color(0xFFFF0000)), BrushSource.read("SolidColor(Color(-65536))"))
  }

  @Test fun themeColoursAndSolidBrushesRead() {
    assertEquals(
      Brush.horizontalGradient(listOf(Color.reference("colorScheme.primary"), Color.reference("colorScheme.tertiary", 0.5f))),
      BrushSource.read("Brush.horizontalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)))"),
    )
    assertEquals(SolidColor(Color.Red), BrushSource.read("SolidColor(Color.Red)"))
  }

  @Test fun whatItCannotReadIsRefusedWithItsText() {
    assertFailsWith<IllegalArgumentException> { BrushSource.read("Brush.horizontalGradient(listOf(Color.Magical))") }
    assertFailsWith<IllegalArgumentException> { BrushSource.read("Brush.shaderGradient(listOf(Color.Red))") }
    assertFailsWith<IllegalArgumentException> { BrushSource.read("Brush.horizontalGradient(listOf(Color.Red)) + 1") }
  }
}
