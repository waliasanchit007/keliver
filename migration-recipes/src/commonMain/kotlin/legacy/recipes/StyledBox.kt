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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
import dev.keliver.compose.annotations.KeliverAppComponent

/**
 * Legacy `StyledBox` (MS4-31's recipe): a box with a fill (colour or gradient), per-corner radii, border, shadow,
 * offset, click and padding, ported from the legacy host's renderer (`ComposeUiStyledBox`). Same name and parameters
 * as the legacy widget, except the two list-typed ones, which cross as comma-separated Strings: [gradientColorsArgb]
 * (`"-65536,-16711936"`) and [gradientStops] (`"0.0,1.0"`). `0` is "unset" for the colours and sizes; a corner of
 * `-1` falls back to [cornerRadiusDp]; [contentAlignment] is 0 TopStart .. 8 BottomEnd (row by row);
 * [gradientDirection] 0 diagonal TL to BR, 1 vertical, 2 horizontal, 3 diagonal BL to TR.
 */
@KeliverAppComponent
@Composable
fun StyledBox(
  modifier: Modifier = Modifier,
  colorArgb: Int = 0,
  gradientStartArgb: Int = 0,
  gradientEndArgb: Int = 0,
  cornerRadiusDp: Int = 0,
  widthDp: Int = 0,
  heightDp: Int = 0,
  paddingDp: Int = 0,
  fillWidth: Boolean = false,
  contentAlignment: Int = 0,
  offsetYDp: Int = 0,
  elevationDp: Int = 0,
  borderColorArgb: Int = 0,
  borderWidthDp: Int = 0,
  onClick: (() -> Unit)? = null,
  gradientVertical: Boolean = false,
  gradientColorsArgb: String = "",
  gradientStops: String = "",
  gradientDirection: Int = 0,
  cornerTopStartDp: Int = -1,
  cornerTopEndDp: Int = -1,
  cornerBottomStartDp: Int = -1,
  cornerBottomEndDp: Int = -1,
  children: @Composable () -> Unit,
) {
  var m = modifier
  if (offsetYDp != 0) m = m.offset(y = offsetYDp.dp)
  if (fillWidth) m = m.fillMaxWidth()
  if (widthDp > 0) m = m.width(widthDp.dp)
  if (heightDp > 0) m = m.height(heightDp.dp)
  val hasPerCorner = cornerTopStartDp >= 0 || cornerTopEndDp >= 0 || cornerBottomStartDp >= 0 || cornerBottomEndDp >= 0
  fun corner(v: Int) = (if (v >= 0) v else cornerRadiusDp).dp
  val shape = if (hasPerCorner) {
    RoundedCornerShape(corner(cornerTopStartDp), corner(cornerTopEndDp), corner(cornerBottomEndDp), corner(cornerBottomStartDp))
  } else {
    RoundedCornerShape(cornerRadiusDp.dp)
  }
  // shadow() must precede clip() and background(), or the drop shadow is clipped away.
  if (elevationDp > 0) m = m.shadow(elevationDp.dp, shape, clip = false)
  if (hasPerCorner || cornerRadiusDp > 0) m = m.clip(shape)
  val colors = parseInts(gradientColorsArgb)
  m = when {
    colors.size >= 2 -> m.background(buildGradient(colors, parseFloats(gradientStops), gradientDirection))
    gradientStartArgb != 0 || gradientEndArgb != 0 -> {
      val both = listOf(Color(gradientStartArgb), Color(gradientEndArgb))
      m.background(if (gradientVertical) Brush.verticalGradient(both) else Brush.linearGradient(both))
    }
    colorArgb != 0 -> m.background(Color(colorArgb))
    else -> m
  }
  if (borderWidthDp > 0 && borderColorArgb != 0) m = m.border(borderWidthDp.dp, Color(borderColorArgb), shape)
  if (onClick != null) m = m.clickable { onClick() }
  if (paddingDp > 0) m = m.padding(paddingDp.dp)
  Box(modifier = m, contentAlignment = toAlignment(contentAlignment)) { children() }
}

internal fun parseInts(csv: String): List<Int> = csv.split(',').mapNotNull { it.trim().toIntOrNull() }

internal fun parseFloats(csv: String): List<Float> = csv.split(',').mapNotNull { it.trim().toFloatOrNull() }

internal fun buildGradient(colorsArgb: List<Int>, stops: List<Float>, direction: Int): Brush {
  val colors = colorsArgb.map { Color(it) }
  val inf = Float.POSITIVE_INFINITY
  val (start, end) = when (direction) {
    1 -> Offset(0f, 0f) to Offset(0f, inf)
    2 -> Offset(0f, 0f) to Offset(inf, 0f)
    3 -> Offset(0f, inf) to Offset(inf, 0f)
    else -> Offset(0f, 0f) to Offset(inf, inf)
  }
  return if (stops.size == colors.size && stops.isNotEmpty()) {
    Brush.linearGradient(*Array(colors.size) { stops[it] to colors[it] }, start = start, end = end)
  } else {
    Brush.linearGradient(colors, start = start, end = end)
  }
}

private fun toAlignment(i: Int): Alignment = when (i) {
  1 -> Alignment.TopCenter
  2 -> Alignment.TopEnd
  3 -> Alignment.CenterStart
  4 -> Alignment.Center
  5 -> Alignment.CenterEnd
  6 -> Alignment.BottomStart
  7 -> Alignment.BottomCenter
  8 -> Alignment.BottomEnd
  else -> Alignment.TopStart
}
