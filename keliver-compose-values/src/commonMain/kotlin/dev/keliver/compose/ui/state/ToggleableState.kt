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
package dev.keliver.compose.ui.state

import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/** The guest mirror of `androidx.compose.ui.state.ToggleableState` (MS4-12, `triStateToggleable`). Wire: the name. */
@Serializable(with = ToggleableStateCodec::class)
public enum class ToggleableState { On, Off, Indeterminate }

/** Compose's `ToggleableState(value: Boolean)`: `On` for true, `Off` for false. */
public fun ToggleableState(value: Boolean): ToggleableState = if (value) ToggleableState.On else ToggleableState.Off

@dev.keliver.compose.wire.KeliverGeneratedApi
public object ToggleableStateCodec : JsonCodec<ToggleableState>("dev.keliver.compose.ToggleableState") {
  override fun harmless(): ToggleableState = ToggleableState.Off
  override fun toJson(value: ToggleableState): JsonElement = JsonPrimitive(value.name)
  override fun fromJson(json: JsonElement): ToggleableState = json.jsonPrimitive.content.let { name ->
    ToggleableState.entries.firstOrNull { it.name == name } ?: unknownForm("a ToggleableState '${name.take(16)}'", ToggleableState.Off)
  }
}
