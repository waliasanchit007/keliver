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

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
import dev.keliver.compose.annotations.KeliverAppComponent

/**
 * Legacy `StyledText` (MS4-31's recipe): the same name and parameters, so a converted screen's call site is unchanged.
 * Ported from the legacy host's renderer (`ComposeUiStyledText`): `0` is "unset" for the colour, line height and
 * weight; [align] is 0 start, 1 center, 2 end, 3 justify; [overflow] 0 clip, 1 ellipsis, 2 visible; [colorRole] 1..9
 * names a Material 3 colour (primary, onPrimary, secondary, surface, onSurface, onSurfaceVariant, background, error,
 * outline); [letterSpacingX100] is the spacing in hundredths of an sp.
 */
@KeliverAppComponent
@Composable
fun StyledText(
  text: String,
  modifier: Modifier = Modifier,
  fontSize: Int = 14,
  bold: Boolean = false,
  colorArgb: Int = 0,
  align: Int = 0,
  maxLines: Int = 0,
  overflow: Int = 0,
  lineHeightSp: Int = 0,
  letterSpacingX100: Int = 0,
  italic: Boolean = false,
  underline: Boolean = false,
  strikethrough: Boolean = false,
  weight: Int = 0,
  colorRole: Int = 0,
) {
  val decoration = when {
    underline && strikethrough -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
    underline -> TextDecoration.Underline
    strikethrough -> TextDecoration.LineThrough
    else -> null
  }
  Text(
    text = text,
    fontSize = fontSize.sp,
    fontWeight = when {
      weight in 100..900 -> FontWeight(weight)
      bold -> FontWeight.Bold
      else -> FontWeight.Normal
    },
    fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
    textDecoration = decoration,
    lineHeight = if (lineHeightSp > 0) lineHeightSp.sp else TextUnit.Unspecified,
    letterSpacing = if (letterSpacingX100 != 0) (letterSpacingX100 / 100f).sp else TextUnit.Unspecified,
    color = when {
      colorRole > 0 -> colorForRole(colorRole)
      colorArgb == 0 -> Color.Unspecified
      else -> Color(colorArgb)
    },
    textAlign = when (align) {
      1 -> TextAlign.Center
      2 -> TextAlign.End
      3 -> TextAlign.Justify
      else -> TextAlign.Start
    },
    overflow = when (overflow) {
      1 -> TextOverflow.Ellipsis
      2 -> TextOverflow.Visible
      else -> TextOverflow.Clip
    },
    maxLines = if (maxLines <= 0) Int.MAX_VALUE else maxLines,
    modifier = modifier,
  )
}

/** A legacy colour role (1..9) as a Material 3 scheme colour; 0 or unknown is unspecified. */
@Composable
internal fun colorForRole(role: Int): Color = when (role) {
  1 -> MaterialTheme.colorScheme.primary
  2 -> MaterialTheme.colorScheme.onPrimary
  3 -> MaterialTheme.colorScheme.secondary
  4 -> MaterialTheme.colorScheme.surface
  5 -> MaterialTheme.colorScheme.onSurface
  6 -> MaterialTheme.colorScheme.onSurfaceVariant
  7 -> MaterialTheme.colorScheme.background
  8 -> MaterialTheme.colorScheme.error
  9 -> MaterialTheme.colorScheme.outline
  else -> Color.Unspecified
}
