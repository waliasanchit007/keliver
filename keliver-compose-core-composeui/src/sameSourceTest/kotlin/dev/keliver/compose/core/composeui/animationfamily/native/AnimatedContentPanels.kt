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
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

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

/**
 * `AnimatedContent` whose content keeps HOST state: a scrolled column (scrolled once the content has composed) and an
 * infinite alpha pulse. The leaving content must keep both through its exit (review of #415, H1).
 */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimatedContentHostStatePanel(step: Int) {
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    AnimatedContent(
      targetState = step,
      transitionSpec = { fadeIn(tween(300, easing = LinearEasing)) togetherWith fadeOut(tween(300, easing = LinearEasing)) },
      label = "host-state",
    ) { s ->
      val infinite = rememberInfiniteTransition(label = "pulse")
      val alpha by infinite.animateFloat(0.3f, 1f, infiniteRepeatable(tween(400, easing = LinearEasing), RepeatMode.Reverse), label = "alpha")
      val scroll = rememberScrollState()
      // Only the first content scrolls (B must not send a command of its own, or a batch follows the change).
      LaunchedEffect(Unit) { if (s == 0) scroll.scrollTo(60) }
      Column(Modifier.size(96.dp, 120.dp).verticalScroll(scroll).alpha(alpha)) {
        repeat(6) { Box(Modifier.size(96.dp, 40.dp).background(colorOf(s + it))) }
      }
    }
  }
}

/** `AnimatedContent` with a modifier, a content alignment and a content of several children (it lays them out as a Box). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimatedContentSeveralChildrenPanel(step: Int) {
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    AnimatedContent(
      targetState = step,
      modifier = Modifier.size(120.dp).background(Color(0xFFE0E0E0)),
      contentAlignment = Alignment.Center,
      label = "several",
    ) { s ->
      Box(Modifier.size(60.dp).background(colorOf(s)))
      Box(Modifier.size(30.dp).background(colorOf(s + 1)))
    }
  }
}

/** Counts how often a content starts and is disposed, in state the test owns (A to B to A, review of #415, M3). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimatedContentEffectsPanel(step: Int, starts: MutableIntState, disposes: MutableIntState) {
  Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
    AnimatedContent(
      targetState = step,
      transitionSpec = { fadeIn(tween(300, easing = LinearEasing)) togetherWith fadeOut(tween(300, easing = LinearEasing)) },
      label = "effects",
    ) { s ->
      DisposableEffect(Unit) {
        starts.intValue++
        onDispose { disposes.intValue++ }
      }
      Box(Modifier.size(96.dp).background(colorOf(s)))
    }
  }
}
