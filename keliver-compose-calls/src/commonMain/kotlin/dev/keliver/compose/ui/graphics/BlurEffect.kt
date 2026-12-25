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
package dev.keliver.compose.ui.graphics

import dev.keliver.calls.compose.ui.graphics.BlurEffect as RecordedBlurEffect
import dev.keliver.calls.runtime.tileModeRecord

/*
 * Compose's `BlurEffect(…)` with the `TileMode` a screen has (a gradient's too). The generated functions take the recorded one.
 */

/** As `androidx.compose.ui.graphics.BlurEffect(radiusX, radiusY, edgeTreatment)`. */
public fun BlurEffect(radiusX: Float, radiusY: Float, edgeTreatment: TileMode = TileMode.Clamp): RecordedBlurEffect =
  RecordedBlurEffect(radiusX, radiusY, tileModeRecord(edgeTreatment))

/** As the constructor `androidx.compose.ui.graphics.BlurEffect(renderEffect, radiusX, radiusY, edgeTreatment)`. */
public fun BlurEffect(
  renderEffect: RenderEffect?,
  radiusX: Float,
  radiusY: Float = radiusX,
  edgeTreatment: TileMode = TileMode.Clamp,
): RecordedBlurEffect = RecordedBlurEffect(renderEffect, radiusX, radiusY, tileModeRecord(edgeTreatment))
