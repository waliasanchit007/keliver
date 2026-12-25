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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.decodeOrElse
import kotlin.math.roundToInt
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * The guest mirror of `androidx.compose.ui.unit.IntSize`. Gate B-e: what animation specs name
 * (`IntSize.VisibilityThreshold` in `animateContentSize`'s and `expandIn`'s defaults); MS4-09 (K11): also
 * what the host sends an event as an argument. It has ONE wire format, `[w,h]`, for both: a spec's
 * visibility threshold writes the same two numbers (`AnimationSpec.kt`), and [IntSizeSerializer] reads and
 * writes them as a two-element list.
 */
@Immutable
@OptIn(KeliverGeneratedApi::class)
@Serializable(with = IntSizeSerializer::class)
public data class IntSize(
  public val width: Int,
  public val height: Int,
) {
  @Stable public operator fun times(other: Int): IntSize = IntSize(width * other, height * other)

  @Stable public operator fun div(other: Int): IntSize = IntSize(width / other, height / other)

  /** Compose's text (`8 x 4`): a screen that prints one shows the same. */
  override fun toString(): String = "$width x $height"

  public companion object {
    @Stable public val Zero: IntSize = IntSize(0, 0)
  }
}

@Stable public operator fun Int.times(size: IntSize): IntSize = size * this

@Stable public val IntSize.center: IntOffset get() = IntOffset(width / 2, height / 2)

@Stable public fun IntSize.toSize(): Size = Size(width.toFloat(), height.toFloat())

/** The two sides cut to whole pixels, as Compose's (not rounded: see [roundToIntSize]). */
@Stable public fun Size.toIntSize(): IntSize = IntSize(width.toInt(), height.toInt())

@Stable public fun Size.roundToIntSize(): IntSize = IntSize(width.toRounded(), height.toRounded())

/** Compose's rounding: the nearest, ties up; `NaN` is 0. */
private fun Float.toRounded(): Int = if (isNaN()) 0 else roundToInt()

/** The guest mirror of `androidx.compose.ui.unit.IntOffset` (Gate B-e: what slide transitions name); one wire format, `[x,y]`. */
@Immutable
@OptIn(KeliverGeneratedApi::class)
@Serializable(with = IntOffsetSerializer::class)
public data class IntOffset(public val x: Int, public val y: Int) {
  @Stable public operator fun minus(other: IntOffset): IntOffset = IntOffset(x - other.x, y - other.y)

  @Stable public operator fun plus(other: IntOffset): IntOffset = IntOffset(x + other.x, y + other.y)

  @Stable public operator fun unaryMinus(): IntOffset = IntOffset(-x, -y)

  @Stable public operator fun times(operand: Float): IntOffset = IntOffset((x * operand).toRounded(), (y * operand).toRounded())

  @Stable public operator fun div(operand: Float): IntOffset = IntOffset((x / operand).toRounded(), (y / operand).toRounded())

  @Stable public operator fun rem(operand: Int): IntOffset = IntOffset(x % operand, y % operand)

  /** Compose's text (`(8, 4)`): a screen that prints one shows the same. */
  override fun toString(): String = "($x, $y)"

  public companion object {
    @Stable public val Zero: IntOffset = IntOffset(0, 0)
  }
}

@Stable public fun IntOffset.toOffset(): Offset = Offset(x.toFloat(), y.toFloat())

@Stable public operator fun Offset.plus(offset: IntOffset): Offset = Offset(x + offset.x, y + offset.y)

@Stable public operator fun Offset.minus(offset: IntOffset): Offset = Offset(x - offset.x, y - offset.y)

@Stable public operator fun IntOffset.plus(offset: Offset): Offset = Offset(x + offset.x, y + offset.y)

@Stable public operator fun IntOffset.minus(offset: Offset): Offset = Offset(x - offset.x, y - offset.y)

/** The offset to whole pixels (the nearest, ties up). */
@Stable public fun Offset.round(): IntOffset = IntOffset(x.toRounded(), y.toRounded())

private fun lerp(start: Int, stop: Int, fraction: Float): Int = start + ((stop - start) * fraction.toDouble()).roundToInt()

@Stable public fun lerp(start: IntOffset, stop: IntOffset, fraction: Float): IntOffset =
  IntOffset(lerp(start.x, stop.x, fraction), lerp(start.y, stop.y, fraction))

@Stable public fun lerp(start: IntSize, stop: IntSize, fraction: Float): IntSize =
  IntSize(lerp(start.width, stop.width, fraction), lerp(start.height, stop.height, fraction))

private val intPair = ListSerializer(Int.serializer())

/** `[a,b]`; any other form is [instead], never a throw (a newer guest's). */
@OptIn(KeliverGeneratedApi::class)
private fun <T> decodeIntPair(decoder: Decoder, what: String, instead: T, make: (Int, Int) -> T): T =
  decodeOrElse(what, (decoder as JsonDecoder).decodeJsonElement(), { j -> make(j.jsonArray[0].jsonPrimitive.int, j.jsonArray[1].jsonPrimitive.int) }, { instead })

/** [IntSize] as `[w,h]`. For the wire only: opt-in. */
@KeliverGeneratedApi
public object IntSizeSerializer : KSerializer<IntSize> {
  override val descriptor: SerialDescriptor = kotlinx.serialization.descriptors.SerialDescriptor("dev.keliver.compose.ui.unit.IntSize", intPair.descriptor)

  override fun serialize(encoder: Encoder, value: IntSize) {
    encoder.encodeSerializableValue(intPair, listOf(value.width, value.height))
  }

  override fun deserialize(decoder: Decoder): IntSize = decodeIntPair(decoder, "IntSize", IntSize.Zero, ::IntSize)
}

/** [IntOffset] as `[x,y]`. For the wire only: opt-in. */
@KeliverGeneratedApi
public object IntOffsetSerializer : KSerializer<IntOffset> {
  override val descriptor: SerialDescriptor = kotlinx.serialization.descriptors.SerialDescriptor("dev.keliver.compose.ui.unit.IntOffset", intPair.descriptor)

  override fun serialize(encoder: Encoder, value: IntOffset) {
    encoder.encodeSerializableValue(intPair, listOf(value.x, value.y))
  }

  override fun deserialize(decoder: Decoder): IntOffset = decodeIntPair(decoder, "IntOffset", IntOffset.Zero, ::IntOffset)
}
