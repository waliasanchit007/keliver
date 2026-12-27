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
import dev.keliver.compose.ui.graphics.TileMode
import dev.keliver.compose.ui.graphics.hasFiniteNumbers
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RefusedForm
import dev.keliver.compose.wire.finiteFloatOrNull
import dev.keliver.compose.wire.wireName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * The wire of an icon (docs/COMPOSE_GENERATOR_DESIGN.md §54).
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
 * An icon over the limits ([MAX_NODES], [MAX_DEPTH], [MAX_PATH_TEXT], [MAX_GRADIENT_COLORS], [MIN_SIZE_DP], [MAX_SIZE_DP]) or with a number no icon can have is
 * refused: the host draws its placeholder and says why, once. So is a key or a value this version does not know, on the icon, a
 * group, a path or a brush: a newer guest's icon is never drawn as something else in silence.
 *
 * @form image-vector v2
 */
@dev.keliver.compose.wire.KeliverGeneratedApi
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

  /** The colours of all its gradients together: a host resolves each, and a platform's gradient holds them. */
  internal const val MAX_GRADIENT_COLORS = 1_000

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

/** The keys [ImageVectorCodec] writes for an icon, a group and a path: what the reader knows. */
private val IconKeys = setOf("s", "n", "t", "b", "m", "p")
private val GroupKeys = setOf("g", "n", "r", "px", "py", "sx", "sy", "tx", "ty", "clip")
private val PathKeys = setOf("d", "n", "e", "f", "fa", "s", "sa", "w", "c", "j", "mi", "t0", "t1", "to")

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

/** An app's own icon of this [name], in a report. */
@KeliverGeneratedApi
public fun ownIconLabel(name: String): String = "the app's own icon " + if (name.isEmpty()) "with no name" else "'${wireName(name)}'"

/** Reads an own icon, or throws a [RefusedForm] with the reason. */
private class OwnIconReader(private val json: JsonObject) {
  private val label by lazy { ownIconLabel((json["n"] as? JsonPrimitive)?.content.orEmpty()) }
  private var nodes = 0
  private var characters = 0
  private var gradientColors = 0

  fun read(): ImageVector = try {
    json.closed(IconKeys)
    val size = json.getValue("s").jsonArray
    if (size.size != 1 && size.size != 2 && size.size != 4) unknown("s")
    val s = size.map { it.finiteFloatOrNull() ?: refuse("has a size that is not a number") }
    val (w, h) = if (s.size == 1) listOf(s[0], s[0]) else s.take(2)
    val (vw, vh) = if (s.size == 4) s.drop(2) else listOf(w, h)
    val drawn = ImageVectorCodec.MIN_SIZE_DP..ImageVectorCodec.MAX_SIZE_DP
    if (w !in drawn || h !in drawn) refuse("has a size that is not drawn (0.1 to ${ImageVectorCodec.MAX_SIZE_DP.toInt()} dp is)")
    if (vw <= 0f || vh <= 0f) refuse("has a viewport of no size")
    ImageVector.own(
      name = json["n"]?.text("n") ?: DefaultGroupName,
      defaultWidth = Dp(w),
      defaultHeight = Dp(h),
      viewportWidth = vw,
      viewportHeight = vh,
      root = VectorGroup(children = children(json.getValue("p"), 1)),
      tintColor = json["t"]?.let { color(it, "t") } ?: Color.Unspecified,
      tintBlendMode = json.choice("b", BlendMode.Luminosity.value)?.let { BlendMode(it) } ?: DefaultTintBlendMode,
      autoMirror = json.choice("m", 1) == 1,
      read = json,
    )
  } catch (e: RefusedForm) {
    throw e
  } catch (e: RuntimeException) {
    refuse("could not be read")
  }

  private fun refuse(why: String): Nothing = throw RefusedForm("$label $why; a placeholder instead")

  private fun unknown(key: String): Nothing = refuse("has a value this host does not know ('$key')")

  /** A newer guest's key would draw something else than it says: refused, not passed over. */
  private fun JsonObject.closed(known: Set<String>) {
    for (key in keys) if (key !in known) refuse("has a key this host does not know ('${wireName(key)}')")
  }

  private fun JsonElement.text(key: String): String = (this as? JsonPrimitive)?.takeIf { it.isString }?.content ?: unknown(key)

  /** A whole number from 0 to [last]. */
  private fun JsonElement.whole(key: String, last: Long): Long =
    (this as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it in 0..last } ?: unknown(key)

  /** One of the values 0 to [last], or null when the key is not there. */
  private fun JsonObject.choice(key: String, last: Int): Int? = this[key]?.whole(key, last.toLong())?.toInt()

  private fun JsonObject.num(key: String, default: Float): Float =
    this[key]?.let { it.finiteFloatOrNull() ?: refuse("has a value ('$key') that is not a number") } ?: default

  private fun children(json: JsonElement, depth: Int): List<VectorNode> {
    if (depth > ImageVectorCodec.MAX_DEPTH) refuse("has groups more than ${ImageVectorCodec.MAX_DEPTH} deep")
    return json.jsonArray.map { node ->
      if (++nodes > ImageVectorCodec.MAX_NODES) refuse("has more than ${ImageVectorCodec.MAX_NODES} paths and groups")
      when {
        node is JsonPrimitive && node.isString -> path(JsonObject(emptyMap()), pathText(node, "d"), BlackFill)
        node is JsonObject && "g" in node -> group(node, depth)
        node is JsonObject -> {
          node.closed(PathKeys)
          path(node, pathText(node.getValue("d"), "d"), node["f"]?.let { brush(it, "f") })
        }
        else -> refuse("has a part that is neither a path nor a group")
      }
    }
  }

  private fun pathText(json: JsonElement, key: String): PathText {
    val text = json.text(key)
    characters += text.length
    if (characters > ImageVectorCodec.MAX_PATH_TEXT) refuse("has more than ${ImageVectorCodec.MAX_PATH_TEXT} characters of paths")
    return PathText(text)
  }

  private fun color(json: JsonElement, key: String): Color {
    if (json is JsonObject) {
      if (json.keys.any { it != "ref" && it != "a" }) unknown(key)
      json.getValue("ref").text(key)
      json["a"]?.let { it.finiteFloatOrNull() ?: unknown(key) }
    } else if ((json as? JsonPrimitive)?.let { it.isString && it.content == "u" } != true) {
      json.whole(key, 0xFFFFFFFFL)
    }
    return ColorCodec.fromJson(json)
  }

  /** A colour, or a brush as [BrushCodec] writes it, with nothing more and nothing else than this version knows. */
  private fun brush(json: JsonElement, key: String): Brush {
    if (json !is JsonArray) return SolidColor(color(json, key))
    val kind = json.firstOrNull()?.text(key)
    val length = when (kind) {
      "s" -> 2
      "l", "r" -> 6
      "w" -> 4
      else -> unknown(key)
    }
    if (json.size != length) unknown(key)
    if (kind == "s") return SolidColor(color(json[1], key))
    val colors = json[1] as? JsonArray ?: unknown(key)
    gradientColors += colors.size
    if (gradientColors > ImageVectorCodec.MAX_GRADIENT_COLORS) refuse("has more than ${ImageVectorCodec.MAX_GRADIENT_COLORS} gradient colours")
    if (json[2] !is JsonNull && json[2] !is JsonArray) unknown(key)
    fun point(e: JsonElement) {
      if ((e as? JsonArray)?.size != 2) unknown(key)
    }
    if (kind == "l") {
      point(json[3])
      point(json[4])
    } else if (json[3] !is JsonNull) {
      point(json[3])
    }
    if (kind != "w") json[5].whole(key, TileMode.Decal.value.toLong())
    if (!hasFiniteNumbers(json)) refuse("has a gradient with a number that is not finite")
    colors.forEach { color(it, key) }
    return BrushCodec.fromJson(json)
  }

  private fun group(o: JsonObject, depth: Int): VectorGroup {
    o.closed(GroupKeys)
    return VectorGroup(
      name = o["n"]?.text("n") ?: DefaultGroupName,
      rotation = o.num("r", DefaultRotation),
      pivotX = o.num("px", DefaultPivotX),
      pivotY = o.num("py", DefaultPivotY),
      scaleX = o.num("sx", DefaultScaleX),
      scaleY = o.num("sy", DefaultScaleY),
      translationX = o.num("tx", DefaultTranslationX),
      translationY = o.num("ty", DefaultTranslationY),
      clipPathData = o["clip"]?.let { pathText(it, "clip") } ?: EmptyPath,
      children = children(o.getValue("g"), depth + 1),
    )
  }

  private fun path(o: JsonObject, text: PathText, fill: Brush?) = VectorPath(
    name = o["n"]?.text("n") ?: DefaultPathName,
    pathData = text,
    pathFillType = if (o.choice("e", 1) == 1) PathFillType.EvenOdd else PathFillType.NonZero,
    fill = fill,
    fillAlpha = o.num("fa", 1f),
    stroke = o["s"]?.let { brush(it, "s") },
    strokeAlpha = o.num("sa", 1f),
    strokeLineWidth = o.num("w", DefaultStrokeLineWidth),
    strokeLineCap = o.choice("c", StrokeCap.Square.value)?.let { StrokeCap(it) } ?: DefaultStrokeLineCap,
    strokeLineJoin = o.choice("j", StrokeJoin.Bevel.value)?.let { StrokeJoin(it) } ?: DefaultStrokeLineJoin,
    strokeLineMiter = o.num("mi", DefaultStrokeLineMiter),
    trimPathStart = o.num("t0", DefaultTrimPathStart),
    trimPathEnd = o.num("t1", DefaultTrimPathEnd),
    trimPathOffset = o.num("to", DefaultTrimPathOffset),
  )
}
