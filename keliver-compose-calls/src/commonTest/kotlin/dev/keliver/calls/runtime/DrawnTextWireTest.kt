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
package dev.keliver.calls.runtime

import dev.keliver.compose.material3.Typography
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.Shadow
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.TextStyleCodec
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.font.FontStyle
import dev.keliver.compose.ui.text.font.FontSynthesis
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.style.BaselineShift
import dev.keliver.compose.ui.text.style.Hyphens
import dev.keliver.compose.ui.text.style.LineBreak
import dev.keliver.compose.ui.text.style.LineHeightStyle
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextDecoration
import dev.keliver.compose.ui.text.style.TextDirection
import dev.keliver.compose.ui.text.style.TextGeometricTransform
import dev.keliver.compose.ui.text.style.TextIndent
import dev.keliver.compose.ui.text.style.TextMotion
import dev.keliver.compose.ui.unit.sp
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/**
 * The wire text of a drawn text's style, on every target a guest has (JS above all). `name`, `theme`, `up`, `known`, `alignment`, `trim` and
 * `mode` stand beside the arguments of calls Keliver 0.5.0 knows; an installed host reads them by these names, so they never change.
 */
@OptIn(KeliverGeneratedApi::class)
class DrawnTextWireTest {
  private fun wire(style: TextStyle) = textStyleWire(style).toString()

  @Test fun aStyleWithoutAFontIsAsIn050() {
    assertEquals(
      """{"call":534,"args":{"fontSize":"11sp","letterSpacing":"2sp","lineHeight":"30sp"}}""",
      wire(TextStyle(fontSize = 11.sp, letterSpacing = 2.sp, lineHeight = 30.sp)),
    )
  }

  @Test fun fonts() {
    assertEquals("""{"call":534,"args":{"fontFamily":{"call":553,"args":{"name":"Brand"}}}}""", wire(TextStyle(fontFamily = FontFamily.named("Brand"))))
    assertEquals("""{"call":534,"args":{"fontFamily":{"call":553}}}""", wire(TextStyle(fontFamily = FontFamily.Default)))
    assertEquals("""{"call":534,"args":{"fontFamily":{"call":556}}}""", wire(TextStyle(fontFamily = FontFamily.Serif)))
  }

  @Test fun aLineHeightStyle() {
    assertEquals(
      """{"call":534,"args":{"lineHeightStyle":{"call":671,"args":{"alignment":0.5,"trim":0,"mode":0}}}}""",
      wire(TextStyle(lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))),
    )
    assertEquals("""{"call":534,"args":{"lineHeightStyle":{"call":671}}}""", wire(TextStyle(lineHeightStyle = LineHeightStyle.Default)))
  }

  @Test fun aThemeStyle() {
    assertEquals(
      """{"call":534,"args":{"fontSize":"13sp","theme":"typography.labelSmall"}}""",
      wire(TextStyle.reference("typography.labelSmall").copy(fontSize = 13.sp)),
    )
  }

  @Test fun theLocalTextStyle() {
    assertEquals("""{"call":534,"args":{"theme":"LocalTextStyle"}}""", wire(TextStyle.reference("LocalTextStyle")))
    assertEquals("""{"call":534,"args":{"fontSize":"13sp","theme":"LocalTextStyle"}}""", wire(TextStyle.reference("LocalTextStyle").copy(fontSize = 13.sp)))
  }

  /** How many places further out than the drawing it was read: 0 is not written, -1 is a place that is not around the drawing. */
  @Test fun aLocalTextStyleReadFurtherOut() {
    fun read(up: Int) = TextStyleCodec.fromJson(Json.parseToJsonElement("""{"ref":"LocalTextStyle","up":$up,"set":{"fontSize":"13sp"}}"""))
    assertEquals("""{"call":534,"args":{"fontSize":"13sp","theme":"LocalTextStyle"}}""", wire(read(0)))
    assertEquals("""{"call":534,"args":{"fontSize":"13sp","theme":"LocalTextStyle","up":2}}""", wire(read(2)))
    assertEquals("""{"call":534,"args":{"fontSize":"13sp","theme":"LocalTextStyle","up":-1}}""", wire(read(-1)))
  }

  /** Material's own `labelSmall`, whose numbers the guest has a copy of: they are for 0.5.0, and `known` tells a newer host so. */
  @Test fun whatTheGuestOnlyKnowsIsNamed() {
    val label = Typography().labelSmall
    assertEquals(
      """{"call":534,"args":{"fontSize":"11sp","fontWeight":{"call":568,"args":{"weight":500}},"letterSpacing":"0.5sp","lineHeight":"16sp",""" +
        """"theme":"baselineTypography.labelSmall","known":["fontSize","fontWeight","letterSpacing","lineHeight"]}}""",
      wire(label),
    )
    val set = Json.parseToJsonElement(wire(label.copy(fontSize = 11.sp, lineHeight = 30.sp))).jsonObject.getValue("args").jsonObject
    assertEquals("""["fontWeight","letterSpacing"]""", set.getValue("known").toString(), "the screen may set the number the guest knows")
  }

  @Test fun aFieldTheScreenSetsIsNeverNamedAsKnown() {
    val color = TextStyle(
      Color.Red, 11.sp, FontWeight.Bold, FontStyle.Italic, FontSynthesis.None, FontFamily.Serif, "tnum", 1.sp, BaselineShift.Superscript,
      TextGeometricTransform(2f), null, Color.Blue, TextDecoration.Underline, Shadow(), Stroke(2f), TextAlign.Center, TextDirection.Rtl, 20.sp,
      TextIndent(4.sp), null, LineHeightStyle.Default, LineBreak.Heading, Hyphens.Auto, TextMotion.Animated,
    )
    val brush = color.copy(brush = Brush.horizontalGradient(listOf(Color.Red, Color.Blue)), alpha = 0.5f)
    for ((style, fields) in listOf(color to 22, brush to 23)) {
      val args = Json.parseToJsonElement(wire(TextStyle.reference("typography.labelSmall").merge(style))).jsonObject.getValue("args").jsonObject
      assertEquals(fields + 1, args.size, "every field but localeList and platformStyle, and the name: ${args.keys}")
      assertEquals(null, args["known"])
    }
  }

  @Test fun aFieldThatNeedsNoNameBesideIt() {
    assertEquals("""{"call":534,"args":{"fontFeatureSettings":"tnum"}}""", wire(TextStyle(fontFeatureSettings = "tnum")))
    assertEquals(true, "textIndent" in wire(TextStyle(textIndent = TextIndent(4.sp))))
  }
}
