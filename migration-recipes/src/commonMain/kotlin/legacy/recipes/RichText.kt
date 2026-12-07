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
@file:OptIn(ExperimentalKeliverAppComponentsApi::class)

package legacy.recipes

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
import dev.keliver.compose.annotations.KeliverAppComponent

/**
 * Legacy `RichText` (MS4-31's recipe): styled runs in one text, ported from `ComposeUiRichText`. The legacy `spans`
 * was a list of `TextSpan` values, a type an app component cannot take, so the runs cross as ONE String:
 * runs separated by `;`, each `text|flags`, flags separated by `,`: `b` bold, `i` italic, `u` underline,
 * `s=N` size in sp, `c=ARGB` colour (a signed Int), `g=ARGB:ARGB:..` gradient fill. The text of a run must not
 * contain `;` or `|` (the migration tool refuses to encode one that does). Example:
 * `"Save |b;20%|b,c=-65536;  today"`. [fontSize], [bold] and [colorArgb] are the defaults a run does not set.
 */
@KeliverAppComponent
@Composable
fun RichText(
  spans: String,
  modifier: Modifier = Modifier,
  fontSize: Int = 14,
  bold: Boolean = false,
  align: Int = 0,
  lineHeightSp: Int = 0,
  maxLines: Int = 0,
  colorArgb: Int = 0,
) {
  val annotated = buildAnnotatedString {
    for (run in spans.split(';')) {
      if (run.isEmpty()) continue
      val parts = run.split('|', limit = 2)
      val flags = parts.getOrElse(1) { "" }.split(',').filter { it.isNotEmpty() }
      fun value(key: String) = flags.firstOrNull { it.startsWith("$key=") }?.substringAfter('=')
      val size = (value("s")?.toIntOrNull() ?: fontSize).sp
      val weight = if ("b" in flags || bold) FontWeight.Bold else FontWeight.Normal
      val style = if ("i" in flags) FontStyle.Italic else FontStyle.Normal
      val decoration = if ("u" in flags) TextDecoration.Underline else null
      val gradient = value("g")?.split(':')?.mapNotNull { it.toIntOrNull() }.orEmpty()
      val spanStyle = if (gradient.size >= 2) {
        SpanStyle(brush = buildGradient(gradient, emptyList(), 2), fontSize = size, fontWeight = weight, fontStyle = style, textDecoration = decoration)
      } else {
        val color = value("c")?.toIntOrNull()?.let(::Color) ?: if (colorArgb != 0) Color(colorArgb) else Color.Unspecified
        SpanStyle(color = color, fontSize = size, fontWeight = weight, fontStyle = style, textDecoration = decoration)
      }
      withStyle(spanStyle) { append(parts[0]) }
    }
  }
  Text(
    text = annotated,
    fontSize = fontSize.sp,
    textAlign = when (align) {
      1 -> TextAlign.Center
      2 -> TextAlign.End
      3 -> TextAlign.Justify
      else -> TextAlign.Start
    },
    lineHeight = if (lineHeightSp > 0) lineHeightSp.sp else TextUnit.Unspecified,
    maxLines = if (maxLines > 0) maxLines else Int.MAX_VALUE,
    overflow = if (maxLines > 0) TextOverflow.Ellipsis else TextOverflow.Clip,
    modifier = modifier,
  )
}
