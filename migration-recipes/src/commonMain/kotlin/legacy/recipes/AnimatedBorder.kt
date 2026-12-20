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

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import dev.keliver.compose.annotations.ExperimentalKeliverAppComponentsApi
import dev.keliver.compose.annotations.KeliverAppComponent

/**
 * Legacy `AnimatedBorder` (MS4-31's recipe): a rounded box whose border is animated, ported from
 * `ComposeUiAnimatedBorder`. [effect] 0 comet (a bright segment travels the perimeter), 1 gradient sweep, 2 pulse,
 * 3 marching ants, 4 glow. The legacy `colorsArgb` list crosses as a comma-separated String ([colorsArgb]).
 */
@KeliverAppComponent
@Composable
fun AnimatedBorder(
  modifier: Modifier = Modifier,
  cornerRadiusDp: Int = 8,
  strokeWidthDp: Int = 1,
  baseColorArgb: Int = 0,
  cometColorArgb: Int = 0xFFFC14AB.toInt(),
  durationMs: Int = 1800,
  segmentLenDp: Int = 50,
  onClick: (() -> Unit)? = null,
  effect: Int = 0,
  colorsArgb: String = "",
  children: @Composable () -> Unit,
) {
  val shape = RoundedCornerShape(cornerRadiusDp.dp)
  val comet = Color(cometColorArgb)
  val base = if (baseColorArgb != 0) Color(baseColorArgb) else comet.copy(alpha = 0.15f)
  val list = parseInts(colorsArgb)
  val palette = if (list.size >= 2) list.map { Color(it) } else listOf(comet, comet)
  val transition = rememberInfiniteTransition(label = "anim_border")

  var m = modifier.clip(shape)
  if (onClick != null) m = m.clickable { onClick() }
  m = when (effect) {
    1 -> {
      val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(durationMs, easing = LinearEasing), RepeatMode.Restart), "sweep")
      m.drawWithCache {
        val sw = strokeWidthDp.dp.toPx()
        val path = roundedPath(size, sw / 2f, cornerRadiusDp.dp.toPx())
        val center = Offset(size.width / 2f, size.height / 2f)
        onDrawWithContent {
          drawContent()
          drawPath(path, color = base, style = Stroke(width = sw))
          rotate(angle, center) {
            drawPath(path, brush = Brush.sweepGradient(palette, center), style = Stroke(width = sw, cap = StrokeCap.Round))
          }
        }
      }
    }
    2 -> {
      val p by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(durationMs, easing = FastOutSlowInEasing), RepeatMode.Reverse), "pulse")
      m.drawWithCache {
        val sw = strokeWidthDp.dp.toPx()
        val cr = cornerRadiusDp.dp.toPx()
        onDrawWithContent {
          drawContent()
          val w = sw * (1f + p * 1.5f)
          drawPath(roundedPath(size, w / 2f, cr), color = comet.copy(alpha = 0.3f + 0.7f * p), style = Stroke(width = w))
        }
      }
    }
    3 -> {
      val phase by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(durationMs, easing = LinearEasing), RepeatMode.Restart), "ants")
      m.drawWithCache {
        val sw = strokeWidthDp.dp.toPx()
        val dash = segmentLenDp.dp.toPx().coerceAtLeast(4f)
        val path = roundedPath(size, sw / 2f, cornerRadiusDp.dp.toPx())
        onDrawWithContent {
          drawContent()
          drawPath(path, color = comet, style = Stroke(width = sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash), phase * dash * 2f)))
        }
      }
    }
    4 -> {
      val p by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(durationMs, easing = FastOutSlowInEasing), RepeatMode.Reverse), "glow")
      m.drawWithCache {
        val sw = strokeWidthDp.dp.toPx()
        val path = roundedPath(size, sw / 2f, cornerRadiusDp.dp.toPx())
        onDrawWithContent {
          drawContent()
          drawPath(path, color = comet.copy(alpha = 0.08f + 0.25f * p), style = Stroke(width = sw * (3f + 6f * p)))
          drawPath(path, color = comet, style = Stroke(width = sw))
        }
      }
    }
    else -> {
      // The head leads (fast-out-slow-in), the tail trails (linear-out-slow-in).
      val headProgress by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(durationMs, easing = FastOutSlowInEasing), RepeatMode.Restart), "head")
      val tailProgress by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(durationMs, easing = LinearOutSlowInEasing), RepeatMode.Restart), "tail")
      val gradientComet = list.size >= 2
      m.drawWithCache {
        val sw = strokeWidthDp.dp.toPx()
        val fullPath = roundedPath(size, sw / 2f, cornerRadiusDp.dp.toPx())
        val measure = PathMeasure().apply { setPath(fullPath, true) }
        val totalLen = measure.length
        val minSegmentPx = segmentLenDp.dp.toPx()
        val head = headProgress * totalLen
        var tail = tailProgress * totalLen
        val rawLen = if (head >= tail) head - tail else (totalLen - tail) + head
        if (rawLen < minSegmentPx) tail = (head - minSegmentPx + totalLen) % totalLen
        val segPath = Path()
        if (head >= tail) {
          measure.getSegment(tail, head, segPath, true)
        } else {
          measure.getSegment(tail, totalLen, segPath, true)
          measure.getSegment(0f, head, segPath, true)
        }
        onDrawWithContent {
          drawContent()
          drawPath(fullPath, color = base, style = Stroke(width = sw))
          if (gradientComet) {
            drawPath(segPath, brush = Brush.linearGradient(palette), style = Stroke(width = sw, cap = StrokeCap.Round))
          } else {
            drawPath(segPath, color = comet, style = Stroke(width = sw, cap = StrokeCap.Round))
          }
        }
      }
    }
  }
  Box(modifier = m, contentAlignment = Alignment.Center) { children() }
}

/** Rounded-rect perimeter [Path], inset by half the stroke so it isn't clipped. */
private fun roundedPath(size: Size, inset: Float, cornerPx: Float): Path = Path().apply {
  addRoundRect(
    RoundRect(
      left = inset,
      top = inset,
      right = size.width - inset,
      bottom = size.height - inset,
      cornerRadius = CornerRadius(cornerPx, cornerPx),
    ),
  )
}
