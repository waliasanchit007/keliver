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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.core.composeui.samples.guest.RICH_TEXT_FIELD_VARIANTS
import dev.keliver.compose.core.composeui.samples.guest.RichTextFieldsPanel as GuestRichTextFieldsPanel
import dev.keliver.compose.core.composeui.samples.native.RichTextFieldsPanel as NativeRichTextFieldsPanel
import dev.keliver.compose.ui.graphics.Brush as GuestBrush
import dev.keliver.compose.ui.graphics.Color as GuestColor
import dev.keliver.compose.ui.graphics.Shadow as GuestShadow
import dev.keliver.compose.ui.graphics.StrokeCap as GuestStrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin as GuestStrokeJoin
import dev.keliver.compose.ui.graphics.TileMode as GuestTileMode
import dev.keliver.compose.ui.graphics.drawscope.Stroke as GuestStroke
import dev.keliver.compose.ui.text.AnnotatedString as GuestAnnotatedString
import dev.keliver.compose.ui.text.ParagraphStyle as GuestParagraphStyle
import dev.keliver.compose.ui.text.ParagraphStyleCodec
import dev.keliver.compose.ui.text.PlatformParagraphStyle as GuestPlatformParagraphStyle
import dev.keliver.compose.ui.text.PlatformSpanStyle as GuestPlatformSpanStyle
import dev.keliver.compose.ui.text.PlatformTextStyle as GuestPlatformTextStyle
import dev.keliver.compose.ui.text.SpanStyle as GuestSpanStyle
import dev.keliver.compose.ui.text.SpanStyleCodec
import dev.keliver.compose.ui.text.TextStyle as GuestTextStyle
import dev.keliver.compose.ui.text.TextStyleCodec
import dev.keliver.compose.ui.text.buildAnnotatedString as guestBuildAnnotatedString
import dev.keliver.compose.ui.text.font.FontSynthesis as GuestFontSynthesis
import dev.keliver.compose.ui.text.intl.LocaleList as GuestLocaleList
import dev.keliver.compose.ui.text.style.BaselineShift as GuestBaselineShift
import dev.keliver.compose.ui.text.style.Hyphens as GuestHyphens
import dev.keliver.compose.ui.text.style.LineBreak as GuestLineBreak
import dev.keliver.compose.ui.text.style.LineHeightStyle as GuestLineHeightStyle
import dev.keliver.compose.ui.text.style.TextAlign as GuestTextAlign
import dev.keliver.compose.ui.text.style.TextDirection as GuestTextDirection
import dev.keliver.compose.ui.text.style.TextGeometricTransform as GuestTextGeometricTransform
import dev.keliver.compose.ui.text.style.TextIndent as GuestTextIndent
import dev.keliver.compose.ui.text.style.TextMotion as GuestTextMotion
import dev.keliver.compose.ui.text.withStyle as guestWithStyle
import dev.keliver.compose.ui.unit.sp as guestSp
import dev.keliver.compose.wire.AnnotatedStringWire
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/**
 * MS4-49b (docs/COMPOSE_GENERATOR_DESIGN.md §38): the `SpanStyle` and `ParagraphStyle` fields past the first slice. Each
 * field is drawn by native Compose and by the guest (same source, 0 pixels differing); the host's reading of every field
 * equals the Compose value (`==`, so a field no pixel shows is checked too); `merge` and `plus` run in the guest with
 * Compose's result; the wire is golden; a key this host does not know is reported once and the rest draws.
 */
@OptIn(ExperimentalTestApi::class, RedwoodCodegenApi::class)
class RichTextFieldsTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.pump(host: GuestOnHost) {
    repeat(6) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun render(guest: Boolean, variant: Int): androidx.compose.ui.graphics.ImageBitmap {
    lateinit var image: androidx.compose.ui.graphics.ImageBitmap
    runComposeUiTest {
      val host = if (guest) guestOnHost { GuestRichTextFieldsPanel(variant) }.also { hosts += it } else null
      setContent {
        MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
          Box(Modifier.size(360.dp, 140.dp).testTag("slot")) {
            if (host != null) host.root.Render(null) else NativeRichTextFieldsPanel(variant)
          }
        }
      }
      if (host != null) pump(host) else waitForIdle()
      image = onNodeWithTag("slot").captureToImage()
    }
    return image
  }

  /** Every variant of the panel: one field each (and `merge`/`plus`) drawn alone, native against the guest. */
  @Test fun everyFieldDrawsTheSamePixelsAsNativeCompose() {
    val differing = mutableListOf<String>()
    for (variant in 0 until RICH_TEXT_FIELD_VARIANTS) {
      val native = render(guest = false, variant = variant)
      val guest = render(guest = true, variant = variant)
      saveImage("ms4-49b/fields-$variant-native.png", native)
      saveImage("ms4-49b/fields-$variant-guest.png", guest)
      assertEquals(native.width to native.height, guest.width to guest.height, "sizes of variant $variant")
      val n = differingPixels(native, guest, "ms4-49b/fields-$variant-diff.png")
      if (n != 0) differing += "variant $variant: $n"
    }
    assertEquals(emptyList(), differing, "pixels that differ between native Compose and the guest")
  }

  /**
   * The pixel comparison above is not empty for the paragraph fields drawn over the long text (11: `textIndent`, 12:
   * `lineHeight`/`lineHeightStyle`, 18: `merge`/`plus`): native Compose draws each differently from the SAME text with no
   * paragraph style. (The other variants draw text of their own, so a pair of variants says nothing about a field; every
   * field is checked by `==` against Compose's own value in `theHostReadsEvery…FieldAsComposeHasIt`, whether or not a pixel
   * shows it. A reviewer's suggestion of 13 against 14, `LineBreak.Heading` against `Paragraph`, does not work: they lay this
   * text out alike on the JVM.)
   */
  @Test fun theParagraphFieldsOverTheLongTextShowAgainstTheSameTextWithNone() {
    lateinit var plain: androidx.compose.ui.graphics.ImageBitmap
    runComposeUiTest {
      setContent {
        MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4))) {
          Box(Modifier.size(360.dp, 140.dp).testTag("slot")) {
            androidx.compose.material3.Text(
              "The quick brown fox jumps over the lazy dog while the sleepy cat watches from the warm window sill.",
              modifier = Modifier.fillMaxWidth().padding(8.dp),
            )
          }
        }
      }
      waitForIdle()
      plain = onNodeWithTag("slot").captureToImage()
    }
    for (variant in listOf(11, 12, 18)) {
      assertNotEquals(0, differingPixels(plain, render(guest = false, variant = variant), "ms4-49b/plain-vs-$variant.png"), "variant $variant draws like no paragraph style")
    }
  }

  private fun decode(string: GuestAnnotatedString, reports: MutableList<String>? = null): AnnotatedString {
    val wire = string.toWire(mutableListOf())
    return decode(wire, reports)
  }

  private fun decode(wire: AnnotatedStringWire, reports: MutableList<String>? = null): AnnotatedString {
    var shown: AnnotatedString? = null
    val before = GeneratedMismatches.sink
    if (reports != null) {
      GeneratedMismatches.sink = { reports += it }
      GeneratedMismatches.reset()
    }
    try {
      runComposeUiTest {
        setContent { shown = rememberHostAnnotatedString(wire) { } }
        waitForIdle()
      }
    } finally {
      GeneratedMismatches.sink = before
    }
    return shown!!
  }

  private fun hostSpan(style: GuestSpanStyle): SpanStyle = decode(guestBuildAnnotatedString { guestWithStyle(style) { append("x") } }).spanStyles.single().item

  private fun hostParagraph(style: GuestParagraphStyle): ParagraphStyle = decode(guestBuildAnnotatedString { guestWithStyle(style) { append("x") } }).paragraphStyles.single().item

  private fun red() = GuestColor(0xFFC62828)

  /** The host's `SpanStyle` is Compose's own for each new field, including the ones no pixel shows. */
  @Test fun theHostReadsEverySpanFieldAsComposeHasIt() {
    assertEquals(SpanStyle(fontSynthesis = FontSynthesis.Weight), hostSpan(GuestSpanStyle(fontSynthesis = GuestFontSynthesis.Weight)))
    assertEquals(SpanStyle(fontSynthesis = FontSynthesis.None), hostSpan(GuestSpanStyle(fontSynthesis = GuestFontSynthesis.None)))
    assertEquals(SpanStyle(fontFeatureSettings = "smcp"), hostSpan(GuestSpanStyle(fontFeatureSettings = "smcp")))
    assertEquals(SpanStyle(baselineShift = BaselineShift.Subscript), hostSpan(GuestSpanStyle(baselineShift = GuestBaselineShift.Subscript)))
    assertEquals(SpanStyle(baselineShift = BaselineShift(0.25f)), hostSpan(GuestSpanStyle(baselineShift = GuestBaselineShift(0.25f))))
    assertEquals(
      SpanStyle(textGeometricTransform = TextGeometricTransform(1.5f, -0.25f)),
      hostSpan(GuestSpanStyle(textGeometricTransform = GuestTextGeometricTransform(1.5f, -0.25f))),
    )
    assertEquals(SpanStyle(localeList = LocaleList("ja-JP, en")), hostSpan(GuestSpanStyle(localeList = GuestLocaleList("ja-JP, en"))))
    assertEquals(
      SpanStyle(shadow = Shadow(Color(0xFFC62828), Offset(2f, 3f), 4f)),
      hostSpan(GuestSpanStyle(shadow = GuestShadow(red(), Offset(2f, 3f), 4f))),
    )
    assertEquals(
      SpanStyle(drawStyle = Stroke(3f, 2f, StrokeCap.Square, StrokeJoin.Bevel)),
      hostSpan(GuestSpanStyle(drawStyle = GuestStroke(3f, 2f, GuestStrokeCap.Square, GuestStrokeJoin.Bevel))),
    )
    assertEquals(SpanStyle(drawStyle = androidx.compose.ui.graphics.drawscope.Fill), hostSpan(GuestSpanStyle(drawStyle = dev.keliver.compose.ui.graphics.drawscope.Fill)))
    // A brush (each factory, with and without stops and an alpha) is Compose's brush of the same description.
    val blue = Color(0xFF1565C0)
    val rd = Color(0xFFC62828)
    val gBlue = GuestColor(0xFF1565C0)
    assertEquals(
      SpanStyle(brush = Brush.linearGradient(listOf(rd, blue), Offset(1f, 2f), Offset(30f, 40f), TileMode.Repeated), alpha = 0.5f),
      hostSpan(GuestSpanStyle(GuestBrush.linearGradient(listOf(red(), gBlue), Offset(1f, 2f), Offset(30f, 40f), GuestTileMode.Repeated), 0.5f)),
    )
    assertEquals(
      SpanStyle(brush = Brush.horizontalGradient(0f to rd, 1f to blue, startX = 2f, endX = 90f)),
      hostSpan(GuestSpanStyle(GuestBrush.horizontalGradient(0f to red(), 1f to gBlue, startX = 2f, endX = 90f))),
    )
    assertEquals(SpanStyle(brush = Brush.verticalGradient(listOf(rd, blue))), hostSpan(GuestSpanStyle(GuestBrush.verticalGradient(listOf(red(), gBlue)))))
    assertEquals(
      SpanStyle(brush = Brush.radialGradient(listOf(rd, blue), Offset(5f, 6f), 70f, TileMode.Mirror)),
      hostSpan(GuestSpanStyle(GuestBrush.radialGradient(listOf(red(), gBlue), Offset(5f, 6f), 70f, GuestTileMode.Mirror))),
    )
    assertEquals(SpanStyle(brush = Brush.radialGradient(0f to rd, 1f to blue)), hostSpan(GuestSpanStyle(GuestBrush.radialGradient(0f to red(), 1f to gBlue))))
    assertEquals(SpanStyle(brush = Brush.sweepGradient(listOf(rd, blue), Offset(7f, 8f))), hostSpan(GuestSpanStyle(GuestBrush.sweepGradient(listOf(red(), gBlue), Offset(7f, 8f)))))
    // A solid brush is a colour, as in Compose.
    assertEquals(SpanStyle(color = rd), hostSpan(GuestSpanStyle(dev.keliver.compose.ui.graphics.SolidColor(red()))))
  }

  @Test fun theHostReadsEveryParagraphFieldAsComposeHasIt() {
    assertEquals(ParagraphStyle(textDirection = TextDirection.Rtl), hostParagraph(GuestParagraphStyle(textDirection = GuestTextDirection.Rtl)))
    assertEquals(ParagraphStyle(textDirection = TextDirection.ContentOrLtr), hostParagraph(GuestParagraphStyle(textDirection = GuestTextDirection.ContentOrLtr)))
    assertEquals(ParagraphStyle(textIndent = TextIndent(10.sp, 4.sp)), hostParagraph(GuestParagraphStyle(textIndent = GuestTextIndent(10.guestSp, 4.guestSp))))
    assertEquals(
      ParagraphStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Top, LineHeightStyle.Trim.FirstLineTop, LineHeightStyle.Mode.Minimum)),
      hostParagraph(GuestParagraphStyle(lineHeightStyle = GuestLineHeightStyle(GuestLineHeightStyle.Alignment.Top, GuestLineHeightStyle.Trim.FirstLineTop, GuestLineHeightStyle.Mode.Minimum))),
    )
    assertEquals(ParagraphStyle(lineHeightStyle = LineHeightStyle.Default), hostParagraph(GuestParagraphStyle(lineHeightStyle = GuestLineHeightStyle.Default)))
    for ((native, guest) in listOf(LineBreak.Simple to GuestLineBreak.Simple, LineBreak.Heading to GuestLineBreak.Heading, LineBreak.Paragraph to GuestLineBreak.Paragraph)) {
      assertEquals(ParagraphStyle(lineBreak = native), hostParagraph(GuestParagraphStyle(lineBreak = guest)))
    }
    assertEquals(ParagraphStyle(hyphens = Hyphens.Auto), hostParagraph(GuestParagraphStyle(hyphens = GuestHyphens.Auto)))
    assertEquals(ParagraphStyle(hyphens = Hyphens.None), hostParagraph(GuestParagraphStyle(hyphens = GuestHyphens.None)))
    assertEquals(ParagraphStyle(textMotion = TextMotion.Animated), hostParagraph(GuestParagraphStyle(textMotion = GuestTextMotion.Animated)))
    assertEquals(ParagraphStyle(textMotion = TextMotion.Static), hostParagraph(GuestParagraphStyle(textMotion = GuestTextMotion.Static)))
  }

  /** `merge` and `plus` are guest-side functions with Compose's semantics: what the host reads of the merged style is Compose's merge of what it reads of each. */
  @Test fun mergeAndPlusAreComposesResult() {
    val blue = GuestColor(0xFF1565C0)
    val gradient = GuestBrush.linearGradient(listOf(red(), blue))
    val gradient2 = GuestBrush.horizontalGradient(listOf(blue, red()))
    val spans = listOf(
      GuestSpanStyle(color = red(), fontSize = 20.guestSp, shadow = GuestShadow(red(), Offset(1f, 1f), 2f)),
      GuestSpanStyle(fontSize = 30.guestSp, fontSynthesis = GuestFontSynthesis.Style, baselineShift = GuestBaselineShift.Superscript),
      GuestSpanStyle(color = blue, textGeometricTransform = GuestTextGeometricTransform(2f, 0f), localeList = GuestLocaleList("fr")),
      GuestSpanStyle(gradient, 0.5f, fontFeatureSettings = "tnum"),
      GuestSpanStyle(gradient2),
      GuestSpanStyle(drawStyle = GuestStroke(1f), background = blue),
      GuestSpanStyle(),
    )
    var checked = 0
    for (a in spans) {
      for (b in spans) {
        assertEquals(hostSpan(a).merge(hostSpan(b)), hostSpan(a.merge(b)), "merge of $a and $b")
        assertEquals(hostSpan(a).plus(hostSpan(b)), hostSpan(a + b), "plus of $a and $b")
        checked += 2
      }
    }
    assertEquals(GuestSpanStyle(color = red()), GuestSpanStyle(color = red()).merge(null))
    val paragraphs = listOf(
      GuestParagraphStyle(textAlign = GuestTextAlign.End, textDirection = GuestTextDirection.Rtl, lineHeight = 30.guestSp),
      GuestParagraphStyle(textIndent = GuestTextIndent(4.guestSp, 2.guestSp), lineBreak = GuestLineBreak.Heading, hyphens = GuestHyphens.Auto),
      GuestParagraphStyle(lineHeightStyle = GuestLineHeightStyle.Default, textMotion = GuestTextMotion.Animated, textAlign = GuestTextAlign.Center),
      GuestParagraphStyle(),
    )
    for (a in paragraphs) {
      for (b in paragraphs) {
        assertEquals(hostParagraph(a).merge(hostParagraph(b)), hostParagraph(a.merge(b)), "merge of $a and $b")
        assertEquals(hostParagraph(a).plus(hostParagraph(b)), hostParagraph(a + b), "plus of $a and $b")
        checked += 2
      }
    }
    assertTrue(checked > 100, "merge cases: $checked")
  }

  /** The wire (frozen at 0.5.0): every new key set, in the order the codec writes them. */
  @Test fun theNewKeysAreGolden() {
    val span = GuestSpanStyle(
      color = red(),
      fontSynthesis = GuestFontSynthesis.All,
      fontFeatureSettings = "smcp",
      baselineShift = GuestBaselineShift.Superscript,
      textGeometricTransform = GuestTextGeometricTransform(1.5f, -0.25f),
      localeList = GuestLocaleList("ja-JP, en"),
      shadow = GuestShadow(red(), Offset(2f, 3f), 4f),
      platformStyle = GuestPlatformSpanStyle.Default,
      drawStyle = GuestStroke(2f, 3f, GuestStrokeCap.Round, GuestStrokeJoin.Bevel),
    )
    assertEquals(
      """{"color":4291176488,"fontSynthesis":1,"fontFeatureSettings":"smcp","baselineShift":0.5,"textGeometricTransform":{"scaleX":1.5,"skewX":-0.25},""" +
        """"localeList":["ja-JP","en"],"shadow":{"color":4291176488,"x":2.0,"y":3.0,"blur":4.0},"platformStyle":{},"drawStyle":["s",2.0,3.0,1,2]}""",
      SpanStyleCodec.toJson(span).toString(),
    )
    val brush = GuestSpanStyle(GuestBrush.radialGradient(0f to red(), 1f to GuestColor(0xFF1565C0), center = Offset(1f, 2f), tileMode = GuestTileMode.Decal), 0.5f, fontSize = 12.guestSp)
    assertEquals(
      """{"fontSize":"12sp","brush":["r",[4291176488,4279592384],[0.0,1.0],[1.0,2.0],null,3],"alpha":0.5}""",
      SpanStyleCodec.toJson(brush).toString(),
    )
    val paragraph = GuestParagraphStyle(
      textAlign = GuestTextAlign.Center,
      textDirection = GuestTextDirection.Rtl,
      lineHeight = 20.guestSp,
      textIndent = GuestTextIndent(8.guestSp, 4.guestSp),
      platformStyle = GuestPlatformParagraphStyle.Default,
      lineHeightStyle = GuestLineHeightStyle(GuestLineHeightStyle.Alignment.Top, GuestLineHeightStyle.Trim.Both, GuestLineHeightStyle.Mode.Tight),
      lineBreak = GuestLineBreak.Heading,
      hyphens = GuestHyphens.Auto,
      textMotion = GuestTextMotion.Animated,
    )
    val json = ParagraphStyleCodec.toJson(paragraph).toString()
    assertEquals(
      """{"textAlign":3,"lineHeight":"20sp","textDirection":2,"textIndent":{"firstLine":"8sp","restLine":"4sp"},"platformStyle":{},""" +
        """"lineHeightStyle":{"alignment":0.0,"trim":17,"mode":2},"lineBreak":2,"hyphens":2,"textMotion":2}""",
      json,
    )
    // And back: the codec round trip.
    assertEquals(span, SpanStyleCodec.fromJson(Json.parseToJsonElement(SpanStyleCodec.toJson(span).toString())))
    assertEquals(brush, SpanStyleCodec.fromJson(Json.parseToJsonElement(SpanStyleCodec.toJson(brush).toString())))
    assertEquals(paragraph, ParagraphStyleCodec.fromJson(Json.parseToJsonElement(json)))
  }

  /** A span that sets none of the new fields costs nothing on the wire for them (the first slice's bytes). */
  @Test fun aSpanThatSetsNoNewFieldIsTheFirstSlicesWire() {
    assertEquals("""{"color":4291176488,"background":4279592384}""", SpanStyleCodec.toJson(GuestSpanStyle(color = red(), background = GuestColor(0xFF1565C0))).toString())
    assertEquals("""{"textAlign":3}""", ParagraphStyleCodec.toJson(GuestParagraphStyle(textAlign = GuestTextAlign.Center)).toString())
    assertEquals("{}", SpanStyleCodec.toJson(GuestSpanStyle()).toString())
  }

  /** A key this host does not know (a newer guest's) is reported once, by name, and the known new keys beside it still draw. */
  @Test fun anUnknownKeyIsReportedOnceAndTheKnownNewKeysDraw() {
    val reports = mutableListOf<String>()
    val wire = AnnotatedStringWire(
      Json.parseToJsonElement(
        """["abc",[["s",0,3,{"shadow":{"color":4291176488,"x":2.0,"y":3.0,"blur":4.0},"hologram":1}],["s",0,3,{"hologram":2}],["p",0,3,{"hyphens":2,"quantumLeading":7}]]]""",
      ),
    )
    val shown = decode(wire, reports)
    assertEquals(Shadow(Color(0xFFC62828), Offset(2f, 3f), 4f), shown.spanStyles.first().item.shadow)
    assertEquals(Hyphens.Auto, shown.paragraphStyles.single().item.hyphens)
    assertEquals(2, reports.size, "reports: $reports")
    assertTrue(reports.any { "'hologram'" in it } && reports.any { "'quantumLeading'" in it }, "reports: $reports")
    assertEquals(reports.distinct(), reports, "each reported once")
  }

  private fun wireOf(json: String) = AnnotatedStringWire(Json.parseToJsonElement(json))

  /**
   * §38's frozen shape: what a newer guest puts INSIDE a known key (an extra key in an object value, an extra element in an
   * array value, an enumeration code this host does not map, a platform style that is not empty) is reported once, by what it
   * is, and the rest of the span still draws (the known fields are read as the host knows them).
   */
  @Test fun aNewerShapeInsideAKnownKeyIsReportedOnceAndTheRestOfTheSpanDraws() {
    val reports = mutableListOf<String>()
    val wire = wireOf(
      """["abc",[""" +
        """["s",0,3,{"shadow":{"color":4291176488,"x":2.0,"y":3.0,"blur":4.0,"spread":1},"fontSynthesis":9}],""" +
        // The same problems again in another span: reported once, not twice.
        """["s",0,3,{"shadow":{"color":4291176488,"x":2.0,"y":3.0,"blur":4.0,"spread":1},"fontSynthesis":9}],""" +
        """["s",0,3,{"brush":["l",[4291176488,4279592384],null,[0.0,0.0],[null,null],7,"pathEffect"],"textGeometricTransform":{"scaleX":1.5,"skewX":0.0,"skewY":2.0}}],""" +
        """["s",0,3,{"drawStyle":["s",2.0,3.0,5,6,"pathEffect"],"color":4291176488}],""" +
        """["s",0,3,{"platformStyle":{"emojiSupportMatch":1}}],""" +
        """["p",0,3,{"textDirection":9,"hyphens":7,"textMotion":4,"lineBreak":8,"textIndent":{"firstLine":"4sp","restLine":"2sp","third":"1sp"},""" +
        """"lineHeightStyle":{"alignment":0.5,"trim":17,"mode":9,"extra":1}}]]]""",
    )
    val shown = decode(wire, reports)
    fun has(part: String) = assertTrue(reports.count { part in it } == 1, "'$part' once in $reports")
    has("shadow has a field 'spread'")
    has("fontSynthesis has the code '9'")
    has("brush has 1 more element")
    has("brush.tileMode has the code '7'")
    has("textGeometricTransform has a field 'skewY'")
    has("drawStyle has 1 more element")
    has("drawStyle.cap has the code '5'")
    has("drawStyle.join has the code '6'")
    has("platformStyle is not empty")
    has("textDirection has the code '9'")
    has("hyphens has the code '7'")
    has("textMotion has the code '4'")
    has("lineBreak has the code '8'")
    has("textIndent has a field 'third'")
    has("lineHeightStyle has a field 'extra'")
    has("lineHeightStyle.mode has the code '9'")
    assertEquals(16, reports.size, "reports: $reports")
    assertEquals(reports.distinct(), reports, "each reported once")
    // The rest of every span still draws: the known parts are read as this host knows them.
    assertEquals(5, shown.spanStyles.size)
    assertEquals(Shadow(Color(0xFFC62828), Offset(2f, 3f), 4f), shown.spanStyles[0].item.shadow)
    assertEquals(TextGeometricTransform(1.5f, 0f), shown.spanStyles[2].item.textGeometricTransform)
    assertEquals(Brush.linearGradient(listOf(Color(0xFFC62828), Color(0xFF1565C0)), Offset(0f, 0f), Offset.Infinite, TileMode.Clamp), shown.spanStyles[2].item.brush)
    assertEquals(Color(0xFFC62828), shown.spanStyles[3].item.color)
    assertEquals(TextIndent(4.sp, 2.sp), shown.paragraphStyles.single().item.textIndent)
    assertEquals(LineHeightStyle.Alignment(0.5f), shown.paragraphStyles.single().item.lineHeightStyle!!.alignment)
  }

  /**
   * A value Compose (or Android's shader under it) THROWS on never reaches composition: the annotation is skipped ALONE and
   * reported, the host does not throw and the good span beside it draws. Only what throws is here: a gradient of fewer than
   * two colours, colours and stops of different number, a non-positive radial radius, an `Alignment` outside Compose's range,
   * a negative line height.
   */
  @Test fun aValueComposeRejectsSkipsItsSpanAloneAndTheHostDoesNotThrow() {
    val good = """["s",0,3,{"color":4291176488}]"""
    val c1 = "4291176488"
    val c2 = "4279592384"
    val bad = listOf(
      "gradient stops and colours differ" to """["s",0,3,{"brush":["l",[$c1,$c2],[0.0],[0.0,0.0],[null,null],0]}]""",
      "gradient with one colour and no stops" to """["s",0,3,{"brush":["l",[$c1],null,[0.0,0.0],[null,null],0]}]""",
      "gradient with no colours and stops" to """["s",0,3,{"brush":["r",[],[],null,null,0]}]""",
      "radial radius zero" to """["s",0,3,{"brush":["r",[$c1,$c2],null,null,0.0,0]}]""",
      "sweep with one stop" to """["s",0,3,{"brush":["w",[$c1],[0.5],null]}]""",
      "alignment above one" to """["p",0,3,{"lineHeightStyle":{"alignment":2.0,"trim":17,"mode":0}}]""",
      "alignment below minus one" to """["p",0,3,{"lineHeightStyle":{"alignment":-0.5,"trim":17,"mode":0}}]""",
      "negative line height" to """["p",0,3,{"lineHeight":"-5sp"}]""",
      "a link's style" to """["u",0,3,"https://example.com",{"style":{"brush":["l",[$c1],null,[0.0,0.0],[null,null],0]}},-1]""",
    )
    for ((what, annotation) in bad) {
      val reports = mutableListOf<String>()
      val shown = decode(wireOf("""["abc",[$good,$annotation]]"""), reports)
      assertEquals("abc", shown.text, what)
      assertEquals(listOf(SpanStyle(color = Color(0xFFC62828))), shown.spanStyles.map { it.item }, "$what: only the good span")
      assertTrue(shown.paragraphStyles.isEmpty() && shown.getLinkAnnotations(0, 3).isEmpty(), "$what: the bad annotation is skipped")
      assertEquals(1, reports.size, "$what: reports $reports")
      assertTrue("skipped" in reports.single(), "$what: ${reports.single()}")
    }
    // Compose's own values pass: a one-stop-per-colour gradient, a zero blur, a line height of zero, the -1 alignment.
    val reports = mutableListOf<String>()
    val shown = decode(
      wireOf(
        """["abc",[["s",0,3,{"brush":["l",[$c1,$c2],[0.0,1.0],[0.0,0.0],[null,null],0],"shadow":{"color":$c1,"x":0.0,"y":0.0,"blur":0.0}}],""" +
          """["p",0,3,{"lineHeight":"0sp","lineHeightStyle":{"alignment":-1.0,"trim":17,"mode":0}}]]]""",
      ),
      reports,
    )
    assertEquals(emptyList(), reports)
    assertEquals(1, shown.spanStyles.size)
    assertEquals(1, shown.paragraphStyles.size)
  }

  /**
   * What native Compose does NOT throw on passes through, so the host draws what native draws: a negative shadow blur, a
   * negative stroke width or miter (nothing is skipped, nothing reported). The host's value equals Compose's.
   */
  @Test fun whatComposeDoesNotThrowOnPassesThrough() {
    val reports = mutableListOf<String>()
    val shown = decode(
      wireOf(
        """["abc",[["s",0,3,{"shadow":{"color":4291176488,"x":1.0,"y":1.0,"blur":-1.0}}],["s",0,3,{"drawStyle":["s",-2.0,-4.0,0,0]}]]]""",
      ),
      reports,
    )
    assertEquals(emptyList(), reports)
    assertEquals(Shadow(Color(0xFFC62828), Offset(1f, 1f), -1f), shown.spanStyles[0].item.shadow)
    assertEquals(Stroke(-2f, -4f, StrokeCap.Butt, StrokeJoin.Miter), shown.spanStyles[1].item.drawStyle)
  }

  /** A guest fails where native code fails: `Alignment` has Compose's range check, so the guest never builds a value the host would reject. */
  @Test fun theGuestsAlignmentRefusesWhatComposeRefuses() {
    for (bad in listOf(1.5f, -0.5f, Float.NaN, 2f)) {
      val guest = runCatching { GuestLineHeightStyle.Alignment(bad) }.exceptionOrNull()
      val native = runCatching { LineHeightStyle.Alignment(bad) }.exceptionOrNull()
      assertTrue(native != null, "native $bad")
      assertEquals(native!!::class, guest?.let { it::class }, "the same exception type for $bad")
    }
    for (ok in listOf(-1f, 0f, 0.25f, 1f)) {
      GuestLineHeightStyle.Alignment(ok)
      LineHeightStyle.Alignment(ok)
    }
  }

  private fun hostText(style: GuestTextStyle, reports: MutableList<String>? = null): TextStyle {
    var shown: TextStyle? = null
    val before = GeneratedMismatches.sink
    if (reports != null) {
      GeneratedMismatches.sink = { reports += it }
      GeneratedMismatches.reset()
    }
    try {
      runComposeUiTest {
        setContent { MaterialTheme { shown = style.toCompose() } }
        waitForIdle()
      }
    } finally {
      GeneratedMismatches.sink = before
    }
    return shown!!
  }

  /** The hand `TextStyle` is complete: every field it has is Compose's own after the host reads it (`==`, whether or not a pixel shows it). */
  @Test fun theHostReadsEveryTextStyleFieldAsComposeHasIt() {
    val blue = Color(0xFF1565C0)
    val rd = Color(0xFFC62828)
    val gBlue = GuestColor(0xFF1565C0)
    assertEquals(TextStyle(fontSynthesis = FontSynthesis.Style), hostText(GuestTextStyle(fontSynthesis = GuestFontSynthesis.Style)))
    assertEquals(TextStyle(fontFeatureSettings = "smcp"), hostText(GuestTextStyle(fontFeatureSettings = "smcp")))
    assertEquals(TextStyle(baselineShift = BaselineShift.Superscript), hostText(GuestTextStyle(baselineShift = GuestBaselineShift.Superscript)))
    assertEquals(
      TextStyle(textGeometricTransform = TextGeometricTransform(1.5f, -0.25f)),
      hostText(GuestTextStyle(textGeometricTransform = GuestTextGeometricTransform(1.5f, -0.25f))),
    )
    assertEquals(TextStyle(localeList = LocaleList("ja-JP, en")), hostText(GuestTextStyle(localeList = GuestLocaleList("ja-JP, en"))))
    assertEquals(TextStyle(background = rd), hostText(GuestTextStyle(background = red())))
    assertEquals(TextStyle(shadow = Shadow(rd, Offset(2f, 3f), 4f)), hostText(GuestTextStyle(shadow = GuestShadow(red(), Offset(2f, 3f), 4f))))
    assertEquals(
      TextStyle(brush = Brush.linearGradient(listOf(rd, blue)), alpha = 0.5f),
      hostText(GuestTextStyle(GuestBrush.linearGradient(listOf(red(), gBlue)), 0.5f)),
    )
    assertEquals(
      TextStyle(drawStyle = Stroke(3f, 2f, StrokeCap.Square, StrokeJoin.Bevel)),
      hostText(GuestTextStyle(drawStyle = GuestStroke(3f, 2f, GuestStrokeCap.Square, GuestStrokeJoin.Bevel))),
    )
    assertEquals(TextStyle(textDirection = TextDirection.Rtl), hostText(GuestTextStyle(textDirection = GuestTextDirection.Rtl)))
    assertEquals(TextStyle(textIndent = TextIndent(10.sp, 4.sp)), hostText(GuestTextStyle(textIndent = GuestTextIndent(10.guestSp, 4.guestSp))))
    assertEquals(
      TextStyle(lineHeightStyle = LineHeightStyle.Default),
      hostText(GuestTextStyle(lineHeightStyle = GuestLineHeightStyle.Default)),
    )
    assertEquals(TextStyle(lineBreak = LineBreak.Heading), hostText(GuestTextStyle(lineBreak = GuestLineBreak.Heading)))
    assertEquals(TextStyle(hyphens = Hyphens.Auto), hostText(GuestTextStyle(hyphens = GuestHyphens.Auto)))
    assertEquals(TextStyle(textMotion = TextMotion.Animated), hostText(GuestTextStyle(textMotion = GuestTextMotion.Animated)))
    // The platform styles are Compose's Defaults, on the span part and on the paragraph part.
    val platform = hostText(GuestTextStyle(platformStyle = GuestPlatformTextStyle(GuestPlatformSpanStyle.Default, GuestPlatformParagraphStyle.Default)))
    assertEquals(androidx.compose.ui.text.PlatformSpanStyle.Default, platform.toSpanStyle().platformStyle)
    assertEquals(androidx.compose.ui.text.PlatformParagraphStyle.Default, platform.toParagraphStyle().platformStyle)
    // A reference keeps following the host's theme, with the fields set over it (copy and merge, in the guest).
    var themed: Pair<TextStyle, TextStyle>? = null
    runComposeUiTest {
      setContent {
        MaterialTheme {
          val guest = GuestTextStyle.reference("typography.titleLarge").copy(shadow = GuestShadow(red(), Offset(1f, 1f), 2f), textIndent = GuestTextIndent(6.guestSp, 2.guestSp))
          themed = guest.toCompose() to MaterialTheme.typography.titleLarge.merge(TextStyle(shadow = Shadow(rd, Offset(1f, 1f), 2f), textIndent = TextIndent(6.sp, 2.sp)))
        }
      }
      waitForIdle()
    }
    assertEquals(themed!!.second, themed!!.first)
  }

  /** `copy`, `merge`, `plus`, `toSpanStyle` and `toParagraphStyle` of the hand `TextStyle` give what Compose's give (read through the host). */
  @Test fun theTextStyleOperationsAreComposes() {
    val a = GuestTextStyle(color = red(), fontSize = 20.guestSp, shadow = GuestShadow(red(), Offset(1f, 1f), 2f), textAlign = GuestTextAlign.End, lineHeight = 30.guestSp)
    val b = GuestTextStyle(fontSize = 30.guestSp, baselineShift = GuestBaselineShift.Superscript, textDirection = GuestTextDirection.Rtl, hyphens = GuestHyphens.Auto)
    val c = GuestTextStyle(GuestBrush.linearGradient(listOf(red(), GuestColor(0xFF1565C0))), 0.5f, textIndent = GuestTextIndent(4.guestSp, 2.guestSp))
    for (x in listOf(a, b, c, GuestTextStyle())) {
      for (y in listOf(a, b, c, GuestTextStyle())) {
        assertEquals(hostText(x).merge(hostText(y)), hostText(x.merge(y)), "merge of $x and $y")
        assertEquals(hostText(x).plus(hostText(y)), hostText(x + y), "plus of $x and $y")
      }
      assertEquals(hostText(x).merge(hostSpan(a.toSpanStyle())), hostText(x.merge(a.toSpanStyle())), "merge span")
      assertEquals(hostText(x).merge(hostParagraph(b.toParagraphStyle())), hostText(x.merge(b.toParagraphStyle())), "merge paragraph")
      assertEquals(hostText(x).toSpanStyle(), hostSpan(x.toSpanStyle()), "toSpanStyle")
      assertEquals(hostText(x).toParagraphStyle(), hostParagraph(x.toParagraphStyle()), "toParagraphStyle")
    }
    // copy keeps the reference and the rest; a TextStyle's parts are the span and the paragraph styles.
    val themed = GuestTextStyle.reference("typography.bodyLarge").copy(fontSize = 11.guestSp)
    assertEquals("typography.bodyLarge", themed.copy(hyphens = GuestHyphens.None).reference)
    assertEquals("typography.bodyLarge", themed.merge(a).reference)
    assertEquals(GuestSpanStyle(color = red(), fontSize = 20.guestSp, shadow = GuestShadow(red(), Offset(1f, 1f), 2f)), a.toSpanStyle())
    assertEquals(GuestParagraphStyle(textAlign = GuestTextAlign.End, lineHeight = 30.guestSp), a.toParagraphStyle())
    assertEquals(a, a.copy())
    assertEquals(a.hashCode(), a.copy().hashCode())
  }

  /** The text style's wire: golden, every new key set; and a newer guest's shape inside it is reported once, the rest read. */
  @Test fun theTextStyleWireIsGoldenAndReportsWhatIsNew() {
    val style = GuestTextStyle.reference("typography.titleMedium").copy(
      color = red(),
      fontSize = 12.guestSp,
      fontSynthesis = GuestFontSynthesis.All,
      fontFeatureSettings = "smcp",
      baselineShift = GuestBaselineShift.Superscript,
      textGeometricTransform = GuestTextGeometricTransform(1.5f, -0.25f),
      localeList = GuestLocaleList("ja-JP, en"),
      background = GuestColor(0xFF1565C0),
      shadow = GuestShadow(red(), Offset(2f, 3f), 4f),
      drawStyle = GuestStroke(2f, 3f, GuestStrokeCap.Round, GuestStrokeJoin.Bevel),
      textAlign = GuestTextAlign.Center,
      textDirection = GuestTextDirection.Rtl,
      lineHeight = 20.guestSp,
      textIndent = GuestTextIndent(8.guestSp, 4.guestSp),
      platformStyle = GuestPlatformTextStyle(GuestPlatformSpanStyle.Default, GuestPlatformParagraphStyle.Default),
      lineHeightStyle = GuestLineHeightStyle(GuestLineHeightStyle.Alignment.Top, GuestLineHeightStyle.Trim.Both, GuestLineHeightStyle.Mode.Tight),
      lineBreak = GuestLineBreak.Heading,
      hyphens = GuestHyphens.Auto,
      textMotion = GuestTextMotion.Animated,
    )
    val json = TextStyleCodec.toJson(style).toString()
    assertEquals(
      """{"ref":"typography.titleMedium","set":{"color":4291176488,"fontSize":"12sp","textAlign":3,"lineHeight":"20sp","fontSynthesis":1,""" +
        """"fontFeatureSettings":"smcp","baselineShift":0.5,"textGeometricTransform":{"scaleX":1.5,"skewX":-0.25},"localeList":["ja-JP","en"],""" +
        """"background":4279592384,"shadow":{"color":4291176488,"x":2.0,"y":3.0,"blur":4.0},"drawStyle":["s",2.0,3.0,1,2],"textDirection":2,""" +
        """"textIndent":{"firstLine":"8sp","restLine":"4sp"},"platformStyle":{"spanStyle":{},"paragraphStyle":{}},""" +
        """"lineHeightStyle":{"alignment":0.0,"trim":17,"mode":2},"lineBreak":2,"hyphens":2,"textMotion":2}}""",
      json,
    )
    assertEquals(style, TextStyleCodec.fromJson(Json.parseToJsonElement(json)))
    assertTrue(TextStyleCodec.fromJson(Json.parseToJsonElement(json)).wireProblems.isEmpty())
    // A brush with an alpha is the span's wire.
    val brush = GuestTextStyle(GuestBrush.horizontalGradient(0f to red(), 1f to GuestColor(0xFF1565C0)), 0.5f, fontSize = 12.guestSp)
    assertEquals(
      """{"set":{"fontSize":"12sp","brush":["l",[4291176488,4279592384],[0.0,1.0],[0.0,0.0],[null,0.0],0],"alpha":0.5}}""",
      TextStyleCodec.toJson(brush).toString(),
    )
    assertEquals(brush, TextStyleCodec.fromJson(Json.parseToJsonElement(TextStyleCodec.toJson(brush).toString())))
    // A text style that sets none of the new fields is the first slice's wire.
    assertEquals("""{"ref":"LocalTextStyle","set":{"fontWeight":700}}""", TextStyleCodec.toJson(GuestTextStyle.reference("LocalTextStyle").copy(fontWeight = dev.keliver.compose.ui.text.font.FontWeight.Bold)).toString())
    // What a newer guest wrote: reported once each by the host, and the known fields still read.
    val newer = TextStyleCodec.fromJson(
      Json.parseToJsonElement(
        """{"set":{"fontSize":"12sp","hologram":1,"shadow":{"color":4291176488,"x":2.0,"y":3.0,"blur":4.0,"spread":1},"textMotion":4,"platformStyle":{"x":{}}}}""",
      ),
    )
    val reports = mutableListOf<String>()
    val shown = hostText(newer, reports)
    assertEquals(12.sp, shown.fontSize)
    assertEquals(Shadow(Color(0xFFC62828), Offset(2f, 3f), 4f), shown.shadow)
    assertEquals(4, reports.size, "reports: $reports")
    assertTrue(reports.any { "'hologram'" in it } && reports.any { "'spread'" in it } && reports.any { "'4'" in it } && reports.any { "'x'" in it }, "reports: $reports")
    assertEquals(reports.distinct(), reports)
  }

  /** A text style Compose would reject is not drawn from: its part is left out and reported, the host does not throw. */
  @Test fun aTextStyleValueComposeRejectsLeavesItsPartOutAndTheHostDoesNotThrow() {
    val reports = mutableListOf<String>()
    val oneColour = GuestTextStyle(GuestBrush.linearGradient(listOf(red())), fontSize = 13.guestSp, textAlign = GuestTextAlign.Center)
    val shown = hostText(oneColour, reports)
    assertEquals(TextStyle(textAlign = androidx.compose.ui.text.style.TextAlign.Center), shown)
    assertEquals(1, reports.size, "reports: $reports")
    assertTrue("fewer than two colours" in reports.single(), reports.single())
    // A negative line height throws in the guest, as in Compose (the same exception type); a wire that carries one does not
    // throw in the host: the line height is left out, reported, and the rest is read.
    val native = runCatching { androidx.compose.ui.text.ParagraphStyle(lineHeight = (-3).sp) }.exceptionOrNull()
    assertTrue(native != null, "native throws too")
    assertEquals(native!!::class, runCatching { GuestTextStyle(color = red(), lineHeight = (-3).guestSp) }.exceptionOrNull()?.let { it::class })
    assertEquals(native::class, runCatching { GuestParagraphStyle(lineHeight = (-3).guestSp) }.exceptionOrNull()?.let { it::class })
    val second = mutableListOf<String>()
    val fromWire = TextStyleCodec.fromJson(Json.parseToJsonElement("""{"set":{"color":4291176488,"lineHeight":"-3sp"}}"""))
    assertEquals(TextStyle(color = Color(0xFFC62828)), hostText(fromWire, second))
    assertTrue("lineHeight is negative" in second.single(), second.toString())
  }

  /** The host's platform styles are Compose's own `Default`s, so a guest's value equals native's. */
  @Test fun thePlatformStylesAreComposesDefaults() {
    assertEquals(SpanStyle(platformStyle = androidx.compose.ui.text.PlatformSpanStyle.Default), hostSpan(GuestSpanStyle(platformStyle = GuestPlatformSpanStyle.Default)))
    assertEquals(
      ParagraphStyle(platformStyle = androidx.compose.ui.text.PlatformParagraphStyle.Default),
      hostParagraph(GuestParagraphStyle(platformStyle = GuestPlatformParagraphStyle.Default)),
    )
  }
}
