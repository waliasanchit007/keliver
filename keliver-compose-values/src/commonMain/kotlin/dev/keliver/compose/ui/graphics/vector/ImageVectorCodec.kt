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
package dev.keliver.compose.ui.graphics.vector

import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.PathFillType
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RefusedForm
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The wire of an icon (docs/COMPOSE_GENERATOR_DESIGN.md §47).
 *
 * An icon of a host's group is its **name**, a string: `"Filled.ChevronRight"`.
 *
 * An app's own icon is an object, `{"s":[24],"n":"Home","p":["M10 20v-6h4v6"]}`; what has Compose's default is left out:
 * - `s`: the size: `[width, height, viewportWidth, viewportHeight]`; `[width, height]` when the viewport has the same
 *   numbers, `[width]` when all four are one number;
 * - `n` the name, `t` the tint, `b` its blend mode, `m` 1 when the icon mirrors in a right-to-left layout;
 * - `p`: what it draws, in order. A path filled with plain black (every exported icon) is its SVG text; another path is an object:
 *   `d` its text, `n` its name, `e` 1 for an even-odd fill, `f` the fill (a colour, or a gradient as [BrushCodec] writes it; no
 *   `f`: no fill), `fa` its alpha, `s` the stroke's brush, `sa` its alpha, `w` its width, `c` its cap, `j` its join, `mi` its
 *   miter, `t0`, `t1` and `to` the trim. A group is an object with `g`: what is in it, `n` its name, `r` its rotation, `px`, `py`
 *   its pivot, `sx`, `sy` its scale, `tx`, `ty` its translation, and `clip` its clip path's text.
 *
 * An icon over the limits ([MAX_NODES], [MAX_DEPTH], [MAX_PATH_TEXT], [MIN_SIZE_DP], [MAX_SIZE_DP]) or with a number no icon can have is
 * refused: the host draws its placeholder and says why, once.
 *
 * @form image-vector v2
 */
public object ImageVectorCodec : JsonCodec<ImageVector>("dev.keliver.compose.ImageVector") {
  /** The name of an icon that could not be read. The decoder has said so already, so a host draws its placeholder in silence. */
  @KeliverGeneratedApi
  public const val UNREADABLE: String = "?unreadable"

  /** [path] as the SVG text the wire carries, for a host that hands it to Compose's own parser. */
  @KeliverGeneratedApi
  public fun pathText(path: List<PathNode>): String = path.pathText()

  /** The paths and groups of one icon. A detailed flag has some 300. */
  internal const val MAX_NODES = 1_000

  /** Groups inside groups. */
  internal const val MAX_DEPTH = 32

  /** The characters of all its paths and clips together. */
  internal const val MAX_PATH_TEXT = 100_000

  internal const val MAX_SIZE_DP = 4096f

  /** Compose throws while it measures an icon of no width that a modifier gives a size. */
  internal const val MIN_SIZE_DP = 0.1f

  /** A name no icon group has: the host draws its placeholder. */
  @OptIn(KeliverGeneratedApi::class)
  override fun harmless(): ImageVector = ImageVector(UNREADABLE)

  @OptIn(KeliverGeneratedApi::class)
  override fun toJson(value: ImageVector): JsonElement = if (value.isOwn) value.description else JsonPrimitive(value.name)

  override fun fromJson(json: JsonElement): ImageVector =
    if (json is JsonObject) OwnIconReader(json).read() else ImageVector(json.jsonPrimitive.content)
}

private val BlackFill = SolidColor(Color.Black)

/** A float as a JSON number of no more digits than it has; one that is not finite is a string, which the reader refuses. */
private fun num(v: Float): JsonPrimitive {
  if (v.isNaN() || v.isInfinite()) return JsonPrimitive("NaN")
  val i = v.toInt()
  return if (i.toFloat() == v) JsonPrimitive(i) else JsonPrimitive(v.shortText().toDouble())
}

private fun JsonObjectBuilder.put(key: String, value: Float, default: Float) {
  if (value != default) put(key, num(value))
}

private fun paint(brush: Brush): JsonElement = if (brush is SolidColor) ColorCodec.toJson(brush.value) else BrushCodec.toJson(brush)

internal fun writeOwnIcon(icon: ImageVector): JsonObject = buildJsonObject {
  val w = icon.defaultWidth.value
  val h = icon.defaultHeight.value
  val sizes = when {
    icon.viewportWidth != w || icon.viewportHeight != h -> listOf(w, h, icon.viewportWidth, icon.viewportHeight)
    w != h -> listOf(w, h)
    else -> listOf(w)
  }
  put("s", JsonArray(sizes.map(::num)))
  if (icon.name != DefaultGroupName) put("n", icon.name)
  if (icon.tintColor != Color.Unspecified) put("t", ColorCodec.toJson(icon.tintColor))
  if (icon.tintBlendMode != DefaultTintBlendMode) put("b", icon.tintBlendMode.value)
  if (icon.autoMirror) put("m", 1)
  put("p", JsonArray(icon.root.map(::writeNode)))
}

private fun writeNode(node: VectorNode): JsonElement = when (node) {
  is VectorPath -> writePath(node)
  is VectorGroup -> buildJsonObject {
    put("g", JsonArray(node.map(::writeNode)))
    if (node.name != DefaultGroupName) put("n", node.name)
    put("r", node.rotation, DefaultRotation)
    put("px", node.pivotX, DefaultPivotX)
    put("py", node.pivotY, DefaultPivotY)
    put("sx", node.scaleX, DefaultScaleX)
    put("sy", node.scaleY, DefaultScaleY)
    put("tx", node.translationX, DefaultTranslationX)
    put("ty", node.translationY, DefaultTranslationY)
    if (node.clipPathData.isNotEmpty()) put("clip", node.clipPathData.pathText())
  }
}

private fun writePath(path: VectorPath): JsonElement {
  val o = buildJsonObject {
    if (path.name != DefaultPathName) put("n", path.name)
    if (path.pathFillType != DefaultFillType) put("e", path.pathFillType.value)
    if (path.fill != BlackFill) path.fill?.let { put("f", paint(it)) }
    put("fa", path.fillAlpha, 1f)
    path.stroke?.let {
      // Without a brush no stroke is drawn, whatever its width and cap say (Material's own icon files say them).
      put("s", paint(it))
      put("sa", path.strokeAlpha, 1f)
      put("w", path.strokeLineWidth, DefaultStrokeLineWidth)
      if (path.strokeLineCap != DefaultStrokeLineCap) put("c", path.strokeLineCap.value)
      if (path.strokeLineJoin != DefaultStrokeLineJoin) put("j", path.strokeLineJoin.value)
      put("mi", path.strokeLineMiter, DefaultStrokeLineMiter)
    }
    put("t0", path.trimPathStart, DefaultTrimPathStart)
    put("t1", path.trimPathEnd, DefaultTrimPathEnd)
    put("to", path.trimPathOffset, DefaultTrimPathOffset)
  }
  val text = JsonPrimitive(path.pathData.pathText())
  val black = path.fill == BlackFill
  if (black && o.isEmpty()) return text
  return JsonObject(mapOf("d" to text) + (if (black) mapOf("f" to paint(BlackFill)) else emptyMap()) + o)
}

/** Reads an own icon, or throws a [RefusedForm] with the reason. */
private class OwnIconReader(private val json: JsonObject) {
  private val label = "the app's own icon '${(json["n"] as? JsonPrimitive)?.content.orEmpty().take(40)}'"
  private var nodes = 0
  private var characters = 0

  fun read(): ImageVector = try {
    val s = json.getValue("s").jsonArray.map { finite(it.jsonPrimitive.float, "a size") }
    val (w, h) = if (s.size == 1) listOf(s[0], s[0]) else s.take(2)
    val (vw, vh) = if (s.size == 4) s.drop(2) else listOf(w, h)
    val drawn = ImageVectorCodec.MIN_SIZE_DP..ImageVectorCodec.MAX_SIZE_DP
    if (w !in drawn || h !in drawn) refuse("is $w x $h dp (from 0.1 to ${ImageVectorCodec.MAX_SIZE_DP.toInt()} is drawn)")
    if (vw <= 0f || vh <= 0f) refuse("has a viewport of $vw x $vh")
    ImageVector.own(
      name = json["n"]?.jsonPrimitive?.content ?: DefaultGroupName,
      defaultWidth = Dp(w),
      defaultHeight = Dp(h),
      viewportWidth = vw,
      viewportHeight = vh,
      root = VectorGroup(children = children(json.getValue("p"), 1)),
      tintColor = json["t"]?.let(ColorCodec::fromJson) ?: Color.Unspecified,
      tintBlendMode = json["b"]?.let { BlendMode(it.jsonPrimitive.int) } ?: DefaultTintBlendMode,
      autoMirror = json.flag("m"),
      read = json,
    )
  } catch (e: RefusedForm) {
    throw e
  } catch (e: RuntimeException) {
    refuse("could not be read")
  }

  private fun refuse(why: String): Nothing = throw RefusedForm("$label $why; a placeholder instead")

  private fun finite(v: Float, what: String): Float = if (v.isNaN() || v.isInfinite()) refuse("has $what that is not a number") else v

  private fun JsonObject.num(key: String, default: Float): Float =
    this[key]?.let { finite(it.jsonPrimitive.float, "a value ('$key')") } ?: default

  private fun JsonObject.flag(key: String): Boolean = this[key]?.jsonPrimitive?.int == 1

  private fun children(json: JsonElement, depth: Int): List<VectorNode> {
    if (depth > ImageVectorCodec.MAX_DEPTH) refuse("has groups more than ${ImageVectorCodec.MAX_DEPTH} deep")
    return json.jsonArray.map { node ->
      if (++nodes > ImageVectorCodec.MAX_NODES) refuse("has more than ${ImageVectorCodec.MAX_NODES} paths and groups")
      when {
        node is JsonPrimitive -> path(JsonObject(emptyMap()), pathText(node), BlackFill)
        node is JsonObject && "g" in node -> group(node, depth)
        node is JsonObject -> path(node, pathText(node.getValue("d")), node["f"]?.let(::brush))
        else -> refuse("has a part that is neither a path nor a group")
      }
    }
  }

  private fun pathText(json: JsonElement): PathText {
    val text = json.jsonPrimitive.content
    characters += text.length
    if (characters > ImageVectorCodec.MAX_PATH_TEXT) refuse("has more than ${ImageVectorCodec.MAX_PATH_TEXT} characters of paths")
    return PathText(text)
  }

  private fun brush(json: JsonElement): Brush = if (json is JsonArray) BrushCodec.fromJson(json) else SolidColor(ColorCodec.fromJson(json))

  private fun group(o: JsonObject, depth: Int) = VectorGroup(
    name = o["n"]?.jsonPrimitive?.content ?: DefaultGroupName,
    rotation = o.num("r", DefaultRotation),
    pivotX = o.num("px", DefaultPivotX),
    pivotY = o.num("py", DefaultPivotY),
    scaleX = o.num("sx", DefaultScaleX),
    scaleY = o.num("sy", DefaultScaleY),
    translationX = o.num("tx", DefaultTranslationX),
    translationY = o.num("ty", DefaultTranslationY),
    clipPathData = o["clip"]?.let(::pathText) ?: EmptyPath,
    children = children(o.getValue("g"), depth + 1),
  )

  private fun path(o: JsonObject, text: PathText, fill: Brush?) = VectorPath(
    name = o["n"]?.jsonPrimitive?.content ?: DefaultPathName,
    pathData = text,
    pathFillType = if (o.flag("e")) PathFillType.EvenOdd else PathFillType.NonZero,
    fill = fill,
    fillAlpha = o.num("fa", 1f),
    stroke = o["s"]?.let(::brush),
    strokeAlpha = o.num("sa", 1f),
    strokeLineWidth = o.num("w", DefaultStrokeLineWidth),
    strokeLineCap = o["c"]?.let { StrokeCap(it.jsonPrimitive.int) } ?: DefaultStrokeLineCap,
    strokeLineJoin = o["j"]?.let { StrokeJoin(it.jsonPrimitive.int) } ?: DefaultStrokeLineJoin,
    strokeLineMiter = o.num("mi", DefaultStrokeLineMiter),
    trimPathStart = o.num("t0", DefaultTrimPathStart),
    trimPathEnd = o.num("t1", DefaultTrimPathEnd),
    trimPathOffset = o.num("to", DefaultTrimPathOffset),
  )
}
