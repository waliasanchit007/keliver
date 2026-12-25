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

package dev.keliver.compose.material3

import androidx.compose.runtime.Immutable
import dev.keliver.compose.ui.text.BASELINE_TYPOGRAPHY
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.text.TextStyleCodec
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.decodeOrElse
import dev.keliver.compose.wire.unknownForm
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/** The styles' names, in the constructor's order. */
private val names: List<String> = listOf(
  "displayLarge", "displayMedium", "displaySmall", "headlineLarge", "headlineMedium", "headlineSmall", "titleLarge", "titleMedium",
  "titleSmall", "bodyLarge", "bodyMedium", "bodySmall", "labelLarge", "labelMedium", "labelSmall",
)

/** `Typography()`'s defaults: Material 3's own styles, which the host has (its text settings included). */
private val baseline: List<TextStyle> = names.map { TextStyle.reference(BASELINE_TYPOGRAPHY + it) }

/**
 * The guest mirror of `androidx.compose.material3.Typography`, with Compose's constructor (a style left out is Material 3's own)
 * and `copy`. `MaterialTheme.typography` of a screen that provides no theme is the host's, a reference per style (design §7, §51).
 *
 * Wire: an object of the styles that are not the host's own: `{"bodyLarge":{"set":{"fontSize":"18sp"}}}`.
 */
@Immutable
@Serializable(with = TypographyCodec::class)
public class Typography internal constructor(
  /** The 15 styles, in the constructor's order. */
  @property:KeliverGeneratedApi public val styles: List<TextStyle>,
) {
  public constructor(
    displayLarge: TextStyle = baseline[0],
    displayMedium: TextStyle = baseline[1],
    displaySmall: TextStyle = baseline[2],
    headlineLarge: TextStyle = baseline[3],
    headlineMedium: TextStyle = baseline[4],
    headlineSmall: TextStyle = baseline[5],
    titleLarge: TextStyle = baseline[6],
    titleMedium: TextStyle = baseline[7],
    titleSmall: TextStyle = baseline[8],
    bodyLarge: TextStyle = baseline[9],
    bodyMedium: TextStyle = baseline[10],
    bodySmall: TextStyle = baseline[11],
    labelLarge: TextStyle = baseline[12],
    labelMedium: TextStyle = baseline[13],
    labelSmall: TextStyle = baseline[14],
  ) : this(
    listOf(
      displayLarge, displayMedium, displaySmall, headlineLarge, headlineMedium, headlineSmall, titleLarge, titleMedium, titleSmall,
      bodyLarge, bodyMedium, bodySmall, labelLarge, labelMedium, labelSmall,
    ),
  )

  public val displayLarge: TextStyle get() = styles[0]
  public val displayMedium: TextStyle get() = styles[1]
  public val displaySmall: TextStyle get() = styles[2]
  public val headlineLarge: TextStyle get() = styles[3]
  public val headlineMedium: TextStyle get() = styles[4]
  public val headlineSmall: TextStyle get() = styles[5]
  public val titleLarge: TextStyle get() = styles[6]
  public val titleMedium: TextStyle get() = styles[7]
  public val titleSmall: TextStyle get() = styles[8]
  public val bodyLarge: TextStyle get() = styles[9]
  public val bodyMedium: TextStyle get() = styles[10]
  public val bodySmall: TextStyle get() = styles[11]
  public val labelLarge: TextStyle get() = styles[12]
  public val labelMedium: TextStyle get() = styles[13]
  public val labelSmall: TextStyle get() = styles[14]

  public fun copy(
    displayLarge: TextStyle = this.displayLarge,
    displayMedium: TextStyle = this.displayMedium,
    displaySmall: TextStyle = this.displaySmall,
    headlineLarge: TextStyle = this.headlineLarge,
    headlineMedium: TextStyle = this.headlineMedium,
    headlineSmall: TextStyle = this.headlineSmall,
    titleLarge: TextStyle = this.titleLarge,
    titleMedium: TextStyle = this.titleMedium,
    titleSmall: TextStyle = this.titleSmall,
    bodyLarge: TextStyle = this.bodyLarge,
    bodyMedium: TextStyle = this.bodyMedium,
    bodySmall: TextStyle = this.bodySmall,
    labelLarge: TextStyle = this.labelLarge,
    labelMedium: TextStyle = this.labelMedium,
    labelSmall: TextStyle = this.labelSmall,
  ): Typography = Typography(
    displayLarge, displayMedium, displaySmall, headlineLarge, headlineMedium, headlineSmall, titleLarge, titleMedium, titleSmall,
    bodyLarge, bodyMedium, bodySmall, labelLarge, labelMedium, labelSmall,
  )

  override fun equals(other: Any?): Boolean = other === this || (other is Typography && other.styles == styles)
  override fun hashCode(): Int = styles.hashCode()
  override fun toString(): String = names.indices.joinToString(", ", "Typography(", ")") { "${names[it]}=${styles[it]}" }

  internal companion object {
    /** The host's own typography: every style a reference. */
    val Host: Typography = Typography(names.map { TextStyle.reference("typography.$it") })
  }
}

@KeliverGeneratedApi
public object TypographyCodec : JsonCodec<Typography>("dev.keliver.compose.Typography") {
  /** The host's own typography. */
  override fun harmless(): Typography = Typography.Host

  override fun toJson(value: Typography): JsonElement = buildJsonObject {
    value.styles.forEachIndexed { i, style -> if (style != Typography.Host.styles[i]) put(names[i], TextStyleCodec.toJson(style)) }
  }

  // Style by style, as ColorSchemeCodec reads its roles.
  override fun fromJson(json: JsonElement): Typography {
    val styles = Typography.Host.styles.toMutableList()
    for ((name, value) in json.jsonObject) {
      val i = names.indexOf(name)
      if (i < 0) unknownForm("the text style '${name.take(32)}'", Unit) else styles[i] = decodeOrElse("TextStyle ($name)", value, TextStyleCodec::fromJson) { styles[i] }
    }
    return Typography(styles)
  }
}
