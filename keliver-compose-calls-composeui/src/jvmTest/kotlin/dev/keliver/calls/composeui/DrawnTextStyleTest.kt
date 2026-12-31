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
@file:OptIn(InternalCallApi::class, KeliverExperimentalApi::class)

package dev.keliver.calls.composeui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush as HostBrush
import androidx.compose.ui.graphics.Color as HostColor
import androidx.compose.ui.graphics.Shadow as HostShadow
import androidx.compose.ui.graphics.drawscope.Stroke as HostStroke
import androidx.compose.ui.text.TextStyle as HostTextStyle
import androidx.compose.ui.text.font.FontFamily as HostFontFamily
import androidx.compose.ui.text.font.FontSynthesis as HostFontSynthesis
import androidx.compose.ui.text.font.FontWeight as HostFontWeight
import androidx.compose.ui.text.style.BaselineShift as HostBaselineShift
import androidx.compose.ui.text.style.Hyphens as HostHyphens
import androidx.compose.ui.text.style.LineBreak as HostLineBreak
import androidx.compose.ui.text.style.LineHeightStyle as HostLineHeightStyle
import androidx.compose.ui.text.style.TextDirection as HostTextDirection
import androidx.compose.ui.text.style.TextGeometricTransform as HostTextGeometricTransform
import androidx.compose.ui.text.style.TextIndent as HostTextIndent
import androidx.compose.ui.text.style.TextMotion as HostTextMotion
import androidx.compose.ui.unit.sp as hostSp
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.calls.runtime.leaveOutFailedCommands
import dev.keliver.calls.runtime.reportTextsReadInPart
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.material3.Typography
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.Shadow
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.text.PlatformTextStyle
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.drawText
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.font.FontSynthesis
import dev.keliver.compose.ui.text.intl.LocaleList
import dev.keliver.compose.ui.text.style.BaselineShift
import dev.keliver.compose.ui.text.style.Hyphens
import dev.keliver.compose.ui.text.style.LineBreak
import dev.keliver.compose.ui.text.style.LineHeightStyle
import dev.keliver.compose.ui.text.style.TextDirection
import dev.keliver.compose.ui.text.style.TextGeometricTransform
import dev.keliver.compose.ui.text.style.TextIndent
import dev.keliver.compose.ui.text.style.TextMotion
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.sp
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject

/** The style of a drawn text: what crosses is what Compose would have, and what cannot cross is named while the text is still drawn. */
class DrawnTextStyleTest {
  private val reports = mutableListOf<String>()
  private val savedSink = AnimationMismatches.sink
  private val savedFonts = ReplayTextResources.fontFamily

  @BeforeTest fun listen() {
    AnimationMismatches.sink = { reports += it }
    AnimationMismatches.reset()
  }

  @AfterTest fun restore() {
    AnimationMismatches.sink = savedSink
    AnimationMismatches.reset()
    ReplayTextResources.fontFamily = savedFonts
  }

  private fun scope(debug: Boolean) = RecordingDrawScope(CommandStack(Size(100f, 100f)).leaveOutFailedCommands(debug))

  /** The style's record as a debug build sends it, through JSON text. */
  private fun sent(style: TextStyle): JsonElement {
    val recorded = scope(debug = true).also { it.drawText("Jul", style = style) }.recorded
    return Json.parseToJsonElement(recorded.toString()).jsonArray.single().jsonObject.getValue("a").jsonObject.getValue("style")
  }

  private fun onHost(style: TextStyle): Any = GeneratedReplay.replay(sent(style))

  private val notCarried = mapOf(
    "localeList" to TextStyle(fontSize = 11.sp, localeList = LocaleList("tr")),
  )

  @Test fun everyFieldOfAStyleIsComposesOnTheHost() {
    val pairs = mapOf(
      TextStyle(fontSynthesis = FontSynthesis.None) to HostTextStyle(fontSynthesis = HostFontSynthesis.None),
      TextStyle(fontSynthesis = FontSynthesis.Weight) to HostTextStyle(fontSynthesis = HostFontSynthesis.Weight),
      TextStyle(fontSynthesis = FontSynthesis.Style) to HostTextStyle(fontSynthesis = HostFontSynthesis.Style),
      TextStyle(fontSynthesis = FontSynthesis.All) to HostTextStyle(fontSynthesis = HostFontSynthesis.All),
      TextStyle(fontFeatureSettings = "tnum") to HostTextStyle(fontFeatureSettings = "tnum"),
      TextStyle(baselineShift = BaselineShift.Superscript) to HostTextStyle(baselineShift = HostBaselineShift.Superscript),
      TextStyle(textGeometricTransform = TextGeometricTransform(2f, 0.5f)) to HostTextStyle(textGeometricTransform = HostTextGeometricTransform(2f, 0.5f)),
      TextStyle(shadow = Shadow(Color.Red, Offset(1f, 2f), 3f)) to HostTextStyle(shadow = HostShadow(HostColor.Red, Offset(1f, 2f), 3f)),
      TextStyle(drawStyle = Stroke(2f)) to HostTextStyle(drawStyle = HostStroke(2f)),
      TextStyle(textIndent = TextIndent(4.sp, 2.sp)) to HostTextStyle(textIndent = HostTextIndent(4.hostSp, 2.hostSp)),
      TextStyle(lineBreak = LineBreak.Simple) to HostTextStyle(lineBreak = HostLineBreak.Simple),
      TextStyle(lineBreak = LineBreak.Heading) to HostTextStyle(lineBreak = HostLineBreak.Heading),
      TextStyle(lineBreak = LineBreak.Paragraph) to HostTextStyle(lineBreak = HostLineBreak.Paragraph),
      TextStyle(hyphens = Hyphens.Auto) to HostTextStyle(hyphens = HostHyphens.Auto),
      TextStyle(hyphens = Hyphens.None) to HostTextStyle(hyphens = HostHyphens.None),
      TextStyle(textMotion = TextMotion.Animated) to HostTextStyle(textMotion = HostTextMotion.Animated),
      TextStyle(textMotion = TextMotion.Static) to HostTextStyle(textMotion = HostTextMotion.Static),
      TextStyle(textDirection = TextDirection.Ltr) to HostTextStyle(textDirection = HostTextDirection.Ltr),
      TextStyle(textDirection = TextDirection.Rtl) to HostTextStyle(textDirection = HostTextDirection.Rtl),
      TextStyle(textDirection = TextDirection.Content) to HostTextStyle(textDirection = HostTextDirection.Content),
      TextStyle(textDirection = TextDirection.ContentOrLtr) to HostTextStyle(textDirection = HostTextDirection.ContentOrLtr),
      TextStyle(textDirection = TextDirection.ContentOrRtl) to HostTextStyle(textDirection = HostTextDirection.ContentOrRtl),
    )
    for ((guest, host) in pairs) assertEquals(host, onHost(guest))
    assertEquals(emptyList(), reports)
  }

  @Test fun aFontFamilyIsTheOneTheHostRegistered() {
    ReplayTextResources.fontFamily = { if (it == "Brand") HostFontFamily.Monospace else null }
    val pairs = mapOf(
      FontFamily.Default to HostFontFamily.Default,
      FontFamily.SansSerif to HostFontFamily.SansSerif,
      FontFamily.Serif to HostFontFamily.Serif,
      FontFamily.Monospace to HostFontFamily.Monospace,
      FontFamily.Cursive to HostFontFamily.Cursive,
      FontFamily.named("Brand") to HostFontFamily.Monospace,
      FontFamily.named("Nobody") to HostFontFamily.Default,
    )
    for ((guest, host) in pairs) assertEquals(HostTextStyle(fontFamily = host), onHost(TextStyle(fontFamily = guest)), "$guest")
  }

  @Test fun aLineHeightStyleCrossesWithItsThreeParts() {
    assertEquals(HostTextStyle(lineHeightStyle = HostLineHeightStyle.Default), onHost(TextStyle(lineHeightStyle = LineHeightStyle.Default)))
    val trims = mapOf(
      LineHeightStyle.Trim.None to HostLineHeightStyle.Trim.None,
      LineHeightStyle.Trim.FirstLineTop to HostLineHeightStyle.Trim.FirstLineTop,
      LineHeightStyle.Trim.LastLineBottom to HostLineHeightStyle.Trim.LastLineBottom,
      LineHeightStyle.Trim.Both to HostLineHeightStyle.Trim.Both,
    )
    val modes = mapOf(
      LineHeightStyle.Mode.Fixed to HostLineHeightStyle.Mode.Fixed,
      LineHeightStyle.Mode.Minimum to HostLineHeightStyle.Mode.Minimum,
      LineHeightStyle.Mode.Tight to HostLineHeightStyle.Mode.Tight,
    )
    for ((trim, hostTrim) in trims) {
      for ((mode, hostMode) in modes) {
        val host = HostLineHeightStyle(HostLineHeightStyle.Alignment.Center, hostTrim, hostMode)
        assertEquals(HostTextStyle(lineHeightStyle = host), onHost(TextStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, trim, mode))))
      }
    }
  }

  /** Compose throws on this ratio; a bundle's mistake must not reach it. */
  @Test fun aLineHeightStyleThatComposeRefusesIsTheDefault() {
    val bad = Json.parseToJsonElement(sent(TextStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))).toString().replace("\"alignment\":0.5", "\"alignment\":7"))
    assertTrue("\"alignment\":7" in bad.toString(), "$bad")
    assertEquals(HostTextStyle(lineHeightStyle = HostLineHeightStyle.Default), GeneratedReplay.replay(bad))
  }

  /** `MaterialTheme.typography.labelSmall.copy(…)`: what the guest did not set is the host theme's, its font above all. */
  @Test fun aThemeStyleTakesTheHostsFont() {
    val theme = HostTextStyle(fontFamily = HostFontFamily.Serif, fontWeight = HostFontWeight.Light, fontSize = 9.hostSp)
    val styles = hostStyles("typography.labelSmall" to theme)
    val label = TextStyle.reference("typography.labelSmall")
    assertEquals(theme.copy(fontSize = 13.hostSp), ReplayTextResources.provide(styles) { onHost(label.copy(fontSize = 13.sp)) })
    assertEquals(HostTextStyle(fontSize = 13.hostSp), ReplayTextResources.provide(hostStyles()) { onHost(label.copy(fontSize = 13.sp)) })
    assertEquals(HostTextStyle(fontSize = 13.hostSp), onHost(label.copy(fontSize = 13.sp)))
    // A brush is another call than a colour.
    val brushed = HostTextStyle(brush = HostBrush.horizontalGradient(listOf(HostColor.Red, HostColor.Blue)))
    val brush = Brush.horizontalGradient(listOf(Color.Red, Color.Blue))
    assertEquals(theme.merge(brushed), ReplayTextResources.provide(styles) { onHost(label.merge(TextStyle(brush = brush))) })
    assertEquals(emptyList(), reports)
  }

  /** The guest knows nothing of this style: size, weight, line height and font are all the host's, unless the screen sets one. */
  @Test fun theLocalTextStyleIsTheHosts() {
    val local = HostTextStyle(fontFamily = HostFontFamily.Serif, fontWeight = HostFontWeight.Light, fontSize = 16.hostSp, lineHeight = 24.hostSp)
    val styles = hostStyles("LocalTextStyle" to local)
    assertEquals(local, ReplayTextResources.provide(styles) { onHost(TextStyle.reference("LocalTextStyle")) })
    assertEquals(local.copy(fontSize = 11.hostSp), ReplayTextResources.provide(styles) { onHost(TextStyle.reference("LocalTextStyle").copy(fontSize = 11.sp)) })
    assertEquals(emptyList(), reports)
  }

  /** What the guest only knows of a style (`Typography().labelSmall`: 11 sp, 500, 16 sp, 0.5 sp) gives way to the host's own. */
  @Test fun aNumberTheGuestOnlyKnowsIsTheHosts() {
    val theme = HostTextStyle(fontFamily = HostFontFamily.Serif, fontWeight = HostFontWeight.Light, fontSize = 9.hostSp, lineHeight = 10.hostSp)
    val styles = hostStyles("baselineTypography.labelSmall" to theme)
    val label = Typography().labelSmall
    assertEquals(theme, ReplayTextResources.provide(styles) { onHost(label) })
    assertEquals(theme.copy(fontSize = 11.hostSp), ReplayTextResources.provide(styles) { onHost(label.copy(fontSize = 11.sp)) }, "what the screen sets wins")
    // A host without the style has nothing better than the guest's numbers.
    val guests = HostTextStyle(fontSize = 11.hostSp, fontWeight = HostFontWeight.Medium, letterSpacing = 0.5.hostSp, lineHeight = 16.hostSp)
    assertEquals(guests, ReplayTextResources.provide(hostStyles()) { onHost(label) })
    assertEquals(guests, onHost(label))
  }

  /** `known` is a bundle's text: any name, any shape. The call with a brush cannot be made without one. */
  @Test fun aKnownBrushAndAStrangeListAreRead() {
    val theme = HostTextStyle(brush = HostBrush.horizontalGradient(listOf(HostColor.Green, HostColor.Blue)), fontSize = 9.hostSp)
    val brushed = TextStyle.reference("typography.labelSmall").merge(TextStyle(brush = Brush.horizontalGradient(listOf(Color.Red, Color.Blue)), fontSize = 12.sp))
    fun drawn(known: String) = ReplayTextResources.provide(hostStyles("typography.labelSmall" to theme)) {
      GeneratedReplay.replay(Json.parseToJsonElement(sent(brushed).toString().replace("\"theme\":", "\"known\":$known,\"theme\":")))
    }
    assertEquals(theme.copy(fontSize = 12.hostSp), drawn("""["brush"]"""))
    assertEquals(theme, drawn("""["brush","fontSize","aNewerField",7,null,{}]"""))
    val all = drawn("[]")
    assertEquals(HostBrush.horizontalGradient(listOf(HostColor.Red, HostColor.Blue)), (all as HostTextStyle).brush)
    for (strange in listOf("7", "null", "{}", "\"brush\"")) assertEquals(all, drawn(strange), strange)
  }

  private fun hostStyles(vararg styles: Pair<String, HostTextStyle>) = object : ReplayTextStyles {
    override fun textStyle(reference: String, up: Int): HostTextStyle? = styles.toMap()[reference]
  }

  /** What the review of this change asked: a stand-in is never silent. */
  @Test fun anUnknownPartOfALineHeightStyleIsReportedOnce() {
    val said = mutableListOf<String>()
    val sink = ScopeReplayMismatches.sink
    ScopeReplayMismatches.reset()
    ScopeReplayMismatches.sink = { said += it }
    try {
      val good = sent(TextStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None, LineHeightStyle.Mode.Tight))).toString()
      val newer = good.replace("\"trim\":0", "\"trim\":99").replace("\"mode\":2", "\"mode\":99")
      assertTrue("\"trim\":99,\"mode\":99" in newer, newer)
      repeat(2) {
        val host = HostLineHeightStyle(HostLineHeightStyle.Alignment.Center, HostLineHeightStyle.Trim.Both, HostLineHeightStyle.Mode.Fixed)
        assertEquals(HostTextStyle(lineHeightStyle = host), GeneratedReplay.replay(Json.parseToJsonElement(newer)))
      }
      assertEquals(2, said.size, "$said")
      assertTrue(said.any { "trim" in it } && said.any { "mode" in it }, "$said")
      GeneratedReplay.replay(Json.parseToJsonElement(good))
      assertEquals(2, said.size, "a known one says nothing: $said")
    } finally {
      ScopeReplayMismatches.sink = sink
      ScopeReplayMismatches.reset()
    }
  }

  /** `keliver.drawnText@1` is asked for this message and nothing else: the record is the same. */
  @Test fun aDebugBuildSaysOnceWhatA050HostDrawsOtherwise() {
    val styles = mapOf(
      "Brand" to TextStyle(fontFamily = FontFamily.named("Brand")),
      "typography.labelSmall" to TextStyle.reference("typography.labelSmall"),
      "`LocalTextStyle.current`" to TextStyle.reference("LocalTextStyle"),
      "LineHeightStyle" to TextStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)),
    )
    for ((name, style) in styles) {
      reports.clear()
      val quiet = sent(style)
      assertEquals(emptyList(), reports, "a host that reads it")
      repeat(2) { assertEquals(quiet, reportTextsReadInPart { sent(style) }) }
      assertEquals(1, reports.size, "$name: $reports")
      assertTrue("`DrawScope.drawText`" in reports.single() && name in reports.single() && "keliver.drawnText@1" in reports.single(), reports.single())
      assertTrue("Jul" !in reports.single(), "a report never has a text of the app")
    }
    reports.clear()
    reportTextsReadInPart { sent(TextStyle(fontSize = 9.sp, fontFamily = FontFamily.Serif, lineHeightStyle = LineHeightStyle.Default)) }
    assertEquals(emptyList(), reports, "0.5.0 draws these as Compose does")
  }

  @Test fun aReleaseBuildDrawsTheTextWithoutAFieldThatCannotCross() {
    val plain = scope(debug = false).also { it.drawText("Jul", style = TextStyle(fontSize = 11.sp)) }.recorded
    for ((field, style) in notCarried) {
      reports.clear()
      AnimationMismatches.reset()
      val release = scope(debug = false)
      release.drawText("Jul", style = style)
      release.drawText("Aug", style = style)
      assertEquals(2, release.recorded.size, "$field: both texts are drawn")
      assertEquals(plain.single(), release.recorded.first(), "$field: the text is drawn as if the field was not set")
      assertEquals(1, reports.size, "$field is reported once: $reports")
      val report = reports.single()
      assertTrue("`DrawScope.drawText`" in report && field in report, report)
      assertTrue("Jul" !in report && "Aug" !in report, "a report never has a text of the app: $report")
    }
  }

  @Test fun aDebugBuildThrowsAndNamesTheCallAndTheField() {
    for ((field, style) in notCarried) {
      val e = assertFailsWith<IllegalArgumentException>(field) { scope(debug = true).drawText("Jul", style = style) }
      val message = e.message.orEmpty()
      assertTrue("`DrawScope.drawText`" in message && field in message && "Jul" !in message, message)
    }
    assertEquals(emptyList(), reports)
  }

  @Test fun aPlatformStyleSaysNothingAndIsNotSent() {
    assertEquals(HostTextStyle(), onHost(TextStyle(platformStyle = PlatformTextStyle())))
    assertEquals(emptyList(), reports)
  }

  /** The message of an exception that is not a refusal of ours may hold a text of the app: only its class is reported. */
  @Test fun anotherExceptionIsReportedByItsClassAndItsCall() {
    val release = scope(debug = false)
    release.drawText(buildAnnotatedString { withStyle(SpanStyle(fontSize = 9.sp)) { append("Jul") } })
    assertEquals(0, release.recorded.size)
    assertTrue("IllegalArgumentException" in reports.single() && "`DrawScope.drawText`" in reports.single(), reports.single())
  }
}
