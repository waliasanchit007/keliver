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
import dev.keliver.compose.animation.animateColor
import dev.keliver.compose.animation.animateColorAsState
import dev.keliver.compose.animation.core.FastOutSlowInEasing
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.RepeatMode
import dev.keliver.compose.animation.core.Spring
import dev.keliver.compose.animation.core.StartOffset
import dev.keliver.compose.animation.core.StartOffsetType
import dev.keliver.compose.animation.core.animateDp
import dev.keliver.compose.animation.core.animateDpAsState
import dev.keliver.compose.animation.core.animateFloat
import dev.keliver.compose.animation.core.animateFloatAsState
import dev.keliver.compose.animation.core.infiniteRepeatable
import dev.keliver.compose.animation.core.keyframes
import dev.keliver.compose.animation.core.rememberInfiniteTransition
import dev.keliver.compose.animation.core.repeatable
import dev.keliver.compose.animation.core.spring
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.core.updateTransition
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.alpha
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.dp

// MS4-20b's animation family samples (docs/COMPOSE_GENERATOR_DESIGN.md §28): the native copy differs only in its imports.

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

/** Three states with the transition's DEFAULT spec (a spring): a mid-flight retarget keeps the spring and its velocity. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ThreeStateDefaultSpecPanel(step: Int) {
  val transition = updateTransition(step, label = "three")
  val alpha by transition.animateFloat(label = "alpha") {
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

/** A segment-dependent spec: springs, one of them chosen by the segment's `initialState` (so no tween is swapped on interruption). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SegmentSpecPanel(step: Int) {
  val transition = updateTransition(step, label = "segment")
  val alpha by transition.animateFloat(
    transitionSpec = { if (initialState == 0) spring(stiffness = Spring.StiffnessLow) else spring(stiffness = Spring.StiffnessHigh) },
    label = "alpha",
  ) {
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

/** `transition.animateDp` into `Modifier.size`. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun TransitionDpPanel(expanded: Boolean) {
  val transition = updateTransition(expanded, label = "dp")
  val size: Dp by transition.animateDp(transitionSpec = { tween(400, easing = LinearEasing) }, label = "size") { if (it) 96.dp else 48.dp }
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    // The constant alpha is NOT animation's: a rounded box drawn with no layer differs by 3 pixels from the guest's even
    // when static (StaticRoundedBoxPanel, docs/KNOWN_BUGS.md). A layer draws both the same. Remove it when that is fixed.
    Box(Modifier.size(size).alpha(0.9f).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}

/** Bisect of the 3-pixel rounded-box difference (design §28): a static rounded box, no layer, no animation. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun StaticRoundedBoxPanel() {
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(48.dp).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}

/** Bisect: the same box sized by an animated `Dp` at rest (`animateDpAsState` to a constant), no layer. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimatedSizeAtRestPanel() {
  val size by animateDpAsState(48.dp, label = "size")
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(size).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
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

/** Keyframes with a delay, a fraction entry and a FastOutSlowIn entry easing (the default would be linear). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun KeyframesParametersPanel(expanded: Boolean) {
  val alpha by animateFloatAsState(
    if (expanded) 1f else 0.4f,
    keyframes {
      durationMillis = 500
      delayMillis = 60
      0.4f at 0
      0.8f atFraction 0.5f using FastOutSlowInEasing
      1f at 500
    },
    label = "alpha",
  )
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}

/** Keyframes of `Dp` and of `Color` values on the host. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun KeyframesDpColorPanel(expanded: Boolean) {
  val size by animateDpAsState(
    if (expanded) 96.dp else 48.dp,
    keyframes {
      durationMillis = 400
      48.dp at 0
      80.dp at 150 using LinearEasing
      96.dp at 400
    },
    label = "size",
  )
  val color by animateColorAsState(
    if (expanded) Color(0xFF6750A4) else Color(0xFF7D5260),
    keyframes {
      durationMillis = 400
      Color(0xFF7D5260) at 0
      Color(0xFF2E7D32) at 200 using LinearEasing
      Color(0xFF6750A4) at 400
    },
    label = "color",
  )
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    // Constant alpha: see TransitionDpPanel (the static 3-pixel rounded-box difference).
    Box(Modifier.size(size).alpha(0.9f).background(color, RoundedCornerShape(12.dp)))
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

/** An infinite spec with a Delay start offset. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun InfiniteOffsetPanel() {
  val infinite = rememberInfiniteTransition(label = "pulse")
  val alpha by infinite.animateFloat(
    0.2f,
    1f,
    infiniteRepeatable(tween(400, easing = LinearEasing), RepeatMode.Reverse, StartOffset(150)),
    label = "alpha",
  )
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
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

/** `repeatable` with Reverse, a tween delay and a FastForward start offset. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun RepeatableParametersPanel(expanded: Boolean) {
  val alpha by animateFloatAsState(
    if (expanded) 1f else 0.2f,
    repeatable(3, tween(200, delayMillis = 40, easing = LinearEasing), RepeatMode.Reverse, StartOffset(60, StartOffsetType.FastForward)),
    label = "alpha",
  )
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}
