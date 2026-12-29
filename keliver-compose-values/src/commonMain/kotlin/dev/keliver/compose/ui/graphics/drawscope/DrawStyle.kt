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
package dev.keliver.compose.ui.graphics.drawscope

import androidx.compose.runtime.Immutable
import dev.keliver.compose.ui.graphics.PathEffect
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.wire.WireNumbers
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-49b (docs/COMPOSE_GENERATOR_DESIGN.md §38): the guest mirror of `androidx.compose.ui.graphics.drawscope.DrawStyle`:
 * [Fill] or [Stroke]. Wire (a text style's drawStyle): `["f"]` or `["s",width,miter,cap,join]`; a `Stroke` with a `pathEffect` is
 * refused there. A recorded draw member takes it through the call the host replays (`ScopeValueWire`).
 */
@Immutable
public sealed class DrawStyle

/** Compose's `Fill`: the default. */
public object Fill : DrawStyle() {
  override fun toString(): String = "Fill"
}

/** Compose's `Stroke(width, miter, cap, join, pathEffect)`. */
@Immutable
public class Stroke(
  public val width: Float = 0.0f,
  public val miter: Float = DefaultMiter,
  public val cap: StrokeCap = DefaultCap,
  public val join: StrokeJoin = DefaultJoin,
  public val pathEffect: PathEffect? = null,
) : DrawStyle() {
  override fun equals(other: Any?): Boolean = other is Stroke &&
    other.width == width &&
    other.miter == miter &&
    other.cap == cap &&
    other.join == join &&
    other.pathEffect == pathEffect

  override fun hashCode(): Int = (((width.hashCode() * 31 + miter.hashCode()) * 31 + cap.value) * 31 + join.value) * 31 + (pathEffect?.hashCode() ?: 0)
  override fun toString(): String = "Stroke(width=$width, miter=$miter, cap=$cap, join=$join, pathEffect=$pathEffect)"

  public companion object {
    // Compose's names.
    @Suppress("ktlint:standard:property-naming")
    public const val DefaultMiter: Float = 4.0f

    @Suppress("ktlint:standard:property-naming")
    public val DefaultCap: StrokeCap = StrokeCap.Butt

    @Suppress("ktlint:standard:property-naming")
    public val DefaultJoin: StrokeJoin = StrokeJoin.Miter
  }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object DrawStyleCodec {
  public fun toJson(value: DrawStyle): JsonElement = when (value) {
    Fill -> JsonArray(listOf(JsonPrimitive("f")))
    is Stroke -> {
      // The text style's wire form has no slot for it: refused, never drawn without it.
      require(value.pathEffect == null) { "Keliver: a Stroke with a pathEffect cannot be part of a text style (its wire form carries width, miter, cap and join only)" }
      JsonArray(listOf(JsonPrimitive("s"), JsonPrimitive(value.width), JsonPrimitive(value.miter), JsonPrimitive(value.cap.value), JsonPrimitive(value.join.value)))
    }
  }

  public fun fromJson(json: JsonElement): DrawStyle {
    val a = json.jsonArray
    return when (val kind = a[0].jsonPrimitive.content) {
      "f" -> Fill
      // A width or a miter that is not finite reaches the text's paint as it draws: refused, as the style's other faults are.
      "s" -> Stroke(
        WireNumbers.finiteFloat(a[1], "a stroke's width"),
        WireNumbers.finiteFloat(a[2], "a stroke's miter"),
        StrokeCap(a[3].jsonPrimitive.int),
        StrokeJoin(a[4].jsonPrimitive.int),
      )
      else -> unknownForm("a draw style of kind", kind, Fill)
    }
  }
}
