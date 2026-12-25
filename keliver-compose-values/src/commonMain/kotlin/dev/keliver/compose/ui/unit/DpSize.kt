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
package dev.keliver.compose.ui.unit

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray

/**
 * The guest mirror of `androidx.compose.ui.unit.DpSize`: two [Dp]s a guest computes with. It never crosses to the host as a value of its
 * own: `Modifier.size(DpSize)` and `TooltipDefaults.caretShape(DpSize)` send its two sides.
 */
@Immutable
public data class DpSize(public val width: Dp, public val height: Dp) {
  @Stable public operator fun minus(other: DpSize): DpSize = DpSize(width - other.width, height - other.height)

  @Stable public operator fun plus(other: DpSize): DpSize = DpSize(width + other.width, height + other.height)

  @Stable public operator fun times(other: Int): DpSize = DpSize(width * other, height * other)

  @Stable public operator fun times(other: Float): DpSize = DpSize(width * other, height * other)

  @Stable public operator fun div(other: Int): DpSize = DpSize(width / other, height / other)

  @Stable public operator fun div(other: Float): DpSize = DpSize(width / other, height / other)

  override fun toString(): String = if (isSpecified) "$width x $height" else "DpSize.Unspecified"

  public companion object {
    @Stable public val Zero: DpSize = DpSize(0.dp, 0.dp)

    @Stable public val Unspecified: DpSize = DpSize(Dp.Unspecified, Dp.Unspecified)
  }
}

@Stable public val DpSize.isSpecified: Boolean get() = this != DpSize.Unspecified

@Stable public val DpSize.isUnspecified: Boolean get() = this == DpSize.Unspecified

public inline fun DpSize.takeOrElse(block: () -> DpSize): DpSize = if (isSpecified) this else block()

/** The offset of the centre from the top-left corner. */
@Stable public val DpSize.center: DpOffset get() = DpOffset(width / 2f, height / 2f)

@Stable public operator fun Int.times(size: DpSize): DpSize = size * this

@Stable public operator fun Float.times(size: DpSize): DpSize = size * this

/**
 * The guest mirror of `androidx.compose.ui.unit.DpOffset`: two [Dp]s a guest computes with, or a menu's distance from its anchor.
 * Wire: the two as [Dp] writes them, `[8,-4]`.
 */
@Immutable
@Serializable(with = DpOffsetCodec::class)
public data class DpOffset(public val x: Dp, public val y: Dp) {
  @Stable public operator fun minus(other: DpOffset): DpOffset = DpOffset(x - other.x, y - other.y)

  @Stable public operator fun plus(other: DpOffset): DpOffset = DpOffset(x + other.x, y + other.y)

  override fun toString(): String = if (isSpecified) "($x, $y)" else "DpOffset.Unspecified"

  public companion object {
    @Stable public val Zero: DpOffset = DpOffset(0.dp, 0.dp)

    @Stable public val Unspecified: DpOffset = DpOffset(Dp.Unspecified, Dp.Unspecified)
  }
}

@Stable public val DpOffset.isSpecified: Boolean get() = this != DpOffset.Unspecified

@Stable public val DpOffset.isUnspecified: Boolean get() = this == DpOffset.Unspecified

public inline fun DpOffset.takeOrElse(block: () -> DpOffset): DpOffset = if (isSpecified) this else block()

/** Compose's `lerp`: [fraction] is not coerced, and an unspecified end makes the result unspecified (NaN), as in Compose. */
@Stable public fun lerp(start: DpSize, stop: DpSize, fraction: Float): DpSize =
  DpSize(lerp(start.width, stop.width, fraction), lerp(start.height, stop.height, fraction))

@Stable public fun lerp(start: DpOffset, stop: DpOffset, fraction: Float): DpOffset =
  DpOffset(lerp(start.x, stop.x, fraction), lerp(start.y, stop.y, fraction))

@KeliverGeneratedApi
public object DpOffsetCodec : JsonCodec<DpOffset>("dev.keliver.compose.DpOffset") {
  override fun harmless(): DpOffset = DpOffset.Zero
  override fun toJson(value: DpOffset): JsonElement = JsonArray(listOf(DpCodec.toJson(value.x), DpCodec.toJson(value.y)))
  override fun fromJson(json: JsonElement): DpOffset = DpOffset(DpCodec.fromJson(json.jsonArray[0]), DpCodec.fromJson(json.jsonArray[1]))
}
