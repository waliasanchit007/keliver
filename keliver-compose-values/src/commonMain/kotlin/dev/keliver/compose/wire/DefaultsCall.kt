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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.wire

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * A call to a generated `*Defaults` factory (`ButtonDefaults.buttonColors(containerColor = …)`),
 * recorded in the guest and made by the host, which calls the real factory with the same arguments
 * (docs/COMPOSE_GENERATOR_DESIGN.md §6). [factory] is the factory's tag in the group's lock;
 * [args] are the arguments by parameter tag, each in its type's wire form.
 *
 * Wire: `{"f":3,"a":{"1":4279983648}}`. Factory 0 is reserved: an explicit `null` for a nullable
 * parameter whose default is not null (`Button(elevation = null)`, design §5). `"up":1` when a factory that reads the theme or the
 * content colour was called further out than the widget its value is given to ([up], §51 "Places").
 *
 * @form defaults-call v1
 */
@Immutable
public class DefaultsCall internal constructor(
  public val factory: Int,
  public val args: Map<Int, JsonElement>,
  /** Where it was called, for a factory whose value depends on that; null for the others. */
  private val place: Place?,
  /** As `Color.up`: how many places further out than the widget that carries it this call was made. For the host's converters. */
  @property:KeliverGeneratedApi public val up: Int = 0,
) {
  public constructor(factory: Int, args: Map<Int, JsonElement> = emptyMap()) : this(factory, args, null)

  public val isExplicitNull: Boolean get() = factory == 0

  /** Whether this call makes something else in another place. */
  internal val placed: Boolean get() = place != null

  /** This [placed] call as [use] sends it. */
  internal fun inPlace(use: Place): DefaultsCall = if (use === place) this else DefaultsCall(factory, args, null, use.upTo(place!!))

  override fun equals(other: Any?): Boolean =
    other is DefaultsCall && other.factory == factory && other.args == args && other.place === place && other.up == up
  override fun hashCode(): Int = factory * 31 + args.hashCode()
  override fun toString(): String = "DefaultsCall($factory, $args)"

  public fun toJson(): JsonElement = buildJsonObject {
    put("f", factory)
    if (up != 0) put("up", up)
    if (args.isNotEmpty()) put("a", JsonObject(args.entries.associate { (k, v) -> k.toString() to v }))
  }

  public companion object {
    public val ExplicitNull: DefaultsCall = DefaultsCall(0)

    public fun fromJson(json: JsonElement): DefaultsCall {
      val o = json.jsonObject
      val args = o["a"]?.jsonObject?.entries?.associate { (k, v) -> k.toInt() to v }.orEmpty()
      val up = o["up"]?.jsonPrimitive?.int ?: 0
      return DefaultsCall(o.getValue("f").jsonPrimitive.int, args, null, if (up >= 0) up else Place.UNKNOWN)
    }

    /** Whether [json] is a call record rather than another form of the same type. */
    public fun isCall(json: JsonElement): Boolean = json is JsonObject && "f" in json
  }
}

/**
 * The guest's value of a Compose type that only a `*Defaults` factory makes (`ButtonColors`,
 * `CardElevation`): it is the call itself. The generator writes one subclass per such type.
 */
@Immutable
public abstract class DefaultsValue(public val call: DefaultsCall) {
  override fun equals(other: Any?): Boolean = other != null && other::class == this::class && (other as DefaultsValue).call == call
  override fun hashCode(): Int = call.hashCode()
  override fun toString(): String = "${this::class.simpleName}($call)"
}

/** The codec every [DefaultsValue] subclass uses. */
@KeliverGeneratedApi
public open class DefaultsValueCodec<T : DefaultsValue>(name: String, private val create: (DefaultsCall) -> T) : JsonCodec<T>(name) {
  override fun toJson(value: T): JsonElement = value.call.toJson()
  override fun fromJson(json: JsonElement): T = create(DefaultsCall.fromJson(json))

  /** A factory no host knows (-1): the generated converter reports it and uses Compose's own default. */
  override fun harmless(): T = create(DefaultsCall(-1))
}

/** A [DefaultsCall] argument in its type's wire form (each mirror type is `@Serializable`). */
public inline fun <reified T> defaultsArg(value: T): JsonElement = WireJson.encodeToJsonElement(kotlinx.serialization.serializer<T>(), value)

/** A [DefaultsCall] argument read back on the host, or null when the guest did not send it. */
public inline fun <reified T> DefaultsCall.arg(tag: Int): T? = args[tag]?.let { WireJson.decodeFromJsonElement(kotlinx.serialization.serializer<T>(), it) }

@PublishedApi
internal val WireJson: kotlinx.serialization.json.Json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
