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

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.InternalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive

/**
 * A codec that writes one JSON element (docs/COMPOSE_GENERATOR_DESIGN.md §6). The protocol only
 * ever encodes with kotlinx.serialization's Json, so every mirror codec is JSON-level: a number,
 * a short string or a small object, chosen to read well in a protocol trace.
 */
@KeliverGeneratedApi
public abstract class JsonCodec<T>(name: String) : KSerializer<T> {
  // CONTEXTUAL, not a primitive kind: Kotlin/JS's encodeToDynamic (the guest's fast protocol
  // path) writes a top-level primitive-kind value through a primitive encoder, which flattened
  // an array value (an Alignment's [h,v]) to its first element. Found on the emulator in Gate A.
  @OptIn(ExperimentalSerializationApi::class, InternalSerializationApi::class)
  override val descriptor: SerialDescriptor = buildSerialDescriptor(name, SerialKind.CONTEXTUAL)

  public abstract fun toJson(value: T): JsonElement

  /** Strict: throws on a form this side cannot read (the editor's canvas relies on it to say so). */
  public abstract fun fromJson(json: JsonElement): T

  /**
   * The nearest harmless value, drawn in place of a form this side cannot read. A newer guest may write a form a released host
   * has never heard of (no lock level sees inside a value, and a released host cannot be patched), so [deserialize] never
   * throws: every codec must choose one.
   */
  protected abstract fun harmless(): T

  /** [harmless] for this [json], where what can be read of it decides which value is nearest. */
  internal open fun harmlessFor(json: JsonElement): T = harmless()

  override fun serialize(encoder: Encoder, value: T) {
    (encoder as JsonEncoder).encodeJsonElement(toJson(value))
  }

  override fun deserialize(decoder: Decoder): T {
    val json = (decoder as JsonDecoder).decodeJsonElement()
    val name = descriptor.serialName.removePrefix("dev.keliver.compose.")
    if (!WireDepth.isWithin(json)) return tooDeep(name)
    return decodeOrElse(name, json, ::fromJson) { harmlessFor(json) }
  }

  /** Not [harmlessFor]: that reads the value, which takes the same calls as decoding it. */
  @OptIn(KeliverGeneratedApi::class)
  private fun tooDeep(name: String): T {
    WireMismatches.report("a $name nested deeper than ${WireDepth.MAX} levels is not read; a default is used instead")
    return harmless()
  }
}

/** A form this side knows but does not draw (an icon over the limits), with a [message] that says what is drawn instead. */
internal class RefusedForm(override val message: String) : IllegalArgumentException(message)

/** [read] on [json], or [instead] (reported once) when it cannot be read. */
@OptIn(KeliverGeneratedApi::class)
internal fun <T> decodeOrElse(what: String, json: JsonElement, read: (JsonElement) -> T, instead: () -> T): T = try {
  read(json)
} catch (e: RefusedForm) {
  WireMismatches.report(e.message)
  instead()
} catch (e: RuntimeException) {
  unknownForm("a $what form", instead())
}

/** This element as a float, or null when it is not a JSON number of a finite float (a quoted number is not one). */
internal fun JsonElement.finiteFloatOrNull(): Float? {
  val p = this as? JsonPrimitive ?: return null
  if (p.isString) return null
  val f = (p.doubleOrNull ?: return null).toFloat()
  // Finite as a real Float, seen through its bits: on Kotlin/JS `toFloat()` alone keeps the double, so 1e39 would pass. The
  // value itself is left as `toFloat()` gives it, so that what a guest wrote reads back equal.
  return f.takeIf { Float.fromBits(f.toRawBits()).isFinite() }
}

/** A float from a JSON number, NaN for the unspecified marker `"u"`, or an infinity for `"inf"` and `"-inf"`. */
internal fun JsonElement.floatOrUnspecified(): Float {
  val p = jsonPrimitive
  if (!p.isString) return p.float
  return when (p.content) {
    "u" -> Float.NaN
    "inf" -> Float.POSITIVE_INFINITY
    "-inf" -> Float.NEGATIVE_INFINITY
    else -> p.float
  }
}

/**
 * JSON has no infinity: a guest's `JSON.stringify` writes null for one, so `widthIn(max = Dp.Infinity)` reached the host as 0.
 * It crosses as `"inf"` or `"-inf"`, as a recorded call's floats do.
 */
internal fun floatOrUnspecified(value: Float): JsonElement = when {
  value.isNaN() -> JsonPrimitive("u")
  value == Float.POSITIVE_INFINITY -> JsonPrimitive("inf")
  value == Float.NEGATIVE_INFINITY -> JsonPrimitive("-inf")
  else -> JsonPrimitive(value.toCompact())
}

/**
 * A float as the JVM prints it (`8.0`, not Kotlin/JS's `8`), for the `toString()` of values Compose prints with floats
 * (`Dp`, `CornerSize`): an integral value keeps its `.0`. The digits of a non-integral float are the platform's own:
 * Kotlin/JS can print more of them than the JVM, so a guest in QuickJS matches Compose's text for integral values only.
 */
internal fun Float.toComposeString(): String {
  val s = toString()
  return if (s.any { it == '.' || it == 'E' || it == 'e' || it == 'N' || it == 'I' }) s else "$s.0"
}

/** 16.0f writes as 16, 1.5f as 1.5: shorter traces, the same value. */
internal fun Float.toCompact(): Number {
  val i = toInt()
  return if (i.toFloat() == this) i else this
}
