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
@file:OptIn(InternalCallApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.calls.runtime

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import dev.keliver.calls.compose.foundation.shape.CornerSize as CornerSizeRecord
import dev.keliver.calls.compose.foundation.shape.CutCornerShape as CutCornerShapeRecord
import dev.keliver.calls.compose.foundation.shape.RoundedCornerShape as RoundedCornerShapeRecord
import dev.keliver.calls.compose.ui.geometry.CornerRadius as CornerRadiusRecord
import dev.keliver.calls.compose.ui.geometry.RoundRect as RoundRectRecord
import dev.keliver.calls.compose.ui.graphics.BlendMode as BlendModeRecord
import dev.keliver.calls.compose.ui.graphics.Brush as BrushRecord
import dev.keliver.calls.compose.ui.graphics.ColorFilter as ColorFilterRecord
import dev.keliver.calls.compose.ui.graphics.PathEffect as PathEffectRecord
import dev.keliver.calls.compose.ui.graphics.PathFillType as PathFillTypeRecord
import dev.keliver.calls.compose.ui.graphics.RectangleShape as RectangleShapeRecord
import dev.keliver.calls.compose.ui.graphics.Shadow as ShadowRecord
import dev.keliver.calls.compose.ui.graphics.Shape as ShapeRecord
import dev.keliver.calls.compose.ui.graphics.SolidColor as SolidColorRecord
import dev.keliver.calls.compose.ui.graphics.StrokeCap as StrokeCapRecord
import dev.keliver.calls.compose.ui.graphics.StrokeJoin as StrokeJoinRecord
import dev.keliver.calls.compose.ui.graphics.TileMode as TileModeRecord
import dev.keliver.calls.compose.ui.graphics.drawscope.Stroke as StrokeRecord
import dev.keliver.calls.compose.ui.text.TextStyle as TextStyleRecord
import dev.keliver.calls.compose.ui.text.font.FontFamily as FontFamilyRecord
import dev.keliver.calls.compose.ui.text.font.FontStyle as FontStyleRecord
import dev.keliver.calls.compose.ui.text.font.FontSynthesis as FontSynthesisRecord
import dev.keliver.calls.compose.ui.text.font.FontWeight as FontWeightRecord
import dev.keliver.calls.compose.ui.text.font.SystemFontFamilyCall
import dev.keliver.calls.compose.ui.text.style.BaselineShift as BaselineShiftRecord
import dev.keliver.calls.compose.ui.text.style.Hyphens as HyphensRecord
import dev.keliver.calls.compose.ui.text.style.LineBreak as LineBreakRecord
import dev.keliver.calls.compose.ui.text.style.LineHeightStyle as LineHeightStyleRecord
import dev.keliver.calls.compose.ui.text.style.TextAlign as TextAlignRecord
import dev.keliver.calls.compose.ui.text.style.TextDecoration as TextDecorationRecord
import dev.keliver.calls.compose.ui.text.style.TextDirection as TextDirectionRecord
import dev.keliver.calls.compose.ui.text.style.TextGeometricTransform as TextGeometricTransformRecord
import dev.keliver.calls.compose.ui.text.style.TextIndent as TextIndentRecord
import dev.keliver.calls.compose.ui.text.style.TextMotion as TextMotionRecord
import dev.keliver.calls.compose.ui.text.style.TextOverflow as TextOverflowRecord
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.ui.graphics.BlendMode
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.ColorFilter
import dev.keliver.compose.ui.graphics.PathEffect
import dev.keliver.compose.ui.graphics.PathEffectCodec
import dev.keliver.compose.ui.graphics.PathFillType
import dev.keliver.compose.ui.graphics.Shape
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.graphics.ShapeReference
import dev.keliver.compose.ui.graphics.StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin
import dev.keliver.compose.ui.graphics.TileMode
import dev.keliver.compose.ui.graphics.drawscope.DrawStyle
import dev.keliver.compose.ui.graphics.drawscope.Fill
import dev.keliver.compose.ui.graphics.drawscope.Stroke
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.font.FontStyle
import dev.keliver.compose.ui.text.font.FontSynthesis
import dev.keliver.compose.ui.text.style.Hyphens
import dev.keliver.compose.ui.text.style.LineBreak
import dev.keliver.compose.ui.text.style.LineHeightStyle
import dev.keliver.compose.ui.text.style.LineHeightStyleCodec
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextDecoration
import dev.keliver.compose.ui.text.style.TextDirection
import dev.keliver.compose.ui.text.style.TextMotion
import dev.keliver.compose.ui.text.style.TextOverflow
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.wire.RecordingPlace
import dev.keliver.compose.wire.at
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * The classes a screen gets for the types a recorded scope's members take (a draw, layer or semantics call). A screen writes
 * Compose's own names (`Stroke(4f)`, `Brush.verticalGradient(...)`, `BlendMode.SrcIn`, `CircleShape`), which are the hand-written
 * classes of keliver-compose-values; the host replays the call records the generated code already had. Each function below turns the
 * class into the record's JSON, by the producers the call records have, so the wire and the values lock are unchanged.
 *
 * A value that no call can carry is refused with an IllegalArgumentException that says what and why, never dropped in silence (a
 * drawing that silently differs from Compose's is the worse failure). A field of a text style that only changes how the text looks is
 * the exception: a release build leaves out the field, not the text, and reports it ([leaveOutPart]). The generated recording calls
 * these by name (RecordedScopeEmit's `SCOPE_VALUE_TYPES`).
 */

/**
 * A refusal of this file. Its message has Keliver's own words and names of Compose's API only, never a text of the app, so a release
 * build may log it. The message of any other exception may hold anything and is not logged ([leaveOutFailedCommands]).
 */
private class ValueRefused(message: String) : IllegalArgumentException(message)

/** The recording whose arguments are being converted, and the name of the call they belong to; null outside [converted]. */
private var converting: Pair<CommandStack, String>? = null

/**
 * The arguments [args] makes for one command of [stack], or null when the conversion failed and the stack leaves the command out. A
 * message about it names [call]. No app code runs in [args].
 */
internal fun converted(stack: CommandStack, call: String, args: () -> JsonObject): JsonObject? {
  val outer = converting
  converting = stack to call
  try {
    return args()
  } catch (e: Exception) {
    stack.conversionFailed(e)
    return null
  } finally {
    converting = outer
  }
}

private fun inTheCall(): String = converting?.let { "in `${it.second}`, " }.orEmpty()

private fun refusal(what: String, why: String): String =
  "Keliver: ${inTheCall()}$what cannot cross to the host in a draw, layer or semantics call: $why"

private fun refuse(what: String, why: String): Nothing = throw ValueRefused(refusal(what, why))

/**
 * A part of a value that cannot cross, where the call without it is better than no call: a release recording reports it once and goes
 * on ([leaveOutFailedCommands]); any other (a debug host, a unit test) refuses the value, as [refuse].
 */
private fun leaveOutPart(what: String, why: String) {
  val report = converting?.first?.partLeftOut ?: refuse(what, why)
  report(refusal(what, why))
}

internal fun blendModeRecord(v: BlendMode): BlendModeRecord = when (v.value) {
  0 -> BlendModeRecord.Clear
  1 -> BlendModeRecord.Src
  2 -> BlendModeRecord.Dst
  3 -> BlendModeRecord.SrcOver
  4 -> BlendModeRecord.DstOver
  5 -> BlendModeRecord.SrcIn
  6 -> BlendModeRecord.DstIn
  7 -> BlendModeRecord.SrcOut
  8 -> BlendModeRecord.DstOut
  9 -> BlendModeRecord.SrcAtop
  10 -> BlendModeRecord.DstAtop
  11 -> BlendModeRecord.Xor
  12 -> BlendModeRecord.Plus
  13 -> BlendModeRecord.Modulate
  14 -> BlendModeRecord.Screen
  15 -> BlendModeRecord.Overlay
  16 -> BlendModeRecord.Darken
  17 -> BlendModeRecord.Lighten
  18 -> BlendModeRecord.ColorDodge
  19 -> BlendModeRecord.ColorBurn
  20 -> BlendModeRecord.Hardlight
  21 -> BlendModeRecord.Softlight
  22 -> BlendModeRecord.Difference
  23 -> BlendModeRecord.Exclusion
  24 -> BlendModeRecord.Multiply
  25 -> BlendModeRecord.Hue
  26 -> BlendModeRecord.Saturation
  27 -> BlendModeRecord.Color
  28 -> BlendModeRecord.Luminosity
  else -> refuse("a BlendMode of value ${v.value}", "it is not one of Compose's 29")
}

private fun strokeCapRecord(v: StrokeCap): StrokeCapRecord = when (v) {
  StrokeCap.Butt -> StrokeCapRecord.Butt
  StrokeCap.Round -> StrokeCapRecord.Round
  StrokeCap.Square -> StrokeCapRecord.Square
  else -> refuse("a StrokeCap of value ${v.value}", "it is not Butt, Round or Square")
}

private fun strokeJoinRecord(v: StrokeJoin): StrokeJoinRecord = when (v) {
  StrokeJoin.Miter -> StrokeJoinRecord.Miter
  StrokeJoin.Round -> StrokeJoinRecord.Round
  StrokeJoin.Bevel -> StrokeJoinRecord.Bevel
  else -> refuse("a StrokeJoin of value ${v.value}", "it is not Miter, Round or Bevel")
}

internal fun pathFillTypeWire(v: PathFillType): JsonElement = when (v) {
  PathFillType.NonZero -> PathFillTypeRecord.NonZero
  PathFillType.EvenOdd -> PathFillTypeRecord.EvenOdd
  else -> refuse("a PathFillType of value ${v.value}", "it is not NonZero or EvenOdd")
}.call.toJson()

internal fun tileModeRecord(v: TileMode): TileModeRecord = when (v) {
  TileMode.Clamp -> TileModeRecord.Clamp
  TileMode.Repeated -> TileModeRecord.Repeated
  TileMode.Mirror -> TileModeRecord.Mirror
  TileMode.Decal -> TileModeRecord.Decal
  else -> refuse("a TileMode of value ${v.value}", "it is not one of Compose's four")
}

/** Compose's `CornerRadius(x, y)` as the record's `CornerRadius(packedValue)`: the two floats' bits, x high, as Compose packs them. */
private fun cornerRadiusRecord(v: CornerRadius): CornerRadiusRecord =
  CornerRadiusRecord((v.x.toRawBits().toLong() shl 32) or (v.y.toRawBits().toLong() and 0xFFFFFFFFL))

internal fun cornerRadiusWire(v: CornerRadius): JsonElement = cornerRadiusRecord(v).call.toJson()

/** Compose's own `RoundRect`, however a screen made it: the call for one radius, or that call's `copy` with the four corners. */
internal fun roundRectWire(v: RoundRect): JsonElement {
  val corner = v.topLeftCornerRadius
  val one = RoundRectRecord(v.left, v.top, v.right, v.bottom, corner.x, corner.y)
  if (v.topRightCornerRadius == corner && v.bottomRightCornerRadius == corner && v.bottomLeftCornerRadius == corner) return one.call.toJson()
  return one.copy(
    topRightCornerRadius = cornerRadiusRecord(v.topRightCornerRadius),
    bottomRightCornerRadius = cornerRadiusRecord(v.bottomRightCornerRadius),
    bottomLeftCornerRadius = cornerRadiusRecord(v.bottomLeftCornerRadius),
  ).call.toJson()
}

// The JSON of a blend mode, cap or join is the same for every use of that value: made once (a `graphicsLayer` probe and a chart that is
// recorded again each frame would otherwise rebuild it per command).
private val blendModeJson = arrayOfNulls<JsonElement>(29)
private val strokeCapJson = arrayOfNulls<JsonElement>(3)
private val strokeJoinJson = arrayOfNulls<JsonElement>(3)

private inline fun once(cache: Array<JsonElement?>, index: Int, make: () -> JsonElement): JsonElement {
  if (index !in cache.indices) return make()
  return cache[index] ?: make().also { cache[index] = it }
}

internal fun blendModeWire(v: BlendMode): JsonElement = once(blendModeJson, v.value) { blendModeRecord(v).call.toJson() }

internal fun strokeCapWire(v: StrokeCap): JsonElement = once(strokeCapJson, v.value) { strokeCapRecord(v).call.toJson() }

internal fun strokeJoinWire(v: StrokeJoin): JsonElement = once(strokeJoinJson, v.value) { strokeJoinRecord(v).call.toJson() }

// The last brush and the last stroke, kept by identity: a drawing that passes the same `Brush`/`Stroke` object to many commands (a chart's
// gradient, its line style) converts it once. One immutable pair each, so a read never sees a brush with another's JSON.
private var lastBrush: Pair<Brush, JsonElement>? = null
private var lastStroke: Pair<Stroke, JsonElement>? = null

/**
 * A colour in a recorded draw, layer or semantics call, as the host can replay it. The host decodes a literal colour only (the draw runs
 * in its draw phase, where a theme is not read), so a theme colour (`MaterialTheme.colorScheme.primary`) is
 * resolved here from the theme snapshot the host sent (`LocalContentColor.current` is the exception: it is the colour where the widget
 * is, so it stays a reference and the host resolves it from the content colour in composition): a state read, so a block that converts one is recorded again when the theme
 * changes. A reference's alpha replaces the theme colour's own when it is not 1 (as the host's `Color.toCompose` does for a modifier). A
 * name the snapshot lacks (a `*Defaults` colour, which only the host can evaluate) is refused, never drawn as transparent.
 */
internal fun resolved(c: Color): Color {
  val name = c.referenceName ?: return c
  // `LocalContentColor.current` is the colour where the widget is (a Button's onPrimary, a Surface's onSurface, a provided one), which the
  // snapshot, taken at the root, does not know. It crosses as the reference and the host resolves it from the content colour its draw,
  // layer or semantics modifier reads in composition (`ReplayContentColor`), as Compose reads it there. One read further out than the
  // widget says how far (design §51, "Places").
  if (name == "LocalContentColor") return RecordingPlace.current?.let { c.at(it) } ?: c
  val argb = c.themeArgbOrNull()
    ?: refuse("the theme colour `$name`", "the host's theme snapshot has no value for it (a `*Defaults` colour, or a host older than the name); use a literal colour or a colorScheme colour")
  val a = if (c.alpha == 1f) ((argb ushr 24) and 0xFF) / 255f else c.alpha
  return Color(red = ((argb shr 16) and 0xFF) / 255f, green = ((argb shr 8) and 0xFF) / 255f, blue = (argb and 0xFF) / 255f, alpha = a)
}

internal fun colorWire(c: Color): JsonElement = ColorCodec.toJson(resolved(c))

internal fun colorFilterWire(v: ColorFilter): JsonElement = ColorFilterRecord.tint(resolved(v.color), blendModeRecord(v.blendMode)).call.toJson()

internal fun drawStyleWire(v: DrawStyle): JsonElement = when (v) {
  Fill -> refuse("the draw style Fill", "it is Compose's default: leave `style` out") // never sent: see below
  is Stroke -> lastStroke?.takeIf { it.first === v }?.second
    ?: strokeRecord(v).call.toJson().also { lastStroke = v to it }
}

internal fun pathEffectWire(v: PathEffect): JsonElement = pathEffectRecord(v).call.toJson()

private fun pathEffectRecord(v: PathEffect): PathEffectRecord {
  val p = PathEffectCodec.parts(v)
  return when (p.kind) {
    "corner" -> PathEffectRecord.cornerPathEffect(p.radius)
    "chain" -> PathEffectRecord.chainPathEffect(pathEffectRecord(p.outer!!), pathEffectRecord(p.inner!!))
    // Design §46b: the dash is call 960 (values level 4); a host below that level refuses the bundle (the manifest names the level).
    else -> PathEffectRecord.dashPathEffect(*p.intervals.toFloatArray(), phase = p.phase)
  }
}

// A brush with a theme colour is never cached: a cache hit would skip the state read of the theme (see `resolved`), so the block would not be
// recorded again when the theme changes.
internal fun brushWire(v: Brush): JsonElement {
  lastBrush?.takeIf { it.first === v }?.let { return it.second }
  val json = brushRecord(v).call.toJson()
  if (BrushCodec.parts(v).colors.none { it.isReference }) lastBrush = v to json
  return json
}

private fun brushRecord(v: Brush): BrushRecord {
  val p = BrushCodec.parts(v)
  fun at(i: Int): Float = p.points.getOrNull(i) ?: Float.POSITIVE_INFINITY
  fun point(): Offset? = if (p.points.size < 2 || p.points[0] == null || p.points[1] == null) null else Offset(p.points[0]!!, p.points[1]!!)
  val tile = tileModeRecord(p.tileMode)
  val colors = p.colors.map(::resolved)
  val stops = p.stops?.let { s -> s.zip(colors) }
  return when (p.kind) {
    "s" -> SolidColorRecord(colors.single())
    "l" -> {
      val start = Offset(p.points[0] ?: Float.POSITIVE_INFINITY, p.points[1] ?: Float.POSITIVE_INFINITY)
      val end = Offset(at(2), at(3))
      if (stops == null) BrushRecord.linearGradient(colors, start, end, tile) else BrushRecord.linearGradient(*stops.toTypedArray(), start = start, end = end, tileMode = tile)
    }
    "r" -> {
      val radius = p.radius
      if (stops == null) BrushRecord.radialGradient(colors, point(), radius, tile) else BrushRecord.radialGradient(*stops.toTypedArray(), center = point(), radius = radius, tileMode = tile)
    }
    "w" -> if (stops == null) BrushRecord.sweepGradient(colors, point()) else BrushRecord.sweepGradient(*stops.toTypedArray(), center = point())
    else -> refuse("a brush of kind '${p.kind}'", "it is not a solid colour or a gradient")
  }
}

private fun corner(e: JsonElement): CornerSizeRecord {
  val p = e.jsonPrimitive
  return if (p.isString) dev.keliver.calls.compose.foundation.shape.CornerSize(p.content.removeSuffix("%").toInt()) else dev.keliver.calls.compose.foundation.shape.CornerSize(Dp(p.float))
}

internal fun shapeWire(v: Shape): JsonElement = shapeRecord(v).call.toJson()

private fun shapeRecord(v: Shape): ShapeRecord {
  // A theme shape (`MaterialTheme.shapes.medium`) is the rounded shape with the host's corner sizes from the theme snapshot. The read is a
  // state read, so a recording that converts it (a draw or layer block) is made again when the theme changes. A host without the snapshot
  // (or a theme shape of another kind than rounded, which the snapshot has no entry for) is refused, never drawn as a rectangle.
  if (v is ShapeReference) {
    val s = v.themeCorners()
      ?: refuse(
        "a theme shape (`MaterialTheme.${v.name}`)",
        "this host sent no theme snapshot with it (an older host, or a shape that is not rounded); use RoundedCornerShape(...) with the dp the theme has",
      )
    return RoundedCornerShapeRecord(CornerSizeRecord(Dp(s.topStart)), CornerSizeRecord(Dp(s.topEnd)), CornerSizeRecord(Dp(s.bottomEnd)), CornerSizeRecord(Dp(s.bottomStart)))
  }
  val j = ShapeCodec.toJson(v)
  if (j is JsonPrimitive) return RectangleShapeRecord
  val o = j.jsonObject
  fun corners(a: JsonArray) = a.map(::corner)
  o["rr"]?.let {
    val c = corners(it.jsonArray)
    return RoundedCornerShapeRecord(c[0], c[1], c[2], c[3])
  }
  o["cut"]?.let {
    val c = corners(it.jsonArray)
    return CutCornerShapeRecord(c[0], c[1], c[2], c[3])
  }
  refuse("a shape of this kind (${v::class.simpleName})", "only RectangleShape, RoundedCornerShape and CutCornerShape cross")
}

internal fun textOverflowWire(v: TextOverflow): JsonElement = when (v) {
  TextOverflow.Clip -> TextOverflowRecord.Clip
  TextOverflow.Ellipsis -> TextOverflowRecord.Ellipsis
  TextOverflow.MiddleEllipsis -> TextOverflowRecord.MiddleEllipsis
  else -> refuse("TextOverflow ${v.value} (Visible, StartEllipsis)", "the recorded call has no form for it")
}.call.toJson()

private fun textUnit(v: TextUnit): TextUnit? = v.takeIf { it != TextUnit.Unspecified }

private fun textAlignRecord(v: TextAlign): TextAlignRecord = TextAlignRecord.valueOf(v.value)

private fun textDecorationRecord(v: TextDecoration): TextDecorationRecord = when (v.mask) {
  0 -> TextDecorationRecord.None
  1 -> TextDecorationRecord.Underline
  2 -> TextDecorationRecord.LineThrough
  else -> TextDecorationRecord.combine(listOf(TextDecorationRecord.Underline, TextDecorationRecord.LineThrough))
}

private fun fontStyleRecord(v: FontStyle): FontStyleRecord = dev.keliver.calls.compose.ui.text.font.FontStyle(v.value)

/**
 * A font family as the record of a Compose constant. One the host registered by name has no call of its own, so it is `FontFamily.Default`'s
 * record with the name beside it: Keliver 0.5.0 reads a constant's record without its arguments and draws the default font, a newer host
 * reads the name (`namedFontFamily` in keliver-compose-calls-composeui). So no bundle needs a newer host for it.
 */
private fun fontFamilyRecord(v: FontFamily): FontFamilyRecord = when (v) {
  FontFamily.Default -> FontFamilyRecord.Default
  FontFamily.SansSerif -> FontFamilyRecord.SansSerif
  FontFamily.Serif -> FontFamilyRecord.Serif
  FontFamily.Monospace -> FontFamilyRecord.Monospace
  FontFamily.Cursive -> FontFamilyRecord.Cursive
  else -> {
    readInPart("the font `${v.name}`", "in the default font; the characters of an icon font are then empty boxes or other signs")
    SystemFontFamilyCall(CallRecord(FontFamilyRecord.Default.call.tag, JsonObject(mapOf("name" to JsonPrimitive(v.name)))))
  }
}

/** As [fontFamilyRecord]: `LineHeightStyle.Default`'s record, with the three parts beside it when they are others. */
private fun lineHeightStyleRecord(v: LineHeightStyle): LineHeightStyleRecord {
  val default = LineHeightStyleRecord.Default
  if (v == LineHeightStyle.Default) return default
  readInPart("a LineHeightStyle of its own", "with Compose's default one")
  return LineHeightStyleRecord(CallRecord(default.call.tag, LineHeightStyleCodec.toJson(v).jsonObject))
}

private fun fontSynthesisRecord(v: FontSynthesis): FontSynthesisRecord = when (v) {
  FontSynthesis.None -> FontSynthesisRecord.None
  FontSynthesis.Weight -> FontSynthesisRecord.Weight
  FontSynthesis.Style -> FontSynthesisRecord.Style
  else -> FontSynthesisRecord.All
}

private fun textDirectionRecord(v: TextDirection): TextDirectionRecord? = when (v) {
  TextDirection.Ltr -> TextDirectionRecord.Ltr
  TextDirection.Rtl -> TextDirectionRecord.Rtl
  TextDirection.Content -> TextDirectionRecord.Content
  TextDirection.ContentOrLtr -> TextDirectionRecord.ContentOrLtr
  TextDirection.ContentOrRtl -> TextDirectionRecord.ContentOrRtl
  else -> null
}

private fun lineBreakRecord(v: LineBreak): LineBreakRecord? = when (v) {
  LineBreak.Simple -> LineBreakRecord.Simple
  LineBreak.Heading -> LineBreakRecord.Heading
  LineBreak.Paragraph -> LineBreakRecord.Paragraph
  else -> null
}

private fun hyphensRecord(v: Hyphens): HyphensRecord? = when (v) {
  Hyphens.None -> HyphensRecord.None
  Hyphens.Auto -> HyphensRecord.Auto
  else -> null
}

private fun strokeRecord(v: Stroke): StrokeRecord =
  StrokeRecord(v.width, v.miter, strokeCapRecord(v.cap), strokeJoinRecord(v.join), v.pathEffect?.let(::pathEffectRecord))

/**
 * A TextStyle as the call the host replays. Every field crosses but these:
 *
 * | Field | Any host | One that declares `keliver.animationAudit@1` | Why |
 * |---|---|---|---|
 * | localeList | draws without it, reports | throws | the same words, perhaps in another regional form of a character |
 * | platformStyle | draws without it | draws without it | a guest can only pass Compose's `Default` |
 *
 * A style of the host's (`MaterialTheme.typography.labelSmall`, `LocalTextStyle.current`) crosses as the fields the guest knows with its
 * name beside them (`theme`), and for a `LocalTextStyle` read further out than the widget how many places (`up`, design §51 "Places").
 * `known` names the arguments the screen did not set: the guest only knows them, from the theme the host last sent, from Material's own
 * numbers or from the slot the style was read in, and they may not be the ones of the drawing's place. A newer host takes these and the
 * rest from its own style, and lets only what the screen set win (`overHostStyle` in keliver-compose-calls-composeui). That is what a
 * `Text` with the style does.
 *
 * Keliver 0.5.0 reads none of the three names and draws the arguments, known ones too, in the default font. Of a `LocalTextStyle.current`
 * the guest knows a size only where a widget's slot (a Button's) or a `ProvideTextStyle` gives it; elsewhere it is Compose's default there.
 */
internal fun textStyleWire(v: TextStyle): JsonElement {
  val call = textStyleRecord(v).call
  val sent = v.at(RecordingPlace.current)
  val name = sent.reference ?: return call.toJson()
  if (name == LOCAL_TEXT_STYLE) {
    readInPart(
      "`LocalTextStyle.current`",
      "without its font, and with its size, weight, line height and letter spacing only where the screen sets them or a widget's slot or a " +
        "`ProvideTextStyle` around the drawing gives them",
    )
  } else {
    readInPart("the theme style `$name`", "in the default font, without the theme's line height style")
  }
  val known = call.args.keys.filterNot { sent.sets(it) }
  val beside = buildMap {
    put("theme", JsonPrimitive(name))
    if (sent.up != 0) put("up", JsonPrimitive(sent.up))
    if (known.isNotEmpty()) put("known", JsonArray(known.map(::JsonPrimitive)))
  }
  return CallRecord(call.tag, JsonObject(call.args + beside)).toJson()
}

private const val LOCAL_TEXT_STYLE = "LocalTextStyle"

/** Whether the screen set the field that crosses as [argument]: a getter of a style also answers what the guest knows, its parts do not. */
private fun TextStyle.sets(argument: String): Boolean {
  val span = toSpanStyle()
  val paragraph = toParagraphStyle()
  return when (argument) {
    "color" -> span.color != Color.Unspecified
    "brush" -> span.brush != null
    "fontSize" -> span.fontSize != TextUnit.Unspecified
    "fontWeight" -> span.fontWeight != null
    "fontStyle" -> span.fontStyle != null
    "fontSynthesis" -> span.fontSynthesis != null
    "fontFamily" -> span.fontFamily != null
    "fontFeatureSettings" -> span.fontFeatureSettings != null
    "letterSpacing" -> span.letterSpacing != TextUnit.Unspecified
    "baselineShift" -> span.baselineShift != null
    "textGeometricTransform" -> span.textGeometricTransform != null
    "background" -> span.background != Color.Unspecified
    "textDecoration" -> span.textDecoration != null
    "shadow" -> span.shadow != null
    "drawStyle" -> span.drawStyle != null
    "textAlign" -> paragraph.textAlign != TextAlign.Unspecified
    "textDirection" -> paragraph.textDirection != TextDirection.Unspecified
    "lineHeight" -> paragraph.lineHeight != TextUnit.Unspecified
    "textIndent" -> paragraph.textIndent != null
    "lineHeightStyle" -> paragraph.lineHeightStyle != null
    "lineBreak" -> paragraph.lineBreak != LineBreak.Unspecified
    "hyphens" -> paragraph.hyphens != Hyphens.Unspecified
    "textMotion" -> paragraph.textMotion != null
    // `alpha`: a guest knows none, it only sends the one that was set.
    else -> true
  }
}

private var hostReadsTextsInPart = false

/**
 * [record], for a host that declares `keliver.animationAudit@1` and not `keliver.drawnText@1` (Keliver 0.5.0 with the audit on): what such a
 * host draws otherwise than Compose is reported, once for each font and style. Nothing else depends on it: what is sent is the same for
 * every host. A guest runs on one thread.
 */
@InternalCallApi
public fun <T> reportTextsReadInPart(record: () -> T): T {
  val outer = hostReadsTextsInPart
  hostReadsTextsInPart = true
  try {
    return record()
  } finally {
    hostReadsTextsInPart = outer
  }
}

private fun readInPart(what: String, how: String) {
  if (!hostReadsTextsInPart) return
  AnimationMismatches.report(
    "Keliver: ${inTheCall()}this host has not declared `keliver.drawnText@1`. A host built with Keliver 0.5.0 draws a text with $what $how. " +
      "Build the host with Keliver 0.5.1 or later and declare it, or show the text in a `Text` over the drawing",
  )
}

private fun textStyleRecord(v: TextStyle): TextStyleRecord {
  if (v.localeList != null) {
    leaveOutPart("a TextStyle that sets localeList", "the recorded call does not carry it; leave it out, or show the text in a Text over the drawing")
  }
  val fontSynthesis = v.fontSynthesis?.let(::fontSynthesisRecord)
  val fontFamily = v.fontFamily?.let(::fontFamilyRecord)
  val baselineShift = v.baselineShift?.takeIf { !it.multiplier.isNaN() }?.let { BaselineShiftRecord(it.multiplier) }
  val transform = v.textGeometricTransform?.let { TextGeometricTransformRecord(it.scaleX, it.skewX) }
  val shadow = v.shadow?.let { ShadowRecord(resolved(it.color), it.offset, it.blurRadius) }
  // Fill is what a text has without a draw style.
  val drawStyle = (v.drawStyle as? Stroke)?.let(::strokeRecord)
  val textDirection = textDirectionRecord(v.textDirection)
  val textIndent = v.textIndent?.let { TextIndentRecord(textUnit(it.firstLine), textUnit(it.restLine)) }
  val lineHeightStyle = v.lineHeightStyle?.let(::lineHeightStyleRecord)
  val lineBreak = lineBreakRecord(v.lineBreak)
  val hyphens = hyphensRecord(v.hyphens)
  val textMotion = v.textMotion?.let { if (it == TextMotion.Animated) TextMotionRecord.Animated else TextMotionRecord.Static }
  // A colour the screen sets replaces the brush of the style around it, as in Compose.
  val brush = v.brush.takeIf { v.toSpanStyle().color == Color.Unspecified }
  val background = v.background.takeIf { it != Color.Unspecified }?.let(::resolved)
  val common = Triple(textUnit(v.fontSize), v.fontWeight?.let { FontWeightRecord(it.weight) }, v.fontStyle?.let(::fontStyleRecord))
  return if (brush != null) {
    TextStyleRecord(
      brush = brushRecord(brush),
      alpha = v.alpha.takeIf { !it.isNaN() },
      fontSize = common.first,
      fontWeight = common.second,
      fontStyle = common.third,
      fontSynthesis = fontSynthesis,
      fontFamily = fontFamily,
      fontFeatureSettings = v.fontFeatureSettings,
      letterSpacing = textUnit(v.letterSpacing),
      baselineShift = baselineShift,
      textGeometricTransform = transform,
      background = background,
      textDecoration = v.textDecoration?.let(::textDecorationRecord),
      shadow = shadow,
      drawStyle = drawStyle,
      textAlign = v.textAlign.takeIf { it != TextAlign.Unspecified }?.let(::textAlignRecord),
      textDirection = textDirection,
      lineHeight = textUnit(v.lineHeight),
      textIndent = textIndent,
      lineHeightStyle = lineHeightStyle,
      lineBreak = lineBreak,
      hyphens = hyphens,
      textMotion = textMotion,
    )
  } else {
    TextStyleRecord(
      color = v.color.takeIf { it != Color.Unspecified }?.let(::resolved),
      fontSize = common.first,
      fontWeight = common.second,
      fontStyle = common.third,
      fontSynthesis = fontSynthesis,
      fontFamily = fontFamily,
      fontFeatureSettings = v.fontFeatureSettings,
      letterSpacing = textUnit(v.letterSpacing),
      baselineShift = baselineShift,
      textGeometricTransform = transform,
      background = background,
      textDecoration = v.textDecoration?.let(::textDecorationRecord),
      shadow = shadow,
      drawStyle = drawStyle,
      textAlign = v.textAlign.takeIf { it != TextAlign.Unspecified }?.let(::textAlignRecord),
      textDirection = textDirection,
      lineHeight = textUnit(v.lineHeight),
      textIndent = textIndent,
      lineHeightStyle = lineHeightStyle,
      lineBreak = lineBreak,
      hyphens = hyphens,
      textMotion = textMotion,
    )
  }
}

/**
 * The policy of a recorded draw or layer block for a conversion that throws ([recordConverted]), the per-frame probe's rule: a debug
 * host (one that declares `keliver.animationAudit@1`, [debug]) throws it where the value was passed; any other reports it once and
 * leaves out that command only, so the rest of the block is drawn. Of a text style, a field that only changes the look is left out alone
 * and the text is drawn ([textStyleWire] has the list). An exception of the app's own is not in the conversion and is not touched.
 */
@InternalCallApi
public fun CommandStack.leaveOutFailedCommands(debug: Boolean): CommandStack {
  conversionFailure = { e ->
    if (debug) throw e
    val why = if (e is ValueRefused) e.message else "Keliver: ${inTheCall()}a value could not be converted for the host (${e::class.simpleName})"
    AnimationMismatches.report("$why. This call was left out of the drawing; a debug host throws the error")
  }
  partLeftOut = if (debug) {
    null
  } else {
    { why -> AnimationMismatches.report("$why. The text is drawn without it; a debug host throws the error") }
  }
  return this
}
