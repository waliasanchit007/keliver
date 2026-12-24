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
package dev.keliver.compose.foundation.layout

import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * The guest mirror of `androidx.compose.foundation.layout.IntrinsicSize` (MS4-12): `Modifier.width(IntrinsicSize.Max)`
 * and its siblings send which intrinsic the host measures with; the host owns the measuring. Wire: the name.
 */
@Serializable(with = IntrinsicSizeCodec::class)
public enum class IntrinsicSize { Min, Max }

@dev.keliver.compose.wire.KeliverGeneratedApi
public object IntrinsicSizeCodec : JsonCodec<IntrinsicSize>("dev.keliver.compose.IntrinsicSize") {
  override fun harmless(): IntrinsicSize = IntrinsicSize.Min
  override fun toJson(value: IntrinsicSize): JsonElement = JsonPrimitive(value.name)
  override fun fromJson(json: JsonElement): IntrinsicSize = json.jsonPrimitive.content.let { name ->
    IntrinsicSize.entries.firstOrNull { it.name == name } ?: unknownForm("an IntrinsicSize '${name.take(16)}'", IntrinsicSize.Min)
  }
}
