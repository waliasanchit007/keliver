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

import coil3.compose.AsyncImagePainter
import dev.keliver.compose.wire.ImageStateWire

/** What crosses of Coil's state when a screen asks for it (docs/COMPOSE_GENERATOR_DESIGN.md §50). */
internal fun AsyncImagePainter.State.toWire(): ImageStateWire = when (this) {
  is AsyncImagePainter.State.Empty -> ImageStateWire(ImageStateWire.EMPTY)
  is AsyncImagePainter.State.Loading -> ImageStateWire(ImageStateWire.LOADING)
  is AsyncImagePainter.State.Success -> ImageStateWire(ImageStateWire.SUCCESS, width = result.image.width, height = result.image.height)
  is AsyncImagePainter.State.Error -> ImageStateWire(ImageStateWire.ERROR, message = result.throwable.message ?: result.throwable::class.simpleName)
}
