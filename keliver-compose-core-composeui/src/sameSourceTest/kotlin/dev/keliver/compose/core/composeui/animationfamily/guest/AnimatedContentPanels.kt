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
import dev.keliver.compose.animation.AnimatedContent
import dev.keliver.compose.animation.AnimatedContentTransitionScope
import dev.keliver.compose.animation.Crossfade
import dev.keliver.compose.animation.SizeTransform
import dev.keliver.compose.animation.core.LinearEasing
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.fadeIn
import dev.keliver.compose.animation.fadeOut
import dev.keliver.compose.animation.togetherWith
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

// MS4-20c's AnimatedContent and Crossfade samples (docs/COMPOSE_GENERATOR_DESIGN.md §36): the native copy differs only in its imports.

private fun colorOf(step: Int): Color = when (step % 3) {
  0 -> Color(0xFF6750A4)
  1 -> Color(0xFF7D5260)
  else -> Color(0xFF386A20)
}

/** `AnimatedContent` with Compose's default transition (a fade and scale in after a fade out). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimatedContentDefaultPanel(step: Int) {
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    AnimatedContent(targetState = step, label = "default") { s ->
      Box(Modifier.size(96.dp).background(colorOf(s)))
    }
  }
}

/** `AnimatedContent` sliding the new content in from the right while the old slides out to the left, a linear 300 ms. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimatedContentSlidePanel(step: Int) {
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    AnimatedContent(
      targetState = step,
      transitionSpec = {
        slideIntoContainer(AnimatedContentTransitionScope.SlideDirection.Left, tween(300, easing = LinearEasing)) togetherWith
          slideOutOfContainer(AnimatedContentTransitionScope.SlideDirection.Left, tween(300, easing = LinearEasing))
      },
      label = "slide",
    ) { s ->
      Box(Modifier.size(96.dp).background(colorOf(s)))
    }
  }
}

/** `AnimatedContent` whose contents differ in size, with a `SizeTransform` of one linear spec and the default fade. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimatedContentSizePanel(step: Int) {
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    AnimatedContent(
      targetState = step,
      transitionSpec = {
        (
          fadeIn(tween(300, easing = LinearEasing)) togetherWith
            fadeOut(tween(300, easing = LinearEasing))
          ).using(SizeTransform(clip = false) { _, _ -> tween(300, easing = LinearEasing) })
      },
      label = "size",
    ) { s ->
      if (s % 2 == 0) Box(Modifier.size(96.dp).background(colorOf(s))) else Box(Modifier.size(140.dp, 60.dp).background(colorOf(s)))
    }
  }
}

/** `Crossfade`, a linear 300 ms. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun CrossfadePanel(step: Int) {
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    Crossfade(targetState = step, animationSpec = tween(300, easing = LinearEasing), label = "fade") { s ->
      Box(Modifier.size(96.dp).background(colorOf(s)))
    }
  }
}
