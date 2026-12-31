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

import androidx.compose.ui.geometry.Size
import dev.keliver.calls.compose.ui.graphics.drawscope.RecordingDrawScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.calls.runtime.leaveOutFailedCommands
import dev.keliver.compose.KeliverExperimentalApi
import dev.keliver.compose.animation.core.AnimationMismatches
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
import kotlinx.serialization.json.jsonObject

/** What a drawn text does with a style field the recorded call does not carry: a release build draws the text without the field. */
class DrawnTextStyleTest {
  private val reports = mutableListOf<String>()
  private val savedSink = AnimationMismatches.sink

  @BeforeTest fun listen() {
    AnimationMismatches.sink = { reports += it }
    AnimationMismatches.reset()
  }

  @AfterTest fun restore() {
    AnimationMismatches.sink = savedSink
    AnimationMismatches.reset()
  }

  private fun scope(debug: Boolean) = RecordingDrawScope(CommandStack(Size(100f, 100f)).leaveOutFailedCommands(debug))

  private val looksOnly = mapOf(
    "fontFamily" to TextStyle(fontSize = 11.sp, fontFamily = FontFamily.named("Brand")),
    "fontSynthesis" to TextStyle(fontSize = 11.sp, fontSynthesis = FontSynthesis.None),
    "fontFeatureSettings" to TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"),
    "baselineShift" to TextStyle(fontSize = 11.sp, baselineShift = BaselineShift.Superscript),
    "textGeometricTransform" to TextStyle(fontSize = 11.sp, textGeometricTransform = TextGeometricTransform(scaleX = 2f)),
    "localeList" to TextStyle(fontSize = 11.sp, localeList = LocaleList("tr")),
    "shadow" to TextStyle(fontSize = 11.sp, shadow = Shadow()),
    "drawStyle" to TextStyle(fontSize = 11.sp, drawStyle = Stroke(1f)),
    "textIndent" to TextStyle(fontSize = 11.sp, textIndent = TextIndent(4.sp)),
    "lineHeightStyle" to TextStyle(fontSize = 11.sp, lineHeightStyle = LineHeightStyle.Default),
    "lineBreak" to TextStyle(fontSize = 11.sp, lineBreak = LineBreak.Heading),
    "hyphens" to TextStyle(fontSize = 11.sp, hyphens = Hyphens.Auto),
    "textMotion" to TextStyle(fontSize = 11.sp, textMotion = TextMotion.Animated),
  )

  @Test fun aReleaseBuildDrawsTheTextWithoutAFieldThatOnlyChangesTheLook() {
    val plain = scope(debug = false).also { it.drawText("Jul", style = TextStyle(fontSize = 11.sp)) }.recorded
    for ((field, style) in looksOnly) {
      reports.clear()
      AnimationMismatches.reset()
      val release = scope(debug = false)
      release.drawText("Jul", style = style)
      release.drawText("Aug", style = style)
      assertEquals(2, release.recorded.size, "$field: both texts are drawn")
      assertEquals(plain.single(), release.recorded.first(), "$field: the text is drawn as if the field was not set")
      assertEquals(1, reports.size, "$field is reported once: $reports")
      val report = reports.single()
      assertTrue("`DrawScope.drawText`" in report && field in report && "leave it out" in report, report)
      assertTrue("Jul" !in report && "Aug" !in report, "a report never has a text of the app: $report")
    }
  }

  @Test fun aDebugBuildThrowsAndNamesTheCallAndTheField() {
    for ((field, style) in looksOnly) {
      val e = assertFailsWith<IllegalArgumentException>(field) { scope(debug = true).drawText("Jul", style = style) }
      val message = e.message.orEmpty()
      assertTrue("`DrawScope.drawText`" in message && field in message && "Jul" !in message, message)
    }
    assertEquals(emptyList(), reports)
  }

  /** The order the words are read in is not a look: a text in the wrong direction can say something else. */
  @Test fun aTextWithADirectionIsLeftOutRatherThanDrawnInAnother() {
    val release = scope(debug = false)
    release.drawText("Jul", style = TextStyle(textDirection = TextDirection.Rtl))
    release.drawText("Aug")
    assertEquals(1, release.recorded.size)
    assertTrue("textDirection" in reports.single() && "left out" in reports.single(), reports.single())
  }

  @Test fun aPlatformStyleSaysNothingAndIsNotSent() {
    val debug = scope(debug = true)
    debug.drawText("Jul", style = TextStyle(platformStyle = PlatformTextStyle()))
    assertTrue("style" in debug.recorded.single().jsonObject.getValue("a").jsonObject)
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
