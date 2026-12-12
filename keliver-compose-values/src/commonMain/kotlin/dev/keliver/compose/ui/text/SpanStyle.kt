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
package dev.keliver.compose.ui.text

import androidx.compose.runtime.Immutable
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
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
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.TextUnitCodec
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * MS4-49 (docs/COMPOSE_GENERATOR_DESIGN.md §38): the guest mirror of `androidx.compose.ui.text.SpanStyle`, the fields a
 * span of rich text usually sets (the ones [TextStyle] carries, plus [background]). Written by hand, as [TextStyle] is, with
 * the hand mirrors' value types (a `Color` may be a theme reference: it resolves on the host). A field left unspecified is
 * not set. Wire: `{"color":…,"fontWeight":700,…}`, only the fields set (the record inside an `AnnotatedStringWire`).
 */
@Immutable
public class SpanStyle(
  public val color: Color = Color.Unspecified,
  public val fontSize: TextUnit = TextUnit.Unspecified,
  public val fontWeight: FontWeight? = null,
  public val fontStyle: FontStyle? = null,
  public val fontFamily: FontFamily? = null,
  public val letterSpacing: TextUnit = TextUnit.Unspecified,
  public val textDecoration: TextDecoration? = null,
  public val background: Color = Color.Unspecified,
) {
  public fun copy(
    color: Color = this.color,
    fontSize: TextUnit = this.fontSize,
    fontWeight: FontWeight? = this.fontWeight,
    fontStyle: FontStyle? = this.fontStyle,
    fontFamily: FontFamily? = this.fontFamily,
    letterSpacing: TextUnit = this.letterSpacing,
    textDecoration: TextDecoration? = this.textDecoration,
    background: Color = this.background,
  ): SpanStyle = SpanStyle(color, fontSize, fontWeight, fontStyle, fontFamily, letterSpacing, textDecoration, background)

  override fun equals(other: Any?): Boolean = other is SpanStyle &&
    other.color == color &&
    other.fontSize == fontSize &&
    other.fontWeight == fontWeight &&
    other.fontStyle == fontStyle &&
    other.fontFamily == fontFamily &&
    other.letterSpacing == letterSpacing &&
    other.textDecoration == textDecoration &&
    other.background == background

  override fun hashCode(): Int = listOf(color, fontSize, fontWeight, fontStyle, fontFamily, letterSpacing, textDecoration, background).hashCode()
  override fun toString(): String = "SpanStyle(color=$color, fontSize=$fontSize, fontWeight=$fontWeight, …)"
}

/** The wire of a [SpanStyle]: an object of the fields that are set. */
public object SpanStyleCodec {
  /** The keys this codec reads; a host reports any other (a newer guest's field it would drop). */
  public val KEYS: Set<String> = setOf("color", "fontSize", "fontWeight", "fontStyle", "fontFamily", "letterSpacing", "textDecoration", "background")

  public fun toJson(value: SpanStyle): JsonElement = buildJsonObject {
    if (value.color != Color.Unspecified) put("color", ColorCodec.toJson(value.color))
    if (value.fontSize != TextUnit.Unspecified) put("fontSize", TextUnitCodec.toJson(value.fontSize))
    value.fontWeight?.let { put("fontWeight", FontWeightCodec.toJson(it)) }
    value.fontStyle?.let { put("fontStyle", FontStyleCodec.toJson(it)) }
    value.fontFamily?.let { put("fontFamily", FontFamilyCodec.toJson(it)) }
    if (value.letterSpacing != TextUnit.Unspecified) put("letterSpacing", TextUnitCodec.toJson(value.letterSpacing))
    value.textDecoration?.let { put("textDecoration", TextDecorationCodec.toJson(it)) }
    if (value.background != Color.Unspecified) put("background", ColorCodec.toJson(value.background))
  }

  public fun fromJson(json: JsonElement): SpanStyle {
    val s: JsonObject = json.jsonObject
    return SpanStyle(
      color = s["color"]?.let(ColorCodec::fromJson) ?: Color.Unspecified,
      fontSize = s["fontSize"]?.let(TextUnitCodec::fromJson) ?: TextUnit.Unspecified,
      fontWeight = s["fontWeight"]?.let(FontWeightCodec::fromJson),
      fontStyle = s["fontStyle"]?.let(FontStyleCodec::fromJson),
      fontFamily = s["fontFamily"]?.let(FontFamilyCodec::fromJson),
      letterSpacing = s["letterSpacing"]?.let(TextUnitCodec::fromJson) ?: TextUnit.Unspecified,
      textDecoration = s["textDecoration"]?.let(TextDecorationCodec::fromJson),
      background = s["background"]?.let(ColorCodec::fromJson) ?: Color.Unspecified,
    )
  }
}

/**
 * The guest mirror of `androidx.compose.ui.text.ParagraphStyle` (alignment and line height; the other fields are not
 * mirrored yet). Wire: `{"textAlign":…,"lineHeight":…}`, only the fields set.
 */
@Immutable
public class ParagraphStyle(
  public val textAlign: TextAlign = TextAlign.Unspecified,
  public val lineHeight: TextUnit = TextUnit.Unspecified,
) {
  override fun equals(other: Any?): Boolean = other is ParagraphStyle && other.textAlign == textAlign && other.lineHeight == lineHeight
  override fun hashCode(): Int = 31 * textAlign.hashCode() + lineHeight.hashCode()
  override fun toString(): String = "ParagraphStyle(textAlign=$textAlign, lineHeight=$lineHeight)"
}

/** The wire of a [ParagraphStyle]. */
public object ParagraphStyleCodec {
  /** The keys this codec reads. */
  public val KEYS: Set<String> = setOf("textAlign", "lineHeight")

  public fun toJson(value: ParagraphStyle): JsonElement = buildJsonObject {
    if (value.textAlign != TextAlign.Unspecified) put("textAlign", TextAlignCodec.toJson(value.textAlign))
    if (value.lineHeight != TextUnit.Unspecified) put("lineHeight", TextUnitCodec.toJson(value.lineHeight))
  }

  public fun fromJson(json: JsonElement): ParagraphStyle {
    val s = json.jsonObject
    return ParagraphStyle(
      textAlign = s["textAlign"]?.let(TextAlignCodec::fromJson) ?: TextAlign.Unspecified,
      lineHeight = s["lineHeight"]?.let(TextUnitCodec::fromJson) ?: TextUnit.Unspecified,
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

  override fun hashCode(): Int = listOf(style, focusedStyle, hoveredStyle, pressedStyle).hashCode()
  override fun toString(): String = "TextLinkStyles(style=$style, …)"
}

/** The wire of a [TextLinkStyles]. */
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
