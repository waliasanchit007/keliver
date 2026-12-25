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

package dev.keliver.compose.foundation

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.DefaultsCall
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import dev.keliver.compose.wire.at
import dev.keliver.compose.wire.floatOrUnspecified
import dev.keliver.compose.wire.toCompact
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * The guest mirror of `androidx.compose.foundation.BorderStroke`: a solid colour, or a [Brush] (the gradients of
 * `Brush`). A border a `*Defaults` factory makes (`ButtonDefaults.outlinedButtonBorder(enabled)`) is
 * that call, made by the host ([call]).
 *
 * Wire: `{"w":1,"c":<color>}`; a brush border adds `"b":<brush>` (and writes `"c"` unspecified); or a call record (`{"f":…}`).
 */
@Immutable
@Serializable(with = BorderStrokeCodec::class)
public class BorderStroke private constructor(
  public val width: Dp,
  public val color: Color,
  /** Made by the host's real `*Defaults` factory; [width] and [color] are not known in the guest. */
  public val call: DefaultsCall?,
  /** A gradient border's brush; null for a solid colour (read [brush]). */
  internal val gradient: Brush? = null,
) {
  public constructor(width: Dp, color: Color) : this(width, color, null)

  /** Compose's `BorderStroke(width, brush)`. */
  public constructor(width: Dp, brush: Brush) : this(
    width,
    if (brush is SolidColor) brush.value else Color.Unspecified,
    null,
    brush.takeUnless { it is SolidColor },
  )

  /** Whether this border means something else in another place (docs/COMPOSE_GENERATOR_DESIGN.md §51). */
  internal val placed: Boolean get() = call?.placed ?: (gradient?.placed ?: color.placed)

  /** This [placed] border as [use] sends it. */
  internal fun inPlace(use: Place): BorderStroke =
    if (call != null) BorderStroke(width, color, call.inPlace(use)) else BorderStroke(width, color.at(use), null, gradient?.at(use))

  /** Compose's `BorderStroke.brush`: a solid colour is a [SolidColor]. */
  public val brush: Brush get() = gradient ?: SolidColor(color)

  /** Compose's `copy(width, brush)`, the only form it has: `stroke.copy(width = 4.dp)` keeps a gradient (a solid colour is its [SolidColor]). */
  @Stable
  public fun copy(width: Dp = this.width, brush: Brush = this.brush): BorderStroke {
    // A border a `*Defaults` factory made is the host's call: its width and brush are not known here, and a copy would be an invisible one.
    if (call != null) {
      throw UnsupportedOperationException(
        "BorderStroke.copy of a border a *Defaults factory made: the host makes that border, so its width and brush are not known in the guest; build a BorderStroke(width, brush) instead",
      )
    }
    return BorderStroke(width, brush)
  }

  override fun equals(other: Any?): Boolean =
    other is BorderStroke && other.call == call && (call != null || other.width == width && other.color == color && other.gradient == gradient)
  override fun hashCode(): Int = call?.hashCode() ?: ((width.hashCode() * 31 + color.hashCode()) * 31 + (gradient?.hashCode() ?: 0))
  override fun toString(): String = call?.let { "BorderStroke($it)" } ?: if (gradient != null) "BorderStroke(width=$width, brush=$gradient)" else "BorderStroke(width=$width, color=$color)"

  public companion object {
    /** A border the host makes by calling a generated `*Defaults` factory. */
    public fun ofCall(call: DefaultsCall): BorderStroke = BorderStroke(Dp.Unspecified, Color.Unspecified, call)

    /** An explicit `null` where the parameter's default is a border (design §5). */
    public val ExplicitNull: BorderStroke = ofCall(DefaultsCall.ExplicitNull)
  }
}

/**
 * MS4-08 (design §5, case 3): the value a chip's or an outlined toggle button's `border` has when the screen leaves it out: the host's
 * own default (`AssistChipDefaults.assistChipBorder(enabled)`), which the guest cannot write. Never sent: the stub sends null for it, and
 * [BorderStroke.ExplicitNull] for a screen's own `null`. No factory has the tag -1, so it equals no border a screen can make.
 */
@KeliverGeneratedApi
public val HostDefaultBorderStroke: BorderStroke = BorderStroke.ofCall(DefaultsCall(-1))

@dev.keliver.compose.wire.KeliverGeneratedApi
public object BorderStrokeCodec : JsonCodec<BorderStroke>("dev.keliver.compose.BorderStroke") {
  /** A transparent border: width 0 alone would still draw Compose's hairline. */
  override fun harmless(): BorderStroke = BorderStroke(Dp(0f), Color.Transparent)

  override fun toJson(value: BorderStroke): JsonElement = value.call?.toJson() ?: buildJsonObject {
    put("w", JsonPrimitive(value.width.value.toCompact()))
    put("c", ColorCodec.toJson(value.color))
    value.gradient?.let { put("b", BrushCodec.toJson(it)) }
  }

  override fun fromJson(json: JsonElement): BorderStroke {
    if (DefaultsCall.isCall(json)) return BorderStroke.ofCall(DefaultsCall.fromJson(json))
    val o = json.jsonObject
    val width = Dp(o.getValue("w").floatOrUnspecified())
    return o["b"]?.let { BorderStroke(width, BrushCodec.fromJson(it)) } ?: BorderStroke(width, ColorCodec.fromJson(o.getValue("c")))
  }
}
