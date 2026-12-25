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
package dev.keliver.compose.ui.geometry

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import dev.keliver.calls.compose.ui.geometry.RoundRect as RecordedRoundRect
import dev.keliver.calls.runtime.cornerRadiusRecord

/*
 * Compose's `RoundRect(…)` functions that take a `CornerRadius`, with Compose's own CornerRadius: the one a screen has, because
 * `drawRoundRect` takes it. The generated functions take the recorded one. Each makes a call the values' lock already has.
 */

/** As `androidx.compose.ui.geometry.RoundRect(rect, cornerRadius)`. */
public fun RoundRect(rect: Rect, cornerRadius: CornerRadius): RecordedRoundRect =
  RecordedRoundRect(rect, cornerRadius.x, cornerRadius.y)

/** As `androidx.compose.ui.geometry.RoundRect(left, top, right, bottom, cornerRadius)`. */
public fun RoundRect(left: Float, top: Float, right: Float, bottom: Float, cornerRadius: CornerRadius): RecordedRoundRect =
  RecordedRoundRect(left, top, right, bottom, cornerRadius.x, cornerRadius.y)

/** As `androidx.compose.ui.geometry.RoundRect(rect, topLeft, topRight, bottomRight, bottomLeft)`. */
public fun RoundRect(
  rect: Rect,
  topLeft: CornerRadius = CornerRadius.Zero,
  topRight: CornerRadius = CornerRadius.Zero,
  bottomRight: CornerRadius = CornerRadius.Zero,
  bottomLeft: CornerRadius = CornerRadius.Zero,
): RecordedRoundRect = RoundRect(rect.left, rect.top, rect.right, rect.bottom, topLeft, topRight, bottomRight, bottomLeft)

/** As the constructor `androidx.compose.ui.geometry.RoundRect(left, top, right, bottom, topLeftCornerRadius, …)`. */
public fun RoundRect(
  left: Float,
  top: Float,
  right: Float,
  bottom: Float,
  topLeftCornerRadius: CornerRadius = CornerRadius.Zero,
  topRightCornerRadius: CornerRadius = CornerRadius.Zero,
  bottomRightCornerRadius: CornerRadius = CornerRadius.Zero,
  bottomLeftCornerRadius: CornerRadius = CornerRadius.Zero,
): RecordedRoundRect = RecordedRoundRect(left, top, right, bottom, 0f, 0f).copy(
  topLeftCornerRadius = cornerRadiusRecord(topLeftCornerRadius),
  topRightCornerRadius = cornerRadiusRecord(topRightCornerRadius),
  bottomRightCornerRadius = cornerRadiusRecord(bottomRightCornerRadius),
  bottomLeftCornerRadius = cornerRadiusRecord(bottomLeftCornerRadius),
)
