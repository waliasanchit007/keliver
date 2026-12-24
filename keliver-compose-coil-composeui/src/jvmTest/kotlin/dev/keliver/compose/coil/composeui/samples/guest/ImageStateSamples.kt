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
package dev.keliver.compose.coil.composeui.samples.guest

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.coil3.compose.AsyncImage
import dev.keliver.coil3.compose.AsyncImagePainter
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

// An image's state (docs/COMPOSE_GENERATOR_DESIGN.md §50): the guest copy differs only in its imports.

/** Every state, as a screen reads it. */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun AsyncImageOnState(model: String, log: MutableList<String>) {
  AsyncImage(
    model = model,
    contentDescription = "An image",
    onState = { state ->
      log += when (state) {
        is AsyncImagePainter.State.Empty -> "empty"
        is AsyncImagePainter.State.Loading -> "loading"
        is AsyncImagePainter.State.Success -> "success ${state.result.image.width}x${state.result.image.height}"
        is AsyncImagePainter.State.Error -> "error ${state.result.throwable.message}"
      }
    },
  )
}

/** The three callbacks, with an error painter beside them. */
@Suppress("ktlint:compose:modifier-missing-check", "ktlint:compose:mutable-params-check")
@Composable
fun AsyncImageCallbacks(model: String, log: MutableList<String>) {
  AsyncImage(
    model = model,
    contentDescription = "An image",
    onLoading = { log += "loading" },
    onSuccess = { log += "success ${it.result.image.width}" },
    onError = { log += "error ${it.result.throwable.message}" },
  )
}

/** A mark that is drawn while the image loads and goes when it is there, or turns to another when it failed. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AsyncImageWithAMark(model: String) {
  var state by remember { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
  Box(Modifier.size(100.dp)) {
    AsyncImage(model = model, contentDescription = "An image", modifier = Modifier.size(100.dp), onState = { state = it })
    when (state) {
      is AsyncImagePainter.State.Success -> Unit
      is AsyncImagePainter.State.Error -> Box(Modifier.size(20.dp).background(Color(0xFFCC3333)))
      else -> Box(Modifier.size(20.dp).background(Color(0xFF999999)))
    }
  }
}
