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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.Shadow
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.TileMode
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.text.ParagraphStyle
import dev.keliver.compose.ui.text.SpanStyle
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.font.FontStyle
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
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/**
 * MS4-49b: one variant of the span and paragraph fields past the first slice, each drawn alone (RichTextFieldsTest draws
 * every variant 0 until [RICH_TEXT_FIELD_VARIANTS] on native Compose and as a guest and compares them).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun RichTextFieldsPanel(variant: Int) {
  val wide = Modifier.fillMaxWidth().padding(8.dp)
  val long = "The quick brown fox jumps over the lazy dog while the sleepy cat watches from the warm window sill."
  when (variant) {
    0 -> Text(
      buildAnnotatedString {
        withStyle(SpanStyle(fontStyle = FontStyle.Italic, fontWeight = FontWeight.Bold, fontSynthesis = FontSynthesis.None)) { append("no synthesis") }
      },
      modifier = wide,
    )
    1 -> Text(buildAnnotatedString { withStyle(SpanStyle(fontFeatureSettings = "tnum, smcp", fontSize = 24.sp)) { append("Small caps 1111 8888") } }, modifier = wide)
    2 -> Text(
      buildAnnotatedString {
        append("x")
        withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 14.sp)) { append("2") }
        append(" + H")
        withStyle(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 14.sp)) { append("2") }
        append("O ")
        withStyle(SpanStyle(baselineShift = BaselineShift(0.3f))) { append("raised") }
      },
      modifier = wide,
    )
    3 -> Text(
      buildAnnotatedString {
        append("plain ")
        withStyle(SpanStyle(textGeometricTransform = TextGeometricTransform(scaleX = 1.6f, skewX = -0.4f), fontSize = 24.sp)) { append("stretched") }
      },
      modifier = wide,
    )
    4 -> Text(buildAnnotatedString { withStyle(SpanStyle(localeList = LocaleList("ja-JP, en"), fontSize = 24.sp)) { append("直 骨 返 令") } }, modifier = wide)
    5 -> Text(
      buildAnnotatedString {
        withStyle(SpanStyle(fontSize = 32.sp, color = Color(0xFF1B5E20), shadow = Shadow(Color(0xFFC62828), Offset(4f, 4f), 6f))) { append("Shadow") }
      },
      modifier = wide,
    )
    6 -> Text(
      buildAnnotatedString {
        withStyle(SpanStyle(brush = Brush.linearGradient(listOf(Color(0xFFC62828), Color(0xFF1565C0))), fontSize = 40.sp, fontWeight = FontWeight.Bold)) { append("Gradient") }
      },
      modifier = wide,
    )
    7 -> Text(
      buildAnnotatedString {
        withStyle(
          SpanStyle(
            brush = Brush.horizontalGradient(0f to Color(0xFFC62828), 0.5f to Color(0xFF2E7D32), 1f to Color(0xFF1565C0), startX = 0f, endX = 300f),
            alpha = 0.5f,
            fontSize = 40.sp,
            fontWeight = FontWeight.Bold,
          ),
        ) { append("Stops, alpha") }
      },
      modifier = wide,
    )
    8 -> Text(
      buildAnnotatedString {
        withStyle(
          SpanStyle(
            brush = Brush.radialGradient(listOf(Color(0xFFFFB300), Color(0xFF6A1B9A)), center = Offset(80f, 30f), radius = 60f, tileMode = TileMode.Mirror),
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold,
          ),
        ) { append("Radial ") }
        withStyle(
          SpanStyle(
            brush = Brush.sweepGradient(listOf(Color(0xFF00897B), Color(0xFFD81B60), Color(0xFF00897B)), center = Offset(260f, 30f)),
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold,
          ),
        ) { append("Sweep") }
      },
      modifier = wide,
    )
    9 -> Text(
      buildAnnotatedString {
        withStyle(
          SpanStyle(
            drawStyle = Stroke(width = 2f, miter = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round),
            fontSize = 44.sp,
            color = Color(0xFF1565C0),
            fontWeight = FontWeight.Bold,
          ),
        ) { append("Outline") }
      },
      modifier = wide,
    )
    10 -> Text(
      buildAnnotatedString {
        withStyle(ParagraphStyle(textDirection = TextDirection.Rtl, textAlign = TextAlign.Start)) { append("Hello, direction") }
      },
      modifier = wide,
    )
    11 -> Text(buildAnnotatedString { withStyle(ParagraphStyle(textIndent = TextIndent(firstLine = 28.sp, restLine = 12.sp))) { append(long) } }, modifier = wide)
    12 -> Text(
      buildAnnotatedString {
        withStyle(
          ParagraphStyle(lineHeight = 44.sp, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Bottom, LineHeightStyle.Trim.None, LineHeightStyle.Mode.Fixed)),
        ) { append(long) }
      },
      modifier = wide,
    )
    13 -> Text(buildAnnotatedString { withStyle(ParagraphStyle(lineBreak = LineBreak.Heading)) { append(long) } }, modifier = Modifier.width(220.dp).padding(8.dp))
    14 -> Text(buildAnnotatedString { withStyle(ParagraphStyle(lineBreak = LineBreak.Paragraph)) { append(long) } }, modifier = Modifier.width(220.dp).padding(8.dp))
    15 -> Text(
      buildAnnotatedString {
        withStyle(ParagraphStyle(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph)) { append("Internationalization and uncharacteristically long words") }
      },
      modifier = Modifier.width(110.dp).padding(8.dp),
    )
    16 -> Text(buildAnnotatedString { withStyle(ParagraphStyle(textMotion = TextMotion.Animated)) { append("Animated motion") } }, modifier = wide)
    // merge and plus run in the guest, with Compose's semantics.
    17 -> Text(
      buildAnnotatedString {
        withStyle(SpanStyle(color = Color(0xFFC62828), fontSize = 20.sp) + SpanStyle(fontWeight = FontWeight.Bold)) { append("plus ") }
        withStyle(SpanStyle(fontSize = 20.sp).merge(SpanStyle(color = Color(0xFF1565C0)))) { append("merge") }
      },
      modifier = wide,
    )
    18 -> Text(
      buildAnnotatedString {
        withStyle(ParagraphStyle(textAlign = TextAlign.Center).merge(ParagraphStyle(lineHeight = 36.sp)) + ParagraphStyle(textIndent = TextIndent(16.sp, 0.sp))) { append(long) }
      },
      modifier = wide,
    )
    // A gradient span merged with a colour keeps its gradient; a gradient merged over a colour replaces it.
    19 -> Text(
      buildAnnotatedString {
        val g = Brush.linearGradient(listOf(Color(0xFF00897B), Color(0xFFD81B60)))
        withStyle(SpanStyle(brush = g, fontSize = 36.sp, fontWeight = FontWeight.Bold) + SpanStyle(color = Color(0xFF000000))) { append("Kept ") }
        withStyle(SpanStyle(color = Color(0xFF000000), fontSize = 36.sp, fontWeight = FontWeight.Bold).merge(SpanStyle(brush = g, alpha = 0.6f))) { append("Won") }
      },
      modifier = wide,
    )
    // The hand TextStyle's fields: the same fields through `Text(style = TextStyle(…))`.
    20 -> Text(
      "Gradient style",
      style = TextStyle(brush = Brush.linearGradient(listOf(Color(0xFFC62828), Color(0xFF1565C0))), fontSize = 40.sp, fontWeight = FontWeight.Bold),
      modifier = wide,
    )
    21 -> Text("Shadow style", style = TextStyle(fontSize = 32.sp, color = Color(0xFF1B5E20), shadow = Shadow(Color(0xFFC62828), Offset(4f, 4f), 6f)), modifier = wide)
    22 -> Text("x2 raised", style = TextStyle(baselineShift = BaselineShift.Superscript, fontSize = 28.sp), modifier = wide)
    23 -> Text("stretched", style = TextStyle(textGeometricTransform = TextGeometricTransform(scaleX = 1.6f, skewX = -0.4f), fontSize = 24.sp), modifier = wide)
    24 -> Text(
      "Outline",
      style = TextStyle(drawStyle = Stroke(width = 2f, miter = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round), fontSize = 44.sp, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold),
      modifier = wide,
    )
    25 -> Text(
      long,
      style = TextStyle(
        fontSize = 14.sp,
        lineHeight = 30.sp,
        textIndent = TextIndent(firstLine = 28.sp, restLine = 12.sp),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Bottom, LineHeightStyle.Trim.None, LineHeightStyle.Mode.Fixed),
      ),
      modifier = wide,
    )
    26 -> Text("Hello, direction", style = TextStyle(textDirection = TextDirection.Rtl, textAlign = TextAlign.Start, background = Color(0xFFFFF59D)), modifier = wide)
    27 -> Text(
      long,
      style = TextStyle(
        hyphens = Hyphens.Auto,
        lineBreak = LineBreak.Paragraph,
        fontSynthesis = FontSynthesis.None,
        localeList = LocaleList("en"),
        fontFeatureSettings = "tnum",
        textMotion = TextMotion.Static,
      ),
      modifier = Modifier.width(220.dp).padding(8.dp),
    )
    28 -> Text(
      "Merged and copied",
      style = TextStyle(fontSize = 30.sp, color = Color(0xFFC62828)).merge(SpanStyle(fontWeight = FontWeight.Bold)).merge(ParagraphStyle(textAlign = TextAlign.Center)).copy(background = Color(0xFFFFF59D)),
      modifier = wide,
    )
  }
}

/** The number of variants of [RichTextFieldsPanel]. */
const val RICH_TEXT_FIELD_VARIANTS: Int = 29
