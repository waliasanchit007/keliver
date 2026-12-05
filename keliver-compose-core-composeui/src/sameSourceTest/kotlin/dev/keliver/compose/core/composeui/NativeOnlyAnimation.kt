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
package dev.keliver.compose.core.composeui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

// Native-only panels of AnimationFamilyTest (MS4-20b, docs/COMPOSE_GENERATOR_DESIGN.md §28): they have no guest copy, so they are not
// in the same-source samples directory (SameSourceFilesTest compares that directory's pairs).

private fun threeStates(step: Int): Float = when (step) {
  0 -> 0.2f
  1 -> 0.6f
  else -> 1f
}

/**
 * Compose's `interruptionSpec` rule, written out on an `Animatable` started as `animateValueAsState` starts one: each
 * new target is animated in a `launch` of a loop that is already running, so `animateTo` reads the velocity and the
 * last frame time BEFORE it cancels the running animation, and the new animation starts at the last frame's time with
 * the velocity, as the transition's does. A target that changes while the value is still moving is animated with a
 * spring, anything else with the tween. (For a Float only: `Animatable` passes the velocity as a `T`, which a Color's
 * converter clamps; the host's transition path uses `AnimationState`, which keeps the vector, MS4-20e.)
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ThreeStateInterruptionSpringPanel(step: Int) {
  val anim = remember { Animatable(threeStates(step)) }
  val channel = remember { Channel<Float>(Channel.CONFLATED) }
  SideEffect { channel.trySend(threeStates(step)) }
  LaunchedEffect(channel) {
    for (target in channel) {
      launch {
        if (target != anim.targetValue) {
          anim.animateTo(target, if (anim.isRunning) spring(visibilityThreshold = 0.01f) else tween(400, easing = LinearEasing))
        }
      }
    }
  }
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(anim.value).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}

/**
 * The same rule started the way #387's model started it: `LaunchedEffect(step)`. Changing the key cancels the
 * running `animateTo` BEFORE the new body runs, and Animatable's cancellation (`endAnimation`) resets the velocity
 * and the last frame time; so the spring starts from rest, a frame later (its play time is 0 at the next frame,
 * where the transition's is one frame in). This is the 96 ms residual of design §28.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ThreeStateInterruptionSpringRestartedPanel(step: Int) {
  val anim = remember { Animatable(threeStates(step)) }
  LaunchedEffect(step) {
    val inFlight = anim.value != anim.targetValue
    anim.animateTo(threeStates(step), if (inFlight) spring(visibilityThreshold = 0.01f) else tween(400, easing = LinearEasing))
  }
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(anim.value).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}

/**
 * What the host does for [dev.keliver.compose.core.composeui.samples.native.SameInBAndCPanel]'s alpha (U47): its own value
 * runs on its own, so a state change that leaves the alpha's target unchanged does nothing to it, as `animateFloatAsState`
 * does nothing for an unchanged target. The colour is the transition's.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SameInBAndCAlphaOnItsOwnPanel(step: Int) {
  val transition = androidx.compose.animation.core.updateTransition(step, label = "same-in-b-and-c")
  val alpha by androidx.compose.animation.core.animateFloatAsState(
    if (step == 0) 0.2f else 0.6f,
    tween(400, easing = LinearEasing),
    label = "alpha",
  )
  val color by transition.animateColor(transitionSpec = { tween(400, easing = LinearEasing) }, label = "color") {
    when (it) {
      0 -> Color(0xFF7D5260)
      1 -> Color(0xFF2E7D32)
      else -> Color(0xFF6750A4)
    }
  }
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(color, RoundedCornerShape(12.dp)))
  }
}
