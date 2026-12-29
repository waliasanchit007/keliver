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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.ui.graphics

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import dev.keliver.compose.wire.WireMismatches
import dev.keliver.compose.wire.at
import dev.keliver.compose.wire.finiteFloatOrNull
import dev.keliver.compose.wire.unknownForm
import kotlin.jvm.JvmInline
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * MS4-49b (docs/COMPOSE_GENERATOR_DESIGN.md §38): the guest mirrors of `Brush` (solid and gradient brushes), `Shadow`,
 * `TileMode`, `StrokeCap` and `StrokeJoin`, written by hand like the other value mirrors. A coordinate that is
 * `Float.POSITIVE_INFINITY` (`Offset.Infinite`, `Brush`'s default gradient end) crosses as JSON null, because JSON has no
 * infinity. A shader brush Compose builds from a size (`ShaderBrush` subclasses) is not mirrored: only the factories below.
 */

/** The guest mirror of `androidx.compose.ui.graphics.TileMode`. Wire: 0 Clamp, 1 Repeated, 2 Mirror, 3 Decal. */
@Immutable
@JvmInline
public value class TileMode internal constructor(public val value: Int) {
  public companion object {
    @Stable public val Clamp: TileMode = TileMode(0)

    @Stable public val Repeated: TileMode = TileMode(1)

    @Stable public val Mirror: TileMode = TileMode(2)

    @Stable public val Decal: TileMode = TileMode(3)
  }
}

/** The guest mirror of `androidx.compose.ui.graphics.StrokeCap`. Wire: 0 Butt, 1 Round, 2 Square. */
@Immutable
@JvmInline
public value class StrokeCap internal constructor(public val value: Int) {
  public companion object {
    @Stable public val Butt: StrokeCap = StrokeCap(0)

    @Stable public val Round: StrokeCap = StrokeCap(1)

    @Stable public val Square: StrokeCap = StrokeCap(2)
  }
}

/** The guest mirror of `androidx.compose.ui.graphics.StrokeJoin`. Wire: 0 Miter, 1 Round, 2 Bevel. */
@Immutable
@JvmInline
public value class StrokeJoin internal constructor(public val value: Int) {
  public companion object {
    @Stable public val Miter: StrokeJoin = StrokeJoin(0)

    @Stable public val Round: StrokeJoin = StrokeJoin(1)

    @Stable public val Bevel: StrokeJoin = StrokeJoin(2)
  }
}

/** The guest mirror of `androidx.compose.ui.graphics.Shadow`. Wire: `{"color":…,"x":…,"y":…,"blur":…}`. */
@Immutable
public class Shadow(
  public val color: Color = Color(0xFF000000),
  public val offset: Offset = Offset.Zero,
  public val blurRadius: Float = 0.0f,
) {
  public fun copy(color: Color = this.color, offset: Offset = this.offset, blurRadius: Float = this.blurRadius): Shadow = Shadow(color, offset, blurRadius)

  override fun equals(other: Any?): Boolean = other is Shadow &&
    other.color == color &&
    other.offset == offset &&
    other.blurRadius == blurRadius

  override fun hashCode(): Int = (color.hashCode() * 31 + offset.hashCode()) * 31 + blurRadius.hashCode()
  override fun toString(): String = "Shadow(color=$color, offset=$offset, blurRadius=$blurRadius)"

  public companion object {
    @Stable public val None: Shadow = Shadow()
  }
}

/**
 * The guest mirror of `androidx.compose.ui.graphics.Brush`: [SolidColor] and the gradient factories (`linearGradient`,
 * `horizontalGradient`, `verticalGradient`, `radialGradient`, `sweepGradient`, each with its `colorStops` and `colors`
 * overloads). The host makes Compose's brush of the same description.
 */
@Immutable
@Serializable(with = BrushCodec::class)
public sealed class Brush {
  internal abstract fun toJson(): JsonElement

  /** The colours as they were read when this brush is [placed] (its JSON does not say where that was), else null. */
  internal abstract val placedColors: List<Color>?

  /** Whether a colour of this brush means something else in another place (docs/COMPOSE_GENERATOR_DESIGN.md §51). */
  internal val placed: Boolean get() = placedColors != null

  /** This [placed] brush as [use] sends it. */
  internal abstract fun inPlace(use: Place): Brush

  public companion object {
    public fun linearGradient(
      vararg colorStops: Pair<Float, Color>,
      start: Offset = Offset.Zero,
      end: Offset = Offset.Infinite,
      tileMode: TileMode = TileMode.Clamp,
    ): Brush = Gradient.linear(colorStops.map { it.second }, colorStops.map { it.first }, start.x, start.y, end.x, end.y, tileMode)

    public fun linearGradient(
      colors: List<Color>,
      start: Offset = Offset.Zero,
      end: Offset = Offset.Infinite,
      tileMode: TileMode = TileMode.Clamp,
    ): Brush = Gradient.linear(colors, null, start.x, start.y, end.x, end.y, tileMode)

    public fun horizontalGradient(
      vararg colorStops: Pair<Float, Color>,
      startX: Float = 0.0f,
      endX: Float = Float.POSITIVE_INFINITY,
      tileMode: TileMode = TileMode.Clamp,
    ): Brush = Gradient.linear(colorStops.map { it.second }, colorStops.map { it.first }, startX, 0.0f, endX, 0.0f, tileMode)

    public fun horizontalGradient(
      colors: List<Color>,
      startX: Float = 0.0f,
      endX: Float = Float.POSITIVE_INFINITY,
      tileMode: TileMode = TileMode.Clamp,
    ): Brush = Gradient.linear(colors, null, startX, 0.0f, endX, 0.0f, tileMode)

    public fun verticalGradient(
      vararg colorStops: Pair<Float, Color>,
      startY: Float = 0.0f,
      endY: Float = Float.POSITIVE_INFINITY,
      tileMode: TileMode = TileMode.Clamp,
    ): Brush = Gradient.linear(colorStops.map { it.second }, colorStops.map { it.first }, 0.0f, startY, 0.0f, endY, tileMode)

    public fun verticalGradient(
      colors: List<Color>,
      startY: Float = 0.0f,
      endY: Float = Float.POSITIVE_INFINITY,
      tileMode: TileMode = TileMode.Clamp,
    ): Brush = Gradient.linear(colors, null, 0.0f, startY, 0.0f, endY, tileMode)

    public fun radialGradient(
      vararg colorStops: Pair<Float, Color>,
      center: Offset = Offset.Unspecified,
      radius: Float = Float.POSITIVE_INFINITY,
      tileMode: TileMode = TileMode.Clamp,
    ): Brush = Gradient.radial(colorStops.map { it.second }, colorStops.map { it.first }, center, radius, tileMode)

    public fun radialGradient(
      colors: List<Color>,
      center: Offset = Offset.Unspecified,
      radius: Float = Float.POSITIVE_INFINITY,
      tileMode: TileMode = TileMode.Clamp,
    ): Brush = Gradient.radial(colors, null, center, radius, tileMode)

    public fun sweepGradient(
      vararg colorStops: Pair<Float, Color>,
      center: Offset = Offset.Unspecified,
    ): Brush = Gradient.sweep(colorStops.map { it.second }, colorStops.map { it.first }, center)

    public fun sweepGradient(
      colors: List<Color>,
      center: Offset = Offset.Unspecified,
    ): Brush = Gradient.sweep(colors, null, center)
  }

  /** A gradient, by its description. */
  internal class Gradient private constructor(private val description: JsonArray, override val placedColors: List<Color>? = null) : Brush() {
    override fun toJson(): JsonElement = description
    override fun inPlace(use: Place): Brush = Gradient(JsonArray(description.mapIndexed { i, part -> if (i == COLORS) colors(placedColors!!.map { it.at(use) }) else part }))
    override fun equals(other: Any?): Boolean = other is Gradient && other.description == description && other.placedColors == placedColors
    override fun hashCode(): Int = description.hashCode()
    override fun toString(): String = "Brush$description"

    companion object {
      /** A gradient read back from its description (already checked by [BrushCodec.parts]). */
      fun of(description: JsonElement): Gradient = Gradient(description.jsonArray)

      /** The colours' index in the description of every kind. */
      private const val COLORS = 1

      private fun gradient(colors: List<Color>, vararg parts: JsonElement): Gradient =
        Gradient(JsonArray(parts.asList()), colors.takeIf { it.any(Color::placed) })

      private fun num(v: Float): JsonElement = if (v.isNaN() || v.isInfinite()) JsonNull else JsonPrimitive(v)
      private fun colors(c: List<Color>): JsonElement = JsonArray(c.map { ColorCodec.toJson(it) })

      // A stop that is not finite has no JSON number: a string, which the reader refuses.
      private fun stops(s: List<Float>?): JsonElement =
        if (s == null) JsonNull else JsonArray(s.map { if (it.isNaN() || it.isInfinite()) JsonPrimitive("NaN") else JsonPrimitive(it) })
      private fun point(o: Offset): JsonElement = if (o == Offset.Unspecified) JsonNull else JsonArray(listOf(num(o.x), num(o.y)))

      fun linear(colors: List<Color>, stops: List<Float>?, sx: Float, sy: Float, ex: Float, ey: Float, tile: TileMode): Gradient =
        gradient(colors, JsonPrimitive("l"), colors(colors), stops(stops), JsonArray(listOf(num(sx), num(sy))), JsonArray(listOf(num(ex), num(ey))), JsonPrimitive(tile.value))

      fun radial(colors: List<Color>, stops: List<Float>?, center: Offset, radius: Float, tile: TileMode): Gradient =
        gradient(colors, JsonPrimitive("r"), colors(colors), stops(stops), point(center), num(radius), JsonPrimitive(tile.value))

      fun sweep(colors: List<Color>, stops: List<Float>?, center: Offset): Gradient =
        gradient(colors, JsonPrimitive("w"), colors(colors), stops(stops), point(center))
    }
  }
}

/** The guest mirror of `androidx.compose.ui.graphics.SolidColor`. */
@Immutable
public class SolidColor(public val value: Color) : Brush() {
  override fun toJson(): JsonElement = JsonArray(listOf(JsonPrimitive("s"), ColorCodec.toJson(value)))
  override val placedColors: List<Color>? get() = if (value.placed) listOf(value) else null
  override fun inPlace(use: Place): Brush = SolidColor(value.inPlace(use))
  override fun equals(other: Any?): Boolean = other is SolidColor && other.value == value
  override fun hashCode(): Int = value.hashCode()
  override fun toString(): String = "SolidColor(value=$value)"
}

/**
 * The wire of a [Brush]: `["s",color]`, or a gradient: `["l",colors,stops|null,[x0,y0],[x1,y1],tileMode]`,
 * `["r",colors,stops|null,[cx,cy]|null,radius|null,tileMode]`, `["w",colors,stops|null,[cx,cy]|null]` (a coordinate that is
 * infinite or unspecified is null; a null centre is the shape's centre). A gradient with a number that is not finite is a
 * transparent brush and one report: a platform's gradient throws on such a number while it draws.
 */
@dev.keliver.compose.wire.KeliverGeneratedApi
public object BrushCodec : JsonCodec<Brush>("dev.keliver.compose.Brush") {
  override fun harmless(): Brush = SolidColor(Color.Transparent)
  override fun toJson(value: Brush): JsonElement = value.toJson()

  private val KINDS = setOf("s", "l", "r", "w")

  /** A brush as the host reads it: the kind and its parts, read from the wire (a gradient is not rebuilt as a guest object). */
  public class Parts(
    public val kind: String,
    public val colors: List<Color>,
    public val stops: List<Float>?,
    /** Linear: start x, y, end x, y; radial and sweep: centre x, y (null: the centre of the shape). Null entries are infinite. */
    public val points: List<Float?>,
    public val radius: Float?,
    public val tileMode: TileMode,
  )

  /** The brush a wire describes (a gradient keeps its description; [parts] reads it). */
  override fun fromJson(json: JsonElement): Brush {
    val kind = json.jsonArray[0].jsonPrimitive.content
    if (kind !in KINDS) return unknownForm("a brush of kind", kind, SolidColor(Color.Transparent))
    val p = parts(json)
    return if (p.kind == "s") SolidColor(p.colors.single()) else Brush.Gradient.of(json)
  }

  /** [brush]'s description, for a host that builds Compose's brush from it, and for a recorded draw, whose colours keep their place. */
  public fun parts(brush: Brush): Parts = parts(brush.toJson(), brush.placedColors)

  public fun parts(json: JsonElement): Parts = parts(json, null)

  @OptIn(KeliverGeneratedApi::class)
  private fun parts(json: JsonElement, read: List<Color>?): Parts {
    val a = json.jsonArray
    val kind = a[0].jsonPrimitive.content
    if (kind == "s") return Parts(kind, read ?: listOf(ColorCodec.fromJson(a[1])), null, emptyList(), null, TileMode.Clamp)
    // Replaced here, not thrown: a host also asks for the parts of a brush while it composes.
    if (!hasFiniteNumbers(a)) {
      WireMismatches.report("a gradient with a number that is not finite is not drawn; a transparent brush instead")
      return Parts("s", listOf(Color.Transparent), null, emptyList(), null, TileMode.Clamp)
    }
    val colors = read ?: a[1].jsonArray.map { ColorCodec.fromJson(it) }
    val stops = a[2].takeIf { it !is JsonNull }?.jsonArray?.map { it.jsonPrimitive.float }
    fun coord(e: JsonElement): Float? = if (e is JsonNull) null else e.jsonPrimitive.float

    // Two numbers, no fewer: the host reads both, in a frame.
    fun point(e: JsonElement): List<Float?> = e.jsonArray.let { listOf(coord(it[0]), coord(it[1])) }
    fun center(e: JsonElement): List<Float?> = if (e is JsonNull) emptyList() else point(e)
    return when (kind) {
      "l" -> Parts(kind, colors, stops, point(a[3]) + point(a[4]), null, TileMode(a[5].jsonPrimitive.int))
      "r" -> Parts(kind, colors, stops, center(a[3]), coord(a[4]), TileMode(a[5].jsonPrimitive.int))
      "w" -> Parts(kind, colors, stops, center(a[3]), null, TileMode.Clamp)
      else -> error("a brush of kind '${kind.take(8)}'")
    }
  }
}

/**
 * Whether every number of the gradient [a] (a brush's wire) is finite: its stops, coordinates, radius and the alphas of its
 * theme colours. A coordinate or a radius that is null is infinity, and passes. A coordinate or a radius beyond
 * [MAX_GRADIENT_COORDINATE] pixels is refused too: the shader squares and subtracts them while it draws, where a finite `Float` near
 * its limit overflows.
 */
internal fun hasFiniteNumbers(a: JsonArray): Boolean {
  fun finite(e: JsonElement) = e.finiteFloatOrNull() != null
  fun coordinate(e: JsonElement) = e is JsonNull || e.finiteFloatOrNull()?.let { it in -MAX_GRADIENT_COORDINATE..MAX_GRADIENT_COORDINATE } == true
  fun finiteOrNull(e: JsonElement) = coordinate(e)
  fun point(e: JsonElement) = (e as? JsonArray)?.all(::finiteOrNull) != false
  if (a[1].jsonArray.any { (it as? JsonObject)?.get("a")?.let(::finite) == false }) return false
  if ((a[2] as? JsonArray)?.all(::finite) == false) return false
  return when (a[0].jsonPrimitive.content) {
    "l" -> point(a[3]) && point(a[4])
    "r" -> point(a[3]) && finiteOrNull(a[4])
    "w" -> point(a[3])
    else -> true
  }
}

/** Far beyond any screen (a billion pixels), and far below where a `Float` squared overflows. */
internal const val MAX_GRADIENT_COORDINATE: Float = 1e9f

@dev.keliver.compose.wire.KeliverGeneratedApi
public object ShadowCodec {
  public fun toJson(value: Shadow): JsonElement = buildJsonObject {
    put("color", ColorCodec.toJson(value.color))
    put("x", JsonPrimitive(value.offset.x))
    put("y", JsonPrimitive(value.offset.y))
    put("blur", JsonPrimitive(value.blurRadius))
  }

  public fun fromJson(json: JsonElement): Shadow {
    val o = json.jsonObject
    // Numbers that are not finite reach the text's shadow layer as it draws: refused, as the style's other faults are.
    return Shadow(
      ColorCodec.fromJson(o.getValue("color")),
      Offset(dev.keliver.compose.wire.WireNumbers.finiteFloat(o["x"], "a shadow's offset"), dev.keliver.compose.wire.WireNumbers.finiteFloat(o["y"], "a shadow's offset")),
      dev.keliver.compose.wire.WireNumbers.finiteFloat(o["blur"], "a shadow's blur radius"),
    )
  }
}
