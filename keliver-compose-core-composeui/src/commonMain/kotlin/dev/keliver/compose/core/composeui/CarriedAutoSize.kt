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
@file:OptIn(KeliverGeneratedApi::class, RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ui.text.TextStyle as K_TextStyle
import dev.keliver.compose.wire.CallRecordWire
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The `autoSize` a guest sent inside a text's [style] (docs/COMPOSE_GENERATOR_DESIGN.md §61), or null: Compose's default, no auto-sizing. One
 * this host cannot make is reported and left out, as any call record is ([replayAs]). So is one with a size in `em`: Compose makes it, and
 * throws when it lays the text out, unless the text's own size is in `sp`. The generated renderers call this.
 */
@Composable
internal fun carriedAutoSize(style: K_TextStyle?): TextAutoSize? {
  val call = style?.carried?.get("autoSize") ?: return null
  if (call.hasEm()) {
    reportMismatchOnce("an `autoSize` with a size in `em`; the text keeps its style's size (use `sp`)")
    return null
  }
  return CallRecordWire(call).replayAs<TextAutoSize>()
}

/** Whether a size in a recorded call is in `em` (`"1.5em"`, `TextUnitCodec`). */
private fun JsonElement.hasEm(): Boolean = when (this) {
  is JsonObject -> values.any { it.hasEm() }
  is JsonArray -> any { it.hasEm() }
  is JsonPrimitive -> isString && content.endsWith("em")
}
