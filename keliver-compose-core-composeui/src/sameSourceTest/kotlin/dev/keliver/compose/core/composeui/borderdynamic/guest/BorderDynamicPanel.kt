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
package dev.keliver.compose.core.composeui.borderdynamic.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.animation.core.animateDpAsState
import dev.keliver.compose.foundation.border
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.foundation.shape.CutCornerShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.TileMode
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.ui.unit.sp

/**
 * Google's `BorderSampleWithDynamicData` with its `random()` calls replaced by a fixed sequence (`BorderDynamicTest`): the same width,
 * shape and brush on both sides, changed by the sample's own buttons; then every shape at several widths and brushes, and one border
 * whose width is animated. The guest copy differs from the native one in its imports only.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun BorderDynamicPanel() {
  val widths = listOf(1.dp, 4.dp, 7.dp, 10.dp)
  var widthIndex by remember { mutableStateOf(0) }
  var width by remember { mutableStateOf(widths[0]) }

  val shapes = remember { listOf(CutCornerShape(8.dp), CircleShape, RoundedCornerShape(20)) }
  var shapeIndex by remember { mutableStateOf(0) }
  var selectedShape by remember { mutableStateOf(shapes[0]) }

  val colors =
    listOf(
      Color.Black,
      Color.DarkGray,
      Color.Gray,
      Color.LightGray,
      Color.White,
      Color.Red,
      Color.Blue,
      Color.Green,
      Color.Yellow,
      Color.Cyan,
      Color.Magenta,
    )
  var brushIndex by remember { mutableStateOf(0) }
  var gradientBrush by remember {
    mutableStateOf(
      Brush.horizontalGradient(
        colors = listOf(colors[0], colors[5], colors[6]),
        startX = 0.0f,
        endX = 500.0f,
        tileMode = TileMode.Repeated,
      ),
    )
  }
  val animatedWidth by animateDpAsState(width)

  Column(Modifier.padding(2.dp)) {
    Text(text = "Update border with buttons")
    Row {
      Button(
        modifier = Modifier.width(60.dp),
        onClick = {
          widthIndex = (widthIndex + 1) % widths.size
          width = widths[widthIndex]
        },
      ) {
        Text(fontSize = 8.sp, text = "width")
      }
      Button(
        modifier = Modifier.width(60.dp),
        onClick = {
          brushIndex++
          gradientBrush =
            Brush.horizontalGradient(
              colors = listOf(colors[(brushIndex * 3) % 11], colors[(brushIndex * 3 + 5) % 11], colors[(brushIndex * 3 + 8) % 11]),
              startX = 0.0f,
              endX = 500.0f,
              tileMode = TileMode.Repeated,
            )
        },
      ) {
        Text(fontSize = 8.sp, text = "brush")
      }
      Button(
        modifier = Modifier.width(60.dp),
        onClick = {
          shapeIndex = (shapeIndex + 1) % shapes.size
          selectedShape = shapes[shapeIndex]
        },
      ) {
        Text(fontSize = 8.sp, text = "shape")
      }
    }
    Text(
      "Dynamic border",
      modifier =
      Modifier.border(width = width, brush = gradientBrush, shape = selectedShape)
        .padding(10.dp),
    )
    Text("Animated width", modifier = Modifier.border(width = animatedWidth, brush = gradientBrush, shape = selectedShape).padding(10.dp))
    for (shape in shapes) {
      Row {
        for (w in widths) {
          Text("$w", fontSize = 8.sp, modifier = Modifier.padding(2.dp).border(width = w, brush = gradientBrush, shape = shape).padding(12.dp))
        }
      }
    }
  }
}
