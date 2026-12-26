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
package dev.keliver.image

import coil3.PlatformContext
import okio.BufferedSource
import okio.FileSystem
import okio.Path
import okio.SYSTEM
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data

/** Coil's Skia decoder unpacks the whole image, then draws it at the size asked for: 200 MB for a moment at this bound. */
internal actual val platformMaxSourcePixels: Long = 50_000_000L

internal actual fun imageSizeOf(source: BufferedSource): SourceSize? {
  val data = Data.makeFromBytes(source.readByteArray())
  return try {
    val codec = Codec.makeFromData(data)
    try {
      SourceSize(codec.width, codec.height)
    } finally {
      codec.close()
    }
  } catch (_: IllegalArgumentException) {
    null // Not one of Skia's formats (an SVG, or no image at all): the decoder that knows it, or the usual error.
  } finally {
    data.close()
  }
}

internal actual fun guestImageDirectory(context: PlatformContext): Path = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "keliver_image_cache"
