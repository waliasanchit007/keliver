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
package dev.keliver.ui

import dev.drewhamilton.poko.Poko
import kotlinx.serialization.Serializable

/**
 * The host's theme as numbers a guest can read (docs/COMPOSE_GENERATOR_DESIGN.md §44), sent in
 * [UiConfiguration.theme] when the host declares `keliver.themeSnapshot@1`. Keys are the reference
 * names the guest's theme values use (`colorScheme.primary`, `typography.titleMedium`, `shapes.medium`).
 * Rendering never goes through it: the host resolves a reference itself, where the widget renders.
 */
@Serializable
@Poko
public class ThemeSnapshot(
  /** `colorScheme.<name>` (and `LocalContentColor`) → sRGB ARGB, `0xAARRGGBB` as an [Int] (a `Long` is emulated in QuickJS). */
  public val colors: Map<String, Int> = emptyMap(),
  /** `typography.<name>` → the style's numbers. */
  public val textStyles: Map<String, TextStyleSnapshot> = emptyMap(),
  /** `shapes.<name>` → the corner sizes of a rounded shape; a shape of another kind has no entry. */
  public val shapes: Map<String, ShapeSnapshot> = emptyMap(),
) {
  public companion object {
    /**
     * What a read answers from when the host sent no snapshot (`theme == null`): Material 3's baseline
     * light scheme. Typography and shapes are empty.
     */
    public val Baseline: ThemeSnapshot = ThemeSnapshot(colors = baselineColors().mapValues { it.value.toInt() })

    private fun baselineColors(): Map<String, Long> =
      mapOf(
        "colorScheme.primary" to 0xFF6750A4,
        "colorScheme.onPrimary" to 0xFFFFFFFF,
        "colorScheme.primaryContainer" to 0xFFEADDFF,
        "colorScheme.onPrimaryContainer" to 0xFF21005D,
        "colorScheme.inversePrimary" to 0xFFD0BCFF,
        "colorScheme.secondary" to 0xFF625B71,
        "colorScheme.onSecondary" to 0xFFFFFFFF,
        "colorScheme.secondaryContainer" to 0xFFE8DEF8,
        "colorScheme.onSecondaryContainer" to 0xFF1D192B,
        "colorScheme.tertiary" to 0xFF7D5260,
        "colorScheme.onTertiary" to 0xFFFFFFFF,
        "colorScheme.tertiaryContainer" to 0xFFFFD8E4,
        "colorScheme.onTertiaryContainer" to 0xFF31111D,
        "colorScheme.background" to 0xFFFEF7FF,
        "colorScheme.onBackground" to 0xFF1D1B20,
        "colorScheme.surface" to 0xFFFEF7FF,
        "colorScheme.onSurface" to 0xFF1D1B20,
        "colorScheme.surfaceVariant" to 0xFFE7E0EC,
        "colorScheme.onSurfaceVariant" to 0xFF49454F,
        "colorScheme.surfaceTint" to 0xFF6750A4,
        "colorScheme.inverseSurface" to 0xFF322F35,
        "colorScheme.inverseOnSurface" to 0xFFF5EFF7,
        "colorScheme.error" to 0xFFB3261E,
        "colorScheme.onError" to 0xFFFFFFFF,
        "colorScheme.errorContainer" to 0xFFF9DEDC,
        "colorScheme.onErrorContainer" to 0xFF410E0B,
        "colorScheme.outline" to 0xFF79747E,
        "colorScheme.outlineVariant" to 0xFFCAC4D0,
        "colorScheme.scrim" to 0xFF000000,
        "colorScheme.surfaceBright" to 0xFFFEF7FF,
        "colorScheme.surfaceContainer" to 0xFFF3EDF7,
        "colorScheme.surfaceContainerHigh" to 0xFFECE6F0,
        "colorScheme.surfaceContainerHighest" to 0xFFE6E0E9,
        "colorScheme.surfaceContainerLow" to 0xFFF7F2FA,
        "colorScheme.surfaceContainerLowest" to 0xFFFFFFFF,
        "colorScheme.surfaceDim" to 0xFFDED8E1,
        // The fixed roles, the same in a light and a dark scheme. A host sends one only when its theme's differs.
        "colorScheme.primaryFixed" to 0xFFEADDFF,
        "colorScheme.primaryFixedDim" to 0xFFD0BCFF,
        "colorScheme.onPrimaryFixed" to 0xFF21005D,
        "colorScheme.onPrimaryFixedVariant" to 0xFF4F378B,
        "colorScheme.secondaryFixed" to 0xFFE8DEF8,
        "colorScheme.secondaryFixedDim" to 0xFFCCC2DC,
        "colorScheme.onSecondaryFixed" to 0xFF1D192B,
        "colorScheme.onSecondaryFixedVariant" to 0xFF4A4458,
        "colorScheme.tertiaryFixed" to 0xFFFFD8E4,
        "colorScheme.tertiaryFixedDim" to 0xFFEFB8C8,
        "colorScheme.onTertiaryFixed" to 0xFF31111D,
        "colorScheme.onTertiaryFixedVariant" to 0xFF633B48,
        "LocalContentColor" to 0xFF1D1B20,
      )
  }
}

/** A text style's numbers; null is unspecified. Sizes in sp. */
@Serializable
@Poko
public class TextStyleSnapshot(
  public val fontSize: Float? = null,
  public val lineHeight: Float? = null,
  public val letterSpacing: Float? = null,
  public val fontWeight: Int? = null,
)

/** A rounded shape's corner sizes in dp. */
@Serializable
@Poko
public class ShapeSnapshot(
  public val topStart: Float,
  public val topEnd: Float,
  public val bottomEnd: Float,
  public val bottomStart: Float,
)
