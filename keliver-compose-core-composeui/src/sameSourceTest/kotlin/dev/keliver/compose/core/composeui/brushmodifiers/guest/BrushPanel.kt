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
package dev.keliver.compose.core.composeui.brushmodifiers.guest

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.foundation.BorderStroke
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.border
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.MaterialTheme
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.scale
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.Path
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.TileMode
import dev.keliver.compose.ui.unit.dp

/**
 * Gradients on ordinary elements: `background(brush, shape, alpha)`, `border(width, brush, shape)`, `border(BorderStroke(width, brush), shape)`
 * and `Modifier.scale(x, y)`, with Compose's own names. The guest copy differs from the native one in its imports only
 * (`BrushModifiersTest`): the pixels equal Compose's.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun BrushPanel() {
  Column {
    Row {
      Box(Modifier.size(48.dp).background(Brush.linearGradient(listOf(Color.Red, Color.Blue))))
      Box(Modifier.size(48.dp).background(Brush.horizontalGradient(0f to Color.Red, 0.3f to Color.Yellow, 1f to Color.Blue), RoundedCornerShape(10.dp)))
      Box(Modifier.size(48.dp).background(Brush.verticalGradient(listOf(Color.Green, Color.Magenta)), CircleShape, alpha = 0.5f))
      Box(Modifier.size(48.dp).background(SolidColor(Color.Cyan), RoundedCornerShape(4.dp)))
    }
    Row {
      Box(Modifier.size(48.dp).background(Brush.radialGradient(listOf(Color.White, Color.Black))))
      Box(Modifier.size(48.dp).background(Brush.radialGradient(0f to Color.Yellow, 0.6f to Color.Red, 1f to Color.Blue, center = Offset(10f, 10f), radius = 40f, tileMode = TileMode.Mirror)))
      Box(Modifier.size(48.dp).background(Brush.sweepGradient(listOf(Color.Red, Color.Green, Color.Blue, Color.Red)), CircleShape))
      Box(Modifier.size(48.dp).background(Brush.linearGradient(listOf(Color.Red, Color.Blue), start = Offset(0f, 0f), end = Offset(40f, 40f), tileMode = TileMode.Repeated)))
    }
    Row {
      Box(Modifier.size(48.dp).border(4.dp, Brush.linearGradient(listOf(Color.Red, Color.Blue)), RoundedCornerShape(8.dp)))
      Box(Modifier.size(48.dp).border(3.dp, Brush.sweepGradient(listOf(Color.Red, Color.Green, Color.Red)), CircleShape))
      Box(Modifier.size(48.dp).border(BorderStroke(5.dp, Brush.verticalGradient(0f to Color.Yellow, 1f to Color.Magenta)), RoundedCornerShape(12.dp)))
      Box(Modifier.size(48.dp).border(BorderStroke(2.dp, SolidColor(Color.Blue)), CircleShape))
    }
    Row {
      Box(Modifier.size(48.dp).scale(0.5f, 1f).background(Color.Blue))
      Box(Modifier.size(48.dp).scale(scaleX = 1f, scaleY = 0.5f).background(Brush.horizontalGradient(listOf(Color.Red, Color.Blue))))
      Box(Modifier.size(48.dp).scale(0.8f).background(Color.Green))
      Box(Modifier.size(48.dp).background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.tertiary))))
    }
    // `Path()` with Compose's name: a path built in the screen and drawn.
    Canvas(Modifier.size(48.dp)) {
      val triangle = Path().apply {
        moveTo(4f, 44f)
        lineTo(24f, 4f)
        lineTo(44f, 44f)
        close()
      }
      drawPath(triangle, Color.Red)
      drawPath(triangle, Brush.verticalGradient(listOf(Color.Yellow, Color.Blue)), alpha = 0.5f)
    }
  }
}
