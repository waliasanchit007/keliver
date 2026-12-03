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
package dev.keliver.calls.compose.ui.geometry

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import dev.keliver.calls.runtime.InternalCallApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

// C1-lite (docs/MS4_PLAN.md, MS4-13): Offset, Size and Rect are not mirrors. The guest uses Compose's
// own androidx.compose.ui.geometry types (ui-geometry, with ui-util under it), so their arithmetic,
// constants and helpers (`lerp`, `isSpecified`, `Rect.center`, `Size.toRect()`, …) are Compose's, in
// the guest as on the host. Only their wire form is Keliver's: an array of floats, decoded by the
// host's `decodeOffset`, `decodeSize` and `decodeRect` (keliver-compose-calls-composeui).
//
// Wire: Offset `[x,y]`, Size `[width,height]`, Rect `[left,top,right,bottom]`. A float that is not
// finite is not a JSON number: NaN travels as null, infinity as the string "inf" or "-inf". The
// unspecified Offset and Size are `[null,null]` (their packed NaNs), written without reading their
// fields.

/** The wire form of an [Offset]: `[x,y]`. */
@InternalCallApi
public fun offsetWire(value: Offset): JsonElement =
  if (value == Offset.Unspecified) UNSPECIFIED_PAIR else floatsToJson(value.x, value.y)

/** The wire form of a [Size]: `[width,height]`. */
@InternalCallApi
public fun sizeWire(value: Size): JsonElement =
  if (value == Size.Unspecified) UNSPECIFIED_PAIR else floatsToJson(value.width, value.height)

/** The wire form of a [Rect]: `[left,top,right,bottom]`. */
@InternalCallApi
public fun rectWire(value: Rect): JsonElement = floatsToJson(value.left, value.top, value.right, value.bottom)

private val UNSPECIFIED_PAIR: JsonElement = JsonArray(listOf(JsonNull, JsonNull))

private fun floatsToJson(vararg floats: Float): JsonElement = JsonArray(floats.map(::floatToJson))

private fun floatToJson(f: Float): JsonElement = when {
  f.isNaN() -> JsonNull
  f == Float.POSITIVE_INFINITY -> JsonPrimitive("inf")
  f == Float.NEGATIVE_INFINITY -> JsonPrimitive("-inf")
  else -> JsonPrimitive(f)
}
