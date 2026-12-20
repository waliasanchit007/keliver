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
import dev.keliver.compose.foundation.layout.Arrangement
import dev.keliver.compose.foundation.layout.HorizontalArrangementCodec
import dev.keliver.compose.foundation.layout.PaddingValues
import dev.keliver.compose.foundation.layout.PaddingValuesCodec
import dev.keliver.compose.foundation.layout.VerticalArrangementCodec
import dev.keliver.compose.foundation.shape.CircleShape
import dev.keliver.compose.foundation.shape.CutCornerShape
import dev.keliver.compose.foundation.shape.RoundedCornerShape
import dev.keliver.compose.ui.Alignment
import dev.keliver.compose.ui.AlignmentCodec
import dev.keliver.compose.ui.HorizontalAlignmentCodec
import dev.keliver.compose.ui.VerticalAlignmentCodec
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.ColorRefs
import dev.keliver.compose.ui.graphics.FilterQuality
import dev.keliver.compose.ui.graphics.FilterQualityCodec
import dev.keliver.compose.ui.graphics.RectangleShape
import dev.keliver.compose.ui.graphics.ShapeCodec
import dev.keliver.compose.ui.graphics.ShapeReference
import dev.keliver.compose.ui.graphics.vector.ImageVector
import dev.keliver.compose.ui.graphics.vector.ImageVectorCodec
import dev.keliver.compose.ui.layout.ContentScale
import dev.keliver.compose.ui.layout.ContentScaleCodec
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.font.FontFamilyCodec
import dev.keliver.compose.ui.text.font.FontStyle
import dev.keliver.compose.ui.text.font.FontStyleCodec
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.font.FontWeightCodec
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextAlignCodec
import dev.keliver.compose.ui.text.style.TextDecoration
import dev.keliver.compose.ui.text.style.TextDecorationCodec
import dev.keliver.compose.ui.text.style.TextOverflow
import dev.keliver.compose.ui.text.style.TextOverflowCodec
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.DpCodec
import dev.keliver.compose.ui.unit.TextUnitCodec
import dev.keliver.compose.ui.unit.em
import dev.keliver.compose.ui.unit.sp
import dev.keliver.compose.wire.FloatRangeWire
import dev.keliver.portal.ComposeWidgetCatalog
import dev.keliver.portal.document.PropValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.longOrNull

/*
 * MS4-30 slice 3: the generated inspector's values. Each parameter of the generated groups' editor metadata (MS4-53's
 * ComposeWidgetCatalog) gets a control by its metadata kind; a Compose value is stored as its `c`-tagged wire JSON, written
 * here with the guest's OWN codec (keliver-compose-values), so the JSON is exactly what ingest reads from the canonical
 * spelling and what the device's protocol carries. The relay's value table (portal-ingest ComposeValues) spells it back
 * into the source; portal-ingest's InspectorWriteBackTest writes one edit of each kind and undoes it byte for byte.
 * Pure functions (no DOM): EditorComposeInspector.kt builds the controls on them.
 */

/** The control a generated parameter gets in the inspector. */
internal enum class ComposeControl {
  Text,
  Int,
  Bool,
  Float,
  Color,
  Dp,
  TextUnit,
  Shape,
  Alignment,
  HorizontalAlignment,
  VerticalAlignment,
  HorizontalArrangement,
  VerticalArrangement,
  Icon,
  Padding,
  FloatRange,
  Enum,

  /** A value the inspector shows and does not edit (a `*Defaults` factory call, a state, a text style…): edited in code. */
  Code,
}

/** The metadata kinds that are no value (the inspector lists them in their own sections, or not at all). */
private val NOT_VALUES = setOf("modifier", "slot", "lazy-content", "event", "unsupported")

/** The metadata kinds that are a choice of named values. */
internal val ENUM_KINDS: Set<String> = setOf("textAlign", "textOverflow", "textDecoration", "fontWeight", "fontStyle", "fontFamily", "contentScale", "filterQuality")

/** [p]'s control, or null when it is no value parameter (a slot, an event, the modifier, an unsupported one). */
internal fun composeControlOf(p: ComposeWidgetCatalog.Param): ComposeControl? = composeControlOf(p.kind, p.type)

internal fun composeControlOf(kind: String, type: String?): ComposeControl? = when (kind) {
  in NOT_VALUES -> null
  "string" -> ComposeControl.Text
  // A Long is shown, not edited: the document's `i` literal would be written without its `L`.
  "int" -> ComposeControl.Int
  "boolean" -> ComposeControl.Bool
  // Write-back spells a `d` literal for a Float only (a Double parameter is refused): a Double is shown, not edited.
  "float" -> ComposeControl.Float
  "color" -> ComposeControl.Color
  "dp" -> ComposeControl.Dp
  "textUnit" -> ComposeControl.TextUnit
  "shape" -> ComposeControl.Shape
  "alignment" -> ComposeControl.Alignment
  "horizontal" -> if (type.orEmpty().contains(".Arrangement.")) ComposeControl.HorizontalArrangement else ComposeControl.HorizontalAlignment
  "vertical" -> if (type.orEmpty().contains(".Arrangement.")) ComposeControl.VerticalArrangement else ComposeControl.VerticalAlignment
  "imageVector" -> ComposeControl.Icon
  "paddingValues" -> ComposeControl.Padding
  "closedFloatingPointRange" -> ComposeControl.FloatRange
  in ENUM_KINDS -> ComposeControl.Enum
  else -> ComposeControl.Code
}

/** A named choice: what the inspector shows, and the value's wire JSON. */
internal data class WireChoice(val label: String, val json: String)

private fun json(e: JsonElement): String = e.toString()

private fun parse(json: String?): JsonElement? = json?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }

// ── Choices ─────────────────────────────────────────────────────────────────────────────────

/** The named values of an enum [kind] (Compose's own names, as ingest reads and write-back spells them), or empty. */
internal fun enumChoices(kind: String): List<WireChoice> = when (kind) {
  "textAlign" -> listOf(
    "Left" to TextAlign.Left,
    "Right" to TextAlign.Right,
    "Center" to TextAlign.Center,
    "Justify" to TextAlign.Justify,
    "Start" to TextAlign.Start,
    "End" to TextAlign.End,
  ).map { (n, v) -> WireChoice(n, json(TextAlignCodec.toJson(v))) }
  "textOverflow" -> listOf(
    "Clip" to TextOverflow.Clip,
    "Ellipsis" to TextOverflow.Ellipsis,
    "Visible" to TextOverflow.Visible,
    "StartEllipsis" to TextOverflow.StartEllipsis,
    "MiddleEllipsis" to TextOverflow.MiddleEllipsis,
  ).map { (n, v) -> WireChoice(n, json(TextOverflowCodec.toJson(v))) }
  "textDecoration" -> listOf("None" to TextDecoration.None, "Underline" to TextDecoration.Underline, "LineThrough" to TextDecoration.LineThrough)
    .map { (n, v) -> WireChoice(n, json(TextDecorationCodec.toJson(v))) }
  // The named weights only (W100…W900 are the same values: the first name of a weight is the one written).
  "fontWeight" -> listOf(
    "Thin" to FontWeight.Thin, "ExtraLight" to FontWeight.ExtraLight, "Light" to FontWeight.Light, "Normal" to FontWeight.Normal,
    "Medium" to FontWeight.Medium, "SemiBold" to FontWeight.SemiBold, "Bold" to FontWeight.Bold, "ExtraBold" to FontWeight.ExtraBold,
    "Black" to FontWeight.Black,
  ).map { (n, v) -> WireChoice(n, json(FontWeightCodec.toJson(v))) }
  "fontStyle" -> listOf("Normal" to FontStyle.Normal, "Italic" to FontStyle.Italic).map { (n, v) -> WireChoice(n, json(FontStyleCodec.toJson(v))) }
  "fontFamily" -> listOf(
    "Default" to FontFamily.Default,
    "SansSerif" to FontFamily.SansSerif,
    "Serif" to FontFamily.Serif,
    "Monospace" to FontFamily.Monospace,
    "Cursive" to FontFamily.Cursive,
  ).map { (n, v) -> WireChoice(n, json(FontFamilyCodec.toJson(v))) }
  "contentScale" -> listOf(
    "Crop" to ContentScale.Crop,
    "Fit" to ContentScale.Fit,
    "FillHeight" to ContentScale.FillHeight,
    "FillWidth" to ContentScale.FillWidth,
    "Inside" to ContentScale.Inside,
    "None" to ContentScale.None,
    "FillBounds" to ContentScale.FillBounds,
  ).map { (n, v) -> WireChoice(n, json(ContentScaleCodec.toJson(v))) }
  "filterQuality" -> listOf("None" to FilterQuality.None, "Low" to FilterQuality.Low, "Medium" to FilterQuality.Medium, "High" to FilterQuality.High)
    .map { (n, v) -> WireChoice(n, json(FilterQualityCodec.toJson(v))) }
  else -> emptyList()
}

internal val ALIGNMENT_CHOICES: List<WireChoice> = listOf(
  "TopStart" to Alignment.TopStart, "TopCenter" to Alignment.TopCenter, "TopEnd" to Alignment.TopEnd,
  "CenterStart" to Alignment.CenterStart, "Center" to Alignment.Center, "CenterEnd" to Alignment.CenterEnd,
  "BottomStart" to Alignment.BottomStart, "BottomCenter" to Alignment.BottomCenter, "BottomEnd" to Alignment.BottomEnd,
).map { (n, v) -> WireChoice(n, json(AlignmentCodec.toJson(v))) }

internal val HORIZONTAL_ALIGNMENT_CHOICES: List<WireChoice> =
  listOf("Start" to Alignment.Start, "CenterHorizontally" to Alignment.CenterHorizontally, "End" to Alignment.End)
    .map { (n, v) -> WireChoice(n, json(HorizontalAlignmentCodec.toJson(v))) }

internal val VERTICAL_ALIGNMENT_CHOICES: List<WireChoice> =
  listOf("Top" to Alignment.Top, "CenterVertically" to Alignment.CenterVertically, "Bottom" to Alignment.Bottom)
    .map { (n, v) -> WireChoice(n, json(VerticalAlignmentCodec.toJson(v))) }

/** An arrangement's named choices ([horizontal]: Start/End, else Top/Bottom); `spacedBy` is the control's own field. */
internal fun arrangementChoices(horizontal: Boolean): List<WireChoice> {
  val ends = if (horizontal) listOf("Start" to Arrangement.Start, "End" to Arrangement.End) else listOf("Top" to Arrangement.Top, "Bottom" to Arrangement.Bottom)
  val shared = listOf("Center" to Arrangement.Center, "SpaceBetween" to Arrangement.SpaceBetween, "SpaceAround" to Arrangement.SpaceAround, "SpaceEvenly" to Arrangement.SpaceEvenly)
  return (ends + shared).map { (n, v) ->
    WireChoice(n, json(if (horizontal) HorizontalArrangementCodec.toJson(v as Arrangement.Horizontal) else VerticalArrangementCodec.toJson(v as Arrangement.Vertical)))
  }
}

/** `spacedBy(<dp>.dp)` as an arrangement's wire. */
internal fun spacedByJson(dp: Double, horizontal: Boolean): String {
  val v = Arrangement.spacedBy(Dp(dp.toFloat()))
  return json(if (horizontal) HorizontalArrangementCodec.toJson(v) else VerticalArrangementCodec.toJson(v))
}

/** A `spacedBy` arrangement's spacing in dp, or null when [json] is a named arrangement. */
internal fun spacedByOf(json: String?): Double? = ((parse(json) as? JsonObject)?.get("sp") as? JsonPrimitive)?.doubleOrNull

/** The theme's colours (`MaterialTheme.colorScheme.x`) as references, by their scheme name. */
internal val THEME_COLOR_CHOICES: List<WireChoice> =
  ColorRefs.names.filter { it.startsWith("colorScheme.") }.map { WireChoice(it.removePrefix("colorScheme."), json(ColorCodec.toJson(Color.reference(it)))) }

/** The theme's shapes (`MaterialTheme.shapes.x`) and the plain ones, as the shape control's named choices. */
internal val SHAPE_CHOICES: List<WireChoice> =
  listOf(WireChoice("Rectangle", json(ShapeCodec.toJson(RectangleShape))), WireChoice("Circle", json(ShapeCodec.toJson(CircleShape)))) +
    listOf("extraSmall", "small", "medium", "large", "extraLarge").map { WireChoice("Theme $it", json(ShapeCodec.toJson(ShapeReference.of("shapes.$it")))) }

// ── Encoding (what a control commits) ───────────────────────────────────────────────────────

internal fun dpJson(dp: Double): String = json(DpCodec.toJson(Dp(dp.toFloat())))

/** A text unit: [value] in `sp`, or in `em` with [em]. */
internal fun textUnitJson(value: Double, em: Boolean): String = json(TextUnitCodec.toJson(if (em) value.em else value.sp))

internal fun argbColorJson(argb: Int): String = json(ColorCodec.toJson(Color(argb)))

/** A shape with four equal corners of [dp] (rounded, or [cut]). */
internal fun cornerShapeJson(dp: Double, cut: Boolean): String =
  json(ShapeCodec.toJson(if (cut) CutCornerShape(Dp(dp.toFloat())) else RoundedCornerShape(Dp(dp.toFloat()))))

/** Padding of the four sides, start, top, end, bottom (dp). */
internal fun paddingJson(start: Double, top: Double, end: Double, bottom: Double): String =
  json(PaddingValuesCodec.toJson(PaddingValues(Dp(start.toFloat()), Dp(top.toFloat()), Dp(end.toFloat()), Dp(bottom.toFloat()))))

internal fun floatRangeJson(from: Double, to: Double): String = json(FloatRangeWire.Codec.toJson(FloatRangeWire(from.toFloat(), to.toFloat())))

/** Material icon themes the value table reads (`Icons.<Theme>.<Name>`). */
internal val ICON_THEMES: List<String> = listOf("Filled", "Outlined", "Rounded", "Sharp", "TwoTone")

private val ICON_NAME = Regex("[A-Z][A-Za-z0-9_]*")

/** An icon `Theme.Name` (`Filled.Search`, `AutoMirrored.Filled.ArrowBack`) as its wire, or null when [text] is not one. */
internal fun iconJson(text: String): String? {
  val parts = text.trim().removePrefix("Icons.").split('.')
  val theme = parts.dropLast(1)
  val ok = parts.size in 2..3 && theme.last() in ICON_THEMES && (theme.size == 1 || theme.first() == "AutoMirrored") && ICON_NAME.matches(parts.last())
  return if (ok) json(ImageVectorCodec.toJson(ImageVector(parts.joinToString(".")))) else null
}

// ── Decoding (what a control shows) ─────────────────────────────────────────────────────────

/** The wire JSON a document value holds for a Compose parameter (a `c` literal), or null. */
internal fun wireOf(v: PropValue?): String? = (v as? PropValue.Lit)?.takeIf { it.tag == "c" }?.s

internal fun dpOf(json: String?): Double? = (parse(json) as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

/** A text unit's value and whether it is in `em` ("u" = unspecified: null). */
internal fun textUnitOf(json: String?): Pair<Double, Boolean>? {
  val s = (parse(json) as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
  return when {
    s.endsWith("sp") -> s.dropLast(2).toDoubleOrNull()?.let { it to false }
    s.endsWith("em") -> s.dropLast(2).toDoubleOrNull()?.let { it to true }
    else -> null
  }
}

/** A colour's ARGB, or null when it is a reference or unspecified. */
internal fun argbOf(json: String?): Int? = (parse(json) as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.toInt()

/** A colour reference's name (`colorScheme.primary`), or null. */
internal fun colorRefOf(json: String?): String? = ((parse(json) as? JsonObject)?.get("ref") as? JsonPrimitive)?.content

/** A shape's equal corners in dp and whether they are cut; null for any other shape (a named choice, or code). */
internal fun cornerShapeOf(json: String?): Pair<Double, Boolean>? {
  val o = parse(json) as? JsonObject ?: return null
  val cut = "cut" in o
  val corners = ((o["rr"] ?: o["cut"]) as? JsonArray)?.map { it as? JsonPrimitive } ?: return null
  if (corners.any { it == null || it.isString } || corners.distinct().size != 1) return null
  return corners[0]!!.doubleOrNull?.let { it to cut }
}

/** Padding sides (start, top, end, bottom), or null (the host's padding handle, or not a padding). */
internal fun paddingOf(json: String?): List<Double>? =
  (parse(json) as? JsonArray)?.map { (it as? JsonPrimitive)?.doubleOrNull ?: return null }?.takeIf { it.size == 4 }

internal fun floatRangeOf(json: String?): Pair<Double, Double>? =
  (parse(json) as? JsonArray)?.takeIf { it.size == 2 }?.let { a ->
    val from = (a[0] as? JsonPrimitive)?.floatOrNull ?: return null
    val to = (a[1] as? JsonPrimitive)?.floatOrNull ?: return null
    from.toDouble() to to.toDouble()
  }

internal fun iconOf(json: String?): String? = (parse(json) as? JsonPrimitive)?.takeIf { it.isString }?.content

/** The choice [json] is, by its parsed value (so `1` and `1.0` are one), or null. */
internal fun choiceOf(choices: List<WireChoice>, json: String?): WireChoice? {
  val v = parse(json) ?: return null
  return choices.firstOrNull { parse(it.json) == v } ?: choices.firstOrNull { sameNumbers(parse(it.json), v) }
}

private fun sameNumbers(a: JsonElement?, b: JsonElement?): Boolean = when {
  a is JsonPrimitive && b is JsonPrimitive && !a.isString && !b.isString -> a.doubleOrNull != null && a.doubleOrNull == b.doubleOrNull
  a is JsonArray && b is JsonArray -> a.size == b.size && a.indices.all { sameNumbers(a[it], b[it]) }
  else -> false
}

/** A short text for a value the inspector shows without a control (code, a `*Defaults` call, a state, a text style). */
internal fun codeText(v: PropValue?): String = when (v) {
  null -> ""
  is PropValue.Lit -> when (v.tag) {
    "c" -> (parse(v.s) as? JsonObject)?.get("code")?.let { (it as? JsonPrimitive)?.content } ?: (v.s ?: "")
    "s" -> v.s ?: ""
    "i" -> v.i.toString()
    "d" -> v.d.toString()
    "b" -> v.b.toString()
    else -> v.toString()
  }
  is PropValue.Bind -> "@${v.field}"
  is PropValue.Action -> "→ ${v.name}" + (v.arg?.let { "($it)" } ?: "")
  else -> v::class.simpleName ?: "value"
}

// ── Binding and in-place text (MS4-30) ──────────────────────────────────────────────────────

/**
 * The Kotlin type of the contract fields a value parameter of [p] can be bound to (`text = b.title`), or null when it has none:
 * a string, a whole number, a flag, a decimal. A colour, a dp, a shape… is not a contract field's type.
 */
internal fun bindTypeOf(p: ComposeWidgetCatalog.Param): String? = when (p.kind) {
  "string" -> "String"
  "int" -> "Int"
  "boolean" -> "Boolean"
  "float" -> "Float"
  "long" -> "Long"
  "double" -> "Double"
  else -> null
}

/**
 * Whether [p] must be given in every call (no default, not a slot with a default): such an argument cannot be unbound to nothing.
 * A nullable parameter without a default is still required (Kotlin wants the argument), as write-back's `Param.required` says.
 */
internal fun isRequiredArgument(p: ComposeWidgetCatalog.Param): Boolean = p.default == null && !p.optional

/**
 * The parameter an in-place edit of a generated [node] changes: the one required String argument written as a literal (`Text("Hi")`
 * edits `text`; of several, the one called `text`). Null when there is none (a bound or templated text is code, edited in its
 * field or in the source), so Enter opens nothing then.
 */
internal fun inlineTextKey(node: dev.keliver.portal.document.DocNode.Widget, entry: ComposeWidgetCatalog.Entry?): String? {
  val literal = entry?.params.orEmpty()
    .filter { it.kind == "string" && isRequiredArgument(it) && (node.props[it.name] as? PropValue.Lit)?.tag == "s" }
  return (literal.singleOrNull() ?: literal.firstOrNull { it.name == "text" })?.name
}

/** The canvas hint when Enter finds nothing to edit in place on a generated [label] widget (a bound or templated text). */
internal fun noInlineTextHint(label: String): String = "$label has no literal text to edit in place (bound text: edit it in the inspector)"

/** The palette search box's placeholder for [count] listed widgets. */
internal fun paletteSearchPlaceholder(count: Int): String = "Search $count widget${if (count == 1) "" else "s"}…"
