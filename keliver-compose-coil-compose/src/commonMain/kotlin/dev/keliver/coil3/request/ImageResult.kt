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
package dev.keliver.coil3.request

import dev.keliver.coil3.Image

/** Coil's `SuccessResult`, as far as a guest sees it (docs/COMPOSE_GENERATOR_DESIGN.md §50): the request and the cache keys stay on the host. */
public class SuccessResult internal constructor(public val image: Image) {
  @Deprecated(NO_REQUEST, level = DeprecationLevel.ERROR)
  public val request: Nothing
    get() = throw UnsupportedOperationException()

  @Deprecated(
    "Keliver: where the host found the image (its memory, its disk or the network) does not cross to the guest. Leave the test out.",
    level = DeprecationLevel.ERROR,
  )
  public val dataSource: Nothing
    get() = throw UnsupportedOperationException()

  override fun toString(): String = "SuccessResult(image=$image)"
}

/** Coil's `ErrorResult`, as far as a guest sees it (docs/COMPOSE_GENERATOR_DESIGN.md §50). */
public class ErrorResult internal constructor(message: String?) {
  /**
   * Why the image failed: an exception of the guest's own whose message is, from a 0.5 host, one fixed text of the failure's kind:
   * `refused`, `not found`, `too large`, `network` or `not an image` (docs/DEVICE_HOST.md, "Images"). Never the host's exception's
   * message; its class, its stack and its cause do not cross either: `throwable.cause` is always null.
   */
  public val throwable: Throwable by lazy(LazyThreadSafetyMode.NONE) { ImageLoadException(message) }

  @Deprecated(NO_REQUEST, level = DeprecationLevel.ERROR)
  public val request: Nothing
    get() = throw UnsupportedOperationException()

  override fun toString(): String = "ErrorResult(throwable=$throwable)"
}

private const val NO_REQUEST =
  "Keliver: the request is the host's and does not cross to the guest. Use the model you passed to AsyncImage: " +
    "a state of an earlier model is not given to the handler."

private class ImageLoadException(message: String?) : Exception(message)
