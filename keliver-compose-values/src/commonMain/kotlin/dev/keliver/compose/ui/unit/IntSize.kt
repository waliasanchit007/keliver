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
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.decodeOrElse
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
  public companion object {
    @Stable public val Zero: IntSize = IntSize(0, 0)
  }
}

/** The guest mirror of `androidx.compose.ui.unit.IntOffset` (Gate B-e: what slide transitions name); one wire format, `[x,y]`. */
@Immutable
@OptIn(KeliverGeneratedApi::class)
@Serializable(with = IntOffsetSerializer::class)
public data class IntOffset(public val x: Int, public val y: Int) {
  public companion object {
    @Stable public val Zero: IntOffset = IntOffset(0, 0)
  }
}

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
