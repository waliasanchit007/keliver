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
@file:OptIn(ExperimentalCoilApi::class)

package dev.keliver.image

import android.graphics.BitmapFactory
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.network.NetworkClient
import coil3.network.okhttp.asNetworkClient
import okhttp3.OkHttpClient
import okio.BufferedSource
import okio.Path
import okio.Path.Companion.toOkioPath

/**
 * Android's decoder samples while it reads, so a large image costs about what is drawn of it: the bound is on the work, not the memory.
 * A photo of 200 megapixels (16,320 x 12,240) is within it.
 */
internal actual val platformMaxSourcePixels: Long = 210_000_000L

internal actual fun imageSizeOf(source: BufferedSource): SourceSize? {
  val header = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeStream(source.inputStream(), null, header)
  // -1: not one of the platform's formats (an SVG, or no image at all).
  return if (header.outWidth > 0 && header.outHeight > 0) SourceSize(header.outWidth, header.outHeight) else null
}

internal actual fun guestImageDirectory(context: PlatformContext): Path = context.cacheDir.resolve("keliver_image_cache").toOkioPath()

internal actual fun guestNetworkClient(followRedirects: Boolean): NetworkClient =
  OkHttpClient.Builder().followRedirects(followRedirects).followSslRedirects(followRedirects).build().asNetworkClient()
