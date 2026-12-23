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
package dev.keliver.compose.core.composeui.themedraw.guest

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.Path
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.unit.dp

/**
 * A theme colour in every kind of recorded draw call: a plain colour, a copy with alpha, gradients (with and without stops), a tint, a
 * stroke, a path. The guest copy differs from the native one in its imports only (`ThemeDrawTest`).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ThemeDrawPanel() {
  val cs = MaterialTheme.colorScheme
  Column {
    Canvas(Modifier.size(120.dp, 150.dp)) {
      drawRect(cs.primary, size = size.copy(height = 20f))
      drawRect(cs.secondary.copy(alpha = 0.5f), topLeft = Offset(0f, 24f), size = size.copy(height = 20f))
      drawRect(Brush.verticalGradient(listOf(cs.primary, cs.tertiary)), topLeft = Offset(0f, 48f), size = size.copy(height = 20f))
      drawRect(
        Brush.horizontalGradient(0f to cs.error, 1f to cs.surfaceVariant),
        topLeft = Offset(0f, 72f),
        size = size.copy(height = 20f),
      )
      drawRect(
        cs.primary,
        topLeft = Offset(0f, 96f),
        size = size.copy(height = 20f),
        colorFilter = ColorFilter.tint(cs.tertiary, BlendMode.SrcIn),
      )
      drawLine(cs.onSurface, Offset(0f, 122f), Offset(size.width, 122f), strokeWidth = 4f)
      drawCircle(cs.error, radius = 8f, center = Offset(20f, 136f), style = Stroke(3f))
      val path = Path().apply {
        moveTo(50f, 128f)
        lineTo(90f, 128f)
        lineTo(70f, 148f)
        close()
      }
      drawPath(path, cs.tertiary)
      drawPath(path, Brush.linearGradient(listOf(cs.primary, cs.secondary)), style = Stroke(2f))
    }
  }
}
