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
import dev.keliver.compose.foundation.shape.CornerBasedShape
import dev.keliver.compose.foundation.shape.CornerSize
import dev.keliver.compose.foundation.shape.CutCornerShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.foundation.shape.ZeroCornerSize
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.DpSize
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import dev.keliver.ui.ShapeSnapshot
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The guest mirror of `androidx.compose.ui.graphics.Shape`. Only the shapes a host can rebuild are
 * values here: [RectangleShape], rounded and cut corners, and theme references. A guest-defined
 * shape (per-layout code) is not possible (docs/COMPOSE_GENERATOR_DESIGN.md §6, §11).
 *
 * Wire: `"rect"`, `{"rr":[ts,te,be,bs]}`, `{"cut":[…]}` (each corner a dp number or `"50%"`), or
 * `{"ref":"shapes.medium"}` (with `"up"` for a `*Defaults` shape read outside a theme scope and used inside it, §51 "Places"), or
 * `{"caret":[width,height]}` for a tooltip's arrow (§58).
 */
@Immutable
@Serializable(with = ShapeCodec::class)
public abstract class Shape internal constructor()

/**
 * A theme shape (`MaterialTheme.shapes.medium`), resolved by the host where it renders. Like Compose's `shapes.medium` it is a
 * [CornerBasedShape]: its corner sizes read the host's value from the theme snapshot (a state read,
 * docs/COMPOSE_GENERATOR_DESIGN.md §44.1), and zero where the host sent none. The wire is the name only; a read is never part of it.
 */
@Immutable
public class ShapeReference private constructor(
  public val name: String,
  /** The theme a `*Defaults` shape (`CardDefaults.shape`) was read in; null for `MaterialTheme.shapes`' own, which are the host's anywhere. */
  private val place: Place?,
  /** As `Color.up`: how many places further out than the widget that carries it this shape was read (§51, "Places"). For the host's converters. */
  @property:KeliverGeneratedApi public val up: Int,
) : CornerBasedShape(ZeroCornerSize, ZeroCornerSize, ZeroCornerSize, ZeroCornerSize) {
  internal constructor(name: String) : this(name, null, 0)

  public companion object {
    public fun of(name: String): ShapeReference = ShapeReference(name)

    internal fun of(name: String, up: Int): ShapeReference = ShapeReference(name, null, if (up >= 0) up else Place.UNKNOWN)

    /** The `*Defaults` shape [name] as read in the theme of [place]. */
    internal fun readIn(name: String, place: Place): ShapeReference = ShapeReference(name, place, 0)
  }

  /** Whether this shape means something else in another place (`Shape.at`). */
  internal val placed: Boolean get() = place != null

  /** This [placed] shape as [use] sends it. */
  internal fun inPlace(use: Place): Shape = if (use.themePlace === place) this else ShapeReference(name, null, use.upTo(place!!))

  private fun themed(): ShapeSnapshot? = ThemeSnapshotState.current.shapes[name]

  /** The corner sizes the host's theme snapshot holds for this shape (a state read), or null: no snapshot, or a shape that is not rounded. For the recorded draw members. */
  @KeliverGeneratedApi
  public fun themeCorners(): ShapeSnapshot? = themed()

  override val topStart: CornerSize get() = themed()?.let { CornerSize(Dp(it.topStart)) } ?: ZeroCornerSize
  override val topEnd: CornerSize get() = themed()?.let { CornerSize(Dp(it.topEnd)) } ?: ZeroCornerSize
  override val bottomEnd: CornerSize get() = themed()?.let { CornerSize(Dp(it.bottomEnd)) } ?: ZeroCornerSize
  override val bottomStart: CornerSize get() = themed()?.let { CornerSize(Dp(it.bottomStart)) } ?: ZeroCornerSize

  override fun equals(other: Any?): Boolean = other is ShapeReference && other.name == name && other.place === place && other.up == up
  override fun hashCode(): Int = name.hashCode()

  /**
   * A shape prints as the one it is: a theme shape the host's snapshot holds (docs/COMPOSE_GENERATOR_DESIGN.md §44) prints as
   * Compose prints it (`RoundedCornerShape(topStart = CornerSize(size = 8.0.dp), ...)`), a state read like the colour reads.
   * With no snapshot (an old host) or a shape the snapshot lacks, the reference's own name: `Shape(ref=shapes.small)`.
   *
   * Limit: the snapshot records only the four corner sizes, not the shape's kind, so a theme shape that is a `CutCornerShape` (or any other
   * `CornerBasedShape`) also prints as `RoundedCornerShape(...)` here. Rendering is unaffected (the reference resolves on the host); only
   * this text differs from Compose's, for such a theme.
   */
  override fun toString(): String {
    val shape = ThemeSnapshotState.current.shapes[name] ?: return "Shape(ref=$name)"
    return RoundedCornerShape(shape.topStart.dp, shape.topEnd.dp, shape.bottomEnd.dp, shape.bottomStart.dp).toString()
  }
}

private object Rectangle : Shape() {
  override fun toString(): String = "RectangleShape"
}

@Stable public val RectangleShape: Shape = Rectangle

/** `TooltipDefaults.caretShape(caretSize)`: a tooltip's arrow, which the host makes, for it points at the tooltip's anchor. */
@KeliverGeneratedApi
@Immutable
public class TooltipCaretShape(public val caretSize: DpSize) : Shape() {
  override fun equals(other: Any?): Boolean = other is TooltipCaretShape && other.caretSize == caretSize
  override fun hashCode(): Int = caretSize.hashCode()
  override fun toString(): String = "TooltipCaretShape(caretSize=$caretSize)"
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object ShapeCodec : JsonCodec<Shape>("dev.keliver.compose.Shape") {
  override fun harmless(): Shape = RectangleShape
  override fun toJson(value: Shape): JsonElement = when (value) {
    is RoundedCornerShape -> buildJsonObject { put("rr", corners(value.topStart, value.topEnd, value.bottomEnd, value.bottomStart)) }
    is CutCornerShape -> buildJsonObject { put("cut", corners(value.topStart, value.topEnd, value.bottomEnd, value.bottomStart)) }
    is ShapeReference -> buildJsonObject {
      put("ref", value.name)
      if (value.up != 0) put("up", value.up)
    }
    is TooltipCaretShape -> buildJsonObject {
      put("caret", JsonArray(listOf(JsonPrimitive(value.caretSize.width.value), JsonPrimitive(value.caretSize.height.value))))
    }
    else -> JsonPrimitive("rect")
  }

  override fun fromJson(json: JsonElement): Shape {
    if (json !is JsonObject) return RectangleShape
    json["ref"]?.let { return ShapeReference.of(it.jsonPrimitive.content, json["up"]?.jsonPrimitive?.int ?: 0) }
    json["caret"]?.let {
      val (width, height) = it.jsonArray.map { side -> Dp(side.jsonPrimitive.content.toFloat()) }
      return TooltipCaretShape(DpSize(width, height))
    }
    val rounded = json["rr"]
    val c = (rounded ?: json["cut"]!!).jsonArray.map(::corner)
    return if (rounded != null) RoundedCornerShape(c[0], c[1], c[2], c[3]) else CutCornerShape(c[0], c[1], c[2], c[3])
  }

  private fun corners(vararg c: CornerSize) = JsonArray(c.map { it.toJson() })
  private fun corner(e: JsonElement): CornerSize {
    val p = e.jsonPrimitive
    return if (p.isString) CornerSize(p.content.removeSuffix("%").toInt()) else CornerSize(dev.keliver.compose.ui.unit.Dp(p.content.toFloat()))
  }
}
