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
package dev.keliver.compose.core.composeui.movingdrawings.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keliver.compose.animation.animateColorAsState
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.animateDpAsState
import dev.keliver.compose.animation.core.animateFloat
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.rememberInfiniteTransition
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.drawBehind
import dev.keliver.compose.ui.draw.drawWithContent
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * docs/MOVING_DRAWINGS.md: drawings that read an animated value, as Compose code is written. The native copy differs in its imports only
 * (`MovingDrawingGateTest`): a progress ring with a condition and a colour that switches, a gauge's needle, bars that grow one after
 * another, a colour on its way, three drawings over each other with a value each, and a cover drawn over content.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun MovingDrawingPanel(moved: Boolean) {
  val p by animateFloatAsState(if (moved) 1f else 0f, tween(durationMillis = 400, easing = LinearEasing), label = "p")
  val sprung by animateFloatAsState(if (moved) 1f else 0.2f, label = "sprung")
  val thick by animateDpAsState(if (moved) 10.dp else 2.dp, tween(durationMillis = 320), label = "thick")
  val tint by animateColorAsState(if (moved) Color(0xFF1E88E5) else Color(0xFFE53935), tween(durationMillis = 400), label = "tint")
  Column(Modifier.size(200.dp, 240.dp)) {
    Row {
      Canvas(Modifier.size(80.dp)) {
        val at = Offset(10f, 10f)
        val ring = Size(size.width - 20f, size.height - 20f)
        drawArc(Color.LightGray, -90f, 360f, useCenter = false, topLeft = at, size = ring, style = Stroke(8f))
        if (p > 0f) {
          drawArc(if (p >= 0.9f) Color(0xFF2E7D32) else Color(0xFF6750A4), -90f, 360f * p, useCenter = false, topLeft = at, size = ring, style = Stroke(8f, cap = StrokeCap.Round))
        }
      }
      Canvas(Modifier.size(80.dp)) {
        val angle = (-135f + 270f * p) * PI.toFloat() / 180f
        val reach = size.minDimension * 0.4f
        val middle = Offset(size.width / 2f, size.height / 2f)
        drawLine(Color.Black, middle, Offset(middle.x + reach * sin(angle), middle.y - reach * cos(angle)), strokeWidth = 4f)
        drawCircle(Color.Black, radius = 5f)
      }
    }
    Row {
      Canvas(Modifier.size(80.dp)) {
        for (i in 0 until 5) {
          val grown = (p * 5f - i).coerceIn(0f, 1f) * size.height * (0.4f + 0.12f * i)
          drawRect(Color(0xFF386A20), topLeft = Offset(4f + 15f * i, size.height - grown), size = Size(11f, grown))
        }
      }
      Box(
        Modifier.size(80.dp).drawBehind {
          drawRoundRect(tint, topLeft = Offset(5f, 5f), size = Size(70f, 30f), cornerRadius = CornerRadius(12f))
          drawRect(tint.copy(alpha = 0.5f), topLeft = Offset(5f, 40f), size = Size(70f, 30f))
        },
      ) {}
    }
    Row {
      Box(Modifier.size(80.dp, 70.dp)) {
        Canvas(Modifier.size(80.dp, 70.dp)) { drawCircle(Color(0xFF7D5260), radius = 28f * sprung, center = Offset(40f, 35f), style = Stroke(6f * sprung + 1f)) }
        Canvas(Modifier.size(80.dp, 70.dp)) { drawLine(Color(0xFF386A20), Offset(30f, 35f), Offset(50f, 35f), strokeWidth = thick.value) }
        Canvas(Modifier.size(80.dp, 70.dp)) {
          // Held inside the canvas: `coerceIn` throws at the size zero.
          drawRect(Color(0xFF00639B), topLeft = Offset((size.width * p - 8f).coerceIn(2f, size.width - 18f), 2f), size = Size(16f, 6f))
        }
      }
      Box(
        Modifier.size(80.dp, 70.dp).drawWithContent {
          drawContent()
          drawRect(Color.Black, topLeft = Offset(size.width * p, 0f), size = Size(size.width * (1f - p), size.height), alpha = 0.6f)
        },
      ) {}
    }
  }
}

/** Bars that breathe for ever: a waveform. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun WaveformPanel() {
  val phase by rememberInfiniteTransition(label = "wave").animateFloat(0f, 2f * PI.toFloat(), infiniteRepeatable(tween(durationMillis = 800, easing = LinearEasing)), label = "phase")
  Canvas(Modifier.size(200.dp, 80.dp)) {
    for (i in 0 until 12) {
      val tall = 40f + 30f * sin(phase + i * 0.5f)
      drawLine(Color(0xFF6750A4), Offset(10f + 15f * i, 40f - tall / 2f), Offset(10f + 15f * i, 40f + tall / 2f), strokeWidth = 6f)
    }
  }
}
