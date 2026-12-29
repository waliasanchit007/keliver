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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformSpanStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextMotion
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ui.graphics.Brush as K_Brush
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.Shadow as K_Shadow
import dev.keliver.compose.ui.graphics.StrokeCap as K_StrokeCap
import dev.keliver.compose.ui.graphics.StrokeJoin as K_StrokeJoin
import dev.keliver.compose.ui.graphics.TileMode as K_TileMode
import dev.keliver.compose.ui.graphics.drawscope.DrawStyle as K_DrawStyle
import dev.keliver.compose.ui.graphics.drawscope.Fill as K_Fill
import dev.keliver.compose.ui.graphics.drawscope.Stroke as K_Stroke
import dev.keliver.compose.ui.text.ParagraphStyle as K_ParagraphStyle
import dev.keliver.compose.ui.text.ParagraphStyleCodec
import dev.keliver.compose.ui.text.SpanStyle as K_SpanStyle
import dev.keliver.compose.ui.text.SpanStyleCodec
import dev.keliver.compose.ui.text.StyleWireCheck
import dev.keliver.compose.ui.text.TextLinkStyles as K_TextLinkStyles
import dev.keliver.compose.ui.text.TextLinkStylesCodec
import dev.keliver.compose.ui.text.font.FontSynthesis as K_FontSynthesis
import dev.keliver.compose.ui.text.style.Hyphens as K_Hyphens
import dev.keliver.compose.ui.text.style.LineBreak as K_LineBreak
import dev.keliver.compose.ui.text.style.LineHeightStyle as K_LineHeightStyle
import dev.keliver.compose.ui.text.style.TextDirection as K_TextDirection
import dev.keliver.compose.ui.text.style.TextMotion as K_TextMotion
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.compose.wire.wireName
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): a `Text(AnnotatedString)`'s string on the host. Compose's own
 * `AnnotatedString` is built from the wire: the text, a span or paragraph style over its range, a string annotation, and a
 * link, whose listener (where the guest gave one: its id is not -1) sends the link's id back ([send], the widget's event) so
 * the guest runs its own. A `LinkAnnotation.Url` with no listener is Compose's own (it opens the URL with the platform's
 * `UriHandler`), and a `Clickable` with none does nothing, as in Compose. The wire is read once per distinct value; the
 * colours of a style resolve each composition (a theme reference follows the theme), and a link's listener is the same
 * object while the wire is, so an unchanged string is an equal `AnnotatedString`.
 *
 * An annotation this host does not know (a newer guest's kind), or one whose range is outside the text, is skipped and
 * reported once; the rest of the string draws.
 */
@Composable
internal fun rememberHostAnnotatedString(wire: AnnotatedStringWire?, send: (Int) -> Unit): AnnotatedString {
  val latestSend = rememberUpdatedState(send)
  val parsed = remember(wire) { ParsedAnnotatedString.of(wire, latestSend) }
  return parsed.toCompose()
}

internal class ParsedAnnotatedString private constructor(
  private val text: String,
  private val annotations: List<Parsed>,
) {
  sealed interface Parsed {
    val start: Int
    val end: Int
  }

  class Span(override val start: Int, override val end: Int, val style: K_SpanStyle) : Parsed
  class Paragraph(override val start: Int, override val end: Int, val style: K_ParagraphStyle) : Parsed
  class Link(
    override val start: Int,
    override val end: Int,
    val url: String?,
    val tag: String?,
    val styles: K_TextLinkStyles?,
    val listener: LinkInteractionListener?,
  ) : Parsed

  class StringAnnotation(override val start: Int, override val end: Int, val tag: String, val annotation: String) : Parsed

  @Composable
  fun toCompose(): AnnotatedString = buildAnnotatedString {
    append(text)
    for (a in annotations) {
      when (a) {
        is Span -> addStyle(a.style.toCompose(), a.start, a.end)
        is Paragraph -> addStyle(a.style.toCompose(), a.start, a.end)
        is StringAnnotation -> addStringAnnotation(a.tag, a.annotation, a.start, a.end)
        is Link -> if (a.url != null) {
          addLink(LinkAnnotation.Url(a.url, a.styles?.toCompose(), a.listener), a.start, a.end)
        } else {
          addLink(LinkAnnotation.Clickable(a.tag!!, a.styles?.toCompose(), a.listener), a.start, a.end)
        }
      }
    }
  }

  companion object {
    fun of(wire: AnnotatedStringWire?, send: State<(Int) -> Unit>): ParsedAnnotatedString {
      if (wire == null) return ParsedAnnotatedString("", emptyList())
      // The reports name the annotation's kind and the error's class, never the text or the wire (user text must not reach
      // the host's log), so the set of messages is small.
      val root: JsonArray
      val text: String
      val annotations: JsonArray
      try {
        root = wire.json.jsonArray
        text = root[0].jsonPrimitive.content
        annotations = root[1].jsonArray
      } catch (e: Exception) {
        reportMismatchOnce("annotated string: the wire is not [text, [annotation…]] (${e::class.simpleName}); drawn as an empty string")
        return ParsedAnnotatedString("", emptyList())
      }
      // Each annotation is a style Compose keeps and lays out with the text: far more than honest text has are not read.
      val read = if (annotations.size <= MAX_ANNOTATIONS) {
        annotations
      } else {
        reportMismatchOnce("annotated string: more than $MAX_ANNOTATIONS annotations in one text; the rest are skipped")
        annotations.subList(0, MAX_ANNOTATIONS)
      }
      // One bad annotation (a newer guest's value form inside a known key, a short array) is skipped alone.
      val list = read.mapNotNull { json ->
        try {
          parseAnnotation(json, text.length, send)
        } catch (e: InvalidStyle) {
          // A value Compose rejects (a gradient of one colour, a negative line height): it would throw in composition.
          reportMismatchOnce("annotated string: an annotation of kind '${kindOf(json)}' holds ${e.message}, which Compose rejects; skipped")
          null
        } catch (e: Exception) {
          reportMismatchOnce("annotated string: an annotation of kind '${kindOf(json)}' could not be read (${e::class.simpleName}); skipped")
          null
        }
      }
      return ParsedAnnotatedString(text, list.withoutOverlaps())
    }

    /**
     * Without the paragraph styles Compose's `AnnotatedString` throws for: it takes them in the order of their starts, and each must begin
     * after the last one or lie inside it.
     */
    private fun List<Parsed>.withoutOverlaps(): List<Parsed> {
      val ends = ArrayDeque<Int>()
      val dropped = filterIsInstance<Paragraph>().sortedBy { it.start }.filter { paragraph ->
        while (ends.isNotEmpty() && paragraph.start >= ends.last()) ends.removeLast()
        val crosses = ends.isNotEmpty() && paragraph.end > ends.last()
        if (!crosses) ends.addLast(paragraph.end)
        crosses
      }
      if (dropped.isEmpty()) return this
      reportMismatchOnce("annotated string: paragraph styles that overlap, which Compose rejects; the later one skipped")
      // A set: a lookup in the list would be a step per dropped style for each annotation. `Paragraph` keeps the identity equality
      // of a class, so the set holds these very objects.
      val droppedSet = dropped.toHashSet()
      return filterNot { it in droppedSet }
    }

    /** The most annotations one text is read with: far above any honest text (a styled page has hundreds). */
    const val MAX_ANNOTATIONS = 10_000

    /** An annotation's kind for a report. */
    private fun kindOf(json: JsonElement): String = (json as? JsonArray)?.getOrNull(0)?.let { (it as? JsonPrimitive)?.content }?.let(::wireName) ?: "?"

    private fun reportUnknownKeys(json: JsonElement, known: Set<String>, what: String) {
      val keys = (json as? JsonObject)?.keys ?: return
      for (key in keys) if (key !in known) reportMismatchOnce("annotated string: a $what field '${wireName(key)}' is not known to this host (a newer guest's); dropped")
    }

    /** A style value Compose rejects; [message] is a fixed phrase naming it. */
    private class InvalidStyle(message: String) : Exception(message)

    /**
     * What a newer guest's wire holds inside a known key (docs/COMPOSE_GENERATOR_DESIGN.md §38: a value's shape is frozen at
     * 0.5.0, so a later field is a new top-level key). Reported once each; the rest of the style is read as known.
     */
    private fun reportProblems(problems: List<String>, what: String) {
      for (problem in problems) reportMismatchOnce("annotated string: a $what value: $problem; read as known, the rest drawn")
    }

    private fun spanStyle(json: JsonElement): K_SpanStyle {
      reportUnknownKeys(json, SpanStyleCodec.KEYS, "span style")
      reportProblems(StyleWireCheck.spanProblems(json), "span style")
      val style = SpanStyleCodec.fromJson(json)
      StyleWireCheck.invalid(style)?.let { throw InvalidStyle(it) }
      return style
    }

    private fun paragraphStyle(json: JsonElement): K_ParagraphStyle {
      reportUnknownKeys(json, ParagraphStyleCodec.KEYS, "paragraph style")
      reportProblems(StyleWireCheck.paragraphProblems(json), "paragraph style")
      // A negative line height fails the decode (the guest's ParagraphStyle has Compose's check): skipped and reported.
      return ParagraphStyleCodec.fromJson(json)
    }

    private fun parseAnnotation(json: JsonElement, length: Int, send: State<(Int) -> Unit>): Parsed? {
      val a: JsonArray = json.jsonArray
      val kind = a[0].jsonPrimitive.content
      val start = a[1].jsonPrimitive.int
      val end = a[2].jsonPrimitive.int
      if (start < 0 || end > length || start > end) {
        reportMismatchOnce("annotated string: a '${wireName(kind)}' annotation outside the text; skipped")
        return null
      }
      fun listener(id: Int): LinkInteractionListener? = if (id < 0) null else LinkInteractionListener { send.value(id) }
      fun styles(i: Int): K_TextLinkStyles? = a.getOrNull(i)?.takeIf { it !is JsonNull }?.let { s ->
        reportUnknownKeys(s, TextLinkStylesCodec.KEYS, "link style")
        (s as? JsonObject)?.values?.forEach {
          reportUnknownKeys(it, SpanStyleCodec.KEYS, "span style")
          reportProblems(StyleWireCheck.spanProblems(it), "span style")
        }
        TextLinkStylesCodec.fromJson(s).also { styles ->
          listOfNotNull(styles.style, styles.focusedStyle, styles.hoveredStyle, styles.pressedStyle).forEach { style ->
            StyleWireCheck.invalid(style)?.let { throw InvalidStyle(it) }
          }
        }
      }
      return when (kind) {
        AnnotatedStringWire.SPAN -> Span(start, end, spanStyle(a[3]))
        AnnotatedStringWire.PARAGRAPH -> Paragraph(start, end, paragraphStyle(a[3]))
        AnnotatedStringWire.URL -> Link(start, end, a[3].jsonPrimitive.content, null, styles(4), listener(a.getOrNull(5)?.jsonPrimitive?.int ?: -1))
        AnnotatedStringWire.CLICKABLE -> Link(start, end, null, a[3].jsonPrimitive.content, styles(4), listener(a.getOrNull(5)?.jsonPrimitive?.int ?: -1))
        AnnotatedStringWire.STRING -> StringAnnotation(start, end, a[3].jsonPrimitive.content, a[4].jsonPrimitive.content)
        else -> {
          reportMismatchOnce("annotated string: an annotation of kind '${wireName(kind)}' (a newer guest) is skipped")
          null
        }
      }
    }
  }
}

@Composable
internal fun K_SpanStyle.toCompose(): SpanStyle {
  val fontSynthesis = fontSynthesis?.toCompose()
  val fontFamily = fontFamily?.toCompose()
  val baselineShift = baselineShift?.takeIf { !it.multiplier.isNaN() }?.let { BaselineShift(it.multiplier.asBaselineShift()) }
  val textGeometricTransform = textGeometricTransform?.let { TextGeometricTransform(it.scaleX, it.skewX) }
  val localeList = localeList?.let { list -> LocaleList(list.localeList.map { Locale(it.languageTag) }) }
  val shadow = shadow?.toCompose()
  val drawStyle = drawStyle?.toCompose()
  val brush = brush?.toCompose()
  // `platformStyle` carries no field: the guest's `Default` is Compose's `Default` (KNOWN_BUGS U58).
  val platformStyle = platformStyle?.let { PlatformSpanStyle.Default }
  return if (brush != null) {
    SpanStyle(
      brush = brush,
      alpha = alpha,
      fontSize = fontSize.toCompose(),
      fontWeight = fontWeight?.toCompose(),
      fontStyle = fontStyle?.toCompose(),
      fontSynthesis = fontSynthesis,
      fontFamily = fontFamily,
      fontFeatureSettings = fontFeatureSettings,
      letterSpacing = letterSpacing.toCompose(),
      baselineShift = baselineShift,
      textGeometricTransform = textGeometricTransform,
      localeList = localeList,
      background = background.toCompose(),
      textDecoration = textDecoration?.toCompose(),
      shadow = shadow,
      platformStyle = platformStyle,
      drawStyle = drawStyle,
    )
  } else {
    SpanStyle(
      color = color.toCompose(),
      fontSize = fontSize.toCompose(),
      fontWeight = fontWeight?.toCompose(),
      fontStyle = fontStyle?.toCompose(),
      fontSynthesis = fontSynthesis,
      fontFamily = fontFamily,
      fontFeatureSettings = fontFeatureSettings,
      letterSpacing = letterSpacing.toCompose(),
      baselineShift = baselineShift,
      textGeometricTransform = textGeometricTransform,
      localeList = localeList,
      background = background.toCompose(),
      textDecoration = textDecoration?.toCompose(),
      shadow = shadow,
      platformStyle = platformStyle,
      drawStyle = drawStyle,
    )
  }
}

internal fun K_ParagraphStyle.toCompose(): ParagraphStyle = ParagraphStyle(
  textAlign = textAlign.toCompose(),
  textDirection = textDirection.toCompose(),
  lineHeight = lineHeight.toCompose(),
  textIndent = textIndent?.let { TextIndent(it.firstLine.toCompose(), it.restLine.toCompose()) },
  platformStyle = platformStyle?.let { PlatformParagraphStyle.Default },
  lineHeightStyle = lineHeightStyle?.toCompose(),
  lineBreak = lineBreak.toCompose(),
  hyphens = hyphens.toCompose(),
  textMotion = textMotion?.let { if (it == K_TextMotion.Animated) TextMotion.Animated else TextMotion.Static },
)

private fun K_FontSynthesis.toCompose(): FontSynthesis = when (this) {
  K_FontSynthesis.All -> FontSynthesis.All
  K_FontSynthesis.Weight -> FontSynthesis.Weight
  K_FontSynthesis.Style -> FontSynthesis.Style
  else -> FontSynthesis.None
}

private fun K_TextDirection.toCompose(): TextDirection = when (this) {
  K_TextDirection.Ltr -> TextDirection.Ltr
  K_TextDirection.Rtl -> TextDirection.Rtl
  K_TextDirection.Content -> TextDirection.Content
  K_TextDirection.ContentOrLtr -> TextDirection.ContentOrLtr
  K_TextDirection.ContentOrRtl -> TextDirection.ContentOrRtl
  else -> TextDirection.Unspecified
}

private fun K_Hyphens.toCompose(): Hyphens = when (this) {
  K_Hyphens.None -> Hyphens.None
  K_Hyphens.Auto -> Hyphens.Auto
  else -> Hyphens.Unspecified
}

private fun K_LineBreak.toCompose(): LineBreak = when (this) {
  K_LineBreak.Simple -> LineBreak.Simple
  K_LineBreak.Heading -> LineBreak.Heading
  K_LineBreak.Paragraph -> LineBreak.Paragraph
  else -> LineBreak.Unspecified
}

private fun K_LineHeightStyle.toCompose(): LineHeightStyle = LineHeightStyle(
  alignment = LineHeightStyle.Alignment(alignment.topRatio),
  trim = when (trim) {
    K_LineHeightStyle.Trim.FirstLineTop -> LineHeightStyle.Trim.FirstLineTop
    K_LineHeightStyle.Trim.LastLineBottom -> LineHeightStyle.Trim.LastLineBottom
    K_LineHeightStyle.Trim.Both -> LineHeightStyle.Trim.Both
    else -> LineHeightStyle.Trim.None
  },
  mode = when (mode) {
    K_LineHeightStyle.Mode.Minimum -> LineHeightStyle.Mode.Minimum
    K_LineHeightStyle.Mode.Tight -> LineHeightStyle.Mode.Tight
    else -> LineHeightStyle.Mode.Fixed
  },
)

@Composable
private fun K_Shadow.toCompose(): Shadow = Shadow(color = color.toCompose(), offset = offset, blurRadius = blurRadius)

private fun K_DrawStyle.toCompose(): DrawStyle = when (this) {
  K_Fill -> Fill
  is K_Stroke -> Stroke(
    width = width,
    miter = miter,
    cap = cap.toCompose(),
    join = join.toCompose(),
  )
}

internal fun K_StrokeCap.toCompose(): StrokeCap = when (this) {
  K_StrokeCap.Round -> StrokeCap.Round
  K_StrokeCap.Square -> StrokeCap.Square
  else -> StrokeCap.Butt
}

internal fun K_StrokeJoin.toCompose(): StrokeJoin = when (this) {
  K_StrokeJoin.Round -> StrokeJoin.Round
  K_StrokeJoin.Bevel -> StrokeJoin.Bevel
  else -> StrokeJoin.Miter
}

private fun hostTileMode(value: K_TileMode): TileMode = when (value) {
  K_TileMode.Repeated -> TileMode.Repeated
  K_TileMode.Mirror -> TileMode.Mirror
  K_TileMode.Decal -> TileMode.Decal
  else -> TileMode.Clamp
}

/** A gradient's coordinate: null is the infinite one (JSON has no infinity). */
private fun Float?.orInfinity(): Float = this ?: Float.POSITIVE_INFINITY

/** A guest brush as Compose's: a solid colour or a gradient (theme colours inside it resolve as `Color` does). */
@Composable
@RedwoodCodegenApi
public fun K_Brush.toCompose(): Brush {
  val p = BrushCodec.parts(this)
  val colors = p.colors.map { it.toCompose() }
  // Compose draws a gradient of two colours or more, with a stop for each, and a radius above zero; what a bundle
  // sends otherwise is a solid colour (the last one is what lies outside a radius) or a gradient without stops.
  if (p.kind != "s" && colors.size < 2) return SolidColor(colors.firstOrNull() ?: Color.Transparent)
  if (p.kind == "r" && p.radius?.let { it > 0f } == false) return SolidColor(colors.last())
  val stops = p.stops?.takeIf { it.size == colors.size }
  val tile = hostTileMode(p.tileMode)
  fun stopped(): Array<Pair<Float, Color>> = Array(colors.size) { stops!![it] to colors[it] }
  return when (p.kind) {
    "s" -> SolidColor(colors.firstOrNull() ?: Color.Transparent)
    "l" -> {
      val start = Offset(p.points[0].orInfinity(), p.points[1].orInfinity())
      val end = Offset(p.points[2].orInfinity(), p.points[3].orInfinity())
      if (stops != null) Brush.linearGradient(*stopped(), start = start, end = end, tileMode = tile) else Brush.linearGradient(colors, start, end, tile)
    }
    "r" -> {
      val center = if (p.points.isEmpty()) Offset.Unspecified else Offset(p.points[0].orInfinity(), p.points[1].orInfinity())
      val radius = p.radius.orInfinity()
      if (stops != null) Brush.radialGradient(*stopped(), center = center, radius = radius, tileMode = tile) else Brush.radialGradient(colors, center, radius, tile)
    }
    else -> {
      val center = if (p.points.isEmpty()) Offset.Unspecified else Offset(p.points[0].orInfinity(), p.points[1].orInfinity())
      if (stops != null) Brush.sweepGradient(*stopped(), center = center) else Brush.sweepGradient(colors, center)
    }
  }
}

@Composable
private fun K_TextLinkStyles.toCompose(): TextLinkStyles = TextLinkStyles(
  style = style?.toCompose(),
  focusedStyle = focusedStyle?.toCompose(),
  hoveredStyle = hoveredStyle?.toCompose(),
  pressedStyle = pressedStyle?.toCompose(),
)
