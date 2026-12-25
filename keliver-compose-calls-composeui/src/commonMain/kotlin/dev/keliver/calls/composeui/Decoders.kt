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
package dev.keliver.calls.composeui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.semantics.RoleCodec
import dev.keliver.compose.ui.unit.DpCodec
import dev.keliver.compose.ui.unit.TextUnitCodec
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

// The host half of the hand codecs that stay (docs/COMPOSE_GENERATOR_DESIGN.md §6): the arithmetic value
// classes, written once. The generated replay calls these for every Color, Dp, TextUnit, Offset, Size and
// Rect argument (the last three are Compose's own types in the guest too: MS4-13's C1-lite).

/** A literal colour, or `LocalContentColor.current` inside a replay ([ReplayContentColor]). Another theme reference is the guest's to resolve. */
@OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)
internal fun decodeColor(j: JsonElement): Color {
  val k = ColorCodec.fromJson(j)
  // `LocalContentColor.current`: the content colour where the widget is, from the modifier that replays (alpha, when given, replaces its own).
  if (k.referenceName == "LocalContentColor" && ReplayContentColor.active) {
    val base = ReplayContentColor.at(k.up)
    return if (k.alpha != 1f && base != Color.Unspecified) base.copy(alpha = k.alpha) else base
  }
  require(k.referenceName == null) { "a theme colour inside a call record needs the theme snapshot (MS4-14): ${k.referenceName}" }
  return if (k == dev.keliver.compose.ui.graphics.Color.Unspecified) Color.Unspecified else Color(k.argb)
}

internal fun decodeDp(j: JsonElement): Dp = Dp(DpCodec.fromJson(j).value)

/** The guest's hand-mirrored `Role` (an int on the wire, MS4-45's `role` setter) as Compose's. */
internal fun decodeRole(j: JsonElement): androidx.compose.ui.semantics.Role? = roleOfInt(RoleCodec.fromJson(j).value)

/** Every role Compose has, by the guest's int; an int this host does not know is null, so no role is set (never Button). */
internal fun roleOfInt(value: Int): androidx.compose.ui.semantics.Role? = when (value) {
  0 -> androidx.compose.ui.semantics.Role.Button
  1 -> androidx.compose.ui.semantics.Role.Checkbox
  2 -> androidx.compose.ui.semantics.Role.Switch
  3 -> androidx.compose.ui.semantics.Role.RadioButton
  4 -> androidx.compose.ui.semantics.Role.Tab
  5 -> androidx.compose.ui.semantics.Role.Image
  6 -> androidx.compose.ui.semantics.Role.DropdownList
  7 -> androidx.compose.ui.semantics.Role.ValuePicker
  8 -> androidx.compose.ui.semantics.Role.Carousel
  else -> null
}

internal fun decodeTextUnit(j: JsonElement): TextUnit {
  val k = TextUnitCodec.fromJson(j)
  return when {
    k.isSp -> k.value.sp
    k.isEm -> k.value.em
    else -> TextUnit.Unspecified
  }
}

/** A float that is not finite travels as `"inf"`, `"-inf"` or null (NaN): JSON has no such number. */
private fun JsonElement.finiteOrNot(): Float = when {
  this is JsonNull -> Float.NaN
  jsonPrimitive.isString && jsonPrimitive.content == "inf" -> Float.POSITIVE_INFINITY
  jsonPrimitive.isString && jsonPrimitive.content == "-inf" -> Float.NEGATIVE_INFINITY
  else -> jsonPrimitive.float
}

/** A primitive Float: a number, or the strings the guest's `floatWire` uses for what JSON cannot say ("NaN", "inf", "-inf"). */
internal fun decodeFloat(j: JsonElement): Float = when {
  j is JsonNull -> Float.NaN
  j.jsonPrimitive.isString && j.jsonPrimitive.content == "NaN" -> Float.NaN
  j.jsonPrimitive.isString && j.jsonPrimitive.content == "inf" -> Float.POSITIVE_INFINITY
  j.jsonPrimitive.isString && j.jsonPrimitive.content == "-inf" -> Float.NEGATIVE_INFINITY
  else -> j.jsonPrimitive.float
}

internal fun decodeDouble(j: JsonElement): Double = when {
  j is JsonNull -> Double.NaN
  j.jsonPrimitive.isString && j.jsonPrimitive.content == "NaN" -> Double.NaN
  j.jsonPrimitive.isString && j.jsonPrimitive.content == "inf" -> Double.POSITIVE_INFINITY
  j.jsonPrimitive.isString && j.jsonPrimitive.content == "-inf" -> Double.NEGATIVE_INFINITY
  else -> j.jsonPrimitive.double
}

internal fun decodeOffset(j: JsonElement): Offset = j.jsonArray.let { Offset(it[0].finiteOrNot(), it[1].finiteOrNot()) }

internal fun decodeSize(j: JsonElement): Size = j.jsonArray.let { Size(it[0].finiteOrNot(), it[1].finiteOrNot()) }

/** `[left,top,right,bottom]`, as the guest's `rectWire` writes it (MS4-13: the guest's Rect is Compose's own). */
internal fun decodeRect(j: JsonElement): Rect = j.jsonArray.let { Rect(it[0].finiteOrNot(), it[1].finiteOrNot(), it[2].finiteOrNot(), it[3].finiteOrNot()) }
