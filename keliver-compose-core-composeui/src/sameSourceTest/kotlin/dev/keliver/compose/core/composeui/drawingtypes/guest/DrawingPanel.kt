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
package dev.keliver.compose.core.composeui.drawingtypes.guest

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keliver.compose.foundation.Canvas
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.drawBehind
import dev.keliver.compose.ui.draw.drawWithContent
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.PathEffect
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.drawscope.DrawScope
import dev.keliver.compose.ui.graphics.drawscope.Fill
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.graphics.drawscope.inset
import dev.keliver.compose.ui.graphics.drawscope.rotate
import dev.keliver.compose.ui.graphics.drawscope.translate
import dev.keliver.compose.ui.graphics.drawscope.withTransform
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.dp

/** A drawing helper written as an extension of Compose's `DrawScope`: it is called inside a block's scope. */
private fun DrawScope.dot(color: Color, at: Offset) = drawCircle(color, radius = 6f, center = at)

/**
 * MS4-51c: drawing, layers and the draw scope's extension functions written with Compose's own names and classes. The guest copy
 * differs from the native one in its imports only (`DrawingTypesTest`): the pixels equal Compose's.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DrawingPanel() {
  Column {
    Canvas(Modifier.size(120.dp)) {
      drawCircle(Color.Red, radius = 20f, center = Offset(30f, 30f), style = Stroke(4f))
      drawCircle(Color.Blue, radius = 8f, center = Offset(70f, 30f), style = Fill)
      drawLine(Color.Black, Offset(10f, 100f), Offset(110f, 100f), strokeWidth = 8f, cap = StrokeCap.Round)
      drawRect(brush = Brush.linearGradient(listOf(Color.Red, Color.Blue)), topLeft = Offset(60f, 45f), size = Size(50f, 30f))
      drawRect(Color.Green, topLeft = Offset(5f, 60f), size = Size(40f, 30f), style = Stroke(width = 3f, join = StrokeJoin.Bevel))
      drawRect(Color.Cyan, topLeft = Offset(90f, 5f), size = Size(20f, 20f), colorFilter = ColorFilter.tint(Color.Red, BlendMode.SrcIn))
      drawRoundRect(Color.Gray, topLeft = Offset(62f, 5f), size = Size(24f, 20f), cornerRadius = CornerRadius(6f))
      drawRect(Color.Black, topLeft = Offset(5f, 95f), size = Size(30f, 20f), style = Stroke(width = 2f, pathEffect = PathEffect.cornerPathEffect(8f)))
      drawRect(Color.Blue, topLeft = Offset(40f, 95f), size = Size(30f, 20f), style = Stroke(pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 5f))))
      inset(4f) { dot(Color.Magenta, Offset(8f, 8f)) }
      translate(left = 60f, top = 80f) { rotate(degrees = 20f) { drawRect(Color.Black, size = Size(20f, 8f), blendMode = BlendMode.SrcOver) } }
      withTransform({ translate(left = 90f, top = 80f) }) { dot(Color.Yellow, Offset.Zero) }
    }
    Box(
      Modifier.size(60.dp).graphicsLayer {
        shape = CircleShape
        clip = true
      }.background(Color.Blue),
    )
    Box(
      Modifier.size(60.dp).graphicsLayer {
        shape = RoundedCornerShape(12.dp)
        clip = true
      }.background(Color.Green),
    )
    Box(Modifier.size(60.dp).graphicsLayer(alpha = 0.5f, rotationZ = 15f, shape = CircleShape, clip = true).background(Color.Magenta))
    Box(
      Modifier.size(60.dp).background(Color.Red).drawWithContent {
        drawContent()
        drawRect(Color.Yellow, size = Size(30f, 30f), blendMode = BlendMode.SrcIn)
      },
    ) {}
    Box(Modifier.size(60.dp).drawBehind { dot(Color.Magenta, Offset(30f, 30f)) }) {}
  }
}
