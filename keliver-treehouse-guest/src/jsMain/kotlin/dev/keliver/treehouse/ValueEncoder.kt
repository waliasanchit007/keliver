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

import kotlin.math.abs
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SealedSerializationApi
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.encoding.AbstractEncoder
import kotlinx.serialization.encoding.CompositeEncoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.ClassDiscriminatorMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToDynamic
import kotlinx.serialization.modules.SerializersModule

/**
 * What `json.encodeToDynamic` gives, for the values a screen sends: a page has some 700 property values and modifiers, and most are one
 * number, one word or a flat object of those. `encodeToDynamic` makes an encoder for each and walks a [JsonElement] through its
 * serializer, which parses every number's text up to four times to find its kind (docs/GUEST_PROFILE.md, "Opening an ordinary page").
 *
 * This writes primitives, enums, classes of them and the [JsonElement] of a JSON-level codec. Everything else (a list, a map, a
 * polymorphic or an inline value, a number JavaScript cannot hold exactly) goes to `encodeToDynamic`, which also says what is wrong with
 * a value that has no JSON form.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class ValueEncoder(private val json: Json) {
  /** A configuration that changes what a class is written as leaves everything to `encodeToDynamic`. */
  private val plain = json.configuration.run {
    namingStrategy == null && explicitNulls && classDiscriminatorMode != ClassDiscriminatorMode.ALL_JSON_OBJECTS
  }

  /**
   * The JavaScript objects of the [JsonObject]s written so far, for as long as those live: a text style or an icon is one [JsonObject]
   * however many widgets it is sent to. A batch is only read, so its changes may share an object.
   */
  private val objects = JsWeakMap<JsonObject, Any>()

  private val root = ValueWriter(null)

  fun <T> encode(serializer: SerializationStrategy<T>, value: T): dynamic {
    if (!plain || !isPlain(serializer.descriptor)) return json.encodeToDynamic(serializer, value)
    return try {
      root.result = null
      serializer.serialize(root, value)
      root.result
    } catch (_: NotPlain) {
      json.encodeToDynamic(serializer, value)
    }
  }

  private fun isPlain(descriptor: SerialDescriptor): Boolean {
    if (descriptor.isInline) return false
    val kind = descriptor.kind
    return kind === SerialKind.CONTEXTUAL || kind === StructureKind.CLASS || kind is PrimitiveKind || kind === SerialKind.ENUM
  }

  private fun dynamicOf(element: JsonElement): dynamic = when (element) {
    is JsonPrimitive -> dynamicOf(element)
    is JsonObject -> objects[element] ?: objectOf(element)
    is JsonArray -> {
      val array = js("[]")
      for (item in element) array.push(dynamicOf(item))
      array
    }
  }

  private fun objectOf(element: JsonObject): dynamic {
    val o = js("{}")
    for ((key, value) in element) o[key] = dynamicOf(value)
    objects.set(element, o.unsafeCast<Any>())
    return o
  }

  private fun dynamicOf(primitive: JsonPrimitive): dynamic {
    if (primitive === JsonNull) return null
    val content = primitive.content
    return when {
      primitive.isString -> content
      content == "true" -> true
      content == "false" -> false
      content.isEmpty() -> throw NotPlain
      else -> exact(numberOf(content))
    }
  }

  /**
   * At the top of a value [target] is null and the value is the [result]; inside a class the value is a field of [target].
   *
   * It is a [JsonEncoder] because a JSON-level codec asks for one. A member that a later kotlinx.serialization adds to that interface
   * would have to be written here too: it stops this file from compiling, not a published bundle from working.
   */
  @OptIn(SealedSerializationApi::class)
  private inner class ValueWriter(private val target: dynamic) :
    AbstractEncoder(),
    JsonEncoder {
    var result: dynamic = null
    private var field = ""

    override val json: Json get() = this@ValueEncoder.json
    override val serializersModule: SerializersModule get() = json.serializersModule

    private fun write(value: dynamic) {
      if (target == null) result = value else target[field] = value
    }

    override fun encodeElement(descriptor: SerialDescriptor, index: Int): Boolean {
      field = descriptor.getElementName(index)
      return true
    }

    override fun shouldEncodeElementDefault(descriptor: SerialDescriptor, index: Int): Boolean = json.configuration.encodeDefaults

    override fun beginStructure(descriptor: SerialDescriptor): CompositeEncoder {
      if (descriptor.kind !== StructureKind.CLASS) throw NotPlain
      val o = js("{}")
      write(o)
      return ValueWriter(o)
    }

    override fun <T> encodeSerializableValue(serializer: SerializationStrategy<T>, value: T) {
      if (isPlain(serializer.descriptor)) serializer.serialize(this, value) else write(json.encodeToDynamic(serializer, value))
    }

    override fun encodeJsonElement(element: JsonElement) = write(dynamicOf(element))
    override fun encodeInline(descriptor: SerialDescriptor): Encoder = throw NotPlain
    override fun encodeNull() = write(null)
    override fun encodeBoolean(value: Boolean) = write(value)
    override fun encodeByte(value: Byte) = write(value)
    override fun encodeShort(value: Short) = write(value)
    override fun encodeInt(value: Int) = write(value)
    override fun encodeLong(value: Long) = write(exact(value.toDouble()))
    override fun encodeFloat(value: Float) = write(exact(value.toDouble()))
    override fun encodeDouble(value: Double) = write(exact(value))
    override fun encodeChar(value: Char) = write(value.toString())
    override fun encodeString(value: String) = write(value)
    override fun encodeEnum(enumDescriptor: SerialDescriptor, index: Int) = write(enumDescriptor.getElementName(index))
    override fun encodeValue(value: Any): Unit = throw NotPlain
  }

  private companion object {
    private const val MAX_SAFE_INTEGER = 9007199254740991.0
  }

  /** [value] if JavaScript holds it as it was written: finite, and not an integer past the ones a double tells apart. */
  private fun exact(value: Double): Double = if (abs(value) <= MAX_SAFE_INTEGER) value else throw NotPlain
}

/** What [ValueEncoder] does not write itself. */
private object NotPlain : RuntimeException()

@JsName("Number")
private external fun numberOf(text: String): Double

@JsName("WeakMap")
private external class JsWeakMap<K : Any, V : Any> {
  operator fun get(key: K): V?
  fun set(key: K, value: V)
}
