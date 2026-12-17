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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import kotlin.math.roundToInt

// MS4-51b slice 2b's gate samples (docs/COMPOSE_GENERATOR_DESIGN.md §37.2): `graphicsLayer {}`'s layer-phase setters and
// `Density` members, per frame. The native copy differs only in its imports.

/**
 * Three boxes whose layers follow an animated value: alpha and translation; scale and rotation (a layer's x and y scale from
 * one expression, with a clamp); and a constant alpha beside a followed translation (the constant stays a recorded command).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameLayerPanel(moved: Boolean) {
  val p by animateFloatAsState(if (moved) 1f else 0f, tween(durationMillis = 400, easing = LinearEasing), label = "p")
  Column(Modifier.size(200.dp, 240.dp).padding(8.dp)) {
    Box(
      Modifier.graphicsLayer {
        alpha = 1f - 0.7f * p
        translationX = p * 120f
      }.size(40.dp).background(Color(0xFF6750A4)),
    )
    Box(
      Modifier.graphicsLayer {
        scaleX = 1f + 0.5f * p
        scaleY = (1f + 0.5f * p).coerceAtMost(1.3f)
        rotationZ = p * 45f
      }.size(40.dp).background(Color(0xFF7D5260)),
    )
    Box(
      Modifier.graphicsLayer {
        alpha = 0.8f
        translationY = p * -20f
      }.size(32.dp).background(Color(0xFF386A20)),
    )
  }
}

/** `Density` members inside `offset { }`: `dp` converted at the host's density, plus an animated part. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameDensityPanel(moved: Boolean) {
  val slide by animateFloatAsState(if (moved) 1f else 0f, tween(durationMillis = 400, easing = LinearEasing), label = "slide")
  Column(Modifier.size(200.dp, 240.dp)) {
    Box(Modifier.offset { IntOffset(8.dp.roundToPx() + (slide * 20.dp.toPx()).roundToInt(), 4.dp.roundToPx()) }.size(40.dp).background(Color(0xFF6750A4)))
  }
}
