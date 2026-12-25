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
package dev.keliver.compose.ui.text.font

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlin.jvm.JvmInline
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/** MS4-49b: the guest mirror of `androidx.compose.ui.text.font.FontSynthesis`. Wire: 0 None, 1 All, 2 Weight, 3 Style. */
@Immutable
@JvmInline
public value class FontSynthesis internal constructor(public val value: Int) {
  public companion object {
    @Stable public val None: FontSynthesis = FontSynthesis(0)

    @Stable public val All: FontSynthesis = FontSynthesis(1)

    @Stable public val Weight: FontSynthesis = FontSynthesis(2)

    @Stable public val Style: FontSynthesis = FontSynthesis(3)
  }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object FontSynthesisCodec {
  public fun toJson(value: FontSynthesis): JsonElement = JsonPrimitive(value.value)
  public fun fromJson(json: JsonElement): FontSynthesis = FontSynthesis(json.jsonPrimitive.int)
}
