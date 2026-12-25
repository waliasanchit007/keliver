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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.wire

import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.SolidColor
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** A platform's gradient throws on a number that is not finite, while it draws: a brush with one is never handed to it. */
class GradientNumbersTest {
  private val reported = mutableListOf<String>()
  private val before = WireMismatches.sink

  @BeforeTest fun listen() {
    WireMismatches.reset()
    WireMismatches.sink = { reported += it }
  }

  @AfterTest fun restore() {
    WireMismatches.sink = before
    WireMismatches.reset()
  }

  private val transparent: Brush = SolidColor(Color.Transparent)

  @Test fun aBrushOnTheWireWithANumberThatIsNotFiniteIsTransparentAndOneReport() {
    val brushes = listOf(
      """["l",[1,2],null,["NaN",0],[1,1],0]""",
      """["l",[1,2],null,[0,0],[-1e400,1],0]""",
      """["l",[1,2],[0,"NaN"],[0,0],[1,1],0]""",
      """["r",[1,2],null,[1e39,0],4,0]""",
      """["r",[1,2],null,null,"NaN",0]""",
      """["w",[1,2],[0,1e400],null]""",
    )
    for (text in brushes) {
      WireMismatches.reset()
      reported.clear()
      repeat(2) { assertEquals(transparent, Json.decodeFromString(BrushCodec, text), text) }
      assertEquals(1, reported.size, "$text: $reported")
      assertTrue("not finite" in reported.single(), reported.single())
    }
  }

  @Test fun aGuestsOwnBrushWithSuchAStopIsNotHandedOnEither() {
    val brush = Brush.linearGradient(0f to Color.Red, Float.NaN to Color.Blue)
    val parts = BrushCodec.parts(brush)
    assertEquals("s", parts.kind)
    assertEquals(listOf(Color.Transparent), parts.colors)
    assertEquals(transparent, Json.decodeFromString(BrushCodec, Json.encodeToString(BrushCodec, brush)))
  }

  /** As before: a coordinate or a radius that is not finite crosses as null, which is infinity. */
  @Test fun aGuestsInfiniteCoordinateStaysInfinity() {
    val brush = Brush.radialGradient(listOf(Color.Red, Color.Blue), center = Offset(Float.NaN, 0f), radius = Float.NaN)
    val back = BrushCodec.parts(Json.decodeFromString(BrushCodec, Json.encodeToString(BrushCodec, brush)))
    assertEquals("r", back.kind)
    assertEquals(listOf(null, 0f), back.points)
    assertEquals(null, back.radius)
    assertEquals(emptyList(), reported)
  }
}
