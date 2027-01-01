/*
 * Copyright (C) 2027 Keliver contributors.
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
package dev.keliver.compose.core.composeui

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

internal actual fun decodePicture(bytes: ByteArray, pixels: Int): ImageBitmap? {
  // The platform's own reading of the size, before it takes memory for it: the same as ours, or nothing.
  val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
  if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outWidth.toLong() * bounds.outHeight != pixels.toLong()) return null
  val options = BitmapFactory.Options().apply { inScaled = false }
  return try {
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
  } catch (_: OutOfMemoryError) {
    null
  }
}
