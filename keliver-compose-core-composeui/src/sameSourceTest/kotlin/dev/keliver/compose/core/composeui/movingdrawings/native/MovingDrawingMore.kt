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
package dev.keliver.compose.core.composeui.movingdrawings.native

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** One transition with a spec for each way: there a tween, back a spring that swings below 0, where the drawing holds a number. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TwoWaysPanel(moved: Boolean, wide: Boolean) {
  val way = updateTransition(moved, label = "way")
  val p by way.animateFloat(
    transitionSpec = { if (targetState) tween(durationMillis = 320, easing = LinearEasing) else spring(dampingRatio = 0.3f, stiffness = 400f) },
    label = "p",
  ) { if (it) 1f else 0f }
  Canvas(Modifier.size(if (wide) 180.dp else 120.dp, 60.dp)) {
    drawRect(Color(0xFF386A20), topLeft = Offset(0f, 4f), size = Size(size.width * p.coerceAtLeast(0f), 20f))
    drawCircle(Color(0xFF6750A4), radius = 8f, center = Offset(40f + 60f * p, 42f))
  }
}

/** A drawing that follows a finger: a track that fills up to where it is, and a knob that changes colour half way. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun DraggedPanel() {
  val state = remember {
    AnchoredDraggableState(
      initialValue = 0,
      anchors = DraggableAnchors {
        0 at 0f
        1 at 160f
      },
    )
  }
  Box(
    Modifier.size(200.dp, 48.dp).anchoredDraggable(state, Orientation.Horizontal).drawBehind {
      val x = state.requireOffset()
      drawRect(Color(0xFFEADDFF), size = Size(x + 20f, 48f))
      drawCircle(if (x < 80f) Color(0xFF6750A4) else Color(0xFF386A20), radius = 16f, center = Offset(x + 20f, 24f))
    },
  ) {}
}
