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

import dev.keliver.compose.animation.core.AnimatedRefCodec
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.HorizontalArrangementCodec
import dev.keliver.compose.foundation.layout.InsetsPaddingValues
import dev.keliver.compose.foundation.layout.VerticalArrangementCodec
import dev.keliver.compose.foundation.layout.hostDefaultsInsets
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorFilterCodec
import dev.keliver.compose.ui.graphics.RectangleShape
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.graphics.TooltipCaretShape
import dev.keliver.compose.ui.graphics.painter.ColorPainter
import dev.keliver.compose.ui.graphics.painter.PainterCodec
import dev.keliver.compose.ui.semantics.RoleCodec
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.DpSize
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** The value each decoder of design §46's table gives for a form this side does not know. */
class HarmlessValuesTest {
  private fun <T> read(serializer: kotlinx.serialization.KSerializer<T>, json: String): T = Json.decodeFromString(serializer, json)

  @Test fun anArrangementIsTheDefaultOne() {
    assertEquals(Arrangement.Start, read(HorizontalArrangementCodec, "{\"zz\":1}"))
    assertEquals(Arrangement.Top, read(VerticalArrangementCodec, "{\"zz\":1}"))
  }

  @Test fun aShapeOrACornerIsARectangle() {
    assertEquals(RectangleShape, read(ShapeCodec, "{\"abs\":[1,1,1,1]}"))
    assertEquals(RectangleShape, read(ShapeCodec, "{\"rr\":[\"4px\",1,1,1]}"))
    assertEquals(RectangleShape, read(ShapeCodec, "{\"caret\":[16]}"))
  }

  @Test fun aTooltipsArrowKeepsItsSize() {
    val arrow = TooltipCaretShape(DpSize(Dp(24f), Dp(12f)))
    assertEquals("{\"caret\":[24,12]}", Json.encodeToString(ShapeCodec, arrow).replace(".0", ""))
    assertEquals(arrow, read(ShapeCodec, "{\"caret\":[24,12]}"))
  }

  @Test fun aPainterDrawsNothing() {
    assertEquals(ColorPainter(Color.Transparent), read(PainterCodec, "{\"brush\":{}}"))
  }

  @Test fun aColorFilterKeepsThePixels() {
    assertEquals(BlendMode.Dst, read(ColorFilterCodec, "{\"matrix\":[1]}").blendMode)
  }

  @Test fun anUnreadableRoleIsNoRole() {
    assertEquals(-1, read(RoleCodec, "\"zz\"").value)
  }

  @Test fun anUnreadableAnimatedReferenceSnaps() {
    val read = read(AnimatedRefCodec, "\"zz\"")
    assertEquals(-1, read.id)
    assertEquals("{\"snap\":0}", read.spec?.json.toString())
  }

  /** `calculateBottomPadding() + 16.dp` on a window inset's padding names the form that works. */
  @Test fun readingAnInsetsPaddingNamesTheWorkingForm() {
    val thrown = assertFailsWith<IllegalStateException> { InsetsPaddingValues(hostDefaultsInsets("ime")).calculateBottomPadding() }
    assertTrue("insets.add(WindowInsets(bottom = 16.dp)).asPaddingValues()" in thrown.message.orEmpty())
  }
}
