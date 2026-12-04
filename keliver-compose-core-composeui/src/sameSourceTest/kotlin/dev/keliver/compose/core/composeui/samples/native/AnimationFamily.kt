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
package dev.keliver.compose.core.composeui.samples.native

import androidx.compose.animation.animateColor
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.repeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// MS4-20b's animation family samples (docs/COMPOSE_GENERATOR_DESIGN.md §10): the guest copy differs only in its imports.

/** `updateTransition` with `animateFloat` and `animateColor`, one linear segment spec each. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TransitionPanel(expanded: Boolean) {
  val transition = updateTransition(expanded, label = "panel")
  val alpha by transition.animateFloat(transitionSpec = { tween(400, easing = LinearEasing) }, label = "alpha") { if (it) 1f else 0.4f }
  val color by transition.animateColor(transitionSpec = { tween(400, easing = LinearEasing) }, label = "color") {
    if (it) Color(0xFF6750A4) else Color(0xFF7D5260)
  }
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(color, RoundedCornerShape(12.dp)))
  }
}

/** A transition between three states, one linear segment spec. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ThreeStatePanel(step: Int) {
  val transition = updateTransition(step, label = "three")
  val alpha by transition.animateFloat(transitionSpec = { tween(400, easing = LinearEasing) }, label = "alpha") {
    when (it) {
      0 -> 0.2f
      1 -> 0.6f
      else -> 1f
    }
  }
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}

/** The same three states on `animateFloatAsState` (native only: what the host's animation does, to compare with [ThreeStatePanel]'s transition). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ThreeStateAsStatePanel(step: Int) {
  val alpha by animateFloatAsState(
    when (step) {
      0 -> 0.2f
      1 -> 0.6f
      else -> 1f
    },
    tween(400, easing = LinearEasing),
    label = "alpha",
  )
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}

/** A keyframes spec with a per-entry easing, on `animateFloatAsState`. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun KeyframesPanel(expanded: Boolean) {
  val alpha by animateFloatAsState(
    if (expanded) 1f else 0.4f,
    keyframes {
      durationMillis = 400
      0.4f at 0
      0.9f at 100 using LinearEasing
      1f at 400
    },
    label = "alpha",
  )
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}

/** `rememberInfiniteTransition` with a reversing infinite spec: alpha and colour. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun InfinitePanel() {
  val infinite = rememberInfiniteTransition(label = "pulse")
  val alpha by infinite.animateFloat(0.2f, 1f, infiniteRepeatable(tween(400, easing = LinearEasing), RepeatMode.Reverse), label = "alpha")
  val color by infinite.animateColor(
    Color(0xFF6750A4),
    Color(0xFF7D5260),
    infiniteRepeatable(tween(400, easing = LinearEasing), RepeatMode.Reverse),
    label = "color",
  )
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(color, RoundedCornerShape(12.dp)))
  }
}

/** `repeatable`: three 200 ms restarts of a linear tween. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun RepeatablePanel(expanded: Boolean) {
  val alpha by animateFloatAsState(
    if (expanded) 1f else 0.2f,
    repeatable(3, tween(200, easing = LinearEasing), RepeatMode.Restart),
    label = "alpha",
  )
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}
