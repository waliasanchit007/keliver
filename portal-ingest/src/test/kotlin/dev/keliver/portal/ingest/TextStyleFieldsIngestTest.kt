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
package dev.keliver.portal.ingest

import dev.keliver.compose.ui.text.TextStyleCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.jetbrains.kotlin.psi.KtExpression

/**
 * MS4-49b's follow-up: the portal ingest reads every `TextStyle(…)` argument (it read the first nine, and the rest was RawCode),
 * and `ComposeValues.spell` writes every field the style's codec carries (`else -> error(k)` was a crash whose message was the
 * bare key). Each field reads to the wire the guest's codec writes, spells back as the same Kotlin, and reads back as the same wire.
 */
class TextStyleFieldsIngestTest {
  private fun expr(text: String): KtExpression = PsiEnv.factory.createExpression(text)

  private fun read(text: String): String =
    (ComposeValues.read(expr(text), ComposeValues.TEXT_STYLE) as? ComposeValues.Read.Ok)?.json
      ?: error("`$text` is not read: ${ComposeValues.read(expr(text), ComposeValues.TEXT_STYLE)}")

  private fun roundTrip(text: String, spelled: String = text): String {
    val json = read(text)
    assertEquals(spelled, ComposeValues.spell(ComposeValues.TEXT_STYLE, json).text, "spelling of $text")
    assertEquals(json, read(spelled), "reading the spelling of $text")
    return json
  }

  private fun set(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject.getValue("set").jsonObject

  @Test fun theSimpleFieldsReadAndSpellBack() {
    assertEquals("\"liga\"", set(roundTrip("TextStyle(fontFeatureSettings = \"liga\")")).getValue("fontFeatureSettings").toString())
    roundTrip("TextStyle(background = Color(0xFF112233))")
    assertEquals("3", set(roundTrip("TextStyle(fontSynthesis = FontSynthesis.Style)")).getValue("fontSynthesis").toString())
    assertEquals("2", set(roundTrip("TextStyle(textDirection = TextDirection.Rtl)")).getValue("textDirection").toString())
    assertEquals("2", set(roundTrip("TextStyle(hyphens = Hyphens.Auto)")).getValue("hyphens").toString())
    assertEquals("2", set(roundTrip("TextStyle(textMotion = TextMotion.Animated)")).getValue("textMotion").toString())
    assertEquals("3", set(roundTrip("TextStyle(lineBreak = LineBreak.Paragraph)")).getValue("lineBreak").toString())
  }

  @Test fun theRecordFieldsReadAndSpellBack() {
    roundTrip("TextStyle(baselineShift = BaselineShift.Superscript)")
    roundTrip("TextStyle(baselineShift = BaselineShift(0.25f))")
    roundTrip("TextStyle(textGeometricTransform = TextGeometricTransform(scaleX = 1.5f, skewX = -0.25f))")
    roundTrip("TextStyle(localeList = LocaleList(\"en-US, fr\"))")
    roundTrip("TextStyle(shadow = Shadow(color = Color(0xFF000000), offset = Offset(2f, 3f), blurRadius = 4f))")
    // A named colour is spelled as the hex literal the wire holds.
    roundTrip(
      "TextStyle(shadow = Shadow(color = Color.Red, offset = Offset.Zero, blurRadius = 0f))",
      "TextStyle(shadow = Shadow(color = Color(0xFFFF0000), offset = Offset.Zero, blurRadius = 0f))",
    )
    roundTrip("TextStyle(textIndent = TextIndent(firstLine = 8.sp, restLine = 4.sp))")
    roundTrip("TextStyle(lineHeightStyle = LineHeightStyle.Default)")
    roundTrip(
      "TextStyle(lineHeightStyle = LineHeightStyle(alignment = LineHeightStyle.Alignment.Center, trim = LineHeightStyle.Trim.None, mode = LineHeightStyle.Mode.Minimum))",
    )
    roundTrip("TextStyle(platformStyle = PlatformTextStyle(spanStyle = PlatformSpanStyle.Default, paragraphStyle = PlatformParagraphStyle.Default))")
    roundTrip("TextStyle(drawStyle = Fill)")
    roundTrip("TextStyle(drawStyle = Stroke(width = 2f, miter = 4f, cap = StrokeCap.Round, join = StrokeJoin.Bevel))")
  }

  @Test fun aBrushAndItsAlphaReadTogether() {
    // As in Compose (and the guest's own decode of the same wire), a `SolidColor` brush with an alpha IS the colour with that alpha.
    val json = read("TextStyle(brush = SolidColor(Color(0xFF3366CC)), alpha = 0.5f)")
    assertEquals(read("TextStyle(color = Color(0x803366CC))"), json)
    // An alpha without a brush is not Compose's constructor.
    assertTrue(ComposeValues.read(expr("TextStyle(alpha = 0.5f)"), ComposeValues.TEXT_STYLE) is ComposeValues.Read.No)
    // A gradient brush is not mirrored by the ingest yet: refused, not misread.
    assertTrue(ComposeValues.read(expr("TextStyle(brush = Brush.verticalGradient(listOf(Color.Red, Color.Blue)))"), ComposeValues.TEXT_STYLE) is ComposeValues.Read.No)
  }

  @Test fun aStyleWithManyFieldsAndACopyKeepTheirReference() {
    val text = "LocalTextStyle.current.copy(fontSize = 14.sp, hyphens = Hyphens.Auto, lineBreak = LineBreak.Simple, background = Color.Red)"
    val json = read(text)
    assertEquals(json, read(ComposeValues.spell(ComposeValues.TEXT_STYLE, json).text))
    assertTrue("\"ref\":\"LocalTextStyle\"" in json, json)
  }

  @Test fun aValueTheWireRejectsOrTheCallDoesNotMatchIsRefused() {
    for (bad in listOf(
      "TextStyle(textDirection = TextDirection.Unspecified)",
      "TextStyle(hyphens = Hyphens.Soft)",
      "TextStyle(lineHeightStyle = LineHeightStyle(alignment = LineHeightStyle.Alignment(2f), trim = LineHeightStyle.Trim.None))",
      "TextStyle(shadow = Shadow(blurRadius = blur))",
      "TextStyle(fontFeatureSettings = \"a\${b}\")",
      "TextStyle(platformStyle = PlatformTextStyle(spanStyle = other))",
      "TextStyle(localeList = LocaleList(Locale.current))",
      "TextStyle(hyphens = Hyphens.Auto, hyphens = Hyphens.None)",
    )) {
      assertTrue(ComposeValues.read(expr(bad), ComposeValues.TEXT_STYLE) is ComposeValues.Read.No, bad)
    }
  }

  @Test fun everyKeyTheCodecKnowsIsSpelled() {
    // One style with a colour and one with a brush between them set every field the codec has: `spell` must name every key (it
    // threw `error(key)` for all past the ninth), and what it writes reads back as the same wire.
    val withColor = read(
      "TextStyle(color = Color.Red, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif, " +
        "letterSpacing = 1.sp, textDecoration = TextDecoration.Underline, textAlign = TextAlign.Center, lineHeight = 20.sp, " +
        "fontSynthesis = FontSynthesis.Weight, fontFeatureSettings = \"tnum\", baselineShift = BaselineShift.Superscript, " +
        "textGeometricTransform = TextGeometricTransform(scaleX = 1.5f, skewX = 0f), localeList = LocaleList(\"en\"), " +
        "background = Color.Blue, shadow = Shadow(color = Color.Black, offset = Offset(1f, 1f), blurRadius = 2f), drawStyle = Fill, " +
        "textDirection = TextDirection.Ltr, textIndent = TextIndent(firstLine = 4.sp, restLine = 2.sp), " +
        "platformStyle = PlatformTextStyle(spanStyle = PlatformSpanStyle.Default), " +
        "lineHeightStyle = LineHeightStyle(alignment = LineHeightStyle.Alignment.Center, trim = LineHeightStyle.Trim.None, mode = LineHeightStyle.Mode.Minimum), " +
        "lineBreak = LineBreak.Simple, hyphens = Hyphens.None, textMotion = TextMotion.Static)",
    )
    // `brush` and `alpha` are the two the style's codec writes only for a brush that is not a plain colour (a gradient), which the
    // ingest does not read: a `SolidColor` is the colour (see aBrushAndItsAlphaReadTogether).
    assertEquals(TextStyleCodec.KEYS - setOf("brush", "alpha"), set(withColor).keys, "the fixture sets every other field the codec has")
    val spelled = ComposeValues.spell(ComposeValues.TEXT_STYLE, withColor).text
    assertEquals(withColor, read(spelled), spelled)
  }

  @Test fun aKeyThatIsNoFieldOfTheCodecIsDroppedNotACrash() {
    // The style's decode drops a key it does not know (and reports it); spelling it no longer throws the bare key.
    val spelled = ComposeValues.spell(ComposeValues.TEXT_STYLE, """{"set":{"fontWeight":700,"fontVariationSettings":"x"}}""")
    assertEquals("TextStyle(fontWeight = FontWeight.Bold)", spelled.text)
  }
}
