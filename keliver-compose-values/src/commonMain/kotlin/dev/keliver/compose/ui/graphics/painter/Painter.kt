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

package dev.keliver.compose.ui.graphics.painter

import androidx.compose.runtime.Immutable
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The guest mirror of `androidx.compose.ui.graphics.painter.Painter`: only the painters a host can
 * rebuild (docs/COMPOSE_GENERATOR_DESIGN.md §6): an icon's vector painter
 * (`rememberVectorPainter(Icons.Filled.Search)`) and a [ColorPainter]. A guest-drawn painter is
 * per-frame code; `painterResource` names the host app's resources (§11, open question 6).
 *
 * Wire: `{"vec":"Filled.Search"}` (an app's own icon: its object, [ImageVectorCodec]), `{"color":<color>}` or `{"res":"<registered name>"}`
 * ([HostPainter]); `{"null":1}` for an explicit `null` ([ExplicitNull]).
 */
@Immutable
@Serializable(with = PainterCodec::class)
public abstract class Painter internal constructor() {
  /** Whether this painter's colour means something else in another place (docs/COMPOSE_GENERATOR_DESIGN.md §51). */
  internal open val placed: Boolean get() = false

  /** This [placed] painter as [use] sends it. */
  internal open fun inPlace(use: Place): Painter = this

  public companion object {
    /**
     * MS4-08 (design §5): an explicit `null` where the parameter's default is a painter (`AsyncImage(fallback)`, whose default is `error`).
     * Wire: `{"null":1}`. The stub writes it and the renderer asks for it before it reads the painter: a screen passes `null`.
     */
    @KeliverGeneratedApi
    public val ExplicitNull: Painter get() = NoPainter // a getter: on the JVM a field would be null when NoPainter is loaded first
  }
}

private object NoPainter : Painter() {
  override fun toString(): String = "Painter(explicit null)"
}

/** As `androidx.compose.ui.graphics.painter.ColorPainter`. */
@Immutable
public class ColorPainter(public val color: Color) : Painter() {
  override val placed: Boolean get() = color.placed
  override fun inPlace(use: Place): Painter = ColorPainter(color.inPlace(use))
  override fun equals(other: Any?): Boolean = other is ColorPainter && other.color == color
  override fun hashCode(): Int = color.hashCode()
  override fun toString(): String = "ColorPainter($color)"
}

/** What `rememberVectorPainter(image)` returns in a guest: the icon, painted by the host. */
@Immutable
public class VectorPainter internal constructor(public val image: ImageVector) : Painter() {
  override fun equals(other: Any?): Boolean = other is VectorPainter && other.image == image
  override fun hashCode(): Int = image.hashCode()
  override fun toString(): String = "VectorPainter(${image.name})"

  public companion object {
    public fun of(image: ImageVector): VectorPainter = VectorPainter(image)
  }
}

/**
 * A painter the host app registered under [name] (MS4-13; a Keliver extra, not Compose API: a guest
 * has no `R.drawable`, so `painterResource` stays an error stub). The host looks the name up in
 * `HostResources`; a name it does not know draws nothing and is reported once.
 */
@Immutable
public class HostPainter internal constructor(public val name: String) : Painter() {
  override fun equals(other: Any?): Boolean = other is HostPainter && other.name == name
  override fun hashCode(): Int = name.hashCode()
  override fun toString(): String = "HostPainter($name)"
}

/** The painter the host registered under [name]; wire `{"res":name}`. */
public fun hostPainter(name: String): Painter = HostPainter(name)

@dev.keliver.compose.wire.KeliverGeneratedApi
public object PainterCodec : JsonCodec<Painter>("dev.keliver.compose.Painter") {
  /** An empty painter: it draws nothing. */
  override fun harmless(): Painter = ColorPainter(Color.Transparent)

  /** A vector painter whose icon cannot be read is the icon's own placeholder, as in `Icon(imageVector)`. */
  @OptIn(KeliverGeneratedApi::class)
  override fun harmlessFor(json: JsonElement): Painter =
    if (json is JsonObject && "vec" in json) VectorPainter(ImageVector(ImageVectorCodec.UNREADABLE)) else harmless()

  override fun toJson(value: Painter): JsonElement = when (value) {
    is HostPainter -> buildJsonObject { put("res", value.name) }
    is VectorPainter -> buildJsonObject { put("vec", ImageVectorCodec.toJson(value.image)) }
    is ColorPainter -> buildJsonObject { put("color", ColorCodec.toJson(value.color)) }
    NoPainter -> buildJsonObject { put("null", 1) }
    else -> error("unsupported painter $value")
  }

  override fun fromJson(json: JsonElement): Painter {
    val o = json.jsonObject
    if ("null" in o) return NoPainter
    o["res"]?.let { return HostPainter(it.jsonPrimitive.content) }
    o["vec"]?.let { return VectorPainter(ImageVectorCodec.fromJson(it)) }
    return ColorPainter(ColorCodec.fromJson(o.getValue("color")))
  }
}
