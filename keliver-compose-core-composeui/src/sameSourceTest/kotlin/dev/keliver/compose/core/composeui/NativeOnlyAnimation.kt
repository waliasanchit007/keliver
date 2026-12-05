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
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Native-only panels of AnimationFamilyTest (MS4-20b, docs/COMPOSE_GENERATOR_DESIGN.md §28): they have no guest copy, so they are not
// in the same-source samples directory (SameSourceFilesTest compares that directory's pairs).

private fun threeStates(step: Int): Float = when (step) {
  0 -> 0.2f
  1 -> 0.6f
  else -> 1f
}

/** What the host runs for [dev.keliver.compose.core.composeui.samples.native.ThreeStatePanel]: `animateFloatAsState` with the same tween. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ThreeStateAsStatePanel(step: Int) {
  val alpha by animateFloatAsState(threeStates(step), tween(400, easing = LinearEasing), label = "alpha")
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(alpha).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}

/**
 * Compose's `interruptionSpec` rule, written out on an `Animatable`: a target that changes while the value is
 * still moving is animated with a spring (keeping the velocity `animateTo` carries), anything else with the tween.
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun ThreeStateInterruptionSpringPanel(step: Int) {
  val anim = remember { Animatable(threeStates(step)) }
  LaunchedEffect(step) {
    val inFlight = anim.value != anim.targetValue
    if (inFlight) {
      // (Whether the velocity is kept makes no difference to the pixels here: LaunchedEffect cancels the previous
      // animateTo before this body runs, which resets the velocity. See design §28.)
      anim.animateTo(threeStates(step), spring(visibilityThreshold = 0.01f))
    } else {
      anim.animateTo(threeStates(step), tween(400, easing = LinearEasing))
    }
  }
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Box(Modifier.size(96.dp).alpha(anim.value).background(Color(0xFF6750A4), RoundedCornerShape(12.dp)))
  }
}
