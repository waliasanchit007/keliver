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
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.absoluteOffset
import dev.keliver.compose.foundation.layout.offset
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.material3.CircularProgressIndicator
import dev.keliver.compose.material3.LinearProgressIndicator
import dev.keliver.compose.material3.SwipeToDismissBox
import dev.keliver.compose.material3.rememberSwipeToDismissBoxState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.graphicsLayer
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import kotlin.math.roundToInt

// MS4-51b's gate samples (docs/COMPOSE_GENERATOR_DESIGN.md §37): per-frame value lambdas the host evaluates each frame.
// The native copy differs only in its imports.

/** A progress bar (and a ring) following an animated value: a pass-through and a clamped inverse. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameProgressPanel(done: Boolean) {
  val fill by animateFloatAsState(if (done) 1f else 0.1f, tween(durationMillis = 400, easing = LinearEasing), label = "fill")
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    LinearProgressIndicator(progress = { fill }, modifier = Modifier.width(160.dp))
    Box(Modifier.size(16.dp))
    CircularProgressIndicator(progress = { (1f - fill).coerceIn(0f, 1f) }, modifier = Modifier.size(48.dp))
  }
}

/** `Modifier.offset { … }` following an animated value (a rounded line in x, a constant in y), and `absoluteOffset`. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameOffsetPanel(moved: Boolean) {
  val slide by animateFloatAsState(if (moved) 1f else 0f, tween(durationMillis = 400, easing = LinearEasing), label = "slide")
  Column(Modifier.size(200.dp, 240.dp)) {
    Box(Modifier.offset { IntOffset((slide * 120f).roundToInt(), 8) }.size(40.dp).background(Color(0xFF6750A4)))
    Box(Modifier.absoluteOffset { IntOffset(12, (slide * -30f + 40f).roundToInt()) }.size(32.dp).background(Color(0xFF7D5260)))
  }
}

/** An `offset {}` that also reads guest snapshot state (a drag distance): the host follows a change from the next frame. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameDragPanel(moved: Boolean, drag: State<Float>) {
  val slide by animateFloatAsState(if (moved) 1f else 0f, tween(durationMillis = 400, easing = LinearEasing), label = "slide")
  Box(Modifier.size(200.dp, 240.dp)) {
    Box(Modifier.offset { IntOffset((drag.value * slide).roundToInt(), 0) }.size(40.dp).background(Color(0xFF6750A4)))
  }
}

/**
 * MS4-51b slice 2a (design §37.1): a remote object's per-frame fields as inputs. A bar follows `state.progress` and a
 * marker `state.requireOffset()` (a rounded pass-through) while the finger drags the box and while it settles; a second
 * bar follows an animated value on the same screen.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameSwipePanel(done: Boolean) {
  val state = rememberSwipeToDismissBoxState()
  val fill by animateFloatAsState(if (done) 1f else 0.1f, tween(durationMillis = 400, easing = LinearEasing), label = "fill")
  Column(Modifier.size(200.dp, 320.dp)) {
    SwipeToDismissBox(
      state = state,
      backgroundContent = { Box(Modifier.size(200.dp, 48.dp).background(Color(0xFF7D5260))) },
      modifier = Modifier.size(200.dp, 48.dp),
    ) {
      Box(Modifier.size(200.dp, 48.dp).background(Color(0xFF6750A4)))
    }
    Box(Modifier.size(16.dp))
    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.width(160.dp))
    Box(Modifier.size(16.dp))
    Box(Modifier.offset { IntOffset(state.requireOffset().roundToInt(), 0) }.size(24.dp).background(Color(0xFF386A20)))
    Box(Modifier.size(16.dp))
    LinearProgressIndicator(progress = { fill }, modifier = Modifier.width(160.dp))
    // Design §37.4: two host values in one lambda: the swipe's progress (a remote field) times the animated fill.
    Box(Modifier.size(16.dp))
    LinearProgressIndicator(progress = { state.progress * fill }, modifier = Modifier.width(160.dp))
    Box(Modifier.size(16.dp))
    Box(
      Modifier.graphicsLayer {
        translationX = state.progress * fill * 160f
        alpha = state.progress * fill
      }.size(24.dp).background(Color(0xFFB3261E)),
    )
    // Design §37.4's shifted product, `k + m * f(x) * g(y)`: a fade-out bar and a layer whose alpha is `1f - progress * fill`.
    Box(Modifier.size(16.dp))
    LinearProgressIndicator(progress = { 1f - state.progress * fill }, modifier = Modifier.width(160.dp))
    Box(Modifier.size(16.dp))
    Box(Modifier.graphicsLayer { alpha = 1f - state.progress * fill }.size(24.dp).background(Color(0xFF1D6FA3)))
  }
}

/**
 * Design §37.4 (D) and (E): THREE host values (the swipe's progress, an animated `fill`, an animated `grow`) in one lambda and in one
 * layer block whose setters follow one, two or all three of them, and `Modifier.offset {}` over two of them.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameTriplePanel(done: Boolean) {
  val state = rememberSwipeToDismissBoxState()
  val fill by animateFloatAsState(if (done) 1f else 0.1f, tween(durationMillis = 400, easing = LinearEasing), label = "fill")
  val grow by animateFloatAsState(if (done) 1f else 0.5f, tween(durationMillis = 400, easing = LinearEasing), label = "grow")
  Column(Modifier.size(200.dp, 240.dp)) {
    SwipeToDismissBox(
      state = state,
      backgroundContent = { Box(Modifier.size(200.dp, 48.dp).background(Color(0xFF7D5260))) },
      modifier = Modifier.size(200.dp, 48.dp),
    ) {
      Box(Modifier.size(200.dp, 48.dp).background(Color(0xFF6750A4)))
    }
    Box(Modifier.size(16.dp))
    LinearProgressIndicator(progress = { state.progress * fill * grow }, modifier = Modifier.width(160.dp))
    Box(Modifier.size(16.dp))
    Box(
      Modifier.graphicsLayer {
        translationX = state.progress * fill * 100f
        scaleX = grow
        scaleY = grow
        alpha = 1f - state.progress * grow
      }.size(24.dp).background(Color(0xFFB3261E)),
    )
    Box(Modifier.size(16.dp))
    Box(Modifier.offset { IntOffset((state.progress * fill * 120f).roundToInt(), 0) }.size(24.dp).background(Color(0xFF386A20)))
  }
}

/** A lambda the host cannot evaluate each frame (a curve): fails at its first composition with its message. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun PerFrameCurvePanel() {
  val fill by animateFloatAsState(0.5f, label = "fill")
  LinearProgressIndicator(progress = { fill * fill })
}
