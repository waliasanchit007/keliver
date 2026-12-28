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
package dev.keliver.compose.coil.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import coil3.compose.AsyncImagePainter
import dev.keliver.compose.wire.ImageStateWire

/** What crosses of Coil's state when a screen asks for it (docs/COMPOSE_GENERATOR_DESIGN.md §50), with the guest's number of its [request]. */
internal fun AsyncImagePainter.State.toWire(request: Int?): ImageStateWire = when (this) {
  is AsyncImagePainter.State.Empty -> ImageStateWire(ImageStateWire.EMPTY, request = request)
  is AsyncImagePainter.State.Loading -> ImageStateWire(ImageStateWire.LOADING, request = request)
  is AsyncImagePainter.State.Success -> ImageStateWire(ImageStateWire.SUCCESS, width = result.image.width, height = result.image.height, request = request)
  is AsyncImagePainter.State.Error -> ImageStateWire(ImageStateWire.ERROR, message = guestImageError(result.throwable), request = request)
}

/** The texts a guest is given of a failed image ([guestImageError]). */
internal object GuestImageErrors {
  const val REFUSED = "refused"
  const val NOT_FOUND = "not found"
  const val TOO_LARGE = "too large"
  const val NETWORK = "network"
  const val NOT_AN_IMAGE = "not an image"
}

/**
 * What a guest learns of a failed image: a fixed text of its kind ([GuestImageErrors]), never the exception's message, which can name
 * an address, a port or a library's words (enough to probe the device's network).
 *
 * The kinds: an address the host would not load (no data, or keliver-image's `RefusedImages.REFUSED`), an HTTP 404 or 410, an image
 * above the host's limits (`RefusedImages.TOO_LARGE`), what Coil's decoders and fetchers fail with (an `IllegalStateException` or
 * `IllegalArgumentException`: no decoder or fetcher for it, a broken image), and anything else: any other HTTP answer, and a failure
 * of the network, whose type depends on the platform's HTTP library (Ktor's Darwin errors are no okio `IOException`).
 * keliver-image's messages begin with those two prefixes; this side matches the text, as it does not depend on keliver-image.
 */
internal fun guestImageError(throwable: Throwable): String {
  val message = throwable.message.orEmpty()
  return when {
    throwable is coil3.request.NullRequestDataException -> GuestImageErrors.REFUSED
    message.startsWith("the image is not loaded (refused): ") -> GuestImageErrors.REFUSED
    message.startsWith("the image is not loaded (too large): ") -> GuestImageErrors.TOO_LARGE
    throwable is coil3.network.HttpException ->
      if (throwable.response.code == 404 || throwable.response.code == 410) GuestImageErrors.NOT_FOUND else GuestImageErrors.NETWORK
    throwable is IllegalStateException || throwable is IllegalArgumentException -> GuestImageErrors.NOT_AN_IMAGE
    isPlatformDecodeFailure(throwable) -> GuestImageErrors.NOT_AN_IMAGE
    else -> GuestImageErrors.NETWORK
  }
}

/**
 * Whether [throwable] is the platform decoder's own failure to read an image: Android's `ImageDecoder.DecodeException` (an
 * `IOException`, which Coil's decoder for an image in the disk cache throws on Android 10 and later). None elsewhere.
 */
internal expect fun isPlatformDecodeFailure(throwable: Throwable): Boolean

/** What Coil said about the image a widget shows, and which of the guest's requests ([request], §50) it answers. */
internal class ImageReports {
  private var model: Any? = null
  private var request: Int? = null

  /** The states of the current model since its load began, each with the event it went out by: a `loading`, then how it ended. */
  private val told = mutableListOf<Pair<ImageStateWire, (ImageStateWire) -> Unit>>()

  fun send(state: AsyncImagePainter.State, event: (ImageStateWire) -> Unit) {
    val wire = state.toWire(request)
    if (state is AsyncImagePainter.State.Empty || state is AsyncImagePainter.State.Loading) {
      told.clear()
    } else {
      // Without an `onLoading` nothing says that a load began: an end replaces the one before, however that one ended.
      told.removeAll { it.first.state == ImageStateWire.SUCCESS || it.first.state == ImageStateWire.ERROR }
    }
    told += wire to event
    event(wire)
  }

  /**
   * The widget now shows [newModel], the guest's request [newRequest] (null: from a guest that asks for no state, or an older one).
   * True when Coil will say nothing about that request: the model changed and came back before the host drew, so its image was never
   * another one, and the guest waits for what it has already been told of the request before ([repeat]).
   */
  fun show(newModel: Any?, newRequest: Int?): Boolean {
    val same = newModel == model
    if (!same) told.clear()
    model = newModel
    val before = request
    if (newRequest != null) request = newRequest
    return same && before != null && before != request
  }

  /** Tells the guest the image's states again, as the current request's. */
  fun repeat() {
    for (i in told.indices) {
      val (wire, event) = told[i]
      val again = ImageStateWire(wire.state, wire.width, wire.height, wire.message, request)
      told[i] = again to event
      event(again)
    }
  }
}

/** The [ImageReports] of a widget; called before `AsyncImage`, whose callbacks may report while its effects run. */
@Composable
internal fun rememberReports(model: Any?, request: Int?): ImageReports {
  val reports = remember { ImageReports() }
  if (reports.show(model, request)) SideEffect { reports.repeat() }
  return reports
}
