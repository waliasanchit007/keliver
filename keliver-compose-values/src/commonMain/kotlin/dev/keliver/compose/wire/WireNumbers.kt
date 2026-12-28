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

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull

/**
 * The one place a host decoder reads a number from the wire. kotlinx's own `float` and `double` take `NaN`, `"Infinity"` and `1e999`
 * (which is infinite), and a guest's own types never send them: a host that passed one on would round it while it lays out or draws,
 * where nothing can catch the throw. Each reader here takes what kotlinx's reader of the same name takes (a JSON number, or a quoted
 * one), and refuses a number that is not finite, or an `Int` outside what the value can mean.
 *
 * The `OrNull` readers answer null, so that a decoder uses its own fallback for a missing value; the others throw
 * [IllegalArgumentException], which a codec's `decodeOrElse`, a transition's part or an animation spec already turns into its
 * fallback, reported once.
 */
@KeliverGeneratedApi
public object WireNumbers {
  /** [json] as a finite `Float`, or null. A number beyond a `Float`'s range (`1e39`) is infinite as a `Float`, and so refused. */
  public fun finiteFloatOrNull(json: JsonElement?): Float? {
    val p = json as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    val f = p.floatOrNull ?: return null
    // Seen through its bits: on Kotlin/JS `toFloat()` keeps the double, so 1e39 would pass as finite.
    return f.takeIf { Float.fromBits(it.toRawBits()).isFinite() }
  }

  /** [json] as a finite `Float`; throws [IllegalArgumentException] naming [what] when it is not one. */
  public fun finiteFloat(json: JsonElement?, what: String): Float =
    finiteFloatOrNull(json) ?: throw IllegalArgumentException("Keliver: $what is not a finite number")

  /** [json] as a finite `Double`, or null. */
  public fun finiteDoubleOrNull(json: JsonElement?): Double? {
    val p = json as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.doubleOrNull?.takeIf { it.isFinite() }
  }

  /** [json] as a finite `Double`; throws [IllegalArgumentException] naming [what] when it is not one. */
  public fun finiteDouble(json: JsonElement?, what: String): Double =
    finiteDoubleOrNull(json) ?: throw IllegalArgumentException("Keliver: $what is not a finite number")

  /** [json] as an `Int` within [range], or null (not an integer, beyond an `Int`, or outside [range]). */
  public fun intOrNull(json: JsonElement?, range: IntRange): Int? {
    val p = json as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.intOrNull?.takeIf { it in range }
  }

  /** [json] as an `Int` within [range]; throws [IllegalArgumentException] naming [what] when it is not one. */
  public fun int(json: JsonElement?, range: IntRange, what: String): Int =
    intOrNull(json, range) ?: throw IllegalArgumentException("Keliver: $what is not an integer in $range")

  /** [value] when it is finite, else [fallback]: a value a host computed from wire numbers (an animation's frame, a form's result). */
  public fun finiteOr(value: Float, fallback: Float): Float = if (value.isFinite()) value else fallback
}
