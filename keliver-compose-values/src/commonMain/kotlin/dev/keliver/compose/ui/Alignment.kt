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
package dev.keliver.compose.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.WireNumbers
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray

/**
 * The guest mirror of `androidx.compose.ui.Alignment`, as biases (Compose's named alignments are
 * biases too). Wire: `[h,v]` for an [Alignment], a number for [Horizontal] and [Vertical].
 */
@Immutable
@Serializable(with = AlignmentCodec::class)
public interface Alignment {
  public val horizontalBias: Float
  public val verticalBias: Float

  @Immutable
  @Serializable(with = HorizontalAlignmentCodec::class)
  public interface Horizontal {
    public val bias: Float
  }

  @Immutable
  @Serializable(with = VerticalAlignmentCodec::class)
  public interface Vertical {
    public val bias: Float
  }

  public companion object {
    @Stable public val TopStart: Alignment = BiasAlignment(-1f, -1f)

    @Stable public val TopCenter: Alignment = BiasAlignment(0f, -1f)

    @Stable public val TopEnd: Alignment = BiasAlignment(1f, -1f)

    @Stable public val CenterStart: Alignment = BiasAlignment(-1f, 0f)

    @Stable public val Center: Alignment = BiasAlignment(0f, 0f)

    @Stable public val CenterEnd: Alignment = BiasAlignment(1f, 0f)

    @Stable public val BottomStart: Alignment = BiasAlignment(-1f, 1f)

    @Stable public val BottomCenter: Alignment = BiasAlignment(0f, 1f)

    @Stable public val BottomEnd: Alignment = BiasAlignment(1f, 1f)

    @Stable public val Top: Vertical = BiasAlignment.Vertical(-1f)

    @Stable public val CenterVertically: Vertical = BiasAlignment.Vertical(0f)

    @Stable public val Bottom: Vertical = BiasAlignment.Vertical(1f)

    @Stable public val Start: Horizontal = BiasAlignment.Horizontal(-1f)

    @Stable public val CenterHorizontally: Horizontal = BiasAlignment.Horizontal(0f)

    @Stable public val End: Horizontal = BiasAlignment.Horizontal(1f)
  }
}

@Immutable
public data class BiasAlignment(override val horizontalBias: Float, override val verticalBias: Float) : Alignment {
  @Immutable
  public data class Horizontal(override val bias: Float) : Alignment.Horizontal

  @Immutable
  public data class Vertical(override val bias: Float) : Alignment.Vertical
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object AlignmentCodec : JsonCodec<Alignment>("dev.keliver.compose.Alignment") {
  override fun harmless(): Alignment = Alignment.TopStart
  override fun toJson(value: Alignment): JsonElement = JsonArray(listOf(JsonPrimitive(value.horizontalBias), JsonPrimitive(value.verticalBias)))

  // A bias that is not finite reaches `roundToInt()` while the host places the child: refused, and the default reported instead.
  override fun fromJson(json: JsonElement): Alignment = json.jsonArray.let { BiasAlignment(bias(it[0]), bias(it[1])) }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
private fun bias(json: JsonElement): Float = WireNumbers.finiteFloat(json, "an alignment's bias")

@dev.keliver.compose.wire.KeliverGeneratedApi
public object HorizontalAlignmentCodec : JsonCodec<Alignment.Horizontal>("dev.keliver.compose.Alignment.Horizontal") {
  override fun harmless(): Alignment.Horizontal = Alignment.Start
  override fun toJson(value: Alignment.Horizontal): JsonElement = JsonPrimitive(value.bias)
  override fun fromJson(json: JsonElement): Alignment.Horizontal = BiasAlignment.Horizontal(bias(json))
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object VerticalAlignmentCodec : JsonCodec<Alignment.Vertical>("dev.keliver.compose.Alignment.Vertical") {
  override fun harmless(): Alignment.Vertical = Alignment.Top
  override fun toJson(value: Alignment.Vertical): JsonElement = JsonPrimitive(value.bias)
  override fun fromJson(json: JsonElement): Alignment.Vertical = BiasAlignment.Vertical(bias(json))
}
