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

import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.style.LineHeightStyle
import dev.keliver.compose.ui.text.style.TextIndent
import dev.keliver.compose.ui.unit.sp
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The wire text of a drawn text's style, on every target a guest has (JS above all). `name`, `theme`, `up`, `alignment`, `trim` and `mode` stand
 * beside the arguments of calls Keliver 0.5.0 knows; an installed host reads them by these names, so they never change.
 */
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

  @Test fun aFieldThatNeedsNoNameBesideIt() {
    assertEquals("""{"call":534,"args":{"fontFeatureSettings":"tnum"}}""", wire(TextStyle(fontFeatureSettings = "tnum")))
    assertEquals(true, "textIndent" in wire(TextStyle(textIndent = TextIndent(4.sp))))
  }
}
