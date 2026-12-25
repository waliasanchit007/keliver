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

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.TextUnitType
import dev.keliver.ui.ShapeSnapshot
import dev.keliver.ui.TextStyleSnapshot
import dev.keliver.ui.ThemeSnapshot

/*
 * The host half of the theme snapshot (docs/COMPOSE_GENERATOR_DESIGN.md §44): the app's MaterialTheme as numbers, for a
 * guest that reads a theme value. A host that declares keliver.themeSnapshot@1 provides it as
 * dev.keliver.treehouse.composeui.LocalThemeSnapshot, under its MaterialTheme, where the content is shown.
 */

/**
 * The current `MaterialTheme` as a [ThemeSnapshot]: equal for an equal theme (the host's wire dedupes on it: a guest is
 * sent the theme only when it changed, see keliver-treehouse-host), and built once per theme, not on every recomposition.
 */
@Composable
public fun themeSnapshot(): ThemeSnapshot {
  val s = MaterialTheme.colorScheme
  val t = MaterialTheme.typography
  val shapes = MaterialTheme.shapes
  val contentColor = LocalContentColor.current
  val density = LocalDensity.current
  return remember(s, t, shapes, contentColor, density) { buildThemeSnapshot(s, t, shapes, contentColor, density) }
}

private fun buildThemeSnapshot(
  s: ColorScheme,
  t: Typography,
  shapes: Shapes,
  contentColor: Color,
  density: Density,
): ThemeSnapshot {
  val colors = linkedMapOf<String, Int>()
  fun color(name: String, c: Color) {
    colors[name] = c.toArgb()
  }
  color("colorScheme.primary", s.primary)
  color("colorScheme.onPrimary", s.onPrimary)
  color("colorScheme.primaryContainer", s.primaryContainer)
  color("colorScheme.onPrimaryContainer", s.onPrimaryContainer)
  color("colorScheme.inversePrimary", s.inversePrimary)
  color("colorScheme.secondary", s.secondary)
  color("colorScheme.onSecondary", s.onSecondary)
  color("colorScheme.secondaryContainer", s.secondaryContainer)
  color("colorScheme.onSecondaryContainer", s.onSecondaryContainer)
  color("colorScheme.tertiary", s.tertiary)
  color("colorScheme.onTertiary", s.onTertiary)
  color("colorScheme.tertiaryContainer", s.tertiaryContainer)
  color("colorScheme.onTertiaryContainer", s.onTertiaryContainer)
  color("colorScheme.background", s.background)
  color("colorScheme.onBackground", s.onBackground)
  color("colorScheme.surface", s.surface)
  color("colorScheme.onSurface", s.onSurface)
  color("colorScheme.surfaceVariant", s.surfaceVariant)
  color("colorScheme.onSurfaceVariant", s.onSurfaceVariant)
  color("colorScheme.surfaceTint", s.surfaceTint)
  color("colorScheme.inverseSurface", s.inverseSurface)
  color("colorScheme.inverseOnSurface", s.inverseOnSurface)
  color("colorScheme.error", s.error)
  color("colorScheme.onError", s.onError)
  color("colorScheme.errorContainer", s.errorContainer)
  color("colorScheme.onErrorContainer", s.onErrorContainer)
  color("colorScheme.outline", s.outline)
  color("colorScheme.outlineVariant", s.outlineVariant)
  color("colorScheme.scrim", s.scrim)
  color("colorScheme.surfaceBright", s.surfaceBright)
  color("colorScheme.surfaceContainer", s.surfaceContainer)
  color("colorScheme.surfaceContainerHigh", s.surfaceContainerHigh)
  color("colorScheme.surfaceContainerHighest", s.surfaceContainerHighest)
  color("colorScheme.surfaceContainerLow", s.surfaceContainerLow)
  color("colorScheme.surfaceContainerLowest", s.surfaceContainerLowest)
  color("colorScheme.surfaceDim", s.surfaceDim)
  // A guest reads the baseline for a name it is not sent, so the twelve fixed roles, which few themes set, cost nothing until one differs.
  fun fixed(name: String, c: Color) {
    if (ThemeSnapshot.Baseline.colors["colorScheme.$name"] != c.toArgb()) color("colorScheme.$name", c)
  }
  fixed("primaryFixed", s.primaryFixed)
  fixed("primaryFixedDim", s.primaryFixedDim)
  fixed("onPrimaryFixed", s.onPrimaryFixed)
  fixed("onPrimaryFixedVariant", s.onPrimaryFixedVariant)
  fixed("secondaryFixed", s.secondaryFixed)
  fixed("secondaryFixedDim", s.secondaryFixedDim)
  fixed("onSecondaryFixed", s.onSecondaryFixed)
  fixed("onSecondaryFixedVariant", s.onSecondaryFixedVariant)
  fixed("tertiaryFixed", s.tertiaryFixed)
  fixed("tertiaryFixedDim", s.tertiaryFixedDim)
  fixed("onTertiaryFixed", s.onTertiaryFixed)
  fixed("onTertiaryFixedVariant", s.onTertiaryFixedVariant)
  if (contentColor != Color.Unspecified) color("LocalContentColor", contentColor)
  return ThemeSnapshot(
    colors = colors,
    textStyles = mapOf(
      "typography.displayLarge" to t.displayLarge.snapshot(),
      "typography.displayMedium" to t.displayMedium.snapshot(),
      "typography.displaySmall" to t.displaySmall.snapshot(),
      "typography.headlineLarge" to t.headlineLarge.snapshot(),
      "typography.headlineMedium" to t.headlineMedium.snapshot(),
      "typography.headlineSmall" to t.headlineSmall.snapshot(),
      "typography.titleLarge" to t.titleLarge.snapshot(),
      "typography.titleMedium" to t.titleMedium.snapshot(),
      "typography.titleSmall" to t.titleSmall.snapshot(),
      "typography.bodyLarge" to t.bodyLarge.snapshot(),
      "typography.bodyMedium" to t.bodyMedium.snapshot(),
      "typography.bodySmall" to t.bodySmall.snapshot(),
      "typography.labelLarge" to t.labelLarge.snapshot(),
      "typography.labelMedium" to t.labelMedium.snapshot(),
      "typography.labelSmall" to t.labelSmall.snapshot(),
    ),
    shapes = buildMap {
      shapes.extraSmall.snapshot(density)?.let { put("shapes.extraSmall", it) }
      shapes.small.snapshot(density)?.let { put("shapes.small", it) }
      shapes.medium.snapshot(density)?.let { put("shapes.medium", it) }
      shapes.large.snapshot(density)?.let { put("shapes.large", it) }
      shapes.extraLarge.snapshot(density)?.let { put("shapes.extraLarge", it) }
    },
  )
}

private fun TextStyle.snapshot() = TextStyleSnapshot(
  fontSize = fontSize.takeIf { it.type == TextUnitType.Sp }?.value,
  lineHeight = lineHeight.takeIf { it.type == TextUnitType.Sp }?.value,
  letterSpacing = letterSpacing.takeIf { it.type == TextUnitType.Sp }?.value,
  fontWeight = fontWeight?.weight,
)

/** The corners in dp, or null for a shape with a percentage corner (its size depends on the widget) or of another kind. */
private fun androidx.compose.ui.graphics.Shape.snapshot(density: Density): ShapeSnapshot? {
  if (this !is CornerBasedShape) return null
  val small = Size(1f, 1f)
  val large = Size(2f, 2f)
  fun dp(c: androidx.compose.foundation.shape.CornerSize): Float? {
    val px = c.toPx(small, density)
    return if (c.toPx(large, density) != px) null else px / density.density
  }
  return ShapeSnapshot(
    topStart = dp(topStart) ?: return null,
    topEnd = dp(topEnd) ?: return null,
    bottomEnd = dp(bottomEnd) ?: return null,
    bottomStart = dp(bottomStart) ?: return null,
  )
}
