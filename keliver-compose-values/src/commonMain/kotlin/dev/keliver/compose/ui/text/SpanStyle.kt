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

package dev.keliver.compose.ui.text

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.Shadow
import dev.keliver.compose.ui.graphics.ShadowCodec
import dev.keliver.compose.ui.graphics.SolidColor
import dev.keliver.compose.ui.graphics.drawscope.DrawStyle
import dev.keliver.compose.ui.graphics.drawscope.DrawStyleCodec
import dev.keliver.compose.ui.text.font.FontFamily
import dev.keliver.compose.ui.text.font.FontFamilyCodec
import dev.keliver.compose.ui.text.font.FontStyle
import dev.keliver.compose.ui.text.font.FontStyleCodec
import dev.keliver.compose.ui.text.font.FontSynthesis
import dev.keliver.compose.ui.text.font.FontSynthesisCodec
import dev.keliver.compose.ui.text.font.FontWeight
import dev.keliver.compose.ui.text.font.FontWeightCodec
import dev.keliver.compose.ui.text.intl.LocaleList
import dev.keliver.compose.ui.text.intl.LocaleListCodec
import dev.keliver.compose.ui.text.style.BaselineShift
import dev.keliver.compose.ui.text.style.BaselineShiftCodec
import dev.keliver.compose.ui.text.style.Hyphens
import dev.keliver.compose.ui.text.style.HyphensCodec
import dev.keliver.compose.ui.text.style.LineBreak
import dev.keliver.compose.ui.text.style.LineBreakCodec
import dev.keliver.compose.ui.text.style.LineHeightStyle
import dev.keliver.compose.ui.text.style.LineHeightStyleCodec
import dev.keliver.compose.ui.text.style.TextAlign
import dev.keliver.compose.ui.text.style.TextAlignCodec
import dev.keliver.compose.ui.text.style.TextDecoration
import dev.keliver.compose.ui.text.style.TextDecorationCodec
import dev.keliver.compose.ui.text.style.TextDirection
import dev.keliver.compose.ui.text.style.TextDirectionCodec
import dev.keliver.compose.ui.text.style.TextGeometricTransform
import dev.keliver.compose.ui.text.style.TextGeometricTransformCodec
import dev.keliver.compose.ui.text.style.TextIndent
import dev.keliver.compose.ui.text.style.TextIndentCodec
import dev.keliver.compose.ui.text.style.TextMotion
import dev.keliver.compose.ui.text.style.TextMotionCodec
import dev.keliver.compose.ui.text.style.isUnspecified
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.TextUnitCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import dev.keliver.compose.wire.at
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-49b: the guest mirror of `androidx.compose.ui.text.PlatformSpanStyle`, Compose's platform-specific span fields. It
 * carries no field here: `Default` is the only value a guest can build, and the host passes Compose's own `Default` for it, so
 * its value equals native's. A platform field a guest cannot name (Android's own) is not reachable (KNOWN_BUGS U58).
 */
@Immutable
public class PlatformSpanStyle {
  override fun equals(other: Any?): Boolean = other is PlatformSpanStyle
  override fun hashCode(): Int = 0
  override fun toString(): String = "PlatformSpanStyle"

  public companion object {
    @Stable public val Default: PlatformSpanStyle = PlatformSpanStyle()
  }
}

/** The guest mirror of `androidx.compose.ui.text.PlatformParagraphStyle` (see [PlatformSpanStyle]). */
@Immutable
public class PlatformParagraphStyle {
  override fun equals(other: Any?): Boolean = other is PlatformParagraphStyle
  override fun hashCode(): Int = 0
  override fun toString(): String = "PlatformParagraphStyle"

  public companion object {
    @Stable public val Default: PlatformParagraphStyle = PlatformParagraphStyle()
  }
}

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): the guest mirror of `androidx.compose.ui.text.SpanStyle`. Written by
 * hand, as [TextStyle] is, with the hand mirrors' value types (a `Color` may be a theme reference: it resolves on the
 * host). Every field Compose has is here (MS4-49b added the last ones), in Compose's order with Compose's defaults; a field
 * left unspecified is not set and costs no bytes on the wire. Wire: `{"color":…,"fontWeight":700,…}`, only the fields set
 * (the record inside an `AnnotatedStringWire`). A [brush] replaces [color] on the wire (`"brush"` and `"alpha"`), as in
 * Compose, where one is the span's foreground.
 */
@Immutable
public class SpanStyle private constructor(
  color: Color,
  brush: Brush?,
  alpha: Float,
  public val fontSize: TextUnit,
  public val fontWeight: FontWeight?,
  public val fontStyle: FontStyle?,
  public val fontSynthesis: FontSynthesis?,
  public val fontFamily: FontFamily?,
  public val fontFeatureSettings: String?,
  public val letterSpacing: TextUnit,
  public val baselineShift: BaselineShift?,
  public val textGeometricTransform: TextGeometricTransform?,
  public val localeList: LocaleList?,
  public val background: Color,
  public val textDecoration: TextDecoration?,
  public val shadow: Shadow?,
  public val platformStyle: PlatformSpanStyle?,
  public val drawStyle: DrawStyle?,
) {
  /** As Compose: a `SolidColor` brush is a colour (its alpha applied); any other brush stays one. */
  private val foregroundColor: Color = if (brush is SolidColor) {
    if (alpha.isNaN() || alpha >= 1f) brush.value else brush.value.copy(alpha = brush.value.alpha * alpha)
  } else {
    color
  }
  public val brush: Brush? = if (brush is SolidColor) null else brush
  private val brushAlpha: Float = if (brush == null || brush is SolidColor) Float.NaN else alpha

  /** As Compose: the gradient [brush]'s alpha, else the colour's alpha (NaN when the span has neither). */
  public val alpha: Float get() = when {
    brush != null -> brushAlpha
    foregroundColor != Color.Unspecified -> foregroundColor.alpha
    else -> Float.NaN
  }

  /** The colour of the span ([Color.Unspecified] when it has none, or a gradient [brush] instead). */
  public val color: Color get() = if (brush != null) Color.Unspecified else foregroundColor

  public constructor(
    color: Color = Color.Unspecified,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    fontStyle: FontStyle? = null,
    fontSynthesis: FontSynthesis? = null,
    fontFamily: FontFamily? = null,
    fontFeatureSettings: String? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    baselineShift: BaselineShift? = null,
    textGeometricTransform: TextGeometricTransform? = null,
    localeList: LocaleList? = null,
    background: Color = Color.Unspecified,
    textDecoration: TextDecoration? = null,
    shadow: Shadow? = null,
    platformStyle: PlatformSpanStyle? = null,
    drawStyle: DrawStyle? = null,
  ) : this(
    color, null, Float.NaN, fontSize, fontWeight, fontStyle, fontSynthesis, fontFamily, fontFeatureSettings, letterSpacing, baselineShift,
    textGeometricTransform, localeList, background, textDecoration, shadow, platformStyle, drawStyle,
  )

  public constructor(
    brush: Brush?,
    alpha: Float = Float.NaN,
    fontSize: TextUnit = TextUnit.Unspecified,
    fontWeight: FontWeight? = null,
    fontStyle: FontStyle? = null,
    fontSynthesis: FontSynthesis? = null,
    fontFamily: FontFamily? = null,
    fontFeatureSettings: String? = null,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    baselineShift: BaselineShift? = null,
    textGeometricTransform: TextGeometricTransform? = null,
    localeList: LocaleList? = null,
    background: Color = Color.Unspecified,
    textDecoration: TextDecoration? = null,
    shadow: Shadow? = null,
    platformStyle: PlatformSpanStyle? = null,
    drawStyle: DrawStyle? = null,
  ) : this(
    Color.Unspecified, brush, alpha, fontSize, fontWeight, fontStyle, fontSynthesis, fontFamily, fontFeatureSettings, letterSpacing, baselineShift,
    textGeometricTransform, localeList, background, textDecoration, shadow, platformStyle, drawStyle,
  )

  public fun copy(
    color: Color = this.color,
    fontSize: TextUnit = this.fontSize,
    fontWeight: FontWeight? = this.fontWeight,
    fontStyle: FontStyle? = this.fontStyle,
    fontSynthesis: FontSynthesis? = this.fontSynthesis,
    fontFamily: FontFamily? = this.fontFamily,
    fontFeatureSettings: String? = this.fontFeatureSettings,
    letterSpacing: TextUnit = this.letterSpacing,
    baselineShift: BaselineShift? = this.baselineShift,
    textGeometricTransform: TextGeometricTransform? = this.textGeometricTransform,
    localeList: LocaleList? = this.localeList,
    background: Color = this.background,
    textDecoration: TextDecoration? = this.textDecoration,
    shadow: Shadow? = this.shadow,
    platformStyle: PlatformSpanStyle? = this.platformStyle,
    drawStyle: DrawStyle? = this.drawStyle,
  ): SpanStyle = SpanStyle(
    color, null, Float.NaN, fontSize, fontWeight, fontStyle, fontSynthesis, fontFamily, fontFeatureSettings, letterSpacing, baselineShift,
    textGeometricTransform, localeList, background, textDecoration, shadow, platformStyle, drawStyle,
  ).let { if (brush != null && color == this.color) it.withBrush(brush, alpha) else it }

  public fun copy(
    brush: Brush?,
    alpha: Float = this.alpha,
    fontSize: TextUnit = this.fontSize,
    fontWeight: FontWeight? = this.fontWeight,
    fontStyle: FontStyle? = this.fontStyle,
    fontSynthesis: FontSynthesis? = this.fontSynthesis,
    fontFamily: FontFamily? = this.fontFamily,
    fontFeatureSettings: String? = this.fontFeatureSettings,
    letterSpacing: TextUnit = this.letterSpacing,
    baselineShift: BaselineShift? = this.baselineShift,
    textGeometricTransform: TextGeometricTransform? = this.textGeometricTransform,
    localeList: LocaleList? = this.localeList,
    background: Color = this.background,
    textDecoration: TextDecoration? = this.textDecoration,
    shadow: Shadow? = this.shadow,
    platformStyle: PlatformSpanStyle? = this.platformStyle,
    drawStyle: DrawStyle? = this.drawStyle,
  ): SpanStyle = SpanStyle(
    Color.Unspecified, brush, alpha, fontSize, fontWeight, fontStyle, fontSynthesis, fontFamily, fontFeatureSettings, letterSpacing, baselineShift,
    textGeometricTransform, localeList, background, textDecoration, shadow, platformStyle, drawStyle,
  )

  private fun withBrush(brush: Brush, alpha: Float): SpanStyle = SpanStyle(
    Color.Unspecified, brush, alpha, fontSize, fontWeight, fontStyle, fontSynthesis, fontFamily, fontFeatureSettings, letterSpacing, baselineShift,
    textGeometricTransform, localeList, background, textDecoration, shadow, platformStyle, drawStyle,
  )

  /** Compose's `merge`: [other]'s specified fields win (a gradient [brush] of this style survives a plain colour of [other]'s). */
  @Stable
  public fun merge(other: SpanStyle? = null): SpanStyle {
    if (other == null) return this
    val mergedBrush: Brush?
    val mergedAlpha: Float
    val mergedColor: Color
    when {
      other.brush != null && brush != null -> {
        mergedBrush = other.brush
        mergedAlpha = if (other.alpha.isNaN()) alpha else other.alpha
        mergedColor = Color.Unspecified
      }
      other.brush != null -> {
        mergedBrush = other.brush
        mergedAlpha = other.alpha
        mergedColor = Color.Unspecified
      }
      brush != null -> {
        mergedBrush = brush
        mergedAlpha = alpha
        mergedColor = Color.Unspecified
      }
      else -> {
        mergedBrush = null
        mergedAlpha = Float.NaN
        mergedColor = if (other.foregroundColor != Color.Unspecified) other.foregroundColor else foregroundColor
      }
    }
    return SpanStyle(
      mergedColor,
      mergedBrush,
      mergedAlpha,
      if (other.fontSize != TextUnit.Unspecified) other.fontSize else fontSize,
      other.fontWeight ?: fontWeight,
      other.fontStyle ?: fontStyle,
      other.fontSynthesis ?: fontSynthesis,
      other.fontFamily ?: fontFamily,
      other.fontFeatureSettings ?: fontFeatureSettings,
      if (other.letterSpacing != TextUnit.Unspecified) other.letterSpacing else letterSpacing,
      other.baselineShift ?: baselineShift,
      other.textGeometricTransform ?: textGeometricTransform,
      other.localeList ?: localeList,
      if (other.background != Color.Unspecified) other.background else background,
      other.textDecoration ?: textDecoration,
      other.shadow ?: shadow,
      other.platformStyle ?: platformStyle,
      other.drawStyle ?: drawStyle,
    )
  }

  @Stable
  public operator fun plus(other: SpanStyle): SpanStyle = this.merge(other)

  /** Whether a colour of this style means something else in another place (docs/COMPOSE_GENERATOR_DESIGN.md §51). */
  internal val placed: Boolean
    get() = foregroundColor.placed || background.placed || brush?.placed == true || shadow?.color?.placed == true

  /** This [placed] style as [use] sends it. */
  internal fun inPlace(use: Place): SpanStyle = SpanStyle(
    foregroundColor.at(use), brush?.at(use), brushAlpha, fontSize, fontWeight, fontStyle, fontSynthesis, fontFamily, fontFeatureSettings,
    letterSpacing, baselineShift, textGeometricTransform, localeList, background.at(use), textDecoration,
    shadow?.let { it.copy(color = it.color.at(use)) }, platformStyle, drawStyle,
  )

  override fun equals(other: Any?): Boolean = other is SpanStyle &&
    other.foregroundColor == foregroundColor &&
    other.brush == brush &&
    (other.brushAlpha == brushAlpha || (other.brushAlpha.isNaN() && brushAlpha.isNaN())) &&
    other.fontSize == fontSize &&
    other.fontWeight == fontWeight &&
    other.fontStyle == fontStyle &&
    other.fontSynthesis == fontSynthesis &&
    other.fontFamily == fontFamily &&
    other.fontFeatureSettings == fontFeatureSettings &&
    other.letterSpacing == letterSpacing &&
    other.baselineShift == baselineShift &&
    other.textGeometricTransform == textGeometricTransform &&
    other.localeList == localeList &&
    other.background == background &&
    other.textDecoration == textDecoration &&
    other.shadow == shadow &&
    other.platformStyle == platformStyle &&
    other.drawStyle == drawStyle

  override fun hashCode(): Int = listOf(
    foregroundColor, brush, brushAlpha, fontSize, fontWeight, fontStyle, fontSynthesis, fontFamily, fontFeatureSettings, letterSpacing,
    baselineShift, textGeometricTransform, localeList, background, textDecoration, shadow, platformStyle, drawStyle,
  ).hashCode()

  override fun toString(): String = "SpanStyle(color=$color, fontSize=$fontSize, fontWeight=$fontWeight, …)"
}

/** The wire of a [SpanStyle]: an object of the fields that are set. */
@dev.keliver.compose.wire.KeliverGeneratedApi
public object SpanStyleCodec {
  /** The keys this codec reads; a host reports any other (a newer guest's field it would drop). */
  public val KEYS: Set<String> = setOf(
    "color", "fontSize", "fontWeight", "fontStyle", "fontFamily", "letterSpacing", "textDecoration", "background",
    // MS4-49b.
    "fontSynthesis", "fontFeatureSettings", "baselineShift", "textGeometricTransform", "localeList", "shadow", "brush", "alpha", "platformStyle", "drawStyle",
  )

  public fun toJson(value: SpanStyle): JsonElement = buildJsonObject {
    if (value.color != Color.Unspecified) put("color", ColorCodec.toJson(value.color))
    if (value.fontSize != TextUnit.Unspecified) put("fontSize", TextUnitCodec.toJson(value.fontSize))
    value.fontWeight?.let { put("fontWeight", FontWeightCodec.toJson(it)) }
    value.fontStyle?.let { put("fontStyle", FontStyleCodec.toJson(it)) }
    value.fontFamily?.let { put("fontFamily", FontFamilyCodec.toJson(it)) }
    if (value.letterSpacing != TextUnit.Unspecified) put("letterSpacing", TextUnitCodec.toJson(value.letterSpacing))
    value.textDecoration?.let { put("textDecoration", TextDecorationCodec.toJson(it)) }
    if (value.background != Color.Unspecified) put("background", ColorCodec.toJson(value.background))
    value.fontSynthesis?.let { put("fontSynthesis", FontSynthesisCodec.toJson(it)) }
    value.fontFeatureSettings?.let { put("fontFeatureSettings", JsonPrimitive(it)) }
    value.baselineShift?.takeIf { !it.multiplier.isNaN() }?.let { put("baselineShift", BaselineShiftCodec.toJson(it)) }
    value.textGeometricTransform?.let { put("textGeometricTransform", TextGeometricTransformCodec.toJson(it)) }
    value.localeList?.let { put("localeList", LocaleListCodec.toJson(it)) }
    value.shadow?.let { put("shadow", ShadowCodec.toJson(it)) }
    value.brush?.let { put("brush", BrushCodec.toJson(it)) }
    if (value.brush != null && !value.alpha.isNaN()) put("alpha", JsonPrimitive(value.alpha))
    if (value.platformStyle != null) put("platformStyle", buildJsonObject { })
    value.drawStyle?.let { put("drawStyle", DrawStyleCodec.toJson(it)) }
  }

  public fun fromJson(json: JsonElement): SpanStyle {
    val s: JsonObject = json.jsonObject
    val brush = s["brush"]?.let { BrushCodec.fromJson(it) }
    // NaN is "no alpha" and crosses as no field; a number that is not finite is taken as none too (the paint rounds it).
    val alpha = dev.keliver.compose.wire.WireNumbers.finiteFloatOrNull(s["alpha"]) ?: Float.NaN
    // A span with a brush has no colour on the wire (the brush is its foreground).
    val plain = SpanStyle(
      color = s["color"]?.let(ColorCodec::fromJson) ?: Color.Unspecified,
      fontSize = s["fontSize"]?.let(TextUnitCodec::fromJson) ?: TextUnit.Unspecified,
      fontWeight = s["fontWeight"]?.let(FontWeightCodec::fromJson),
      fontStyle = s["fontStyle"]?.let(FontStyleCodec::fromJson),
      fontSynthesis = s["fontSynthesis"]?.let(FontSynthesisCodec::fromJson),
      fontFamily = s["fontFamily"]?.let(FontFamilyCodec::fromJson),
      fontFeatureSettings = s["fontFeatureSettings"]?.jsonPrimitive?.content,
      letterSpacing = s["letterSpacing"]?.let(TextUnitCodec::fromJson) ?: TextUnit.Unspecified,
      baselineShift = s["baselineShift"]?.let(BaselineShiftCodec::fromJson),
      textGeometricTransform = s["textGeometricTransform"]?.let(TextGeometricTransformCodec::fromJson),
      localeList = s["localeList"]?.let(LocaleListCodec::fromJson),
      background = s["background"]?.let(ColorCodec::fromJson) ?: Color.Unspecified,
      textDecoration = s["textDecoration"]?.let(TextDecorationCodec::fromJson),
      shadow = s["shadow"]?.let(ShadowCodec::fromJson),
      platformStyle = if (s.containsKey("platformStyle")) PlatformSpanStyle.Default else null,
      drawStyle = s["drawStyle"]?.let(DrawStyleCodec::fromJson),
    )
    return if (brush != null) plain.copy(brush = brush, alpha = alpha) else plain
  }
}

/**
 * The guest mirror of `androidx.compose.ui.text.ParagraphStyle`. Every field Compose has, in Compose's order with Compose's
 * defaults (MS4-49b added the fields past [textAlign] and [lineHeight]). Wire: `{"textAlign":…,"lineHeight":…,…}`, only
 * the fields set.
 */
@Immutable
public class ParagraphStyle(
  public val textAlign: TextAlign = TextAlign.Unspecified,
  public val textDirection: TextDirection = TextDirection.Unspecified,
  public val lineHeight: TextUnit = TextUnit.Unspecified,
  public val textIndent: TextIndent? = null,
  public val platformStyle: PlatformParagraphStyle? = null,
  public val lineHeightStyle: LineHeightStyle? = null,
  public val lineBreak: LineBreak = LineBreak.Unspecified,
  public val hyphens: Hyphens = Hyphens.Unspecified,
  public val textMotion: TextMotion? = null,
) {
  init {
    // Compose's own check (ParagraphStyle's constructor), the same exception type: a guest fails where native code fails.
    check(lineHeight == TextUnit.Unspecified || lineHeight.value >= 0f) { "lineHeight can't be negative (${lineHeight.value})" }
  }

  public fun copy(
    textAlign: TextAlign = this.textAlign,
    textDirection: TextDirection = this.textDirection,
    lineHeight: TextUnit = this.lineHeight,
    textIndent: TextIndent? = this.textIndent,
    platformStyle: PlatformParagraphStyle? = this.platformStyle,
    lineHeightStyle: LineHeightStyle? = this.lineHeightStyle,
    lineBreak: LineBreak = this.lineBreak,
    hyphens: Hyphens = this.hyphens,
    textMotion: TextMotion? = this.textMotion,
  ): ParagraphStyle = ParagraphStyle(textAlign, textDirection, lineHeight, textIndent, platformStyle, lineHeightStyle, lineBreak, hyphens, textMotion)

  /** Compose's `merge`: [other]'s specified fields win. */
  @Stable
  public fun merge(other: ParagraphStyle? = null): ParagraphStyle {
    if (other == null) return this
    return ParagraphStyle(
      textAlign = if (other.textAlign != TextAlign.Unspecified) other.textAlign else textAlign,
      textDirection = if (other.textDirection != TextDirection.Unspecified) other.textDirection else textDirection,
      lineHeight = if (other.lineHeight != TextUnit.Unspecified) other.lineHeight else lineHeight,
      textIndent = other.textIndent ?: textIndent,
      platformStyle = other.platformStyle ?: platformStyle,
      lineHeightStyle = other.lineHeightStyle ?: lineHeightStyle,
      lineBreak = if (!other.lineBreak.isUnspecified) other.lineBreak else lineBreak,
      hyphens = if (other.hyphens != Hyphens.Unspecified) other.hyphens else hyphens,
      textMotion = other.textMotion ?: textMotion,
    )
  }

  @Stable
  public operator fun plus(other: ParagraphStyle): ParagraphStyle = this.merge(other)

  override fun equals(other: Any?): Boolean = other is ParagraphStyle &&
    other.textAlign == textAlign &&
    other.textDirection == textDirection &&
    other.lineHeight == lineHeight &&
    other.textIndent == textIndent &&
    other.platformStyle == platformStyle &&
    other.lineHeightStyle == lineHeightStyle &&
    other.lineBreak == lineBreak &&
    other.hyphens == hyphens &&
    other.textMotion == textMotion

  override fun hashCode(): Int = listOf(textAlign, textDirection, lineHeight, textIndent, platformStyle, lineHeightStyle, lineBreak, hyphens, textMotion).hashCode()
  override fun toString(): String = "ParagraphStyle(textAlign=$textAlign, lineHeight=$lineHeight, …)"
}

/** The wire of a [ParagraphStyle]. */
@dev.keliver.compose.wire.KeliverGeneratedApi
public object ParagraphStyleCodec {
  /** The keys this codec reads. */
  public val KEYS: Set<String> = setOf(
    "textAlign", "lineHeight",
    // MS4-49b.
    "textDirection", "textIndent", "platformStyle", "lineHeightStyle", "lineBreak", "hyphens", "textMotion",
  )

  public fun toJson(value: ParagraphStyle): JsonElement = buildJsonObject {
    if (value.textAlign != TextAlign.Unspecified) put("textAlign", TextAlignCodec.toJson(value.textAlign))
    if (value.lineHeight != TextUnit.Unspecified) put("lineHeight", TextUnitCodec.toJson(value.lineHeight))
    if (value.textDirection != TextDirection.Unspecified) put("textDirection", TextDirectionCodec.toJson(value.textDirection))
    value.textIndent?.let { put("textIndent", TextIndentCodec.toJson(it)) }
    if (value.platformStyle != null) put("platformStyle", buildJsonObject { })
    value.lineHeightStyle?.let { put("lineHeightStyle", LineHeightStyleCodec.toJson(it)) }
    if (!value.lineBreak.isUnspecified) put("lineBreak", LineBreakCodec.toJson(value.lineBreak))
    if (value.hyphens != Hyphens.Unspecified) put("hyphens", HyphensCodec.toJson(value.hyphens))
    value.textMotion?.let { put("textMotion", TextMotionCodec.toJson(it)) }
  }

  public fun fromJson(json: JsonElement): ParagraphStyle {
    val s = json.jsonObject
    return ParagraphStyle(
      textAlign = s["textAlign"]?.let(TextAlignCodec::fromJson) ?: TextAlign.Unspecified,
      textDirection = s["textDirection"]?.let(TextDirectionCodec::fromJson) ?: TextDirection.Unspecified,
      lineHeight = s["lineHeight"]?.let(TextUnitCodec::fromJson) ?: TextUnit.Unspecified,
      textIndent = s["textIndent"]?.let(TextIndentCodec::fromJson),
      platformStyle = if (s.containsKey("platformStyle")) PlatformParagraphStyle.Default else null,
      lineHeightStyle = s["lineHeightStyle"]?.let(LineHeightStyleCodec::fromJson),
      lineBreak = s["lineBreak"]?.let(LineBreakCodec::fromJson) ?: LineBreak.Unspecified,
      hyphens = s["hyphens"]?.let(HyphensCodec::fromJson) ?: Hyphens.Unspecified,
      textMotion = s["textMotion"]?.let(TextMotionCodec::fromJson),
    )
  }
}

/**
 * The guest mirror of `androidx.compose.ui.text.TextLinkStyles`: how a link looks at rest and when focused, hovered or
 * pressed. A null style is Compose's own (Material's, for `Text`). Wire: `{"style":…,"focused":…,"hovered":…,"pressed":…}`,
 * only the styles given.
 */
@Immutable
public class TextLinkStyles(
  public val style: SpanStyle? = null,
  public val focusedStyle: SpanStyle? = null,
  public val hoveredStyle: SpanStyle? = null,
  public val pressedStyle: SpanStyle? = null,
) {
  override fun equals(other: Any?): Boolean = other is TextLinkStyles &&
    other.style == style &&
    other.focusedStyle == focusedStyle &&
    other.hoveredStyle == hoveredStyle &&
    other.pressedStyle == pressedStyle

  /** These styles as [use] sends them. */
  internal fun at(use: Place): TextLinkStyles {
    fun SpanStyle.here() = if (placed) inPlace(use) else this
    return TextLinkStyles(style?.here(), focusedStyle?.here(), hoveredStyle?.here(), pressedStyle?.here())
  }

  override fun hashCode(): Int = listOf(style, focusedStyle, hoveredStyle, pressedStyle).hashCode()
  override fun toString(): String = "TextLinkStyles(style=$style, …)"
}

/** The wire of a [TextLinkStyles]. */
@dev.keliver.compose.wire.KeliverGeneratedApi
public object TextLinkStylesCodec {
  /** The keys this codec reads. */
  public val KEYS: Set<String> = setOf("style", "focused", "hovered", "pressed")

  public fun toJson(value: TextLinkStyles): JsonElement = buildJsonObject {
    value.style?.let { put("style", SpanStyleCodec.toJson(it)) }
    value.focusedStyle?.let { put("focused", SpanStyleCodec.toJson(it)) }
    value.hoveredStyle?.let { put("hovered", SpanStyleCodec.toJson(it)) }
    value.pressedStyle?.let { put("pressed", SpanStyleCodec.toJson(it)) }
  }

  public fun fromJson(json: JsonElement): TextLinkStyles {
    val s = json.jsonObject
    return TextLinkStyles(
      style = s["style"]?.let(SpanStyleCodec::fromJson),
      focusedStyle = s["focused"]?.let(SpanStyleCodec::fromJson),
      hoveredStyle = s["hovered"]?.let(SpanStyleCodec::fromJson),
      pressedStyle = s["pressed"]?.let(SpanStyleCodec::fromJson),
    )
  }
}
