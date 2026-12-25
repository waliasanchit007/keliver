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
package dev.keliver.compose.coil.composeui.samples.native

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

// MS4-05b: coil's own same-source set (the native copy; samples/guest/CoilSamples.kt is the same text with
// the guest API's imports). The image comes from CoilSameSourceTest's fake image loader.

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AsyncImageDefaults() {
  AsyncImage(model = "fake://image", contentDescription = "A fake image")
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AsyncImageExplicit() {
  AsyncImage(
    model = "fake://image",
    contentDescription = "A fake image, cropped",
    modifier = Modifier.size(120.dp, 90.dp),
    alignment = Alignment.TopStart,
    contentScale = ContentScale.Crop,
    alpha = 0.5f,
    colorFilter = ColorFilter.tint(Color(0xFF3366CC), BlendMode.Modulate),
    filterQuality = FilterQuality.None,
    clipToBounds = false,
  )
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AsyncImageWithPainterSlotsDefaults() {
  AsyncImage(model = "fake://image", contentDescription = "A fake image", placeholder = null, error = null)
}

// The fake image loader answers only fake://image: this model fails, so the error painter is drawn.
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AsyncImageWithPainterSlotsFailing() {
  AsyncImage(
    model = "fake://missing",
    contentDescription = "A missing image",
    modifier = Modifier.size(90.dp, 120.dp),
    placeholder = ColorPainter(Color(0xFF999999)),
    error = ColorPainter(Color(0xFFCC3333)),
  )
}

// MS4-08: without a model Coil draws the fallback, whose default is the error painter; an explicit null draws nothing.
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AsyncImageWithoutModel() {
  AsyncImage(model = null, contentDescription = "No image", modifier = Modifier.size(90.dp, 120.dp), placeholder = null, error = ColorPainter(Color(0xFFCC3333)))
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AsyncImageWithoutModelFallbackNull() {
  AsyncImage(model = null, contentDescription = "No image", modifier = Modifier.size(90.dp, 120.dp), placeholder = null, error = ColorPainter(Color(0xFFCC3333)), fallback = null)
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AsyncImageWithoutModelOwnFallback() {
  AsyncImage(model = null, contentDescription = "No image", modifier = Modifier.size(90.dp, 120.dp), placeholder = null, error = ColorPainter(Color(0xFFCC3333)), fallback = ColorPainter(Color(0xFF3366CC)))
}

@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AsyncImageWithPainterSlotsExplicit() {
  AsyncImage(
    model = "fake://image",
    contentDescription = "A fake image, fitted",
    modifier = Modifier.size(90.dp, 120.dp),
    placeholder = ColorPainter(Color(0xFF999999)),
    error = ColorPainter(Color(0xFFCC3333)),
    alignment = Alignment.BottomEnd,
    contentScale = ContentScale.FillBounds,
    alpha = 0.75f,
    colorFilter = ColorFilter.tint(Color(0xFF33CC66), BlendMode.Multiply),
    filterQuality = FilterQuality.High,
    clipToBounds = true,
  )
}
