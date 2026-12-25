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
package dev.keliver.compose.material3

import androidx.compose.runtime.Immutable
import dev.keliver.compose.ui.window.flags
import dev.keliver.compose.ui.window.knownFlags
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject

/**
 * The guest mirror of `androidx.compose.material3.ModalBottomSheetProperties`, with the constructor Compose has on every platform
 * (Android's own arguments are not in it).
 * Wire: an object with the values that are not Compose's defaults: `{"back":false,"outside":false}`.
 */
@Immutable
@Serializable(with = ModalBottomSheetPropertiesCodec::class)
public class ModalBottomSheetProperties(
  public val shouldDismissOnBackPress: Boolean = true,
  public val shouldDismissOnClickOutside: Boolean = true,
) {
  override fun equals(other: Any?): Boolean = other is ModalBottomSheetProperties &&
    other.shouldDismissOnBackPress == shouldDismissOnBackPress &&
    other.shouldDismissOnClickOutside == shouldDismissOnClickOutside

  override fun hashCode(): Int = 31 * shouldDismissOnBackPress.hashCode() + shouldDismissOnClickOutside.hashCode()

  override fun toString(): String =
    "ModalBottomSheetProperties(shouldDismissOnBackPress=$shouldDismissOnBackPress, shouldDismissOnClickOutside=$shouldDismissOnClickOutside)"
}

@KeliverGeneratedApi
public object ModalBottomSheetPropertiesCodec : JsonCodec<ModalBottomSheetProperties>("dev.keliver.compose.ModalBottomSheetProperties") {
  override fun harmless(): ModalBottomSheetProperties = ModalBottomSheetProperties()

  override fun toJson(value: ModalBottomSheetProperties): JsonElement = flags(
    Triple("back", value.shouldDismissOnBackPress, true),
    Triple("outside", value.shouldDismissOnClickOutside, true),
  )

  override fun fromJson(json: JsonElement): ModalBottomSheetProperties {
    val flags = json.jsonObject.knownFlags("ModalBottomSheetProperties", "back", "outside")
    return ModalBottomSheetProperties(flags["back"] ?: true, flags["outside"] ?: true)
  }
}
