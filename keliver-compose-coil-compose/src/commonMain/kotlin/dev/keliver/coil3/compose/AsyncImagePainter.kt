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
package dev.keliver.coil3.compose

import dev.keliver.coil3.Image
import dev.keliver.coil3.request.ErrorResult
import dev.keliver.coil3.request.SuccessResult
import dev.keliver.compose.wire.ImageStateWire

/**
 * Coil's `AsyncImagePainter`, for the [State] that `AsyncImage`'s `onState`, `onLoading`, `onSuccess` and `onError` give
 * (docs/COMPOSE_GENERATOR_DESIGN.md §50). The painter itself loads and draws on the host, so there is no `rememberAsyncImagePainter`
 * in a guest: `AsyncImage` takes the same model and painters.
 */
public class AsyncImagePainter private constructor() {
  /**
   * The state of the image, as the host reported it, a message later than the picture shows it. Coil's `State.painter` is the host's
   * and is not here: the size of a loaded image is `result.image`'s.
   */
  public sealed interface State {
    /** Nothing was asked for yet. */
    public object Empty : State {
      override fun toString(): String = "Empty"
    }

    /** The image is loading. */
    public class Loading internal constructor() : State {
      override fun toString(): String = "Loading"
    }

    /** The image is on the screen. */
    public class Success internal constructor(public val result: SuccessResult) : State {
      override fun toString(): String = "Success(result=$result)"
    }

    /** The image could not be loaded. */
    public class Error internal constructor(public val result: ErrorResult) : State {
      override fun toString(): String = "Error(result=$result)"
    }
  }
}

/** The state an event carried, when it is a [T]; null (and the handler is not called) for another, such as one of a newer host. */
internal inline fun <reified T : AsyncImagePainter.State> ImageStateWire.toEventValue(): T? = toState() as? T

internal fun ImageStateWire.toState(): AsyncImagePainter.State? = when (state) {
  ImageStateWire.EMPTY -> AsyncImagePainter.State.Empty
  ImageStateWire.LOADING -> AsyncImagePainter.State.Loading()
  ImageStateWire.SUCCESS -> AsyncImagePainter.State.Success(SuccessResult(Image(width, height)))
  ImageStateWire.ERROR -> AsyncImagePainter.State.Error(ErrorResult(message))
  else -> null
}
