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
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-49b (docs/COMPOSE_GENERATOR_DESIGN.md §38): the guest mirror of `androidx.compose.ui.graphics.drawscope.DrawStyle`:
 * [Fill] or [Stroke]. Wire: `["f"]` or `["s",width,miter,cap,join]`. Compose's `Stroke` also takes a `pathEffect`, which is
 * not mirrored (a `PathEffect` does not cross; KNOWN_BUGS U58).
 */
@Immutable
public sealed class DrawStyle

/** Compose's `Fill`: the default. */
public object Fill : DrawStyle() {
  override fun toString(): String = "Fill"
}

/** Compose's `Stroke(width, miter, cap, join)` (without `pathEffect`). */
@Immutable
public class Stroke(
  public val width: Float = 0.0f,
  public val miter: Float = DefaultMiter,
  public val cap: StrokeCap = DefaultCap,
  public val join: StrokeJoin = DefaultJoin,
) : DrawStyle() {
  override fun equals(other: Any?): Boolean = other is Stroke &&
    other.width == width &&
    other.miter == miter &&
    other.cap == cap &&
    other.join == join

  override fun hashCode(): Int = ((width.hashCode() * 31 + miter.hashCode()) * 31 + cap.value) * 31 + join.value
  override fun toString(): String = "Stroke(width=$width, miter=$miter, cap=$cap, join=$join)"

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

public object DrawStyleCodec {
  public fun toJson(value: DrawStyle): JsonElement = when (value) {
    Fill -> JsonArray(listOf(JsonPrimitive("f")))
    is Stroke -> JsonArray(listOf(JsonPrimitive("s"), JsonPrimitive(value.width), JsonPrimitive(value.miter), JsonPrimitive(value.cap.value), JsonPrimitive(value.join.value)))
  }

  public fun fromJson(json: JsonElement): DrawStyle {
    val a = json.jsonArray
    return when (val kind = a[0].jsonPrimitive.content) {
      "f" -> Fill
      "s" -> Stroke(a[1].jsonPrimitive.float, a[2].jsonPrimitive.float, StrokeCap(a[3].jsonPrimitive.int), StrokeJoin(a[4].jsonPrimitive.int))
      else -> error("a draw style of kind '${kind.take(8)}'")
    }
  }
}
