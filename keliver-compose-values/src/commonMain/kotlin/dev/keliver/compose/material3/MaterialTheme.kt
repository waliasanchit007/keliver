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
package dev.keliver.compose.material3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverErrorStub
import dev.keliver.compose.ThemeSnapshotState
import dev.keliver.compose.foundation.shape.CornerBasedShape
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ShapeReference
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.ui.ThemeSnapshot

/**
 * The guest's `MaterialTheme`: every value is a reference the host resolves under its own theme
 * (docs/COMPOSE_GENERATOR_DESIGN.md §7). Providing a theme from the guest is Gate B.
 */
public object MaterialTheme {
  public val colorScheme: ColorScheme
    @Composable @ReadOnlyComposable
    get() = ColorScheme

  public val typography: Typography
    @Composable @ReadOnlyComposable
    get() = Typography

  public val shapes: Shapes
    @Composable @ReadOnlyComposable
    get() = Shapes
}

private fun c(name: String) = Color.reference("colorScheme.$name")

@Immutable
public object ColorScheme {
  public val primary: Color get() = c("primary")
  public val onPrimary: Color get() = c("onPrimary")
  public val primaryContainer: Color get() = c("primaryContainer")
  public val onPrimaryContainer: Color get() = c("onPrimaryContainer")
  public val inversePrimary: Color get() = c("inversePrimary")
  public val secondary: Color get() = c("secondary")
  public val onSecondary: Color get() = c("onSecondary")
  public val secondaryContainer: Color get() = c("secondaryContainer")
  public val onSecondaryContainer: Color get() = c("onSecondaryContainer")
  public val tertiary: Color get() = c("tertiary")
  public val onTertiary: Color get() = c("onTertiary")
  public val tertiaryContainer: Color get() = c("tertiaryContainer")
  public val onTertiaryContainer: Color get() = c("onTertiaryContainer")
  public val background: Color get() = c("background")
  public val onBackground: Color get() = c("onBackground")
  public val surface: Color get() = c("surface")
  public val onSurface: Color get() = c("onSurface")
  public val surfaceVariant: Color get() = c("surfaceVariant")
  public val onSurfaceVariant: Color get() = c("onSurfaceVariant")
  public val surfaceTint: Color get() = c("surfaceTint")
  public val inverseSurface: Color get() = c("inverseSurface")
  public val inverseOnSurface: Color get() = c("inverseOnSurface")
  public val error: Color get() = c("error")
  public val onError: Color get() = c("onError")
  public val errorContainer: Color get() = c("errorContainer")
  public val onErrorContainer: Color get() = c("onErrorContainer")
  public val outline: Color get() = c("outline")
  public val outlineVariant: Color get() = c("outlineVariant")
  public val scrim: Color get() = c("scrim")
  public val surfaceBright: Color get() = c("surfaceBright")
  public val surfaceContainer: Color get() = c("surfaceContainer")
  public val surfaceContainerHigh: Color get() = c("surfaceContainerHigh")
  public val surfaceContainerHighest: Color get() = c("surfaceContainerHighest")
  public val surfaceContainerLow: Color get() = c("surfaceContainerLow")
  public val surfaceContainerLowest: Color get() = c("surfaceContainerLowest")
  public val surfaceDim: Color get() = c("surfaceDim")
}

private fun t(name: String) = TextStyle.reference("typography.$name")

@Immutable
public object Typography {
  public val displayLarge: TextStyle get() = t("displayLarge")
  public val displayMedium: TextStyle get() = t("displayMedium")
  public val displaySmall: TextStyle get() = t("displaySmall")
  public val headlineLarge: TextStyle get() = t("headlineLarge")
  public val headlineMedium: TextStyle get() = t("headlineMedium")
  public val headlineSmall: TextStyle get() = t("headlineSmall")
  public val titleLarge: TextStyle get() = t("titleLarge")
  public val titleMedium: TextStyle get() = t("titleMedium")
  public val titleSmall: TextStyle get() = t("titleSmall")
  public val bodyLarge: TextStyle get() = t("bodyLarge")
  public val bodyMedium: TextStyle get() = t("bodyMedium")
  public val bodySmall: TextStyle get() = t("bodySmall")
  public val labelLarge: TextStyle get() = t("labelLarge")
  public val labelMedium: TextStyle get() = t("labelMedium")
  public val labelSmall: TextStyle get() = t("labelSmall")
}

@Immutable
public object Shapes {
  public val extraSmall: CornerBasedShape get() = ShapeReference.of("shapes.extraSmall")
  public val small: CornerBasedShape get() = ShapeReference.of("shapes.small")
  public val medium: CornerBasedShape get() = ShapeReference.of("shapes.medium")
  public val large: CornerBasedShape get() = ShapeReference.of("shapes.large")
  public val extraLarge: CornerBasedShape get() = ShapeReference.of("shapes.extraLarge")
}

/** `LocalTextStyle.current` is a reference to the host's text style where the widget renders. */
public object LocalTextStyle {
  public val current: TextStyle
    @Composable @ReadOnlyComposable
    get() = TextStyle.reference("LocalTextStyle")

  @Deprecated(PROVIDE_TEXT_STYLE, level = DeprecationLevel.ERROR)
  @KeliverErrorStub
  public infix fun provides(value: Any?): Nothing = throw UnsupportedOperationException()
}

private const val PROVIDE_TEXT_STYLE: String =
  "Keliver: a guest cannot provide a text style yet: the host's widgets read it where they draw (a Button sets its own inside it), so one " +
    "kept in the guest would draw differently. Pass the style to each text: `Text(…, style = style)`."

private const val PROVIDE_CONTENT_COLOR: String =
  "Keliver: a guest cannot provide a content colour yet: the host's widgets read it where they draw. Use a widget that sets it " +
    "(`Surface(contentColor = …)`), or pass the colour (`Text(color = …)`, `Icon(tint = …)`)."

/**
 * As `androidx.compose.material3.contentColorFor`: the theme's "on" colour for a theme colour
 * (`primary` → `onPrimary`), else `LocalContentColor.current`. Both are references the host
 * resolves. As in Compose the colours are compared by value, with the theme snapshot the host sends (design §44): a literal
 * colour that equals a theme colour is matched, and of two theme colours with one value the first of Compose's order decides.
 * A host that sends no snapshot matches theme colours by their name only; as a parameter's default (`Surface`'s `contentColor`)
 * this never matters, since the host evaluates the default itself (design §5).
 */
@Composable
@ReadOnlyComposable
public fun contentColorFor(backgroundColor: Color): Color = onColorName(backgroundColor)?.let { Color.reference(it) } ?: LocalContentColor.current

/**
 * As `androidx.compose.material3.ColorScheme.contentColorFor`: the theme's "on" colour for a theme colour, else
 * [Color.Unspecified] (not `LocalContentColor.current`, which only the top-level [contentColorFor] falls back to).
 * `NavigationBar`'s `contentColor` defaults to it (MS4-18); the host evaluates that default itself (design §5).
 */
public fun ColorScheme.contentColorFor(backgroundColor: Color): Color = onColorName(backgroundColor)?.let { Color.reference(it) } ?: Color.Unspecified

/** The name of the "on" colour of [background], or null when it is no theme colour. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class, KeliverGeneratedApi::class)
private fun onColorName(background: Color): String? {
  if (background == Color.Unspecified) return null
  val snapshot = ThemeSnapshotState.current
  // The baseline is what a read answers from when the host sent no theme: it says nothing about the host's colours.
  if (snapshot !== ThemeSnapshot.Baseline) {
    val argb = if (background.isReference) snapshot.colors[background.referenceName].takeIf { background.alpha == 1f } else background.argb
    if (argb != null) onColorsOf(snapshot)[argb]?.let { return it }
  }
  return if (background.alpha == 1f) contentColorNames[background.referenceName] else null
}

/** The theme's colours by value, each with its "on" colour's name; made once per snapshot (the guest is on one thread). */
private fun onColorsOf(snapshot: ThemeSnapshot): Map<Int, String> {
  if (snapshot !== onColorsSnapshot) {
    onColors = buildMap {
      for ((name, on) in contentColorNames) {
        val argb = snapshot.colors[name] ?: continue
        // Compose's `when` takes the first colour that equals the background.
        if (argb !in this) put(argb, on)
      }
    }
    onColorsSnapshot = snapshot
  }
  return onColors
}

private var onColorsSnapshot: ThemeSnapshot? = null
private var onColors: Map<Int, String> = emptyMap()

/** In the order of Compose's `ColorScheme.contentColorFor`, which decides between two theme colours with one value. */
private val contentColorNames: Map<String?, String> = buildMap {
  for (n in listOf("primary", "secondary", "tertiary", "background", "error")) {
    put("colorScheme.$n", "colorScheme.on${n.replaceFirstChar { it.uppercase() }}")
  }
  for (n in listOf("primary", "secondary", "tertiary", "error")) {
    put("colorScheme.${n}Container", "colorScheme.on${n.replaceFirstChar { it.uppercase() }}Container")
  }
  put("colorScheme.inverseSurface", "colorScheme.inverseOnSurface")
  put("colorScheme.surface", "colorScheme.onSurface")
  put("colorScheme.surfaceVariant", "colorScheme.onSurfaceVariant")
  for (n in listOf("surfaceBright", "surfaceDim", "surfaceContainer", "surfaceContainerHigh", "surfaceContainerHighest", "surfaceContainerLow", "surfaceContainerLowest")) {
    put("colorScheme.$n", "colorScheme.onSurface")
  }
}

/** `LocalContentColor.current` is a reference to the host's content colour where the widget renders. */
public object LocalContentColor {
  public val current: Color
    @Composable @ReadOnlyComposable
    get() = Color.reference("LocalContentColor")

  @Deprecated(PROVIDE_CONTENT_COLOR, level = DeprecationLevel.ERROR)
  @KeliverErrorStub
  public infix fun provides(value: Any?): Nothing = throw UnsupportedOperationException()
}
