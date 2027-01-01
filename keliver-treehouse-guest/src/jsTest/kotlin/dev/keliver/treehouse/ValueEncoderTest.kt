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
package dev.keliver.treehouse

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToDynamic

/** [ValueEncoder] writes what `encodeToDynamic` writes, for every kind of value the protocol sends. */
@OptIn(ExperimentalSerializationApi::class, InternalSerializationApi::class)
class ValueEncoderTest {
  /** As the Compose values' codecs: one JSON element, behind a contextual kind. */
  private object ElementCodec : KSerializer<JsonElement> {
    override val descriptor: SerialDescriptor = buildSerialDescriptor("test.Element", SerialKind.CONTEXTUAL)
    override fun serialize(encoder: Encoder, value: JsonElement) = (encoder as JsonEncoder).encodeJsonElement(value)
    override fun deserialize(decoder: Decoder): JsonElement = error("only written")
  }

  @Serializable
  private enum class Side { Start, End }

  @Serializable
  private data class Inner(val name: String, val wide: Boolean = false)

  @Serializable
  private data class Flat(
    val i: Int,
    val f: Float,
    val d: Double,
    val l: Long,
    val s: String?,
    val b: Boolean,
    val c: Char,
    val inner: Inner,
    val none: Inner?,
    val list: List<Int>,
    val byName: Map<String, Inner>,
    val unsigned: UInt,
    val left: Int = 3,
  )

  @Serializable
  private sealed interface Shape

  @Serializable
  private data class Round(val r: Float) : Shape

  private val json = Json { useArrayPolymorphism = true }

  private fun <T> same(serializer: KSerializer<T>, value: T, json: Json = this.json) {
    val expected = JSON.stringify(json.encodeToDynamic(serializer, value))
    val encoder = ValueEncoder(json)
    assertEquals(expected, JSON.stringify(encoder.encode(serializer, value)), "$value")
    // The second time from the same encoder: nothing is left over from the first.
    assertEquals(expected, JSON.stringify(encoder.encode(serializer, value)), "$value again")
  }

  private val flat = Flat(-7, 0.1f, 1e-9, 1L shl 40, "a \"b\"", true, 'x', Inner("in", wide = true), null, listOf(1, 2), mapOf("k" to Inner("v")), 4_000_000_000u)

  @Test fun primitivesAndEnums() {
    same(Int.serializer(), -5)
    same(Long.serializer(), 1767139200000L)
    same(Float.serializer(), 0.3f)
    same(Double.serializer(), -0.0)
    same(String.serializer(), "")
    same(Boolean.serializer(), false)
    same(Char.serializer(), 'é')
    same(UInt.serializer(), UInt.MAX_VALUE)
    same(String.serializer().nullable, null)
    same(String.serializer().nullable, "x")
    same(Side.serializer(), Side.End)
  }

  @Test fun elements() {
    val texts = listOf(
      """{"ref":"typography.titleMedium","up":1,"set":{"color":4280295456,"fontSize":{"v":16.5,"u":"sp"},"on":true,"off":false,"no":null}}""",
      """[0.5,-1,[],{},[1e-7,1e21,-0,-0.0,0]]""",
      """"12"""",
      """"true"""",
      "4294967295",
      "0.30000001192092896",
      """{"10":1,"9":2,"a":"3"}""",
    )
    for (text in texts) same(ElementCodec, Json.parseToJsonElement(text))
    same(ElementCodec.nullable, JsonPrimitive("u"))
    // A bare null element: the library's encoder throws for it (a property's null never reaches an encoder).
    assertEquals("null", JSON.stringify(ValueEncoder(json).encode(ElementCodec, JsonNull)))
  }

  @Test fun classesAndWhatIsLeftToTheLibrary() {
    same(Flat.serializer(), flat)
    same(Flat.serializer(), flat.copy(s = null, none = Inner("n"), left = 4))
    same(ListSerializer(Inner.serializer()), listOf(Inner("a"), Inner("b", true)))
    same(MapSerializer(String.serializer(), Int.serializer()), mapOf("a" to 1))
    same(Shape.serializer(), Round(1.5f))
  }

  @Test fun theConfigurationIsFollowed() {
    same(Flat.serializer(), flat, Json { encodeDefaults = true })
    same(Flat.serializer(), flat, Json { explicitNulls = false })
    same(Flat.serializer(), flat, Json { namingStrategy = JsonNamingStrategy.SnakeCase })
  }

  /** What has no JSON form is refused as before, and does not disturb the next value. */
  @Test fun aNumberJavaScriptCannotHoldIsRefusedAsBefore() {
    val encoder = ValueEncoder(json)
    for (value in listOf(Long.MAX_VALUE, (1L shl 53) + 1)) {
      assertEquals(
        assertFails { json.encodeToDynamic(Long.serializer(), value) }.message,
        assertFails { encoder.encode(Long.serializer(), value) }.message,
      )
    }
    // Not refused by the library either: JSON text has it as null.
    same(ElementCodec, JsonPrimitive(Float.NaN))
    assertEquals("5", JSON.stringify(encoder.encode(Int.serializer(), 5)))
    same(ElementCodec, JsonPrimitive(1e300))
  }

  /** One style for thirty labels, one object: this is what fails when a value is written again for each widget. */
  @Test fun anObjectIsWrittenOnce() {
    val encoder = ValueEncoder(json)
    val style = Json.parseToJsonElement("""{"set":{"fontSize":16}}""")
    val first: Any = encoder.encode(ElementCodec, style)
    assertSame(first, encoder.encode(ElementCodec, style))
    val equal: Any = encoder.encode(ElementCodec, Json.parseToJsonElement("""{"set":{"fontSize":16}}"""))
    assertNotSame(first, equal)
  }
}
