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
package dev.keliver.compose.ui.window

import androidx.compose.runtime.Immutable
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The guest mirror of `androidx.compose.ui.window.DialogProperties`, with the constructor Compose has on every platform (Android's
 * `securePolicy` and `decorFitsSystemWindows` are not in it). `usePlatformDefaultWidth = false` lets the content be as wide as the window.
 * Wire: an object with the values that are not Compose's defaults: `{"back":false,"outside":false,"width":false}`.
 */
@Immutable
@Serializable(with = DialogPropertiesCodec::class)
public class DialogProperties(
  public val dismissOnBackPress: Boolean = true,
  public val dismissOnClickOutside: Boolean = true,
  public val usePlatformDefaultWidth: Boolean = true,
) {
  override fun equals(other: Any?): Boolean = other is DialogProperties &&
    other.dismissOnBackPress == dismissOnBackPress &&
    other.dismissOnClickOutside == dismissOnClickOutside &&
    other.usePlatformDefaultWidth == usePlatformDefaultWidth

  override fun hashCode(): Int =
    31 * (31 * dismissOnBackPress.hashCode() + dismissOnClickOutside.hashCode()) + usePlatformDefaultWidth.hashCode()

  override fun toString(): String =
    "DialogProperties(dismissOnBackPress=$dismissOnBackPress, dismissOnClickOutside=$dismissOnClickOutside, usePlatformDefaultWidth=$usePlatformDefaultWidth)"
}

/**
 * The guest mirror of `androidx.compose.ui.window.PopupProperties`, with the constructor Compose has on every platform.
 * Wire: an object with the values that are not Compose's defaults: `{"focusable":true,"back":false,"outside":false,"clip":false}`.
 */
@Immutable
@Serializable(with = PopupPropertiesCodec::class)
public class PopupProperties internal constructor(
  public val focusable: Boolean,
  public val dismissOnBackPress: Boolean,
  public val dismissOnClickOutside: Boolean,
  public val clippingEnabled: Boolean,
  /** True for [HostDefaultPopupProperties] alone, which no value an app writes is equal to. */
  internal val hostDefault: Boolean,
) {
  public constructor(
    focusable: Boolean = false,
    dismissOnBackPress: Boolean = true,
    dismissOnClickOutside: Boolean = true,
    clippingEnabled: Boolean = true,
  ) : this(focusable, dismissOnBackPress, dismissOnClickOutside, clippingEnabled, hostDefault = false)

  override fun equals(other: Any?): Boolean = other is PopupProperties &&
    other.hostDefault == hostDefault &&
    other.focusable == focusable &&
    other.dismissOnBackPress == dismissOnBackPress &&
    other.dismissOnClickOutside == dismissOnClickOutside &&
    other.clippingEnabled == clippingEnabled

  override fun hashCode(): Int =
    31 * (31 * (31 * focusable.hashCode() + dismissOnBackPress.hashCode()) + dismissOnClickOutside.hashCode()) + clippingEnabled.hashCode()

  override fun toString(): String =
    "PopupProperties(focusable=$focusable, dismissOnBackPress=$dismissOnBackPress, dismissOnClickOutside=$dismissOnClickOutside, clippingEnabled=$clippingEnabled)"
}

/**
 * The value a `DropdownMenu`'s `properties` has when the screen leaves it out: Compose's own default, which is internal
 * (`DefaultMenuProperties`) and may differ by platform. Never sent: the stub sends null for it, and the host then leaves the argument
 * out of its call. A value a screen writes is always sent, `PopupProperties(focusable = true)` too. Its fields are what Compose
 * 1.12's default has on Android and iOS, for a component that reads them.
 */
@KeliverGeneratedApi
public val HostDefaultPopupProperties: PopupProperties =
  PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true, clippingEnabled = true, hostDefault = true)

@KeliverGeneratedApi
public object DialogPropertiesCodec : JsonCodec<DialogProperties>("dev.keliver.compose.DialogProperties") {
  override fun harmless(): DialogProperties = DialogProperties()

  override fun toJson(value: DialogProperties): JsonElement = flags(
    Triple("back", value.dismissOnBackPress, true),
    Triple("outside", value.dismissOnClickOutside, true),
    Triple("width", value.usePlatformDefaultWidth, true),
  )

  override fun fromJson(json: JsonElement): DialogProperties {
    val flags = json.jsonObject.knownFlags("DialogProperties", "back", "outside", "width")
    return DialogProperties(flags["back"] ?: true, flags["outside"] ?: true, flags["width"] ?: true)
  }
}

@KeliverGeneratedApi
public object PopupPropertiesCodec : JsonCodec<PopupProperties>("dev.keliver.compose.PopupProperties") {
  override fun harmless(): PopupProperties = PopupProperties()

  override fun toJson(value: PopupProperties): JsonElement = flags(
    Triple("focusable", value.focusable, false),
    Triple("back", value.dismissOnBackPress, true),
    Triple("outside", value.dismissOnClickOutside, true),
    Triple("clip", value.clippingEnabled, true),
  )

  override fun fromJson(json: JsonElement): PopupProperties {
    val flags = json.jsonObject.knownFlags("PopupProperties", "focusable", "back", "outside", "clip")
    return PopupProperties(flags["focusable"] ?: false, flags["back"] ?: true, flags["outside"] ?: true, flags["clip"] ?: true)
  }
}

/** The (name, value, Compose's default) triples whose value is not the default. */
internal fun flags(vararg all: Triple<String, Boolean, Boolean>): JsonObject =
  JsonObject(all.filter { it.second != it.third }.associate { it.first to JsonPrimitive(it.second) })

/** The booleans of [names]; a name of a newer guest is reported and the others are kept. */
internal fun JsonObject.knownFlags(what: String, vararg names: String): Map<String, Boolean> {
  for (name in keys) if (name !in names) unknownForm("a $what value '${name.take(16)}'", Unit)
  return names.filter { it in this }.associateWith { getValue(it).jsonPrimitive.boolean }
}
