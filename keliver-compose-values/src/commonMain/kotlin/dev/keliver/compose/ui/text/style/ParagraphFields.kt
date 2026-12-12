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
package dev.keliver.compose.ui.text.style

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ui.unit.TextUnit
import dev.keliver.compose.ui.unit.TextUnitCodec
import dev.keliver.compose.ui.unit.sp
import kotlin.jvm.JvmInline
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * MS4-49b (docs/COMPOSE_GENERATOR_DESIGN.md §38): the guest mirrors of the `ParagraphStyle` and `SpanStyle` fields the
 * first slice left out. Hand-written like the rest of the style mirrors; each is the enumeration or the small record
 * Compose has, with Compose's own names and defaults, and a codec that is a number, an array of numbers or a small
 * object. The numbers are THIS wire's (the host maps them to Compose's types by name, never by Compose's own packed ints).
 */

/** The guest mirror of `androidx.compose.ui.text.style.TextDirection`. Wire: 1 Ltr, 2 Rtl, 3 Content, 4 ContentOrLtr, 5 ContentOrRtl. */
@Immutable
@JvmInline
public value class TextDirection internal constructor(public val value: Int) {
  public companion object {
    @Stable public val Ltr: TextDirection = TextDirection(1)

    @Stable public val Rtl: TextDirection = TextDirection(2)

    @Stable public val Content: TextDirection = TextDirection(3)

    @Stable public val ContentOrLtr: TextDirection = TextDirection(4)

    @Stable public val ContentOrRtl: TextDirection = TextDirection(5)

    @Stable public val Unspecified: TextDirection = TextDirection(Int.MIN_VALUE)
  }
}

public object TextDirectionCodec {
  public fun toJson(value: TextDirection): JsonElement = JsonPrimitive(value.value)
  public fun fromJson(json: JsonElement): TextDirection = TextDirection(json.jsonPrimitive.int)
}

/** The guest mirror of `androidx.compose.ui.text.style.Hyphens`. Wire: 1 None, 2 Auto. */
@Immutable
@JvmInline
public value class Hyphens internal constructor(public val value: Int) {
  public companion object {
    @Stable public val None: Hyphens = Hyphens(1)

    @Stable public val Auto: Hyphens = Hyphens(2)

    @Stable public val Unspecified: Hyphens = Hyphens(Int.MIN_VALUE)
  }
}

public object HyphensCodec {
  public fun toJson(value: Hyphens): JsonElement = JsonPrimitive(value.value)
  public fun fromJson(json: JsonElement): Hyphens = Hyphens(json.jsonPrimitive.int)
}

/** The guest mirror of `androidx.compose.ui.text.style.TextMotion` (`Static` and `Animated`). Wire: 1 Static, 2 Animated. */
@Immutable
public class TextMotion private constructor(internal val code: Int) {
  override fun equals(other: Any?): Boolean = other is TextMotion && other.code == code
  override fun hashCode(): Int = code
  override fun toString(): String = if (code == 1) "TextMotion.Static" else "TextMotion.Animated"

  public companion object {
    @Stable public val Static: TextMotion = TextMotion(1)

    @Stable public val Animated: TextMotion = TextMotion(2)

    internal fun of(code: Int): TextMotion = if (code == 2) Animated else Static
  }
}

public object TextMotionCodec {
  public fun toJson(value: TextMotion): JsonElement = JsonPrimitive(value.code)
  public fun fromJson(json: JsonElement): TextMotion = TextMotion.of(json.jsonPrimitive.int)
}

/**
 * The guest mirror of `androidx.compose.ui.text.style.LineBreak`: a strategy, a strictness and a word break (Compose's
 * `LineBreak.Simple`, `Heading` and `Paragraph` are the usual three). Wire: `[strategy, strictness, wordBreak]`.
 */
@Immutable
public class LineBreak(
  public val strategy: Strategy,
  public val strictness: Strictness,
  public val wordBreak: WordBreak,
) {
  public fun copy(
    strategy: Strategy = this.strategy,
    strictness: Strictness = this.strictness,
    wordBreak: WordBreak = this.wordBreak,
  ): LineBreak = LineBreak(strategy, strictness, wordBreak)

  override fun equals(other: Any?): Boolean = other is LineBreak &&
    other.strategy == strategy &&
    other.strictness == strictness &&
    other.wordBreak == wordBreak

  override fun hashCode(): Int = (strategy.value * 31 + strictness.value) * 31 + wordBreak.value
  override fun toString(): String = "LineBreak(strategy=$strategy, strictness=$strictness, wordBreak=$wordBreak)"

  @JvmInline
  public value class Strategy internal constructor(internal val value: Int) {
    public companion object {
      @Stable public val Simple: Strategy = Strategy(1)

      @Stable public val HighQuality: Strategy = Strategy(2)

      @Stable public val Balanced: Strategy = Strategy(3)

      @Stable public val Unspecified: Strategy = Strategy(0)
    }
  }

  @JvmInline
  public value class Strictness internal constructor(internal val value: Int) {
    public companion object {
      @Stable public val Default: Strictness = Strictness(1)

      @Stable public val Loose: Strictness = Strictness(2)

      @Stable public val Normal: Strictness = Strictness(3)

      @Stable public val Strict: Strictness = Strictness(4)

      @Stable public val Unspecified: Strictness = Strictness(0)
    }
  }

  @JvmInline
  public value class WordBreak internal constructor(internal val value: Int) {
    public companion object {
      @Stable public val Default: WordBreak = WordBreak(1)

      @Stable public val Phrase: WordBreak = WordBreak(2)

      @Stable public val Unspecified: WordBreak = WordBreak(0)
    }
  }

  public companion object {
    @Stable public val Simple: LineBreak = LineBreak(Strategy.Simple, Strictness.Strict, WordBreak.Default)

    @Stable public val Heading: LineBreak = LineBreak(Strategy.Balanced, Strictness.Strict, WordBreak.Phrase)

    @Stable public val Paragraph: LineBreak = LineBreak(Strategy.HighQuality, Strictness.Strict, WordBreak.Default)

    @Stable public val Unspecified: LineBreak = LineBreak(Strategy.Unspecified, Strictness.Unspecified, WordBreak.Unspecified)
  }
}

public val LineBreak.isUnspecified: Boolean get() = this == LineBreak.Unspecified

public object LineBreakCodec {
  public fun toJson(value: LineBreak): JsonElement = JsonArray(listOf(JsonPrimitive(value.strategy.value), JsonPrimitive(value.strictness.value), JsonPrimitive(value.wordBreak.value)))
  public fun fromJson(json: JsonElement): LineBreak {
    val a = json.jsonArray
    return LineBreak(LineBreak.Strategy(a[0].jsonPrimitive.int), LineBreak.Strictness(a[1].jsonPrimitive.int), LineBreak.WordBreak(a[2].jsonPrimitive.int))
  }
}

/** The guest mirror of `androidx.compose.ui.text.style.TextIndent`. Wire: `{"firstLine":…,"restLine":…}` (`TextUnit`s). */
@Immutable
public class TextIndent(
  public val firstLine: TextUnit = 0.sp,
  public val restLine: TextUnit = 0.sp,
) {
  public fun copy(firstLine: TextUnit = this.firstLine, restLine: TextUnit = this.restLine): TextIndent = TextIndent(firstLine, restLine)

  override fun equals(other: Any?): Boolean = other is TextIndent && other.firstLine == firstLine && other.restLine == restLine
  override fun hashCode(): Int = 31 * firstLine.hashCode() + restLine.hashCode()
  override fun toString(): String = "TextIndent(firstLine=$firstLine, restLine=$restLine)"

  public companion object {
    @Stable public val None: TextIndent = TextIndent()
  }
}

public object TextIndentCodec {
  public fun toJson(value: TextIndent): JsonElement = buildJsonObject {
    put("firstLine", TextUnitCodec.toJson(value.firstLine))
    put("restLine", TextUnitCodec.toJson(value.restLine))
  }

  public fun fromJson(json: JsonElement): TextIndent {
    val o = json.jsonObject
    return TextIndent(TextUnitCodec.fromJson(o.getValue("firstLine")), TextUnitCodec.fromJson(o.getValue("restLine")))
  }
}

/**
 * The guest mirror of `androidx.compose.ui.text.style.LineHeightStyle`: where the extra line height goes ([Alignment]),
 * whether the first line's top and the last line's bottom keep it ([Trim]) and how the height is applied ([Mode]).
 * Wire: `{"alignment":topRatio,"trim":flags,"mode":n}`.
 */
@Immutable
public class LineHeightStyle(
  public val alignment: Alignment,
  public val trim: Trim,
  public val mode: Mode = Mode.Fixed,
) {
  public fun copy(alignment: Alignment = this.alignment, trim: Trim = this.trim, mode: Mode = this.mode): LineHeightStyle = LineHeightStyle(alignment, trim, mode)

  override fun equals(other: Any?): Boolean = other is LineHeightStyle &&
    other.alignment == alignment &&
    other.trim == trim &&
    other.mode == mode

  override fun hashCode(): Int = (alignment.topRatio.hashCode() * 31 + trim.value) * 31 + mode.value
  override fun toString(): String = "LineHeightStyle(alignment=$alignment, trim=$trim, mode=$mode)"

  /** Compose's `Alignment(topRatio)`: 0 puts the extra space under the line, 1 above it, -1 is proportional. */
  @JvmInline
  public value class Alignment(public val topRatio: Float) {
    public companion object {
      @Stable public val Top: Alignment = Alignment(0f)

      @Stable public val Center: Alignment = Alignment(0.5f)

      @Stable public val Proportional: Alignment = Alignment(-1f)

      @Stable public val Bottom: Alignment = Alignment(1f)
    }
  }

  /** Compose's `Trim`; wire: its flag bits as Compose names them (1 first-line top, 16 last-line bottom). */
  @JvmInline
  public value class Trim internal constructor(internal val value: Int) {
    public companion object {
      @Stable public val FirstLineTop: Trim = Trim(1)

      @Stable public val LastLineBottom: Trim = Trim(16)

      @Stable public val Both: Trim = Trim(17)

      @Stable public val None: Trim = Trim(0)
    }
  }

  @JvmInline
  public value class Mode internal constructor(internal val value: Int) {
    public companion object {
      @Stable public val Fixed: Mode = Mode(0)

      @Stable public val Minimum: Mode = Mode(1)

      @Stable public val Tight: Mode = Mode(2)
    }
  }

  public companion object {
    @Stable public val Default: LineHeightStyle = LineHeightStyle(Alignment.Proportional, Trim.Both, Mode.Fixed)
  }
}

public object LineHeightStyleCodec {
  public fun toJson(value: LineHeightStyle): JsonElement = buildJsonObject {
    put("alignment", JsonPrimitive(value.alignment.topRatio))
    put("trim", JsonPrimitive(value.trim.value))
    put("mode", JsonPrimitive(value.mode.value))
  }

  public fun fromJson(json: JsonElement): LineHeightStyle {
    val o: JsonObject = json.jsonObject
    return LineHeightStyle(
      LineHeightStyle.Alignment(o.getValue("alignment").jsonPrimitive.float),
      LineHeightStyle.Trim(o.getValue("trim").jsonPrimitive.int),
      LineHeightStyle.Mode(o.getValue("mode").jsonPrimitive.int),
    )
  }
}

/**
 * The guest mirror of `androidx.compose.ui.text.style.BaselineShift`: the baseline moves up by [multiplier] times the text
 * height (negative moves it down). Wire: the multiplier.
 */
@Immutable
@JvmInline
public value class BaselineShift(public val multiplier: Float) {
  public companion object {
    @Stable public val Superscript: BaselineShift = BaselineShift(0.5f)

    @Stable public val Subscript: BaselineShift = BaselineShift(-0.5f)

    @Stable public val None: BaselineShift = BaselineShift(0f)

    @Stable public val Unspecified: BaselineShift = BaselineShift(Float.NaN)
  }
}

public object BaselineShiftCodec {
  public fun toJson(value: BaselineShift): JsonElement = JsonPrimitive(value.multiplier)
  public fun fromJson(json: JsonElement): BaselineShift = BaselineShift(json.jsonPrimitive.float)
}

/** The guest mirror of `androidx.compose.ui.text.style.TextGeometricTransform`. Wire: `{"scaleX":…,"skewX":…}`. */
@Immutable
public class TextGeometricTransform(
  public val scaleX: Float = 1.0f,
  public val skewX: Float = 0.0f,
) {
  public fun copy(scaleX: Float = this.scaleX, skewX: Float = this.skewX): TextGeometricTransform = TextGeometricTransform(scaleX, skewX)

  override fun equals(other: Any?): Boolean = other is TextGeometricTransform && other.scaleX == scaleX && other.skewX == skewX
  override fun hashCode(): Int = 31 * scaleX.hashCode() + skewX.hashCode()
  override fun toString(): String = "TextGeometricTransform(scaleX=$scaleX, skewX=$skewX)"
}

public object TextGeometricTransformCodec {
  public fun toJson(value: TextGeometricTransform): JsonElement = buildJsonObject {
    put("scaleX", JsonPrimitive(value.scaleX))
    put("skewX", JsonPrimitive(value.skewX))
  }

  public fun fromJson(json: JsonElement): TextGeometricTransform {
    val o = json.jsonObject
    return TextGeometricTransform(o.getValue("scaleX").jsonPrimitive.float, o.getValue("skewX").jsonPrimitive.float)
  }
}
