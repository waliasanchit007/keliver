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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.ui.graphics

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.ThemeSnapshotState
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.ui.ThemeSnapshot
import kotlin.jvm.JvmInline
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put

/**
 * The guest mirror of `androidx.compose.ui.graphics.Color`: a 64-bit value class, as in Compose.
 *
 * - An sRGB colour is packed as Compose packs it (ARGB in the high 32 bits, colour space 0).
 * - [Unspecified] has its own value.
 * - A theme reference (`MaterialTheme.colorScheme.primary`, `LocalContentColor.current`) uses the
 *   colour-space bits Compose never assigns ([REF_SPACE]), with the reference's index and an
 *   alpha byte, so `.copy(alpha = …)` works on it and the host resolves it under its own theme
 *   (docs/COMPOSE_GENERATOR_DESIGN.md §7).
 *
 * Wire: an ARGB number, `"u"`, or `{"ref":"colorScheme.primary","a":0.5}`.
 */
@Immutable
@JvmInline
@Serializable(with = ColorCodec::class)
public value class Color(public val value: ULong) {
  public val isReference: Boolean get() = (value and 0x3FUL) == REF_SPACE

  /** The reference's name ([ColorRefs]), or null for a literal colour. */
  public val referenceName: String? get() = if (isReference) ColorRefs.names[referenceIndex] else null

  internal val referenceIndex: Int get() = ((value shr 16) and 0xFFFFUL).toInt()

  /** The alpha this reference carries (`copy(alpha = …)`): the only one the wire has. */
  internal val ownAlpha: Float get() = ((value shr 8) and 0xFFUL).toInt() / 255f

  /**
   * What `LocalContentColor.current` answers a read inside a guest theme scope (docs/COMPOSE_GENERATOR_DESIGN.md §51): the colour the
   * scope provided, kept in the reference's high bits ([contentColorReading]). Null for every other colour.
   */
  private val scopeValue: Color?
    get() = when {
      !isReference || (value and SCOPE_BITS) == 0UL -> null
      (value and SCOPE_REFERENCE) != 0UL -> Color((value shr 32 shl 8) or REF_SPACE)
      else -> Color((value shr 32) shl 32)
    }

  public val alpha: Float get() = when {
    isReference -> if (ownAlpha != 1f) ownAlpha else scopeValue?.alpha ?: ownAlpha
    this == Unspecified -> 0f
    else -> ((argb ushr 24) and 0xFF) / 255f
  }

  // A reference's channels are the host's theme value (docs/COMPOSE_GENERATOR_DESIGN.md §44): a read of the theme snapshot,
  // so only the scope that reads one recomposes when the host's theme changes.
  public val red: Float get() = ((readArgb shr 16) and 0xFF) / 255f
  public val green: Float get() = ((readArgb shr 8) and 0xFF) / 255f
  public val blue: Float get() = (readArgb and 0xFF) / 255f

  /** The sRGB ARGB int of a literal colour (of a reference: the packing's own bits; read its channels instead). */
  public val argb: Int get() = (value shr 32).toInt()

  /**
   * The sRGB ARGB int the host's theme snapshot holds for this reference (a state read, so a recording that reads it is made again when
   * the theme changes), or null: not a reference, or a name the snapshot lacks. For the recorded draw members, which send literal colours.
   */
  @KeliverGeneratedApi
  public fun themeArgbOrNull(): Int? {
    if (!isReference) return null
    scopeValue?.let { return it.themeArgbOrNull() ?: it.argb }
    return ThemeSnapshotState.current.colors[referenceName] ?: ThemeSnapshot.Baseline.colors[referenceName]
  }

  // A name the snapshot lacks (a `*Defaults` colour such as DividerDefaults.color, which only the host can evaluate, or a
  // host older than a name) reads as the baseline's value, else as transparent black (0).
  private val readArgb: Int get() = if (isReference) themeArgbOrNull() ?: 0 else argb

  @Stable
  public fun copy(
    alpha: Float = this.alpha,
    red: Float = this.red,
    green: Float = this.green,
    blue: Float = this.blue,
  ): Color = when {
    // The scope's value stays (bits 6, 7 and the high half): a copy of a scope's content colour still reads as that colour.
    isReference -> Color((value and 0xFF00UL.inv()) or (alphaByte(alpha) shl 8))
    else -> Color(red = red, green = green, blue = blue, alpha = alpha)
  }

  override fun toString(): String = when {
    isReference -> "Color(ref=$referenceName, alpha=$alpha)"
    this == Unspecified -> "Color.Unspecified"
    else -> "Color(0x${argb.toUInt().toString(16).padStart(8, '0').uppercase()})"
  }

  public companion object {
    @Stable public val Black: Color = Color(0xFF000000)

    @Stable public val DarkGray: Color = Color(0xFF444444)

    @Stable public val Gray: Color = Color(0xFF888888)

    @Stable public val LightGray: Color = Color(0xFFCCCCCC)

    @Stable public val White: Color = Color(0xFFFFFFFF)

    @Stable public val Red: Color = Color(0xFFFF0000)

    @Stable public val Green: Color = Color(0xFF00FF00)

    @Stable public val Blue: Color = Color(0xFF0000FF)

    @Stable public val Yellow: Color = Color(0xFFFFFF00)

    @Stable public val Cyan: Color = Color(0xFF00FFFF)

    @Stable public val Magenta: Color = Color(0xFFFF00FF)

    @Stable public val Transparent: Color = Color(0x00000000)

    @Stable public val Unspecified: Color = Color(0x10UL)

    internal const val REF_SPACE_INT: Int = 0x3F

    /**
     * A reference to a host theme value by [name]: one of [ColorRefs.names], or a generated
     * `*Defaults` colour (`DividerDefaults.color`), which the host resolves by calling it.
     */
    public fun reference(name: String, alpha: Float = 1f): Color =
      Color((ColorRefs.indexOf(name).toULong() shl 16) or (alphaByte(alpha) shl 8) or REF_SPACE)

    /** The reference with [ColorRefs]' index [index], without looking a name up. */
    internal fun reference(index: Int): Color = Color((index.toULong() shl 16) or 0xFF00UL or REF_SPACE)

    /**
     * `LocalContentColor.current` under a guest scope that provided [provided]: on the wire the plain reference (the host resolves it
     * where the widget renders, so a Button inside the scope still gives its own content colour), for a read [provided]'s colour.
     */
    internal fun contentColorReading(provided: Color): Color {
      val plain = reference(ColorRefs.CONTENT_COLOR)
      // `LocalContentColor provides LocalContentColor.current.copy(alpha = …)`: what it read, with the alpha it was given.
      val seen = provided.scopeValue?.let { if (provided.ownAlpha == 1f) it else it.copy(alpha = provided.ownAlpha) } ?: provided
      return if (seen.isReference) {
        Color((((seen.value shr 8) and 0xFFFFFFUL) shl 32) or SCOPE_REFERENCE or plain.value)
      } else {
        Color((seen.value shr 32 shl 32) or SCOPE_LITERAL or plain.value)
      }
    }
  }
}

private fun alphaByte(alpha: Float): ULong = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().toULong()

private const val REF_SPACE: ULong = 0x3FUL

// Bits 6 and 7 of a reference: its high half holds an ARGB colour, or another reference's index and alpha.
private const val SCOPE_LITERAL: ULong = 0x40UL
private const val SCOPE_REFERENCE: ULong = 0x80UL
private const val SCOPE_BITS: ULong = 0xC0UL

@Stable public fun Color(color: Long): Color = Color((color.toULong() and 0xFFFFFFFFUL) shl 32)

@Stable public fun Color(color: Int): Color = Color((color.toULong() and 0xFFFFFFFFUL) shl 32)

@Stable
public fun Color(red: Int, green: Int, blue: Int, alpha: Int = 0xFF): Color = Color(
  ((alpha and 0xFF) shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF),
)

@Stable
public fun Color(red: Float, green: Float, blue: Float, alpha: Float = 1f): Color = Color(
  (red * 255f).roundToInt(),
  (green * 255f).roundToInt(),
  (blue * 255f).roundToInt(),
  (alpha * 255f).roundToInt(),
)

@Stable public val Color.isSpecified: Boolean get() = this != Color.Unspecified

@Stable public val Color.isUnspecified: Boolean get() = this == Color.Unspecified

/**
 * As `androidx.compose.ui.graphics.luminance`: the relative luminance of an sRGB colour, 0 (black) to 1 (white). On a theme
 * reference it is the host's value from the theme snapshot (design §44), read in the calling scope.
 */
public fun Color.luminance(): Float {
  fun linear(c: Float): Double = c.toDouble().let { if (it < 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
  val l = 0.2126 * linear(red) + 0.7152 * linear(green) + 0.0722 * linear(blue)
  return l.coerceIn(0.0, 1.0).toFloat()
}

/** Shadows' default colour, as `androidx.compose.ui.graphics.DefaultShadowColor`. */
public val DefaultShadowColor: Color = Color(0xFF000000)

public object ColorCodec : JsonCodec<Color>("dev.keliver.compose.Color") {
  /** Unspecified: Compose uses its own default. */
  override fun harmless(): Color = Color.Unspecified
  override fun toJson(value: Color): JsonElement = when {
    value.isReference -> buildJsonObject {
      put("ref", value.referenceName)
      // The reference's own alpha, never the one a read answers inside a guest theme scope: the host has that colour.
      if (value.ownAlpha != 1f) put("a", value.ownAlpha)
    }
    value == Color.Unspecified -> JsonPrimitive("u")
    else -> JsonPrimitive(value.argb.toLong() and 0xFFFFFFFFL)
  }

  override fun fromJson(json: JsonElement): Color = when {
    json is JsonObject -> Color.reference(json["ref"]!!.jsonPrimitive.content, json["a"]?.jsonPrimitive?.float ?: 1f)
    json.jsonPrimitive.isString -> Color.Unspecified
    else -> Color(json.jsonPrimitive.long)
  }
}
