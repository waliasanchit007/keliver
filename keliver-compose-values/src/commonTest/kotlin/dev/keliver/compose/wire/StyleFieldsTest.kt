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
package dev.keliver.compose.wire

import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.Shadow
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.TileMode
import dev.keliver.compose.ui.graphics.drawscope.DrawStyleCodec
import dev.keliver.compose.ui.graphics.drawscope.Fill
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.text.ParagraphStyle
import dev.keliver.compose.ui.text.ParagraphStyleCodec
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.SpanStyleCodec
import dev.keliver.compose.ui.text.font.FontSynthesis
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.intl.LocaleList
import dev.keliver.compose.ui.text.style.BaselineShift
import dev.keliver.compose.ui.text.style.Hyphens
import dev.keliver.compose.ui.text.style.LineBreak
import dev.keliver.compose.ui.text.style.LineHeightStyle
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextDirection
import dev.keliver.compose.ui.text.style.TextGeometricTransform
import dev.keliver.compose.ui.text.style.TextIndent
import dev.keliver.compose.ui.text.style.TextMotion
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlinx.serialization.json.Json

/** MS4-49b: the new `SpanStyle` and `ParagraphStyle` fields in the guest (these run on the JS engine too): round trips and `merge`. */
class StyleFieldsTest {
  private fun roundTrip(style: SpanStyle) = SpanStyleCodec.fromJson(Json.parseToJsonElement(SpanStyleCodec.toJson(style).toString()))
  private fun roundTrip(style: ParagraphStyle) = ParagraphStyleCodec.fromJson(Json.parseToJsonElement(ParagraphStyleCodec.toJson(style).toString()))

  private val red = Color(0xFFC62828)
  private val blue = Color(0xFF1565C0)

  @Test fun everySpanFieldRoundTrips() {
    val styles = listOf(
      SpanStyle(fontSynthesis = FontSynthesis.Style, fontFeatureSettings = "tnum", baselineShift = BaselineShift.Subscript),
      SpanStyle(textGeometricTransform = TextGeometricTransform(2f, 0.5f), localeList = LocaleList("ja, en-US"), shadow = Shadow(red, Offset(1f, 2f), 3f)),
      SpanStyle(drawStyle = Stroke(2f, 5f)),
      SpanStyle(drawStyle = Fill, color = red, fontWeight = FontWeight.Bold),
      SpanStyle(Brush.linearGradient(listOf(red, blue)), 0.5f),
      SpanStyle(Brush.horizontalGradient(0f to red, 1f to blue, startX = 3f), fontSize = 12.sp),
      SpanStyle(Brush.verticalGradient(listOf(red, blue), tileMode = TileMode.Decal)),
      SpanStyle(Brush.radialGradient(listOf(red, blue), Offset(1f, 2f), 30f, TileMode.Mirror)),
      SpanStyle(Brush.radialGradient(listOf(red, blue))),
      SpanStyle(Brush.sweepGradient(0f to red, 1f to blue, center = Offset(4f, 5f))),
    )
    for (s in styles) assertEquals(s, roundTrip(s), "$s")
  }

  @Test fun everyParagraphFieldRoundTrips() {
    val styles = listOf(
      ParagraphStyle(textDirection = TextDirection.ContentOrRtl, textIndent = TextIndent(2.sp, 1.sp)),
      ParagraphStyle(lineHeightStyle = LineHeightStyle.Default, lineBreak = LineBreak.Paragraph, hyphens = Hyphens.None, textMotion = TextMotion.Static),
      ParagraphStyle(textAlign = TextAlign.End, lineHeight = 20.sp, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment(0.25f), LineHeightStyle.Trim.LastLineBottom, LineHeightStyle.Mode.Minimum)),
    )
    for (s in styles) assertEquals(s, roundTrip(s), "$s")
  }

  @Test fun aSolidBrushIsAColourAsInCompose() {
    assertEquals(SpanStyle(color = red), SpanStyle(SolidColor(red)))
    assertNull(SpanStyle(SolidColor(red)).brush)
    assertEquals(red, SpanStyle(SolidColor(red)).color)
    // A gradient has no colour; copy(color = …) with the same colour keeps it, another colour replaces it.
    val g = SpanStyle(Brush.linearGradient(listOf(red, blue)))
    assertEquals(Color.Unspecified, g.color)
    assertEquals(g, g.copy(color = Color.Unspecified, fontSize = g.fontSize))
    assertNull(g.copy(color = blue).brush)
  }

  @Test fun mergeKeepsWhatOtherLeavesUnspecified() {
    val a = SpanStyle(color = red, fontSize = 10.sp, shadow = Shadow(blue))
    val b = SpanStyle(fontSize = 20.sp, baselineShift = BaselineShift.Superscript, localeList = LocaleList("fr"))
    val m = a.merge(b)
    assertEquals(red, m.color)
    assertEquals(20.sp, m.fontSize)
    assertEquals(Shadow(blue), m.shadow)
    assertEquals(BaselineShift.Superscript, m.baselineShift)
    assertEquals(LocaleList("fr"), m.localeList)
    assertEquals(m, a + b)
    assertEquals(a, a.merge(null))
    // A gradient survives a plain colour merged over it; a gradient replaces a colour.
    val g = SpanStyle(Brush.linearGradient(listOf(red, blue)))
    assertEquals(g, g.merge(SpanStyle(color = blue)))
    assertEquals(g, SpanStyle(color = blue).merge(g))
    assertNotEquals(g, SpanStyle(color = blue))
    val p = ParagraphStyle(textAlign = TextAlign.End, hyphens = Hyphens.Auto).merge(ParagraphStyle(lineHeight = 9.sp, hyphens = Hyphens.None))
    assertEquals(ParagraphStyle(textAlign = TextAlign.End, lineHeight = 9.sp, hyphens = Hyphens.None), p)
  }

  @Test fun anInfiniteOrUnspecifiedCoordinateCrossesAsNull() {
    val wire = BrushCodec.toJson(Brush.linearGradient(listOf(red, blue))).toString()
    assertEquals(true, wire.startsWith("""["l",[4291176488,4279592384],null,[0.0,0.0],[null,null],0]"""), wire)
    assertEquals("""["f"]""", DrawStyleCodec.toJson(Fill).toString())
  }
}
