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

package dev.keliver.compose.ui.text

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.ThemeSnapshotState
import dev.keliver.compose.ui.graphics.Brush
import dev.keliver.compose.ui.graphics.BrushCodec
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.Shadow
import dev.keliver.compose.ui.graphics.ShadowCodec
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
import dev.keliver.compose.ui.unit.sp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.Place
import dev.keliver.ui.TextStyleSnapshot
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The guest mirror of `androidx.compose.ui.text.PlatformTextStyle`: a pair of the platform-specific span and paragraph
 * fields, which a guest can only leave out or take as `Default` (see [PlatformSpanStyle]). Wire: `{}` with `"spanStyle":{}`
 * and `"paragraphStyle":{}` for the ones that are set.
 */
@Immutable
public class PlatformTextStyle(
  public val spanStyle: PlatformSpanStyle? = null,
  public val paragraphStyle: PlatformParagraphStyle? = null,
) {
  override fun equals(other: Any?): Boolean = other is PlatformTextStyle &&
    other.spanStyle == spanStyle &&
    other.paragraphStyle == paragraphStyle

  override fun hashCode(): Int = 31 * (spanStyle?.hashCode() ?: 0) + (paragraphStyle?.hashCode() ?: 0)
  override fun toString(): String = "PlatformTextStyle(spanStyle=$spanStyle, paragraphStyle=$paragraphStyle)"
}

/**
 * The guest mirror of `androidx.compose.ui.text.TextStyle`. Every field Compose's has (MS4-49b made it complete: it is a
 * [SpanStyle] and a [ParagraphStyle] together, as Compose's is), in Compose's constructor order with Compose's defaults, and
 * `copy`, `merge`, `plus`, [toSpanStyle] and [toParagraphStyle] with Compose's semantics.
 *
 * A style is a host reference ([reference]: `"LocalTextStyle"`, `"typography.titleMedium"`) plus the fields the guest set; the
 * host takes the reference and merges the set fields over it, so
 * `MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)` keeps following the host's theme
 * (docs/COMPOSE_GENERATOR_DESIGN.md §6, §7). A field left at its unspecified value is not set. A [brush] replaces [color] (as
 * in [SpanStyle]).
 *
 * Wire: `{"ref":"typography.titleMedium","set":{"fontWeight":700}}`; `set` holds the fields as the span and paragraph styles
 * write them (one top-level key per field; the shape of a value is frozen at 0.5.0, §38). `{"ref":"LocalTextStyle","up":1}` when the
 * reference was read further out than the widget it is sent to ([up], §51 "Places"). A key beside these three is something the widget
 * takes with its style ([carried]).
 */
@Immutable
@Serializable(with = TextStyleCodec::class)
public class TextStyle private constructor(
  internal val spanStyle: SpanStyle,
  internal val paragraphStyle: ParagraphStyle,
) {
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
    drawStyle: DrawStyle? = null,
    textAlign: TextAlign = TextAlign.Unspecified,
    textDirection: TextDirection = TextDirection.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textIndent: TextIndent? = null,
    platformStyle: PlatformTextStyle? = null,
    lineHeightStyle: LineHeightStyle? = null,
    lineBreak: LineBreak = LineBreak.Unspecified,
    hyphens: Hyphens = Hyphens.Unspecified,
    textMotion: TextMotion? = null,
  ) : this(
    SpanStyle(
      color, fontSize, fontWeight, fontStyle, fontSynthesis, fontFamily, fontFeatureSettings, letterSpacing, baselineShift,
      textGeometricTransform, localeList, background, textDecoration, shadow, platformStyle?.spanStyle, drawStyle,
    ),
    ParagraphStyle(textAlign, textDirection, lineHeight, textIndent, platformStyle?.paragraphStyle, lineHeightStyle, lineBreak, hyphens, textMotion),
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
    drawStyle: DrawStyle? = null,
    textAlign: TextAlign = TextAlign.Unspecified,
    textDirection: TextDirection = TextDirection.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textIndent: TextIndent? = null,
    platformStyle: PlatformTextStyle? = null,
    lineHeightStyle: LineHeightStyle? = null,
    lineBreak: LineBreak = LineBreak.Unspecified,
    hyphens: Hyphens = Hyphens.Unspecified,
    textMotion: TextMotion? = null,
  ) : this(
    SpanStyle(
      brush, alpha, fontSize, fontWeight, fontStyle, fontSynthesis, fontFamily, fontFeatureSettings, letterSpacing, baselineShift,
      textGeometricTransform, localeList, background, textDecoration, shadow, platformStyle?.spanStyle, drawStyle,
    ),
    ParagraphStyle(textAlign, textDirection, lineHeight, textIndent, platformStyle?.paragraphStyle, lineHeightStyle, lineBreak, hyphens, textMotion),
  )

  /** The host value this style starts from, or null for a style built from scratch. */
  public var reference: String? = null
    private set

  /**
   * What the host found inside a decoded wire that this version does not read (a newer guest's field; see [StyleWireCheck]).
   * Empty for a style a guest built. Not part of the style's value.
   */
  public var wireProblems: List<String> = emptyList()
    internal set

  // Design §51: `LocalTextStyle.current` where the host decides the style (a Button's slot, `ProvideTextStyle(MaterialTheme.typography.
  // titleMedium)`). The wire carries the reference and the stored fields; a READ of a field this style does not set answers from what the
  // guest knows was given there, then from what that was merged over.
  private var scopeStyle: TextStyle? = null
  private var scopeOuter: TextStyle? = null

  /** Where `LocalTextStyle.current` was read, or null: another reference, or a style built from scratch. */
  private var place: Place? = null

  /** As [Color.up]: how many places further out than the widget that carries it this `LocalTextStyle` was read. For the host's converters. */
  @KeliverGeneratedApi
  public var up: Int = 0
    private set

  /**
   * What the widget this style is sent to takes with it, by a key of [TextStyleCodec.CARRIED] (§61): a value its released properties have no
   * room for, which a host built before it does not read. Not part of the text style: `copy`, `merge` and a conversion to Compose leave it.
   * A guest sends one only to a host that declares the feature.
   */
  @KeliverGeneratedApi
  public var carried: JsonObject? = null
    private set

  /** This style, as it is sent to one widget with [value] under [key]. */
  @KeliverGeneratedApi
  public fun carrying(key: String, value: JsonElement): TextStyle {
    require(key in TextStyleCodec.CARRIED) { "a text style does not carry '$key'" }
    val all = JsonObject(carried.orEmpty() + (key to value))
    return of(spanStyle, paragraphStyle).also { it.carried = all }
  }

  /** Whether this style means something else in another place ([TextStyle.at]). */
  internal val placed: Boolean get() = place != null || spanStyle.placed

  /** This [placed] style as [use] sends it. */
  internal fun inPlace(use: Place): TextStyle {
    val span = if (spanStyle.placed) spanStyle.inPlace(use) else spanStyle
    val p = place
    val up = if (p == null || use.textStylePlace === p) 0 else use.upTo(p)
    if (up == 0) return if (span === spanStyle) this else of(span, paragraphStyle)
    val known = scopeStyle
    // Read in a place that is not around the widget: the theme's style there still is what it was, without what it was merged over.
    if (up == Place.UNKNOWN && known != null) return known.merge(span).merge(paragraphStyle).let { if (it.placed) it.inPlace(use) else it }
    return TextStyle(span, paragraphStyle).also {
      it.reference = reference
      it.up = up
    }
  }

  /** [stored] if the guest set it, else what the enclosing text-style scopes provided, else [unset]. */
  private inline fun <T> read(stored: T, unset: T, get: (TextStyle) -> T): T {
    if (stored != unset) return stored
    val provided = scopeStyle ?: return unset
    val value = get(provided)
    if (value != unset) return value
    return scopeOuter?.let { get(it) } ?: unset
  }

  public val color: Color get() = read(spanStyle.color, Color.Unspecified) { it.color }
  public val brush: Brush? get() = read(spanStyle.brush, null) { it.brush }
  public val alpha: Float get() = spanStyle.alpha

  // MS4-14d (design §44.1, KNOWN_BUGS U65): these four are what the host's theme sends in its snapshot. The getter answers the
  // guest's own field, else (for a style that is a theme reference) the host's value; the stored field in [spanStyle] and
  // [paragraphStyle] stays unset, and `copy`, `merge`, `equals` and the codec use the stored one, so a read is never an override.
  public val fontSize: TextUnit get() =
    read(spanStyle.fontSize, TextUnit.Unspecified) { it.fontSize }.takeIf { it != TextUnit.Unspecified } ?: themed()?.fontSize?.sp ?: TextUnit.Unspecified
  public val fontWeight: FontWeight? get() = read(spanStyle.fontWeight, null) { it.fontWeight } ?: themed()?.fontWeight?.let(::FontWeight)
  public val fontStyle: FontStyle? get() = read(spanStyle.fontStyle, null) { it.fontStyle }
  public val fontSynthesis: FontSynthesis? get() = read(spanStyle.fontSynthesis, null) { it.fontSynthesis }
  public val fontFamily: FontFamily? get() = read(spanStyle.fontFamily, null) { it.fontFamily }
  public val fontFeatureSettings: String? get() = read(spanStyle.fontFeatureSettings, null) { it.fontFeatureSettings }
  public val letterSpacing: TextUnit get() =
    read(spanStyle.letterSpacing, TextUnit.Unspecified) { it.letterSpacing }.takeIf { it != TextUnit.Unspecified }
      ?: themed()?.letterSpacing?.sp ?: TextUnit.Unspecified
  public val baselineShift: BaselineShift? get() = read(spanStyle.baselineShift, null) { it.baselineShift }
  public val textGeometricTransform: TextGeometricTransform? get() = read(spanStyle.textGeometricTransform, null) { it.textGeometricTransform }
  public val localeList: LocaleList? get() = read(spanStyle.localeList, null) { it.localeList }
  public val background: Color get() = read(spanStyle.background, Color.Unspecified) { it.background }
  public val textDecoration: TextDecoration? get() = read(spanStyle.textDecoration, null) { it.textDecoration }
  public val shadow: Shadow? get() = read(spanStyle.shadow, null) { it.shadow }
  public val drawStyle: DrawStyle? get() = read(spanStyle.drawStyle, null) { it.drawStyle }
  public val textAlign: TextAlign get() = read(paragraphStyle.textAlign, TextAlign.Unspecified) { it.textAlign }
  public val textDirection: TextDirection get() = read(paragraphStyle.textDirection, TextDirection.Unspecified) { it.textDirection }
  public val lineHeight: TextUnit get() =
    read(paragraphStyle.lineHeight, TextUnit.Unspecified) { it.lineHeight }.takeIf { it != TextUnit.Unspecified }
      ?: themed()?.lineHeight?.sp ?: TextUnit.Unspecified
  public val textIndent: TextIndent? get() = read(paragraphStyle.textIndent, null) { it.textIndent }
  public val platformStyle: PlatformTextStyle? get() = read(storedPlatformStyle, null) { it.platformStyle }
  public val lineHeightStyle: LineHeightStyle? get() = read(paragraphStyle.lineHeightStyle, null) { it.lineHeightStyle }
  public val lineBreak: LineBreak get() = read(paragraphStyle.lineBreak, LineBreak.Unspecified) { it.lineBreak }
  public val hyphens: Hyphens get() = read(paragraphStyle.hyphens, Hyphens.Unspecified) { it.hyphens }
  public val textMotion: TextMotion? get() = read(paragraphStyle.textMotion, null) { it.textMotion }

  private val storedPlatformStyle: PlatformTextStyle? get() =
    if (spanStyle.platformStyle == null && paragraphStyle.platformStyle == null) null else PlatformTextStyle(spanStyle.platformStyle, paragraphStyle.platformStyle)

  /** The host's numbers for this style's [reference] (a state read of [ThemeSnapshotState]), or null: not a theme style, or the host sent none. */
  private fun themed(): TextStyleSnapshot? = reference?.let { ThemeSnapshotState.current.textStyles[it] ?: baselineTextStyle(it) }

  private fun of(span: SpanStyle, paragraph: ParagraphStyle): TextStyle = TextStyle(span, paragraph).also {
    it.reference = reference
    it.scopeStyle = scopeStyle
    it.scopeOuter = scopeOuter
    it.place = place
    it.up = up
  }

  // Every default is the STORED field: a getter may answer the theme's or a scope's value, which is not this style's own.
  @Stable
  public fun copy(
    color: Color = this.spanStyle.color,
    fontSize: TextUnit = this.spanStyle.fontSize,
    fontWeight: FontWeight? = this.spanStyle.fontWeight,
    fontStyle: FontStyle? = this.spanStyle.fontStyle,
    fontSynthesis: FontSynthesis? = this.spanStyle.fontSynthesis,
    fontFamily: FontFamily? = this.spanStyle.fontFamily,
    fontFeatureSettings: String? = this.spanStyle.fontFeatureSettings,
    letterSpacing: TextUnit = this.spanStyle.letterSpacing,
    baselineShift: BaselineShift? = this.spanStyle.baselineShift,
    textGeometricTransform: TextGeometricTransform? = this.spanStyle.textGeometricTransform,
    localeList: LocaleList? = this.spanStyle.localeList,
    background: Color = this.spanStyle.background,
    textDecoration: TextDecoration? = this.spanStyle.textDecoration,
    shadow: Shadow? = this.spanStyle.shadow,
    drawStyle: DrawStyle? = this.spanStyle.drawStyle,
    textAlign: TextAlign = this.paragraphStyle.textAlign,
    textDirection: TextDirection = this.paragraphStyle.textDirection,
    lineHeight: TextUnit = this.paragraphStyle.lineHeight,
    textIndent: TextIndent? = this.paragraphStyle.textIndent,
    platformStyle: PlatformTextStyle? = this.storedPlatformStyle,
    lineHeightStyle: LineHeightStyle? = this.paragraphStyle.lineHeightStyle,
    lineBreak: LineBreak = this.paragraphStyle.lineBreak,
    hyphens: Hyphens = this.paragraphStyle.hyphens,
    textMotion: TextMotion? = this.paragraphStyle.textMotion,
  ): TextStyle = of(
    spanStyle.copy(
      color = color,
      fontSize = fontSize,
      fontWeight = fontWeight,
      fontStyle = fontStyle,
      fontSynthesis = fontSynthesis,
      fontFamily = fontFamily,
      fontFeatureSettings = fontFeatureSettings,
      letterSpacing = letterSpacing,
      baselineShift = baselineShift,
      textGeometricTransform = textGeometricTransform,
      localeList = localeList,
      background = background,
      textDecoration = textDecoration,
      shadow = shadow,
      platformStyle = platformStyle?.spanStyle,
      drawStyle = drawStyle,
    ),
    paragraphStyle.copy(
      textAlign = textAlign,
      textDirection = textDirection,
      lineHeight = lineHeight,
      textIndent = textIndent,
      platformStyle = platformStyle?.paragraphStyle,
      lineHeightStyle = lineHeightStyle,
      lineBreak = lineBreak,
      hyphens = hyphens,
      textMotion = textMotion,
    ),
  )

  @Stable
  public fun copy(
    brush: Brush?,
    alpha: Float = this.spanStyle.alpha,
    fontSize: TextUnit = this.spanStyle.fontSize,
    fontWeight: FontWeight? = this.spanStyle.fontWeight,
    fontStyle: FontStyle? = this.spanStyle.fontStyle,
    fontSynthesis: FontSynthesis? = this.spanStyle.fontSynthesis,
    fontFamily: FontFamily? = this.spanStyle.fontFamily,
    fontFeatureSettings: String? = this.spanStyle.fontFeatureSettings,
    letterSpacing: TextUnit = this.spanStyle.letterSpacing,
    baselineShift: BaselineShift? = this.spanStyle.baselineShift,
    textGeometricTransform: TextGeometricTransform? = this.spanStyle.textGeometricTransform,
    localeList: LocaleList? = this.spanStyle.localeList,
    background: Color = this.spanStyle.background,
    textDecoration: TextDecoration? = this.spanStyle.textDecoration,
    shadow: Shadow? = this.spanStyle.shadow,
    drawStyle: DrawStyle? = this.spanStyle.drawStyle,
    textAlign: TextAlign = this.paragraphStyle.textAlign,
    textDirection: TextDirection = this.paragraphStyle.textDirection,
    lineHeight: TextUnit = this.paragraphStyle.lineHeight,
    textIndent: TextIndent? = this.paragraphStyle.textIndent,
    platformStyle: PlatformTextStyle? = this.storedPlatformStyle,
    lineHeightStyle: LineHeightStyle? = this.paragraphStyle.lineHeightStyle,
    lineBreak: LineBreak = this.paragraphStyle.lineBreak,
    hyphens: Hyphens = this.paragraphStyle.hyphens,
    textMotion: TextMotion? = this.paragraphStyle.textMotion,
  ): TextStyle = of(
    spanStyle.copy(
      brush = brush,
      alpha = alpha,
      fontSize = fontSize,
      fontWeight = fontWeight,
      fontStyle = fontStyle,
      fontSynthesis = fontSynthesis,
      fontFamily = fontFamily,
      fontFeatureSettings = fontFeatureSettings,
      letterSpacing = letterSpacing,
      baselineShift = baselineShift,
      textGeometricTransform = textGeometricTransform,
      localeList = localeList,
      background = background,
      textDecoration = textDecoration,
      shadow = shadow,
      platformStyle = platformStyle?.spanStyle,
      drawStyle = drawStyle,
    ),
    paragraphStyle.copy(
      textAlign = textAlign,
      textDirection = textDirection,
      lineHeight = lineHeight,
      textIndent = textIndent,
      platformStyle = platformStyle?.paragraphStyle,
      lineHeightStyle = lineHeightStyle,
      lineBreak = lineBreak,
      hyphens = hyphens,
      textMotion = textMotion,
    ),
  )

  /** Compose's `merge`: [other]'s specified fields win (a [reference] stays this style's). */
  @Stable
  public fun merge(other: TextStyle?): TextStyle {
    if (other == null) return this
    return of(spanStyle.merge(other.spanStyle), paragraphStyle.merge(other.paragraphStyle))
  }

  @Stable
  public fun merge(other: SpanStyle): TextStyle = of(spanStyle.merge(other), paragraphStyle)

  @Stable
  public fun merge(other: ParagraphStyle): TextStyle = of(spanStyle, paragraphStyle.merge(other))

  @Stable
  public operator fun plus(other: TextStyle): TextStyle = this.merge(other)

  @Stable
  public operator fun plus(other: ParagraphStyle): TextStyle = this.merge(other)

  @Stable
  public operator fun plus(other: SpanStyle): TextStyle = this.merge(other)

  /** The span fields of this style (Compose's `toSpanStyle`). */
  public fun toSpanStyle(): SpanStyle = spanStyle

  /** The paragraph fields of this style (Compose's `toParagraphStyle`). */
  public fun toParagraphStyle(): ParagraphStyle = paragraphStyle

  override fun equals(other: Any?): Boolean = other === this ||
    (
      other is TextStyle &&
        other.reference == reference &&
        other.place === place &&
        other.up == up &&
        other.carried == carried &&
        other.spanStyle == spanStyle &&
        other.paragraphStyle == paragraphStyle &&
        other.scopeStyle == scopeStyle &&
        other.scopeOuter == scopeOuter
      )

  override fun hashCode(): Int = listOf(reference, spanStyle, paragraphStyle).hashCode()

  override fun toString(): String = "TextStyle(ref=$reference, color=${spanStyle.color},fontSize=${spanStyle.fontSize}, fontWeight=${spanStyle.fontWeight}, …)"

  public companion object {
    @Stable public val Default: TextStyle = TextStyle()

    /** A reference to a host style by [name] (`"LocalTextStyle"`, `"typography.bodyLarge"`, …). */
    public fun reference(name: String): TextStyle =
      // With [Default]'s own parts, which nothing changes: a slot's `LocalTextStyle.current` makes one of these for every Button of a screen.
      TextStyle(Default.spanStyle, Default.paragraphStyle).also { it.reference = name }

    /**
     * `LocalTextStyle.current` in [place], where the host decides the style: what crosses is the reference. [style] is what a read of a
     * field answers, as far as the guest knows (a library slot's: `SlotTextStyles`), and then [over], the style it is merged over.
     */
    internal fun localOf(place: Place, style: TextStyle? = null, over: TextStyle? = null): TextStyle = reference("LocalTextStyle").also {
      it.place = place
      it.scopeStyle = style
      it.scopeOuter = over
    }

    /** `LocalTextStyle.current` in [place], a `ProvideTextStyle([provided])` where [outer] is around it. */
    internal fun localMerged(outer: TextStyle, provided: TextStyle, place: Place): TextStyle =
      // Fields the guest set itself, merged as Compose does. A theme's style has fields only the host knows, so the host merges it.
      if (provided.reference == null) outer.merge(provided) else localOf(place, provided, outer)

    internal fun reference(name: String, up: Int): TextStyle = reference(name).also { it.up = if (up >= 0) up else Place.UNKNOWN }
  }
}

@dev.keliver.compose.wire.KeliverGeneratedApi
public object TextStyleCodec : JsonCodec<TextStyle>("dev.keliver.compose.TextStyle") {
  override fun harmless(): TextStyle = TextStyle.Default

  /** The keys of [TextStyle.carried]: `autoSize` is a call record, `density` is `[density, fontScale]`. */
  public val CARRIED: Set<String> = setOf("autoSize", "density")

  /** The keys of `set` this codec reads. */
  public val KEYS: Set<String> = setOf(
    "color", "fontSize", "fontWeight", "fontStyle", "fontFamily", "letterSpacing", "textDecoration", "textAlign", "lineHeight",
    // MS4-49b.
    "fontSynthesis", "fontFeatureSettings", "baselineShift", "textGeometricTransform", "localeList", "background", "shadow", "brush", "alpha",
    "drawStyle", "textDirection", "textIndent", "platformStyle", "lineHeightStyle", "lineBreak", "hyphens", "textMotion",
  )

  override fun toJson(value: TextStyle): JsonElement = buildJsonObject {
    value.reference?.let { put("ref", JsonPrimitive(it)) }
    if (value.up != 0) put("up", JsonPrimitive(value.up))
    val set = buildJsonObject {
      // The stored fields, never a getter: a getter answers the host's theme value for a reference, which is not an override.
      val span = value.toSpanStyle()
      val paragraph = value.toParagraphStyle()
      if (span.color != Color.Unspecified) put("color", ColorCodec.toJson(span.color))
      if (span.fontSize != TextUnit.Unspecified) put("fontSize", TextUnitCodec.toJson(span.fontSize))
      span.fontWeight?.let { put("fontWeight", FontWeightCodec.toJson(it)) }
      span.fontStyle?.let { put("fontStyle", FontStyleCodec.toJson(it)) }
      span.fontFamily?.let { put("fontFamily", FontFamilyCodec.toJson(it)) }
      if (span.letterSpacing != TextUnit.Unspecified) put("letterSpacing", TextUnitCodec.toJson(span.letterSpacing))
      span.textDecoration?.let { put("textDecoration", TextDecorationCodec.toJson(it)) }
      if (paragraph.textAlign != TextAlign.Unspecified) put("textAlign", TextAlignCodec.toJson(paragraph.textAlign))
      if (paragraph.lineHeight != TextUnit.Unspecified) put("lineHeight", TextUnitCodec.toJson(paragraph.lineHeight))
      // MS4-49b: the rest, in Compose's constructor order.
      span.fontSynthesis?.let { put("fontSynthesis", FontSynthesisCodec.toJson(it)) }
      span.fontFeatureSettings?.let { put("fontFeatureSettings", JsonPrimitive(it)) }
      span.baselineShift?.takeIf { !it.multiplier.isNaN() }?.let { put("baselineShift", BaselineShiftCodec.toJson(it)) }
      span.textGeometricTransform?.let { put("textGeometricTransform", TextGeometricTransformCodec.toJson(it)) }
      span.localeList?.let { put("localeList", LocaleListCodec.toJson(it)) }
      if (span.background != Color.Unspecified) put("background", ColorCodec.toJson(span.background))
      span.shadow?.let { put("shadow", ShadowCodec.toJson(it)) }
      span.brush?.let { put("brush", BrushCodec.toJson(it)) }
      if (span.brush != null && !span.alpha.isNaN()) put("alpha", JsonPrimitive(span.alpha))
      span.drawStyle?.let { put("drawStyle", DrawStyleCodec.toJson(it)) }
      if (paragraph.textDirection != TextDirection.Unspecified) put("textDirection", TextDirectionCodec.toJson(paragraph.textDirection))
      paragraph.textIndent?.let { put("textIndent", TextIndentCodec.toJson(it)) }
      if (span.platformStyle != null || paragraph.platformStyle != null) {
        put(
          "platformStyle",
          buildJsonObject {
            if (span.platformStyle != null) put("spanStyle", buildJsonObject { })
            if (paragraph.platformStyle != null) put("paragraphStyle", buildJsonObject { })
          },
        )
      }
      paragraph.lineHeightStyle?.let { put("lineHeightStyle", LineHeightStyleCodec.toJson(it)) }
      if (!paragraph.lineBreak.isUnspecified) put("lineBreak", LineBreakCodec.toJson(paragraph.lineBreak))
      if (paragraph.hyphens != Hyphens.Unspecified) put("hyphens", HyphensCodec.toJson(paragraph.hyphens))
      paragraph.textMotion?.let { put("textMotion", TextMotionCodec.toJson(it)) }
    }
    if (set.isNotEmpty()) put("set", set)
    value.carried?.forEach { (key, carried) -> put(key, carried) }
  }

  override fun fromJson(json: JsonElement): TextStyle {
    val o = json.jsonObject
    val s = (o["set"] as? JsonObject) ?: JsonObject(emptyMap())
    val brush = s["brush"]?.let { BrushCodec.fromJson(it) }
    val platform = (s["platformStyle"] as? JsonObject)?.let {
      PlatformTextStyle(
        spanStyle = if (it.containsKey("spanStyle")) PlatformSpanStyle.Default else null,
        paragraphStyle = if (it.containsKey("paragraphStyle")) PlatformParagraphStyle.Default else null,
      )
    }
    // Compose throws on a negative line height (the guest's ParagraphStyle does too): a wire that carries one must not throw
    // in the host's decode, so the line height is left out and reported.
    val wireLineHeight = s["lineHeight"]?.let(TextUnitCodec::fromJson) ?: TextUnit.Unspecified
    val lineHeightRejected = wireLineHeight != TextUnit.Unspecified && !(wireLineHeight.value >= 0f)
    val plain = TextStyle(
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
      drawStyle = s["drawStyle"]?.let(DrawStyleCodec::fromJson),
      textAlign = s["textAlign"]?.let(TextAlignCodec::fromJson) ?: TextAlign.Unspecified,
      textDirection = s["textDirection"]?.let(TextDirectionCodec::fromJson) ?: TextDirection.Unspecified,
      lineHeight = if (lineHeightRejected) TextUnit.Unspecified else wireLineHeight,
      textIndent = s["textIndent"]?.let(TextIndentCodec::fromJson),
      platformStyle = platform,
      lineHeightStyle = s["lineHeightStyle"]?.let(LineHeightStyleCodec::fromJson),
      lineBreak = s["lineBreak"]?.let(LineBreakCodec::fromJson) ?: LineBreak.Unspecified,
      hyphens = s["hyphens"]?.let(HyphensCodec::fromJson) ?: Hyphens.Unspecified,
      textMotion = s["textMotion"]?.let(TextMotionCodec::fromJson),
    )
    val style = if (brush != null) plain.copy(brush = brush, alpha = dev.keliver.compose.wire.WireNumbers.finiteFloatOrNull(s["alpha"]) ?: Float.NaN) else plain
    val problems = StyleWireCheck.textStyleProblems(s) +
      (if (lineHeightRejected) listOf("lineHeight is negative, which Compose throws on; left out") else emptyList()) +
      s.keys.filter { it !in KEYS }.map { "a field '${dev.keliver.compose.wire.wireName(it)}' this host does not know" }
    val ref = o["ref"]?.jsonPrimitive?.content
    val read = if (ref == null) style else TextStyle.reference(ref, o["up"]?.jsonPrimitive?.int ?: 0).merge(style)
    return CARRIED.fold(read) { it, key -> o[key]?.let { value -> it.carrying(key, value) } ?: it }.also { it.wireProblems = problems }
  }
}
