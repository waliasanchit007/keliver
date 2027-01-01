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
@file:OptIn(KeliverGeneratedApi::class, RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.core.widget.ExtraThemeScope
import dev.keliver.compose.foundation.shape.CornerBasedShape as K_CornerBasedShape
import dev.keliver.compose.material3.ColorScheme as K_ColorScheme
import dev.keliver.compose.material3.Shapes as K_Shapes
import dev.keliver.compose.material3.Typography as K_Typography
import dev.keliver.compose.ui.graphics.Color as K_Color
import dev.keliver.compose.ui.graphics.ShapeReference as K_ShapeReference
import dev.keliver.compose.ui.text.TextStyle as K_TextStyle
import dev.keliver.compose.ui.unit.Dp as K_Dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.widget.compose.ProvideRootObjects
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull

/*
 * The host half of a guest's theme scope (docs/COMPOSE_GENERATOR_DESIGN.md §51): what the guest put around a part of its screen,
 * provided with Compose's own MaterialTheme and locals, so every real function below reads it as it would natively.
 */

/** A theme's three: the host's own, kept at the outermost guest scope ([LocalHostTheme]), or a guest's `MaterialTheme(…)` ([HostPlace.theme]). */
@Immutable
internal class HostTheme(
  val colorScheme: ColorScheme,
  val typography: Typography,
  val shapes: Shapes,
) {
  companion object {
    /** The theme around this call. */
    @Composable
    fun current(): HostTheme {
      val s = MaterialTheme.colorScheme
      val t = MaterialTheme.typography
      val sh = MaterialTheme.shapes
      return remember(s, t, sh) { HostTheme(s, t, sh) }
    }
  }
}

/** The host's own theme below a guest's scope: what a `colorScheme`, `typography` or `shapes` reference means there. */
internal val LocalHostTheme = staticCompositionLocalOf<HostTheme?> { null }

// Outside every guest scope the theme around the widget is the host's own.
@Composable
@ReadOnlyComposable
internal fun hostColorScheme(): ColorScheme = LocalHostTheme.current?.colorScheme ?: MaterialTheme.colorScheme

@Composable
@ReadOnlyComposable
internal fun hostTypography(): Typography = LocalHostTheme.current?.typography ?: MaterialTheme.typography

@Composable
@ReadOnlyComposable
internal fun hostShapes(): Shapes = LocalHostTheme.current?.shapes ?: MaterialTheme.shapes

/**
 * The density a guest provided around this part (§61), or null: what a window's content is measured with ([WindowSlot]). Android's windows
 * start again from the display's own, which is not what the guest reads there.
 */
internal val LocalGuestDensity = staticCompositionLocalOf<Density?> { null }

/** The densities the renderers' limits are made for (`limitedSize`), and the font scales text is measured with. */
private val DENSITIES = 0.5f..5f
private val FONT_SCALES = 0.1f..5f

/** `[density, fontScale]` as a guest sent it, within what a layout can hold; null, and reported, when it is no density. */
@Composable
private fun carriedDensity(json: JsonElement): Density? {
  val own = LocalDensity.current
  return remember(json, own) {
    val numbers = (json as? JsonArray)?.map { (it as? JsonPrimitive)?.floatOrNull ?: Float.NaN }.orEmpty()
    if (numbers.size != 2 || numbers.any { !it.isFinite() || it <= 0f }) {
      reportMismatchOnce("a density that is not two positive numbers; this part keeps the density around it")
      return@remember null
    }
    val density = numbers[0].coerceIn(minOf(DENSITIES.start, own.density), maxOf(DENSITIES.endInclusive, own.density))
    val fontScale = numbers[1].coerceIn(minOf(FONT_SCALES.start, own.fontScale), maxOf(FONT_SCALES.endInclusive, own.fontScale))
    if (density != numbers[0] || fontScale != numbers[1]) {
      reportMismatchOnce(
        "a density outside ${DENSITIES.start} to ${DENSITIES.endInclusive}, or a font scale outside ${FONT_SCALES.start} to " +
          "${FONT_SCALES.endInclusive}, is limited to that",
      )
    }
    Density(density, fontScale)
  }
}

/**
 * A widget that only provides something to its children: [ScopedChildren] renders those as its own (their parent's scope, so `weight`
 * and `align` work through it, and the window's input observer), and adds no layout.
 */
internal interface TransparentWidget {
  @Composable
  fun RenderThrough(scope: Any?, window: Boolean)
}

/** `ExtraThemeScope`. Each property is a state of its own: an animated content colour resolves nothing else again. */
internal class ComposeUiExtraThemeScope :
  ExtraThemeScope<@Composable (Modifier) -> Unit>,
  GeneratedWidget,
  TransparentWidget {
  override var modifier: KeliverModifier = KeliverModifier
  override var modifierEventSink: ((Int) -> Unit)? = null
  private var materialTheme: Boolean by mutableStateOf(false)
  private var colorScheme: K_ColorScheme? by mutableStateOf(null)
  private var typography: K_Typography? by mutableStateOf(null)
  private var shapes: K_Shapes? by mutableStateOf(null)
  private var contentColor: K_Color? by mutableStateOf(null)
  private var textStyle: K_TextStyle? by mutableStateOf(null)
  private var textStyleMerges: Boolean by mutableStateOf(false)
  private var minimumInteractiveComponentSize: K_Dp? by mutableStateOf(null)

  override fun materialTheme(materialTheme: Boolean) {
    this.materialTheme = materialTheme
  }

  override fun colorScheme(colorScheme: K_ColorScheme?) {
    this.colorScheme = colorScheme
  }

  override fun typography(typography: K_Typography?) {
    this.typography = typography
  }

  override fun shapes(shapes: K_Shapes?) {
    this.shapes = shapes
  }

  override fun contentColor(contentColor: K_Color?) {
    this.contentColor = contentColor
  }

  override fun textStyle(textStyle: K_TextStyle?) {
    this.textStyle = textStyle
  }

  override fun textStyleMerges(textStyleMerges: Boolean) {
    this.textStyleMerges = textStyleMerges
  }

  override fun minimumInteractiveComponentSize(minimumInteractiveComponentSize: K_Dp?) {
    this.minimumInteractiveComponentSize = minimumInteractiveComponentSize
  }

  override val content: ScopedChildren = ScopedChildren()

  /** A parent that is not a [ScopedChildren] (the host's root) calls it: the outermost slot of its root, as `ScopedChildren.Render` is. */
  override val value: @Composable (Modifier) -> Unit = { ProvideRootObjects { RenderThrough(null, false) } }

  @Composable
  override fun RenderThrough(scope: Any?, window: Boolean) {
    // Everything is resolved here, before any of it is provided: a reference in a value means what is around this scope, and its `up`
    // counts from there.
    val host = LocalHostTheme.current ?: HostTheme.current()
    // A colour the host cannot read is Unspecified, which would draw black text: nothing is provided then.
    val content = contentColor?.toCompose()?.takeIf { it != Color.Unspecified }
    val style = textStyle?.toCompose()?.let { if (textStyleMerges) LocalTextStyle.current.merge(it) else it }
    val size = minimumInteractiveComponentSize?.toCompose()?.asTapTarget()
    val density = textStyle?.carried?.get("density")?.let { carriedDensity(it) }
    val theme = if (materialTheme) {
      val scheme = colorScheme?.toCompose() ?: MaterialTheme.colorScheme
      val type = typography?.toCompose() ?: MaterialTheme.typography
      val corners = shapes?.toCompose() ?: MaterialTheme.shapes
      remember(scheme, type, corners) { HostTheme(scheme, type, corners) }
    } else {
      null
    }
    val place = rememberHostPlace()
    place.theme = theme
    // One provider whatever is set, so a value that comes or goes moves nothing below it.
    val values = listOfNotNull(
      LocalHostTheme provides host,
      LocalHostPlace provides place,
      content?.let { LocalContentColor provides it },
      style?.let { LocalTextStyle provides it },
      size?.let { LocalMinimumInteractiveComponentSize provides it },
      density?.let { LocalDensity provides it },
      density?.let { LocalGuestDensity provides it },
    )
    CompositionLocalProvider(*values.toTypedArray()) {
      if (theme != null) {
        MaterialTheme(colorScheme = theme.colorScheme, shapes = theme.shapes, typography = theme.typography) {
          place.locals = currentComposer.currentCompositionLocalMap
          this.content.RenderThrough(scope, window)
        }
      } else {
        place.locals = currentComposer.currentCompositionLocalMap
        this.content.RenderThrough(scope, window)
      }
    }
  }
}

/**
 * A smallest tap target Compose can lay out: `Dp.Unspecified` (none) as it is, a negative one 0, and one no screen can hold, which
 * fails the layout in Compose, [LARGEST_TAP_TARGET].
 */
private fun Dp.asTapTarget(): Dp = if (value.isNaN()) this else coerceIn(0.dp, LARGEST_TAP_TARGET).also { if (it != this) reportMismatchOnce("a minimum interactive component size outside 0 to $LARGEST_TAP_TARGET; the nearest is used") }

private val LARGEST_TAP_TARGET = 1000.dp

// Remembered by what the guest's roles resolve to: Compose compares schemes by identity, and a new one composes the whole scope again.
@Composable
private fun K_ColorScheme.toCompose(): ColorScheme {
  val c = roles.map { it.toCompose() }
  return remember(c) {
    ColorScheme(
      primary = c[0],
      onPrimary = c[1],
      primaryContainer = c[2],
      onPrimaryContainer = c[3],
      inversePrimary = c[4],
      secondary = c[5],
      onSecondary = c[6],
      secondaryContainer = c[7],
      onSecondaryContainer = c[8],
      tertiary = c[9],
      onTertiary = c[10],
      tertiaryContainer = c[11],
      onTertiaryContainer = c[12],
      background = c[13],
      onBackground = c[14],
      surface = c[15],
      onSurface = c[16],
      surfaceVariant = c[17],
      onSurfaceVariant = c[18],
      surfaceTint = c[19],
      inverseSurface = c[20],
      inverseOnSurface = c[21],
      error = c[22],
      onError = c[23],
      errorContainer = c[24],
      onErrorContainer = c[25],
      outline = c[26],
      outlineVariant = c[27],
      scrim = c[28],
      surfaceBright = c[29],
      surfaceDim = c[30],
      surfaceContainer = c[31],
      surfaceContainerHigh = c[32],
      surfaceContainerHighest = c[33],
      surfaceContainerLow = c[34],
      surfaceContainerLowest = c[35],
      primaryFixed = c[36],
      primaryFixedDim = c[37],
      onPrimaryFixed = c[38],
      onPrimaryFixedVariant = c[39],
      secondaryFixed = c[40],
      secondaryFixedDim = c[41],
      onSecondaryFixed = c[42],
      onSecondaryFixedVariant = c[43],
      tertiaryFixed = c[44],
      tertiaryFixedDim = c[45],
      onTertiaryFixed = c[46],
      onTertiaryFixedVariant = c[47],
    )
  }
}

/**
 * A typography the guest made from the host's (`MaterialTheme.typography.copy(…)`: some style is still the host's) is a copy of the
 * host's, one it made itself (`Typography(…)`) a new one: Compose's class has styles the guest's does not name, and they come from there.
 */
@Composable
private fun K_Typography.toCompose(): Typography {
  val s = styles.map { it.toCompose() }
  val base = if (styles.any { it.reference?.startsWith("typography.") == true }) hostTypography() else BaselineTypography
  return remember(s, base) {
    base.copy(
      displayLarge = s[0],
      displayMedium = s[1],
      displaySmall = s[2],
      headlineLarge = s[3],
      headlineMedium = s[4],
      headlineSmall = s[5],
      titleLarge = s[6],
      titleMedium = s[7],
      titleSmall = s[8],
      bodyLarge = s[9],
      bodyMedium = s[10],
      bodySmall = s[11],
      labelLarge = s[12],
      labelMedium = s[13],
      labelSmall = s[14],
    )
  }
}

/** Material 3's own typography, whatever the host's theme: `Typography()`'s defaults in the guest. */
internal val BaselineTypography = Typography()

private val BaselineShapes = Shapes()

@Composable
private fun K_Shapes.toCompose(): Shapes {
  val host = hostShapes()
  val extraSmall = extraSmall.toCorners(host.extraSmall)
  val small = small.toCorners(host.small)
  val medium = medium.toCorners(host.medium)
  val large = large.toCorners(host.large)
  val extraLarge = extraLarge.toCorners(host.extraLarge)
  val fromHost = listOf(this.extraSmall, this.small, this.medium, this.large, this.extraLarge)
    .any { (it as? K_ShapeReference)?.name?.startsWith("shapes.") == true }
  val base = if (fromHost) host else BaselineShapes
  return remember(base, extraSmall, small, medium, large, extraLarge) { base.copy(extraSmall, small, medium, large, extraLarge) }
}

/** The guest's shape, or the [host]'s (reported) when it is a reference to one this host resolves to another kind of shape. */
@Composable
private fun K_CornerBasedShape.toCorners(host: CornerBasedShape): CornerBasedShape = toCompose() as? CornerBasedShape
  ?: host.also { reportMismatchOnce("a theme shape is not a corner-based shape on this host; the host theme's is used") }
