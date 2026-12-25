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
package dev.keliver.compose.core.composeui.gestures.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.gestures.rememberTransformableState
import dev.keliver.compose.foundation.gestures.transformable
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

// `transformable(canPan = …)` (docs/COMPOSE_GENERATOR_DESIGN.md §49): the native copy differs only in its imports.

/** The usual photo viewer: a picture that is not zoomed leaves one finger to the pager; a zoomed one takes it. */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun ZoomInPager(log: MutableList<String>) {
  val pager = rememberPagerState { 3 }
  val page = pager.currentPage
  SideEffect { log += "page $page" }
  HorizontalPager(pager, Modifier.size(200.dp)) { shown ->
    var scale by remember { mutableFloatStateOf(1f) }
    val state = rememberTransformableState { zoom, pan, _ ->
      scale *= zoom
      log += if (pan.x == 0f && pan.y == 0f) "zoom $shown" else "pan $shown ${pan.x},${pan.y}"
    }
    Box(
      Modifier.fillMaxSize()
        .background(if (shown == 0) Color(0xFFE8DEF8) else Color(0xFFFFD8E4))
        .transformable(state = state, canPan = { scale > 1f }),
    )
  }
}

/** A pan to the right only: the answer depends on the direction. */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun RightwardPan(log: MutableList<String>) {
  val state = rememberTransformableState { _, pan, _ -> log += "pan ${pan.x},${pan.y}" }
  Box(
    Modifier.size(200.dp)
      .background(Color(0xFFE8DEF8))
      .transformable(state = state, canPan = { it.x > 0f }),
  )
}
