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

package dev.keliver.compose.material3

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.ThemeSnapshotState
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.ui.graphics.ColorRefs
import dev.keliver.compose.ui.graphics.isSpecified
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.decodeOrElse
import dev.keliver.compose.wire.unknownForm
import dev.keliver.ui.ThemeSnapshot
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

/**
 * The guest mirror of `androidx.compose.material3.ColorScheme`, with Compose's constructor and `copy`.
 *
 * `MaterialTheme.colorScheme` of a screen that provides no theme is the host's: each role is a reference the host resolves
 * under its own theme (docs/COMPOSE_GENERATOR_DESIGN.md §7). Inside `MaterialTheme(colorScheme = …)` it is the scheme that was
 * given, so `MaterialTheme.colorScheme.copy(primary = Color.Red)` is the host's scheme with one role changed (§51).
 *
 * Wire: an object of the roles that are not the host's own: `{"primary":4294901760}`.
 */
@Immutable
@Serializable(with = ColorSchemeCodec::class)
public class ColorScheme internal constructor(
  /** The 48 roles, in the constructor's order. */
  @property:KeliverGeneratedApi public val roles: List<Color>,
) {
  public constructor(
    primary: Color,
    onPrimary: Color,
    primaryContainer: Color,
    onPrimaryContainer: Color,
    inversePrimary: Color,
    secondary: Color,
    onSecondary: Color,
    secondaryContainer: Color,
    onSecondaryContainer: Color,
    tertiary: Color,
    onTertiary: Color,
    tertiaryContainer: Color,
    onTertiaryContainer: Color,
    background: Color,
    onBackground: Color,
    surface: Color,
    onSurface: Color,
    surfaceVariant: Color,
    onSurfaceVariant: Color,
    surfaceTint: Color,
    inverseSurface: Color,
    inverseOnSurface: Color,
    error: Color,
    onError: Color,
    errorContainer: Color,
    onErrorContainer: Color,
    outline: Color,
    outlineVariant: Color,
    scrim: Color,
    surfaceBright: Color,
    surfaceDim: Color,
    surfaceContainer: Color,
    surfaceContainerHigh: Color,
    surfaceContainerHighest: Color,
    surfaceContainerLow: Color,
    surfaceContainerLowest: Color,
    primaryFixed: Color,
    primaryFixedDim: Color,
    onPrimaryFixed: Color,
    onPrimaryFixedVariant: Color,
    secondaryFixed: Color,
    secondaryFixedDim: Color,
    onSecondaryFixed: Color,
    onSecondaryFixedVariant: Color,
    tertiaryFixed: Color,
    tertiaryFixedDim: Color,
    onTertiaryFixed: Color,
    onTertiaryFixedVariant: Color,
  ) : this(
    listOf(
      primary, onPrimary, primaryContainer, onPrimaryContainer, inversePrimary, secondary, onSecondary, secondaryContainer,
      onSecondaryContainer, tertiary, onTertiary, tertiaryContainer, onTertiaryContainer, background, onBackground, surface, onSurface,
      surfaceVariant, onSurfaceVariant, surfaceTint, inverseSurface, inverseOnSurface, error, onError, errorContainer, onErrorContainer,
      outline, outlineVariant, scrim, surfaceBright, surfaceDim, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
      surfaceContainerLow, surfaceContainerLowest, primaryFixed, primaryFixedDim, onPrimaryFixed, onPrimaryFixedVariant, secondaryFixed,
      secondaryFixedDim, onSecondaryFixed, onSecondaryFixedVariant, tertiaryFixed, tertiaryFixedDim, onTertiaryFixed, onTertiaryFixedVariant,
    ),
  )

  public val primary: Color get() = roles[0]
  public val onPrimary: Color get() = roles[1]
  public val primaryContainer: Color get() = roles[2]
  public val onPrimaryContainer: Color get() = roles[3]
  public val inversePrimary: Color get() = roles[4]
  public val secondary: Color get() = roles[5]
  public val onSecondary: Color get() = roles[6]
  public val secondaryContainer: Color get() = roles[7]
  public val onSecondaryContainer: Color get() = roles[8]
  public val tertiary: Color get() = roles[9]
  public val onTertiary: Color get() = roles[10]
  public val tertiaryContainer: Color get() = roles[11]
  public val onTertiaryContainer: Color get() = roles[12]
  public val background: Color get() = roles[13]
  public val onBackground: Color get() = roles[14]
  public val surface: Color get() = roles[15]
  public val onSurface: Color get() = roles[16]
  public val surfaceVariant: Color get() = roles[17]
  public val onSurfaceVariant: Color get() = roles[18]
  public val surfaceTint: Color get() = roles[19]
  public val inverseSurface: Color get() = roles[20]
  public val inverseOnSurface: Color get() = roles[21]
  public val error: Color get() = roles[22]
  public val onError: Color get() = roles[23]
  public val errorContainer: Color get() = roles[24]
  public val onErrorContainer: Color get() = roles[25]
  public val outline: Color get() = roles[26]
  public val outlineVariant: Color get() = roles[27]
  public val scrim: Color get() = roles[28]
  public val surfaceBright: Color get() = roles[29]
  public val surfaceDim: Color get() = roles[30]
  public val surfaceContainer: Color get() = roles[31]
  public val surfaceContainerHigh: Color get() = roles[32]
  public val surfaceContainerHighest: Color get() = roles[33]
  public val surfaceContainerLow: Color get() = roles[34]
  public val surfaceContainerLowest: Color get() = roles[35]
  public val primaryFixed: Color get() = roles[36]
  public val primaryFixedDim: Color get() = roles[37]
  public val onPrimaryFixed: Color get() = roles[38]
  public val onPrimaryFixedVariant: Color get() = roles[39]
  public val secondaryFixed: Color get() = roles[40]
  public val secondaryFixedDim: Color get() = roles[41]
  public val onSecondaryFixed: Color get() = roles[42]
  public val onSecondaryFixedVariant: Color get() = roles[43]
  public val tertiaryFixed: Color get() = roles[44]
  public val tertiaryFixedDim: Color get() = roles[45]
  public val onTertiaryFixed: Color get() = roles[46]
  public val onTertiaryFixedVariant: Color get() = roles[47]

  public fun copy(
    primary: Color = this.primary,
    onPrimary: Color = this.onPrimary,
    primaryContainer: Color = this.primaryContainer,
    onPrimaryContainer: Color = this.onPrimaryContainer,
    inversePrimary: Color = this.inversePrimary,
    secondary: Color = this.secondary,
    onSecondary: Color = this.onSecondary,
    secondaryContainer: Color = this.secondaryContainer,
    onSecondaryContainer: Color = this.onSecondaryContainer,
    tertiary: Color = this.tertiary,
    onTertiary: Color = this.onTertiary,
    tertiaryContainer: Color = this.tertiaryContainer,
    onTertiaryContainer: Color = this.onTertiaryContainer,
    background: Color = this.background,
    onBackground: Color = this.onBackground,
    surface: Color = this.surface,
    onSurface: Color = this.onSurface,
    surfaceVariant: Color = this.surfaceVariant,
    onSurfaceVariant: Color = this.onSurfaceVariant,
    surfaceTint: Color = this.surfaceTint,
    inverseSurface: Color = this.inverseSurface,
    inverseOnSurface: Color = this.inverseOnSurface,
    error: Color = this.error,
    onError: Color = this.onError,
    errorContainer: Color = this.errorContainer,
    onErrorContainer: Color = this.onErrorContainer,
    outline: Color = this.outline,
    outlineVariant: Color = this.outlineVariant,
    scrim: Color = this.scrim,
    surfaceBright: Color = this.surfaceBright,
    surfaceDim: Color = this.surfaceDim,
    surfaceContainer: Color = this.surfaceContainer,
    surfaceContainerHigh: Color = this.surfaceContainerHigh,
    surfaceContainerHighest: Color = this.surfaceContainerHighest,
    surfaceContainerLow: Color = this.surfaceContainerLow,
    surfaceContainerLowest: Color = this.surfaceContainerLowest,
    primaryFixed: Color = this.primaryFixed,
    primaryFixedDim: Color = this.primaryFixedDim,
    onPrimaryFixed: Color = this.onPrimaryFixed,
    onPrimaryFixedVariant: Color = this.onPrimaryFixedVariant,
    secondaryFixed: Color = this.secondaryFixed,
    secondaryFixedDim: Color = this.secondaryFixedDim,
    onSecondaryFixed: Color = this.onSecondaryFixed,
    onSecondaryFixedVariant: Color = this.onSecondaryFixedVariant,
    tertiaryFixed: Color = this.tertiaryFixed,
    tertiaryFixedDim: Color = this.tertiaryFixedDim,
    onTertiaryFixed: Color = this.onTertiaryFixed,
    onTertiaryFixedVariant: Color = this.onTertiaryFixedVariant,
  ): ColorScheme = ColorScheme(
    primary, onPrimary, primaryContainer, onPrimaryContainer, inversePrimary, secondary, onSecondary, secondaryContainer,
    onSecondaryContainer, tertiary, onTertiary, tertiaryContainer, onTertiaryContainer, background, onBackground, surface, onSurface,
    surfaceVariant, onSurfaceVariant, surfaceTint, inverseSurface, inverseOnSurface, error, onError, errorContainer, onErrorContainer,
    outline, outlineVariant, scrim, surfaceBright, surfaceDim, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
    surfaceContainerLow, surfaceContainerLowest, primaryFixed, primaryFixedDim, onPrimaryFixed, onPrimaryFixedVariant, secondaryFixed,
    secondaryFixedDim, onSecondaryFixed, onSecondaryFixedVariant, tertiaryFixed, tertiaryFixedDim, onTertiaryFixed, onTertiaryFixedVariant,
  )

  // Compose compares schemes by identity. By value, a scheme built again in a recomposition (`MaterialTheme(colorScheme =
  // lightColorScheme(…))`) is not sent again.
  override fun equals(other: Any?): Boolean = other === this || (other is ColorScheme && other.roles == roles)
  override fun hashCode(): Int = roles.hashCode()
  override fun toString(): String = ColorRefs.roles.indices.joinToString("", "ColorScheme(", ")") { "${ColorRefs.roles[it]}=${roles[it]}" }

  internal companion object {
    /** The host's own scheme: every role a reference. */
    val Host: ColorScheme = ColorScheme(ColorRefs.roles.indices.map { Color.reference(it + ColorRefs.FIRST_ROLE) })
  }
}

@KeliverGeneratedApi
public object ColorSchemeCodec : JsonCodec<ColorScheme>("dev.keliver.compose.ColorScheme") {
  /** The host's own scheme. */
  override fun harmless(): ColorScheme = ColorScheme.Host

  override fun toJson(value: ColorScheme): JsonElement = buildJsonObject {
    value.roles.forEachIndexed { i, color -> if (color != ColorScheme.Host.roles[i]) put(ColorRefs.roles[i], ColorCodec.toJson(color)) }
  }

  // Role by role: one a newer guest names, or a colour this side cannot read, leaves the host's own and is reported; the rest stand.
  override fun fromJson(json: JsonElement): ColorScheme {
    val roles = ColorScheme.Host.roles.toMutableList()
    for ((name, value) in json.jsonObject) {
      val i = ColorRefs.roles.indexOf(name)
      if (i < 0) unknownForm("the colour role '${name.take(32)}'", Unit) else roles[i] = decodeOrElse("Color ($name)", value, ColorCodec::fromJson) { roles[i] }
    }
    return ColorScheme(roles)
  }
}

private val Light = ColorScheme(ColorRefs.roles.map { Color(ThemeSnapshot.Baseline.colors.getValue("colorScheme.$it")) })

/** Material 3's baseline dark scheme, in the constructor's order (`ThemeScopeTest` compares it with Compose's). */
private val Dark = ColorScheme(
  listOf(
    0xD0BCFF, 0x381E72, 0x4F378B, 0xEADDFF, 0x6750A4, // primary … inversePrimary
    0xCCC2DC, 0x332D41, 0x4A4458, 0xE8DEF8, // secondary
    0xEFB8C8, 0x492532, 0x633B48, 0xFFD8E4, // tertiary
    0x141218, 0xE6E0E9, 0x141218, 0xE6E0E9, 0x49454F, 0xCAC4D0, 0xD0BCFF, // background … surfaceTint
    0xE6E0E9, 0x322F35, // inverseSurface
    0xF2B8B5, 0x601410, 0x8C1D18, 0xF9DEDC, // error
    0x938F99, 0x49454F, 0x000000, // outline, outlineVariant, scrim
    0x3B383E, 0x141218, 0x211F26, 0x2B2930, 0x36343B, 0x1D1B20, 0x0F0D13, // surfaceBright, surfaceDim, the containers
    0xEADDFF, 0xD0BCFF, 0x21005D, 0x4F378B, // primaryFixed
    0xE8DEF8, 0xCCC2DC, 0x1D192B, 0x4A4458, // secondaryFixed
    0xFFD8E4, 0xEFB8C8, 0x31111D, 0x633B48, // tertiaryFixed
  ).map { Color(it or (0xFF shl 24)) },
)

/** As `androidx.compose.material3.lightColorScheme`: Material 3's baseline light scheme with the given roles. */
public fun lightColorScheme(
  primary: Color = Light.primary,
  onPrimary: Color = Light.onPrimary,
  primaryContainer: Color = Light.primaryContainer,
  onPrimaryContainer: Color = Light.onPrimaryContainer,
  inversePrimary: Color = Light.inversePrimary,
  secondary: Color = Light.secondary,
  onSecondary: Color = Light.onSecondary,
  secondaryContainer: Color = Light.secondaryContainer,
  onSecondaryContainer: Color = Light.onSecondaryContainer,
  tertiary: Color = Light.tertiary,
  onTertiary: Color = Light.onTertiary,
  tertiaryContainer: Color = Light.tertiaryContainer,
  onTertiaryContainer: Color = Light.onTertiaryContainer,
  background: Color = Light.background,
  onBackground: Color = Light.onBackground,
  surface: Color = Light.surface,
  onSurface: Color = Light.onSurface,
  surfaceVariant: Color = Light.surfaceVariant,
  onSurfaceVariant: Color = Light.onSurfaceVariant,
  surfaceTint: Color = primary,
  inverseSurface: Color = Light.inverseSurface,
  inverseOnSurface: Color = Light.inverseOnSurface,
  error: Color = Light.error,
  onError: Color = Light.onError,
  errorContainer: Color = Light.errorContainer,
  onErrorContainer: Color = Light.onErrorContainer,
  outline: Color = Light.outline,
  outlineVariant: Color = Light.outlineVariant,
  scrim: Color = Light.scrim,
  surfaceBright: Color = Light.surfaceBright,
  surfaceContainer: Color = Light.surfaceContainer,
  surfaceContainerHigh: Color = Light.surfaceContainerHigh,
  surfaceContainerHighest: Color = Light.surfaceContainerHighest,
  surfaceContainerLow: Color = Light.surfaceContainerLow,
  surfaceContainerLowest: Color = Light.surfaceContainerLowest,
  surfaceDim: Color = Light.surfaceDim,
  primaryFixed: Color = Light.primaryFixed,
  primaryFixedDim: Color = Light.primaryFixedDim,
  onPrimaryFixed: Color = Light.onPrimaryFixed,
  onPrimaryFixedVariant: Color = Light.onPrimaryFixedVariant,
  secondaryFixed: Color = Light.secondaryFixed,
  secondaryFixedDim: Color = Light.secondaryFixedDim,
  onSecondaryFixed: Color = Light.onSecondaryFixed,
  onSecondaryFixedVariant: Color = Light.onSecondaryFixedVariant,
  tertiaryFixed: Color = Light.tertiaryFixed,
  tertiaryFixedDim: Color = Light.tertiaryFixedDim,
  onTertiaryFixed: Color = Light.onTertiaryFixed,
  onTertiaryFixedVariant: Color = Light.onTertiaryFixedVariant,
): ColorScheme = ColorScheme(
  primary, onPrimary, primaryContainer, onPrimaryContainer, inversePrimary, secondary, onSecondary, secondaryContainer,
  onSecondaryContainer, tertiary, onTertiary, tertiaryContainer, onTertiaryContainer, background, onBackground, surface, onSurface,
  surfaceVariant, onSurfaceVariant, surfaceTint, inverseSurface, inverseOnSurface, error, onError, errorContainer, onErrorContainer,
  outline, outlineVariant, scrim, surfaceBright, surfaceDim, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
  surfaceContainerLow, surfaceContainerLowest, primaryFixed, primaryFixedDim, onPrimaryFixed, onPrimaryFixedVariant, secondaryFixed,
  secondaryFixedDim, onSecondaryFixed, onSecondaryFixedVariant, tertiaryFixed, tertiaryFixedDim, onTertiaryFixed, onTertiaryFixedVariant,
)

/** As `androidx.compose.material3.darkColorScheme`: Material 3's baseline dark scheme with the given roles. */
public fun darkColorScheme(
  primary: Color = Dark.primary,
  onPrimary: Color = Dark.onPrimary,
  primaryContainer: Color = Dark.primaryContainer,
  onPrimaryContainer: Color = Dark.onPrimaryContainer,
  inversePrimary: Color = Dark.inversePrimary,
  secondary: Color = Dark.secondary,
  onSecondary: Color = Dark.onSecondary,
  secondaryContainer: Color = Dark.secondaryContainer,
  onSecondaryContainer: Color = Dark.onSecondaryContainer,
  tertiary: Color = Dark.tertiary,
  onTertiary: Color = Dark.onTertiary,
  tertiaryContainer: Color = Dark.tertiaryContainer,
  onTertiaryContainer: Color = Dark.onTertiaryContainer,
  background: Color = Dark.background,
  onBackground: Color = Dark.onBackground,
  surface: Color = Dark.surface,
  onSurface: Color = Dark.onSurface,
  surfaceVariant: Color = Dark.surfaceVariant,
  onSurfaceVariant: Color = Dark.onSurfaceVariant,
  surfaceTint: Color = primary,
  inverseSurface: Color = Dark.inverseSurface,
  inverseOnSurface: Color = Dark.inverseOnSurface,
  error: Color = Dark.error,
  onError: Color = Dark.onError,
  errorContainer: Color = Dark.errorContainer,
  onErrorContainer: Color = Dark.onErrorContainer,
  outline: Color = Dark.outline,
  outlineVariant: Color = Dark.outlineVariant,
  scrim: Color = Dark.scrim,
  surfaceBright: Color = Dark.surfaceBright,
  surfaceContainer: Color = Dark.surfaceContainer,
  surfaceContainerHigh: Color = Dark.surfaceContainerHigh,
  surfaceContainerHighest: Color = Dark.surfaceContainerHighest,
  surfaceContainerLow: Color = Dark.surfaceContainerLow,
  surfaceContainerLowest: Color = Dark.surfaceContainerLowest,
  surfaceDim: Color = Dark.surfaceDim,
  primaryFixed: Color = Dark.primaryFixed,
  primaryFixedDim: Color = Dark.primaryFixedDim,
  onPrimaryFixed: Color = Dark.onPrimaryFixed,
  onPrimaryFixedVariant: Color = Dark.onPrimaryFixedVariant,
  secondaryFixed: Color = Dark.secondaryFixed,
  secondaryFixedDim: Color = Dark.secondaryFixedDim,
  onSecondaryFixed: Color = Dark.onSecondaryFixed,
  onSecondaryFixedVariant: Color = Dark.onSecondaryFixedVariant,
  tertiaryFixed: Color = Dark.tertiaryFixed,
  tertiaryFixedDim: Color = Dark.tertiaryFixedDim,
  onTertiaryFixed: Color = Dark.onTertiaryFixed,
  onTertiaryFixedVariant: Color = Dark.onTertiaryFixedVariant,
): ColorScheme = ColorScheme(
  primary, onPrimary, primaryContainer, onPrimaryContainer, inversePrimary, secondary, onSecondary, secondaryContainer,
  onSecondaryContainer, tertiary, onTertiary, tertiaryContainer, onTertiaryContainer, background, onBackground, surface, onSurface,
  surfaceVariant, onSurfaceVariant, surfaceTint, inverseSurface, inverseOnSurface, error, onError, errorContainer, onErrorContainer,
  outline, outlineVariant, scrim, surfaceBright, surfaceDim, surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
  surfaceContainerLow, surfaceContainerLowest, primaryFixed, primaryFixedDim, onPrimaryFixed, onPrimaryFixedVariant, secondaryFixed,
  secondaryFixedDim, onSecondaryFixed, onSecondaryFixedVariant, tertiaryFixed, tertiaryFixedDim, onTertiaryFixed, onTertiaryFixedVariant,
)

/** A role's index and the index of the role drawn on it, in the order Compose's `contentColorFor` asks. */
private val contentRoles: List<Pair<Int, Int>> = listOf(
  "primary" to "onPrimary",
  "secondary" to "onSecondary",
  "tertiary" to "onTertiary",
  "background" to "onBackground",
  "error" to "onError",
  "primaryContainer" to "onPrimaryContainer",
  "secondaryContainer" to "onSecondaryContainer",
  "tertiaryContainer" to "onTertiaryContainer",
  "errorContainer" to "onErrorContainer",
  "inverseSurface" to "inverseOnSurface",
  "surface" to "onSurface",
  "surfaceVariant" to "onSurfaceVariant",
  "surfaceBright" to "onSurface",
  "surfaceContainer" to "onSurface",
  "surfaceContainerHigh" to "onSurface",
  "surfaceContainerHighest" to "onSurface",
  "surfaceContainerLow" to "onSurface",
  "surfaceContainerLowest" to "onSurface",
  "surfaceDim" to "onSurface",
  "primaryFixed" to "onPrimaryFixed",
  "primaryFixedDim" to "onPrimaryFixed",
  "secondaryFixed" to "onSecondaryFixed",
  "secondaryFixedDim" to "onSecondaryFixed",
  "tertiaryFixed" to "onTertiaryFixed",
  "tertiaryFixedDim" to "onTertiaryFixed",
).map { (role, on) -> ColorRefs.roles.indexOf(role) to ColorRefs.roles.indexOf(on) }

/**
 * As `androidx.compose.material3.ColorScheme.contentColorFor`: the scheme's "on" colour for one of its colours, else
 * [Color.Unspecified] (not `LocalContentColor.current`, which only the top-level [contentColorFor] falls back to).
 *
 * Colours are compared by value, as Compose compares them: a reference to the host's theme has the value the host's theme snapshot
 * holds (design §44), so a literal that equals a theme colour is matched, and of two roles with one value the first of Compose's order
 * decides. A host that sends no snapshot leaves its colours unknown: there a reference matches the same reference only.
 */
@Stable
public fun ColorScheme.contentColorFor(backgroundColor: Color): Color {
  // The baseline is what a read answers from when the host sent no theme: it says nothing about the host's colours.
  val background = if (ThemeSnapshotState.current !== ThemeSnapshot.Baseline) backgroundColor.valueOrNull() else null
  val on = contentRoles.firstOrNull { (role, _) -> roles[role] == backgroundColor || (background != null && roles[role].valueOrNull() == background) }
  return if (on == null) Color.Unspecified else roles[on.second]
}

/** The colour itself, a theme reference's from the host's snapshot; null for `Unspecified` and for a translucent reference (no theme colour is one). */
private fun Color.valueOrNull(): Int? = when {
  !isReference -> if (isSpecified) argb else null
  alpha == 1f -> themeArgbOrNull()
  else -> null
}
