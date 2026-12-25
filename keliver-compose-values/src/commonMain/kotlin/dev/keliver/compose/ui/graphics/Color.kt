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
import dev.keliver.compose.wire.Place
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
import kotlinx.serialization.json.int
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
 * Wire: an ARGB number, `"u"`, or `{"ref":"colorScheme.primary","a":0.5}`; `{"ref":"LocalContentColor","up":2}` when the reference was
 * read further out than the widget it is sent to ([up], §51 "Places").
 */
@Immutable
@JvmInline
@Serializable(with = ColorCodec::class)
public value class Color(public val value: ULong) {
  public val isReference: Boolean get() = (value and 0x3FUL) == REF_SPACE

  /** The reference's name ([ColorRefs]), or null for a literal colour. */
  public val referenceName: String? get() = if (isReference) ColorRefs.names[referenceIndex] else null

  internal val referenceIndex: Int get() = ((value shr 16) and 0xFFFFUL).toInt()

  /** Where this reference was read ([Place.serial]), in bits 32 to 47: only `LocalContentColor` and `*Defaults` colours have one. */
  private val placeSerial: Int get() = ((value shr 32) and 0xFFFFUL).toInt()

  /**
   * How many places further out than the widget that carries it this reference was read (docs/COMPOSE_GENERATOR_DESIGN.md §51, "Places"):
   * 0 the widget's own, -1 a place that is not around the widget. For the host's converters.
   */
  @KeliverGeneratedApi
  public val up: Int get() = if (isReference) (value shr 48).toInt().let { if (it == NO_PLACE) Place.UNKNOWN else it } else 0

  /** Whether this colour means something else in another place ([Color.at]). */
  internal val placed: Boolean
    get() = isReference && (value shr 48) == 0UL && referenceIndex.let { it == ColorRefs.CONTENT_COLOR || it > ColorRefs.LAST_ROLE }

  /** This `*Defaults` colour as read in [place]. */
  internal fun readIn(place: Place): Color = Color(value or (place.serial.toULong() shl 32))

  /** This [placed] colour as [use] sends it. */
  internal fun inPlace(use: Place): Color {
    val here = if (referenceIndex == ColorRefs.CONTENT_COLOR) use.contentColorPlace else use.themePlace
    if (here.hasSerial(placeSerial)) return this
    val up = use.upToSerial(placeSerial)
    return if (up == 0) this else withUp(up)
  }

  private fun withUp(up: Int): Color = Color((value and 0xFFFFFFFFUL) or ((up and NO_PLACE).toULong() shl 48))

  public val alpha: Float get() = when {
    isReference -> ((value shr 8) and 0xFFUL).toInt() / 255f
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

    internal fun reference(name: String, alpha: Float, up: Int): Color =
      reference(name, alpha).let { if (up == 0) it else it.withUp(if (up in 1 until NO_PLACE) up else Place.UNKNOWN) }

    /** The reference with [ColorRefs]' index [index], without looking a name up. */
    internal fun reference(index: Int): Color = Color((index.toULong() shl 16) or 0xFF00UL or REF_SPACE)

    /** `LocalContentColor.current` in the place [serial], whose content colour only the host knows. */
    internal fun contentColorOf(serial: Int): Color = Color((serial.toULong() shl 32) or reference(ColorRefs.CONTENT_COLOR).value)
  }
}

private fun alphaByte(alpha: Float): ULong = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().toULong()

private const val REF_SPACE: ULong = 0x3FUL

/** [Color.up]'s bits (48 to 63) for a place that is not around the widget. */
private const val NO_PLACE: Int = 0xFFFF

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

@dev.keliver.compose.wire.KeliverGeneratedApi
public object ColorCodec : JsonCodec<Color>("dev.keliver.compose.Color") {
  /** Unspecified: Compose uses its own default. */
  override fun harmless(): Color = Color.Unspecified
  override fun toJson(value: Color): JsonElement = when {
    value.isReference -> buildJsonObject {
      put("ref", value.referenceName)
      if (value.alpha != 1f) put("a", value.alpha)
      if (value.up != 0) put("up", value.up)
    }
    value == Color.Unspecified -> JsonPrimitive("u")
    else -> JsonPrimitive(value.argb.toLong() and 0xFFFFFFFFL)
  }

  override fun fromJson(json: JsonElement): Color = when {
    json is JsonObject ->
      Color.reference(json["ref"]!!.jsonPrimitive.content, json["a"]?.jsonPrimitive?.float ?: 1f, json["up"]?.jsonPrimitive?.int ?: 0)
    json.jsonPrimitive.isString -> Color.Unspecified
    else -> Color(json.jsonPrimitive.long)
  }
}
