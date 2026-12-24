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
  override fun toString(): String = "SuccessResult(image=$image)"
}

/** Coil's `ErrorResult`, as far as a guest sees it (docs/COMPOSE_GENERATOR_DESIGN.md §50). */
public class ErrorResult internal constructor(message: String?) {
  /** Why the image failed: an exception of the guest's own with the host's message (`HTTP 404`). The host's class and stack do not cross. */
  public val throwable: Throwable by lazy(LazyThreadSafetyMode.NONE) { ImageLoadException(message) }

  override fun toString(): String = "ErrorResult(throwable=$throwable)"
}

private class ImageLoadException(message: String?) : Exception(message)
