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
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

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

  /** Compose's `alpha`: a colour span's is its colour's alpha, a gradient's is the one it was given, else NaN. */
  @Test fun alphaIsComposesForAColourSpan() {
    val half = red.copy(alpha = 0.5f)
    assertEquals(half.alpha, SpanStyle(color = half).alpha)
    assertEquals(1f, SpanStyle(color = red).alpha)
    assertEquals(true, SpanStyle().alpha.isNaN())
    assertEquals(0.25f, SpanStyle(Brush.linearGradient(listOf(red, blue)), 0.25f).alpha)
    assertEquals(true, SpanStyle(Brush.linearGradient(listOf(red, blue))).alpha.isNaN())
    // It is not on the wire: only a gradient's alpha is.
    assertEquals(false, SpanStyleCodec.toJson(SpanStyle(color = half)).toString().contains("alpha"))
    assertEquals(SpanStyle(color = half), roundTrip(SpanStyle(color = half)))
  }

  /** Compose's own range check, in the guest too: `topRatio` is in [0, 1] or -1. */
  @Test fun alignmentHasComposesRangeCheck() {
    for (bad in listOf(1.5f, -0.5f, Float.NaN, -2f)) assertEquals(true, runCatching { LineHeightStyle.Alignment(bad) }.isFailure, "$bad")
    for (ok in listOf(-1f, 0f, 0.5f, 1f)) assertEquals(ok, LineHeightStyle.Alignment(ok).topRatio)
    // A wire that carries a bad one fails the decode (the host skips that span).
    val wire = Json.parseToJsonElement("""{"alignment":2.0,"trim":17,"mode":0}""")
    assertEquals(true, runCatching { dev.keliver.compose.ui.text.style.LineHeightStyleCodec.fromJson(wire) }.isFailure)
  }

  @Test fun theWireCheckNamesWhatIsNewInsideAKnownKey() {
    fun span(json: String) = dev.keliver.compose.ui.text.StyleWireCheck.spanProblems(Json.parseToJsonElement(json))
    fun paragraph(json: String) = dev.keliver.compose.ui.text.StyleWireCheck.paragraphProblems(Json.parseToJsonElement(json))
    assertEquals(emptyList(), span("""{"shadow":{"color":1,"x":0.0,"y":0.0,"blur":1.0},"brush":["r",[1,2],null,null,null,0],"drawStyle":["f"],"platformStyle":{}}"""))
    assertEquals(1, span("""{"shadow":{"color":1,"x":0.0,"y":0.0,"blur":1.0,"z":1}}""").size)
    assertEquals(1, span("""{"brush":["w",[1,2],null,null,"more"]}""").size)
    assertEquals(1, span("""{"brush":["l",[1,2],null,[0.0,0.0,1.0],[0.0,0.0],0]}""").size)
    assertEquals(2, span("""{"drawStyle":["s",1.0,2.0,3,3]}""").size)
    assertEquals(1, span("""{"platformStyle":{"x":1}}""").size)
    assertEquals(emptyList(), paragraph("""{"textDirection":5,"hyphens":2,"textMotion":1,"lineBreak":3,"lineHeightStyle":{"alignment":-1.0,"trim":16,"mode":2}}"""))
    assertEquals(3, paragraph("""{"textDirection":0,"hyphens":3,"lineBreak":4}""").size)
    assertEquals(1, paragraph("""{"lineHeightStyle":{"alignment":0.0,"trim":2,"mode":0}}""").size)
  }

  @Test fun invalidNamesWhatComposeRejects() {
    val check = dev.keliver.compose.ui.text.StyleWireCheck
    assertEquals(null, check.invalid(SpanStyle(Brush.linearGradient(listOf(red, blue)))))
    assertEquals(null, check.invalid(SpanStyle(Brush.linearGradient(0f to red, 1f to blue))))
    assertEquals(true, check.invalid(SpanStyle(Brush.linearGradient(listOf(red)))) != null)
    assertEquals(true, check.invalid(SpanStyle(Brush.linearGradient(0f to red))) != null)
    assertEquals(true, check.invalid(SpanStyle(Brush.radialGradient(listOf(red, blue), radius = 0f))) != null)
    assertEquals(null, check.invalid(SpanStyle(Brush.radialGradient(listOf(red, blue)))))
    // What native Compose does not throw on is not named: a negative or NaN blur, a negative stroke width or miter.
    assertEquals(null, check.invalid(SpanStyle(shadow = Shadow(red, Offset.Zero, -1f))))
    assertEquals(null, check.invalid(SpanStyle(shadow = Shadow(red, Offset.Zero, Float.NaN))))
    assertEquals(null, check.invalid(SpanStyle(drawStyle = Stroke(-1f, -2f))))
    // The guest's ParagraphStyle checks a negative line height as Compose's does.
    assertEquals(true, runCatching { ParagraphStyle(lineHeight = (-1).sp) }.exceptionOrNull() is IllegalStateException)
    assertEquals(0.sp, ParagraphStyle(lineHeight = 0.sp).lineHeight)
  }

  @Test fun anInfiniteOrUnspecifiedCoordinateCrossesAsNull() {
    // Compared as structure and by numeric value: JS prints a whole Double as `0`, the JVM as `0.0`, and every decoder reads both.
    val wire = BrushCodec.toJson(Brush.linearGradient(listOf(red, blue))).jsonArray
    assertEquals("l", wire[0].jsonPrimitive.content)
    assertEquals(listOf(4291176488L, 4279592384L), wire[1].jsonArray.map { it.jsonPrimitive.long })
    assertEquals(JsonNull, wire[2])
    assertEquals(listOf(0f, 0f), wire[3].jsonArray.map { it.jsonPrimitive.float })
    assertEquals(listOf<JsonElement>(JsonNull, JsonNull), wire[4].jsonArray.toList())
    assertEquals(0, wire[5].jsonPrimitive.int)
    // A whole-number float is read back by the decoder in either spelling.
    val spelled = listOf("[0.0,0.0]", "[0,0]").map { BrushCodec.parts(Json.parseToJsonElement("""["l",[4291176488,4279592384],null,$it,[null,null],0]""")).points }
    assertEquals(listOf(listOf(0f, 0f, null, null), listOf(0f, 0f, null, null)), spelled)
    assertEquals("""["f"]""", DrawStyleCodec.toJson(Fill).toString())
  }
}
