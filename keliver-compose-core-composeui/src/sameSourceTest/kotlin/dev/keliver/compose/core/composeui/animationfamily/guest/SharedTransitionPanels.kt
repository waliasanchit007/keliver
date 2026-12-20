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
import androidx.compose.runtime.remember
import dev.keliver.compose.animation.AnimatedContent
import dev.keliver.compose.animation.AnimatedVisibility
import dev.keliver.compose.animation.SharedTransitionLayout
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

// MS4-48 slice 1's shared-element samples (docs/COMPOSE_GENERATOR_DESIGN.md §42): the native copy differs only in its imports.

private val Purple = Color(0xFF6750A4)
private val Rose = Color(0xFF7D5260)

/** Two sibling `AnimatedVisibility`s share one element: it moves and grows from the small box to the big one. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SharedElementSiblingsPanel(step: Int) {
  SharedTransitionLayout(Modifier.size(200.dp, 240.dp)) {
    Box(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
      AnimatedVisibility(
        visible = step % 2 == 0,
        enter = fadeIn(tween(300, easing = LinearEasing)),
        exit = fadeOut(tween(300, easing = LinearEasing)),
      ) {
        Box(Modifier.sharedElement(rememberSharedContentState("box"), this@AnimatedVisibility).size(64.dp).background(Purple))
      }
      AnimatedVisibility(
        visible = step % 2 == 1,
        enter = fadeIn(tween(300, easing = LinearEasing)),
        exit = fadeOut(tween(300, easing = LinearEasing)),
      ) {
        Box(Modifier.sharedElement(rememberSharedContentState("box"), this@AnimatedVisibility).size(128.dp).background(Rose))
      }
    }
  }
}

/** The same with a key that is a plain object (`remember { Any() }`): it matches by being the same object. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SharedElementObjectKeyPanel(step: Int) {
  SharedTransitionLayout(Modifier.size(200.dp, 240.dp)) {
    val key = remember { Any() }
    Box(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
      AnimatedVisibility(
        visible = step % 2 == 0,
        enter = fadeIn(tween(300, easing = LinearEasing)),
        exit = fadeOut(tween(300, easing = LinearEasing)),
      ) {
        Box(Modifier.sharedElement(rememberSharedContentState(key), this@AnimatedVisibility).size(64.dp).background(Purple))
      }
      AnimatedVisibility(
        visible = step % 2 == 1,
        enter = fadeIn(tween(300, easing = LinearEasing)),
        exit = fadeOut(tween(300, easing = LinearEasing)),
      ) {
        Box(Modifier.sharedElement(rememberSharedContentState(key), this@AnimatedVisibility).size(128.dp).background(Rose))
      }
    }
  }
}

/** A key on one side only: no match, so nothing is shared (the two boxes fade as they would without the modifier). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SharedElementOneSidedPanel(step: Int) {
  SharedTransitionLayout(Modifier.size(200.dp, 240.dp)) {
    Box(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
      AnimatedVisibility(
        visible = step % 2 == 0,
        enter = fadeIn(tween(300, easing = LinearEasing)),
        exit = fadeOut(tween(300, easing = LinearEasing)),
      ) {
        Box(Modifier.sharedElement(rememberSharedContentState("only-on-the-list-side"), this@AnimatedVisibility).size(64.dp).background(Purple))
      }
      AnimatedVisibility(
        visible = step % 2 == 1,
        enter = fadeIn(tween(300, easing = LinearEasing)),
        exit = fadeOut(tween(300, easing = LinearEasing)),
      ) {
        Box(Modifier.size(128.dp).background(Rose))
      }
    }
  }
}

/** List to detail in one `AnimatedContent`: the image of the list's row is the detail's header image. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SharedElementContentPanel(step: Int) {
  SharedTransitionLayout(Modifier.size(200.dp, 240.dp)) {
    AnimatedContent(
      targetState = step,
      transitionSpec = {
        fadeIn(tween(300, easing = LinearEasing)) togetherWith fadeOut(tween(300, easing = LinearEasing))
      },
      label = "list-to-detail",
    ) { s ->
      if (s % 2 == 0) {
        Column(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
          Box(Modifier.sharedElement(rememberSharedContentState("image"), this@AnimatedContent).size(48.dp).background(Purple))
          Box(Modifier.size(120.dp, 12.dp).background(Rose))
        }
      } else {
        Box(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
          Box(Modifier.sharedElement(rememberSharedContentState("image"), this@AnimatedContent).size(168.dp, 120.dp).background(Purple))
        }
      }
    }
  }
}

/** An `AnimatedVisibility` inside an `AnimatedContent`: the element names the OUTER scope, one step up the chain (distance 1). */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun SharedElementNestedPanel(step: Int) {
  SharedTransitionLayout(Modifier.size(200.dp, 240.dp)) {
    AnimatedContent(
      targetState = step,
      transitionSpec = {
        fadeIn(tween(300, easing = LinearEasing)) togetherWith fadeOut(tween(300, easing = LinearEasing))
      },
      label = "nested",
    ) { s ->
      AnimatedVisibility(visible = true) {
        Box(Modifier.size(200.dp, 240.dp).padding(16.dp)) {
          val size = if (s % 2 == 0) 48.dp else 128.dp
          Box(Modifier.sharedElement(rememberSharedContentState("nested"), this@AnimatedContent).size(size).background(Purple))
        }
      }
    }
  }
}
