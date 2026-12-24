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

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOut
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

// Slides with offset lambdas (docs/COMPOSE_GENERATOR_DESIGN.md §48): the native copy differs only in its imports.

/** The slides of `AnimatedVisibility`: the default offsets, integer and `Float` factors, a constant, a sum, and both axes. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SlideVisibilityPanel(step: Int) {
  val shown = step % 2 == 1
  Column(Modifier.size(200.dp, 240.dp).padding(8.dp)) {
    AnimatedVisibility(shown, enter = slideInHorizontally(tween(300, easing = LinearEasing)), exit = slideOutHorizontally(tween(300, easing = LinearEasing))) {
      Box(Modifier.size(97.dp, 30.dp).background(Color(0xFF6750A4)))
    }
    AnimatedVisibility(
      shown,
      enter = slideInHorizontally(tween(300, easing = LinearEasing)) { it },
      exit = slideOutHorizontally(tween(300, easing = LinearEasing)) { -it * 30 / 100 },
    ) {
      Box(Modifier.size(97.dp, 30.dp).background(Color(0xFF7D5260)))
    }
    AnimatedVisibility(
      shown,
      enter = slideInHorizontally(tween(300, easing = LinearEasing)) { fullWidth -> (fullWidth * 0.29f).toInt() + 7 },
      exit = slideOutHorizontally(tween(300, easing = LinearEasing)) { 60 },
    ) {
      Box(Modifier.size(101.dp, 30.dp).background(Color(0xFF386A20)))
    }
    AnimatedVisibility(
      shown,
      enter = slideInVertically(tween(300, easing = LinearEasing)) { it * 80 / 100 },
      exit = slideOutVertically(tween(300, easing = LinearEasing)) { -it - 5 },
    ) {
      Box(Modifier.size(97.dp, 31.dp).background(Color(0xFF984061)))
    }
    AnimatedVisibility(
      shown,
      enter = slideIn(tween(300, easing = LinearEasing)) { fullSize -> IntOffset(fullSize.width / 4, 10) },
      exit = slideOut(tween(300, easing = LinearEasing)) { fullSize -> IntOffset(-18, -fullSize.height / 2) },
    ) {
      Box(Modifier.size(97.dp, 31.dp).background(Color(0xFF00677D)))
    }
  }
}

/** `AnimatedContent`'s container slides with offsets, towards each side: the host calls the lambda with a negative size for some. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SlideContainerOffsetPanel(step: Int) {
  Column(Modifier.size(200.dp, 240.dp).padding(8.dp)) {
    for (
    towards in listOf(
      AnimatedContentTransitionScope.SlideDirection.Left,
      AnimatedContentTransitionScope.SlideDirection.Right,
      AnimatedContentTransitionScope.SlideDirection.Up,
      AnimatedContentTransitionScope.SlideDirection.Down,
    )
    ) {
      AnimatedContent(
        targetState = step,
        transitionSpec = {
          slideIntoContainer(towards, tween(300, easing = LinearEasing)) { it / 2 } togetherWith
            slideOutOfContainer(towards, tween(300, easing = LinearEasing)) { offsetForFullSlide -> offsetForFullSlide - offsetForFullSlide / 4 }
        },
        label = "slide",
      ) { s ->
        Box(Modifier.size(97.dp, 45.dp).background(if (s % 2 == 0) Color(0xFF6750A4) else Color(0xFF7D5260)))
      }
    }
  }
}
