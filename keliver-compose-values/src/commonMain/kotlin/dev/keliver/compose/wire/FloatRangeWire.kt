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
package dev.keliver.compose.wire

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray

/**
 * MS4-17c (docs/COMPOSE_GENERATOR_DESIGN.md §30, "A `ClosedFloatingPointRange<Float>`"): a closed float range as it
 * crosses, for `Slider(valueRange = 0f..100f)` and `RangeSlider(value = 20f..60f, onValueChange)`.
 *
 * There is no guest mirror: a range is Kotlin's own `ClosedFloatingPointRange<Float>` (the `..` operator on floats),
 * so `0f..100f` compiles unchanged in a guest. This is only the wire: `[start, endInclusive]`, an array like
 * `TextFieldLineLimits`'s, so a field could be appended after the freeze.
 */
@Immutable
@Serializable(with = FloatRangeWire.Codec::class)
public class FloatRangeWire(public val start: Float, public val endInclusive: Float) {
  /**
   * The range this wire stands for (`start..endInclusive`). An end below the start is the start: Compose's sliders refuse an empty range.
   * An end that is not finite (the codec refuses one; a range built here may hold one) makes the codec's default, `0f..1f`: a slider
   * rounds its thumb's place from it while it lays out.
   */
  public fun toRange(): ClosedFloatingPointRange<Float> = when {
    !start.isFinite() || !endInclusive.isFinite() -> 0f..1f
    else -> start..if (endInclusive < start) start else endInclusive
  }

  // Compared by the bounds only (Kotlin's own float ranges also call two empty ranges equal, which this does not: the host only
  // uses equality to see that a property changed).
  override fun equals(other: Any?): Boolean = other is FloatRangeWire && other.start == start && other.endInclusive == endInclusive
  override fun hashCode(): Int = 31 * start.hashCode() + endInclusive.hashCode()
  override fun toString(): String = "FloatRangeWire($start..$endInclusive)"

  @KeliverGeneratedApi
  public object Codec : JsonCodec<FloatRangeWire>("dev.keliver.compose.wire.FloatRangeWire") {
    override fun harmless(): FloatRangeWire = FloatRangeWire(0f, 1f)
    override fun toJson(value: FloatRangeWire): JsonElement =
      JsonArray(listOf(JsonPrimitive(value.start.toCompact()), JsonPrimitive(value.endInclusive.toCompact())))

    override fun fromJson(json: JsonElement): FloatRangeWire {
      val a = json.jsonArray
      // `["NaN",1]` would reach the slider's layout: refused, and the codec's default reported instead.
      return FloatRangeWire(WireNumbers.finiteFloat(a[0], "a range's start"), WireNumbers.finiteFloat(a[1], "a range's end"))
    }
  }
}

/** The wire of a guest's range: what a generated stub sends for a `ClosedFloatingPointRange<Float>` parameter. */
public fun floatRangeWire(range: ClosedFloatingPointRange<Float>): FloatRangeWire = FloatRangeWire(range.start, range.endInclusive)
