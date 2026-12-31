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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.keliver.coil3.Image
import dev.keliver.coil3.request.ErrorResult
import dev.keliver.coil3.request.SuccessResult
import dev.keliver.compose.wire.ImageStateWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.eventIsAReport

/**
 * Coil's `AsyncImagePainter`, for the [State] that `AsyncImage`'s `onState`, `onLoading`, `onSuccess` and `onError` give
 * (docs/COMPOSE_GENERATOR_DESIGN.md §50). The painter itself loads and draws on the host, so there is no `rememberAsyncImagePainter`
 * in a guest: `AsyncImage` takes the same model and painters.
 */
public class AsyncImagePainter private constructor() {
  /** The state of the image, as the host reported it, a message later than the picture shows it. */
  public sealed interface State {
    /** Coil's painter is the host's: the size of a loaded image is `result.image`'s. */
    @Deprecated(
      "Keliver: the painter is the host's, which draws the image: a guest has none to give. The size of a loaded image is " +
        "`result.image.width` and `result.image.height` of State.Success; to draw it, call AsyncImage with the same model.",
      level = DeprecationLevel.ERROR,
    )
    public val painter: Nothing
      get() = throw UnsupportedOperationException()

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

/** The number of the image's request: one more for every [model] that differs from the one before. */
@Composable
internal fun rememberRequest(model: String?): Int {
  val requests = remember { intArrayOf(0) }
  return remember(model) { ++requests[0] }
}

/**
 * The state an event carried, when it is a [T] of the guest's [current] request; null (and the handler is not called) for another
 * state, such as one of a newer host, and for one of an earlier request, whose model the screen has left. A host built before the
 * number sends none, and its states are all given.
 */
@OptIn(KeliverGeneratedApi::class)
internal inline fun <reified T : AsyncImagePainter.State> ImageStateWire.toEventValue(current: Int): T? {
  eventIsAReport()
  return if (request != null && request != current) null else toState() as? T
}

internal fun ImageStateWire.toState(): AsyncImagePainter.State? = when (state) {
  ImageStateWire.EMPTY -> AsyncImagePainter.State.Empty
  ImageStateWire.LOADING -> AsyncImagePainter.State.Loading()
  ImageStateWire.SUCCESS -> AsyncImagePainter.State.Success(SuccessResult(Image(width, height)))
  ImageStateWire.ERROR -> AsyncImagePainter.State.Error(ErrorResult(message))
  else -> null
}
