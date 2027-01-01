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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.PopupProperties
import dev.keliver.RedwoodCodegenApi
import dev.keliver.calls.composeui.limitedLength
import dev.keliver.calls.composeui.limitedTextUnit
import dev.keliver.compose.foundation.BorderStroke as K_BorderStroke
import dev.keliver.compose.foundation.ScrollStateWire as K_ScrollStateWire
import dev.keliver.compose.foundation.layout.Arrangement as K_Arrangement
import dev.keliver.compose.foundation.layout.IntrinsicSize as K_IntrinsicSize
import dev.keliver.compose.foundation.layout.PaddingValues as K_PaddingValues
import dev.keliver.compose.foundation.lazy.LazyListStateWire as K_LazyListStateWire
import dev.keliver.compose.foundation.shape.CornerBasedShape as K_CornerBasedShape
import dev.keliver.compose.foundation.shape.CornerSize as K_CornerSize
import dev.keliver.compose.foundation.shape.CutCornerShape as K_CutCornerShape
import dev.keliver.compose.ui.Alignment as K_Alignment
import dev.keliver.compose.ui.graphics.BlendMode as K_BlendMode
import dev.keliver.compose.ui.graphics.Color as K_Color
import dev.keliver.compose.ui.graphics.ColorFilter as K_ColorFilter
import dev.keliver.compose.ui.graphics.FilterQuality as K_FilterQuality
import dev.keliver.compose.ui.graphics.Shape as K_Shape
import dev.keliver.compose.ui.graphics.ShapeReference as K_ShapeReference
import dev.keliver.compose.ui.graphics.TooltipCaretShape as K_TooltipCaretShape
import dev.keliver.compose.ui.graphics.painter.BundledPicturePainter as K_BundledPicturePainter
import dev.keliver.compose.ui.graphics.painter.ColorPainter as K_ColorPainter
import dev.keliver.compose.ui.graphics.painter.HostPainter as K_HostPainter
import dev.keliver.compose.ui.graphics.painter.Painter as K_Painter
import dev.keliver.compose.ui.graphics.painter.VectorPainter as K_VectorPainter
import dev.keliver.compose.ui.graphics.vector.ImageVector as K_ImageVector
import dev.keliver.compose.ui.layout.ContentScale as K_ContentScale
import dev.keliver.compose.ui.semantics.Role as K_Role
import dev.keliver.compose.ui.state.ToggleableState as K_ToggleableState
import dev.keliver.compose.ui.text.StyleWireCheck
import dev.keliver.compose.ui.text.TextStyle as K_TextStyle
import dev.keliver.compose.ui.text.font.FontFamily as K_FontFamily
import dev.keliver.compose.ui.text.font.FontStyle as K_FontStyle
import dev.keliver.compose.ui.text.font.FontWeight as K_FontWeight
import dev.keliver.compose.ui.text.style.TextAlign as K_TextAlign
import dev.keliver.compose.ui.text.style.TextDecoration as K_TextDecoration
import dev.keliver.compose.ui.text.style.TextOverflow as K_TextOverflow
import dev.keliver.compose.ui.unit.Dp as K_Dp
import dev.keliver.compose.ui.unit.DpSize as K_DpSize
import dev.keliver.compose.ui.unit.IntOffset as K_IntOffset
import dev.keliver.compose.ui.unit.TextUnit as K_TextUnit
import dev.keliver.compose.ui.unit.TextUnitType as K_TextUnitType
import dev.keliver.compose.ui.window.DialogProperties as K_DialogProperties
import dev.keliver.compose.ui.window.PopupProperties as K_PopupProperties
import dev.keliver.compose.wire.DefaultsValue
import dev.keliver.compose.wire.SaidOnce
import dev.keliver.compose.wire.wireCode
import dev.keliver.compose.wire.wireName
import dev.keliver.widget.Widget

/*
 * The host half of the value codecs (docs/COMPOSE_GENERATOR_DESIGN.md §6, §7), written by hand
 * once: each guest mirror becomes the real Compose value, and a theme reference is resolved here,
 * under the host's MaterialTheme, where the widget renders.
 */

// The value converters an app group's renderers call (MS4-11: an app component taking a Color, a Dp, a Shape, …) are
// public for generated code only, as coil's are: @RedwoodCodegenApi is a non-public marker, so no API dump changes.
@RedwoodCodegenApi
public fun K_Dp.toCompose(): Dp = limitedLength(Dp(value))

/** For Compose's size modifiers, where `Infinity` means "no limit"; anywhere else it is a length no layout can hold. */
internal fun K_Dp.toComposeSize(): Dp = Dp(value).limitedSizeLength()

@RedwoodCodegenApi
public fun K_TextUnit.toCompose(): TextUnit = when (type) {
  K_TextUnitType.Sp -> limitedTextUnit(value, isSp = true)
  K_TextUnitType.Em -> limitedTextUnit(value, isSp = false)
  else -> TextUnit.Unspecified
}

/**
 * A range slider's value inside its range, its end not before its start: Compose throws while composing on one wholly outside.
 * [range] is already in order (`FloatRangeWire.toRange`).
 */
internal fun ClosedFloatingPointRange<Float>.keptWithin(range: ClosedFloatingPointRange<Float>): ClosedFloatingPointRange<Float> {
  // `coerceIn` keeps a NaN, which the slider rounds while it lays out (`FloatRangeWire.toRange` gives none; this is the last guard).
  if (!start.isFinite() || !endInclusive.isFinite() || !range.start.isFinite() || !range.endInclusive.isFinite()) {
    reportMismatchOnce("a range slider's value or range is not finite; the whole range instead")
    return if (range.start.isFinite() && range.endInclusive.isFinite()) range else 0f..1f
  }
  val from = start.coerceIn(range.start, range.endInclusive)
  val to = endInclusive.coerceIn(from, range.endInclusive)
  if (from != start || to != endInclusive) reportMismatchOnce("a range slider's value is outside its valueRange; it is kept inside")
  return from..to
}

/**
 * A tab row's selected tab among its tabs: Compose indexes its tab positions with it and throws for one that is not there. The
 * upper end is known only when every child draws one tab ([drawsOneTab]): an app component may draw several. Reported.
 */
internal fun tabIndexWithin(index: Int, tabs: ScopedChildren): Int {
  val children = tabs.widgets
  var kept = index.coerceAtLeast(0)
  if (children.all { it.drawsOneTab() }) kept = kept.coerceAtMost((children.size - 1).coerceAtLeast(0))
  if (kept != index) reportMismatchOnce("a tab row's selected tab index is not one of its tabs; the nearest is selected")
  return kept
}

/**
 * A `Tab`, or a widget of Compose's own with one root node, which the row lays out as one tab. By type, not by class name: a
 * release build's R8 renames the classes.
 */
private fun Widget<*>.drawsOneTab(): Boolean = this is ComposeUiGenTab1 || this is ComposeUiGenTab2 || this is ComposeUiGenLeadingIconTab1 ||
  this is ComposeUiGenBox1 || this is ComposeUiGenBox2 || this is ComposeUiGenRow1 || this is ComposeUiGenColumn1 ||
  this is ComposeUiGenSurface1 || this is ComposeUiGenSurface2 || this is ComposeUiGenSurface3 || this is ComposeUiGenSurface4

/** A negative line height is unspecified (Compose refuses it); letter spacing and the like may be negative. */
@RedwoodCodegenApi
public fun TextUnit.asLineHeight(): TextUnit = if (this != TextUnit.Unspecified && value < 0f) TextUnit.Unspecified else this

/**
 * A distance of `paddingFrom`/`paddingFromBaseline` in text units. Compose throws while it lays out on an `em`, which has no size
 * outside a text: left out, and reported once. [toCompose] has limited the others.
 */
@RedwoodCodegenApi
public fun TextUnit.asBaselineDistance(): TextUnit = if (isEm) {
  reportMismatchOnce("paddingFrom: a distance in em has no size outside a text; use sp or dp. Left out")
  TextUnit.Unspecified
} else {
  this
}

@Composable
@RedwoodCodegenApi
public fun K_Color.toCompose(): Color {
  val ref = referenceName ?: return if (this == K_Color.Unspecified) Color.Unspecified else Color(argb)
  val base = resolveColor(ref, up)
  return if (alpha == 1f) base else base.copy(alpha = alpha)
}

@Composable
private fun resolveColor(name: String, up: Int): Color {
  if (name == "LocalContentColor") return contentColorAt(up)
  if (!name.startsWith("colorScheme.")) {
    return (if (up == 0) defaultsColor(name) else atPlace(up, "the colour", name) { defaultsColor(name) }) ?: unknownName("colour ${wireName(name)}", Color.Unspecified)
  }
  val s = hostColorScheme() // the host's own, inside a guest's theme scope too (ThemeScope.kt)
  return when (name.removePrefix("colorScheme.")) {
    "primary" -> s.primary
    "onPrimary" -> s.onPrimary
    "primaryContainer" -> s.primaryContainer
    "onPrimaryContainer" -> s.onPrimaryContainer
    "inversePrimary" -> s.inversePrimary
    "secondary" -> s.secondary
    "onSecondary" -> s.onSecondary
    "secondaryContainer" -> s.secondaryContainer
    "onSecondaryContainer" -> s.onSecondaryContainer
    "tertiary" -> s.tertiary
    "onTertiary" -> s.onTertiary
    "tertiaryContainer" -> s.tertiaryContainer
    "onTertiaryContainer" -> s.onTertiaryContainer
    "background" -> s.background
    "onBackground" -> s.onBackground
    "surface" -> s.surface
    "onSurface" -> s.onSurface
    "surfaceVariant" -> s.surfaceVariant
    "onSurfaceVariant" -> s.onSurfaceVariant
    "surfaceTint" -> s.surfaceTint
    "inverseSurface" -> s.inverseSurface
    "inverseOnSurface" -> s.inverseOnSurface
    "error" -> s.error
    "onError" -> s.onError
    "errorContainer" -> s.errorContainer
    "onErrorContainer" -> s.onErrorContainer
    "outline" -> s.outline
    "outlineVariant" -> s.outlineVariant
    "scrim" -> s.scrim
    "surfaceBright" -> s.surfaceBright
    "surfaceContainer" -> s.surfaceContainer
    "surfaceContainerHigh" -> s.surfaceContainerHigh
    "surfaceContainerHighest" -> s.surfaceContainerHighest
    "surfaceContainerLow" -> s.surfaceContainerLow
    "surfaceContainerLowest" -> s.surfaceContainerLowest
    "surfaceDim" -> s.surfaceDim
    "primaryFixed" -> s.primaryFixed
    "primaryFixedDim" -> s.primaryFixedDim
    "onPrimaryFixed" -> s.onPrimaryFixed
    "onPrimaryFixedVariant" -> s.onPrimaryFixedVariant
    "secondaryFixed" -> s.secondaryFixed
    "secondaryFixedDim" -> s.secondaryFixedDim
    "onSecondaryFixed" -> s.onSecondaryFixed
    "onSecondaryFixedVariant" -> s.onSecondaryFixedVariant
    "tertiaryFixed" -> s.tertiaryFixed
    "tertiaryFixedDim" -> s.tertiaryFixedDim
    "onTertiaryFixed" -> s.onTertiaryFixed
    "onTertiaryFixedVariant" -> s.onTertiaryFixedVariant
    // Not reached from the wire: ColorCodec reports a name ColorRefs does not have.
    else -> unknownName("colour ${wireName(name)}", Color.Unspecified)
  }
}

private fun K_CornerSize.toCompose(): CornerSize =
  // Compose refuses a percent outside 0..100 and a negative size; a bundle can send either, so they are clamped.
  percentOrNull()?.let { CornerSize(it.coerceIn(0, 100)) } ?: CornerSize(dpOrNull()!!.toCompose().atLeastZero())

/** A negative dp is zero; `Unspecified` stays. */
private fun Dp.atLeastZero(): Dp = if (value < 0f) Dp(0f) else this

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun tooltipCaretShape(size: K_DpSize): Shape = TooltipDefaults.caretShape(DpSize(size.width.toCompose(), size.height.toCompose()))

@Composable
@RedwoodCodegenApi
public fun K_Shape.toCompose(): Shape = when (this) {
  is K_CutCornerShape -> CutCornerShape(topStart.toCompose(), topEnd.toCompose(), bottomEnd.toCompose(), bottomStart.toCompose())
  // A reference is a CornerBasedShape too (MS4-14d), so it comes first: its own corners are the guest's READ of the theme, not a shape to build.
  is K_ShapeReference -> if (!name.startsWith("shapes.")) {
    // A generated `*Defaults` shape (`ButtonDefaults.shape`).
    (if (up == 0) defaultsShape(name) else atPlace(up, "the shape", name) { defaultsShape(name) }) ?: unknownName("shape ${wireName(name)}", RectangleShape)
  } else {
    hostShapes().let { s ->
      when (name.removePrefix("shapes.")) {
        "extraSmall" -> s.extraSmall
        "small" -> s.small
        "medium" -> s.medium
        "large" -> s.large
        "extraLarge" -> s.extraLarge
        else -> unknownName("shape ${wireName(name)}", RectangleShape)
      }
    }
  }
  is K_TooltipCaretShape -> tooltipCaretShape(caretSize)
  is K_CornerBasedShape -> RoundedCornerShape(topStart.toCompose(), topEnd.toCompose(), bottomEnd.toCompose(), bottomStart.toCompose())
  else -> RectangleShape
}

/** The style a guest names (`labelSmall`), or null for a name this host does not have. */
internal fun Typography.styleNamed(name: String): TextStyle? = when (name) {
  "displayLarge" -> displayLarge
  "displayMedium" -> displayMedium
  "displaySmall" -> displaySmall
  "headlineLarge" -> headlineLarge
  "headlineMedium" -> headlineMedium
  "headlineSmall" -> headlineSmall
  "titleLarge" -> titleLarge
  "titleMedium" -> titleMedium
  "titleSmall" -> titleSmall
  "bodyLarge" -> bodyLarge
  "bodyMedium" -> bodyMedium
  "bodySmall" -> bodySmall
  "labelLarge" -> labelLarge
  "labelMedium" -> labelMedium
  "labelSmall" -> labelSmall
  else -> null
}

@Composable
@RedwoodCodegenApi
public fun K_TextStyle.toCompose(): TextStyle {
  val base = when (val r = reference) {
    null -> TextStyle.Default
    "LocalTextStyle" -> textStyleAt(up)
    // `baselineTypography.` is Material 3's own style, a default of the guest's `Typography()`; `typography.` the host's.
    else -> (if (r.startsWith("baselineTypography.")) BaselineTypography else hostTypography())
      .styleNamed(r.removePrefix("baselineTypography.").removePrefix("typography."))
      ?: unknownName("text style ${wireName(r)}", TextStyle.Default)
  }
  // MS4-49b: every field a TextStyle has is its span part and its paragraph part, read as an annotated string reads them.
  // What a newer guest added inside a known key is reported; a value Compose throws on drops its part (never a throw here).
  for (problem in wireProblems) reportMismatchOnce("text style: $problem; read as known, the rest drawn")
  val span = toSpanStyle()
  val paragraph = toParagraphStyle()
  val withSpan = StyleWireCheck.invalid(span)?.let {
    reportMismatchOnce("text style: it holds $it, which Compose rejects; its character fields are left out")
    base
  } ?: base.merge(span.toCompose())
  return withSpan.merge(paragraph.toCompose())
}

@RedwoodCodegenApi
public fun K_FontWeight.toCompose(): FontWeight = FontWeight(weight)

@RedwoodCodegenApi
public fun K_FontStyle.toCompose(): FontStyle = if (this == K_FontStyle.Italic) FontStyle.Italic else FontStyle.Normal

@RedwoodCodegenApi
public fun K_FontFamily.toCompose(): FontFamily = when (name) {
  "sans" -> FontFamily.SansSerif
  "serif" -> FontFamily.Serif
  "mono" -> FontFamily.Monospace
  "cursive" -> FontFamily.Cursive
  else -> HostResources.fontFamily(name) // a family the host registered by name (MS4-13)
}

@RedwoodCodegenApi
public fun K_TextAlign.toCompose(): TextAlign = when (this) {
  K_TextAlign.Left -> TextAlign.Left
  K_TextAlign.Right -> TextAlign.Right
  K_TextAlign.Center -> TextAlign.Center
  K_TextAlign.Justify -> TextAlign.Justify
  K_TextAlign.Start -> TextAlign.Start
  K_TextAlign.End -> TextAlign.End
  K_TextAlign.Unspecified -> TextAlign.Unspecified
  else -> unknownName("text alignment ${wireCode(value)}", TextAlign.Unspecified)
}

@RedwoodCodegenApi
public fun K_TextOverflow.toCompose(): TextOverflow = when (this) {
  K_TextOverflow.Ellipsis -> TextOverflow.Ellipsis
  K_TextOverflow.Visible -> TextOverflow.Visible
  K_TextOverflow.StartEllipsis -> TextOverflow.StartEllipsis
  K_TextOverflow.MiddleEllipsis -> TextOverflow.MiddleEllipsis
  K_TextOverflow.Clip -> TextOverflow.Clip
  else -> unknownName("text overflow ${wireCode(value)}", TextOverflow.Clip)
}

/** A name or number inside a value that this host does not know: reported once, and [instead] is drawn. */
private fun <T> unknownName(what: String, instead: T): T {
  reportMismatchOnce("$what is not known to this host (a newer guest's); a default is used instead")
  return instead
}

@RedwoodCodegenApi
public fun K_TextDecoration.toCompose(): TextDecoration = TextDecoration.combine(
  buildList {
    if (K_TextDecoration.Underline in this@toCompose) add(TextDecoration.Underline)
    if (K_TextDecoration.LineThrough in this@toCompose) add(TextDecoration.LineThrough)
  },
)

// The converters a based group's renderers call (coil's, MS4-03) are public for generated code only.
@RedwoodCodegenApi
public fun K_Alignment.toCompose(): Alignment = BiasAlignment(horizontalBias, verticalBias)

@RedwoodCodegenApi
public fun K_Alignment.Horizontal.toCompose(): Alignment.Horizontal = BiasAlignment.Horizontal(bias)

@RedwoodCodegenApi
public fun K_Alignment.Vertical.toCompose(): Alignment.Vertical = BiasAlignment.Vertical(bias)

@RedwoodCodegenApi
public fun K_Arrangement.Horizontal.toCompose(): Arrangement.Horizontal = when (code) {
  "end" -> Arrangement.End
  "center" -> Arrangement.Center
  "se" -> Arrangement.SpaceEvenly
  "sb" -> Arrangement.SpaceBetween
  "sa" -> Arrangement.SpaceAround
  "sp" -> (this as K_Arrangement.SpacedAligned).let { s ->
    val space = s.space.toCompose().asSpacing()
    s.bias?.let { Arrangement.spacedBy(space, BiasAlignment.Horizontal(it)) } ?: Arrangement.spacedBy(space)
  }
  "start" -> Arrangement.Start
  else -> unknownName("horizontal arrangement ${wireName(code)}", Arrangement.Start)
}

@RedwoodCodegenApi
public fun K_Arrangement.Vertical.toCompose(): Arrangement.Vertical = when (code) {
  "bottom" -> Arrangement.Bottom
  "center" -> Arrangement.Center
  "se" -> Arrangement.SpaceEvenly
  "sb" -> Arrangement.SpaceBetween
  "sa" -> Arrangement.SpaceAround
  "sp" -> (this as K_Arrangement.SpacedAligned).let { s ->
    val space = s.space.toCompose().asSpacing()
    s.bias?.let { Arrangement.spacedBy(space, BiasAlignment.Vertical(it)) } ?: Arrangement.spacedBy(space)
  }
  "top" -> Arrangement.Top
  else -> unknownName("vertical arrangement ${wireName(code)}", Arrangement.Top)
}

@Composable
@RedwoodCodegenApi
public fun K_PaddingValues.toCompose(): PaddingValues = if (this is dev.keliver.compose.foundation.layout.HostPaddingValues) {
  // MS4-09: Scaffold's innerPadding, resolved in the slot that was passed it (Slots.kt); none in scope: reported, zero padding.
  resolveHostPadding(handle)
} else if (this is dev.keliver.compose.foundation.layout.InsetsPaddingValues) {
  // §46: Compose's own `asPaddingValues()` of the described inset: read at layout, so the keyboard's animation moves it.
  insets.toCompose().asPaddingValues()
} else {
  PaddingValues(start.toCompose().atLeastZero(), top.toCompose().atLeastZero(), end.toCompose().atLeastZero(), bottom.toCompose().atLeastZero())
}

@RedwoodCodegenApi
public fun K_ContentScale.toCompose(): ContentScale = when (name) {
  "Crop" -> ContentScale.Crop
  "FillHeight" -> ContentScale.FillHeight
  "FillWidth" -> ContentScale.FillWidth
  "Inside" -> ContentScale.Inside
  "None" -> ContentScale.None
  "FillBounds" -> ContentScale.FillBounds
  "Fit" -> ContentScale.Fit
  else -> unknownName("content scale ${wireName(name)}", ContentScale.Fit)
}

@RedwoodCodegenApi
public fun K_IntrinsicSize.toCompose(): IntrinsicSize = when (this) {
  K_IntrinsicSize.Min -> IntrinsicSize.Min
  K_IntrinsicSize.Max -> IntrinsicSize.Max
}

/** MS4-38: a grid's columns or rows. The host computes the lines from its measured size. */
internal fun dev.keliver.compose.foundation.lazy.grid.GridCells.toCompose(): androidx.compose.foundation.lazy.grid.GridCells = when (this) {
  is dev.keliver.compose.foundation.lazy.grid.GridCells.Fixed -> androidx.compose.foundation.lazy.grid.GridCells.Fixed(limitedCells(count))
  is dev.keliver.compose.foundation.lazy.grid.GridCells.Adaptive ->
    limitedCell(minSize.toCompose()).let { SpacedCells(androidx.compose.foundation.lazy.grid.GridCells.Adaptive(it), it, fixed = false) }
  is dev.keliver.compose.foundation.lazy.grid.GridCells.FixedSize ->
    limitedCell(size.toCompose()).let { SpacedCells(androidx.compose.foundation.lazy.grid.GridCells.FixedSize(it), it, fixed = true) }
}

/** The most cells to a grid's line, far over what a screen shows: Compose makes an array of them while it measures. */
private const val MAX_CELLS = 10_000

/** The smallest cell: at least one pixel at every density from 0.5 up. Compose divides the line by the size in whole pixels, rounded. */
private val MIN_CELL = Dp(1f)

private fun limitedCells(count: Int): Int {
  if (count in 1..MAX_CELLS) return count
  reportMismatchOnce("a grid whose cells to a line are not 1 to $MAX_CELLS; the nearest is used")
  return count.coerceIn(1, MAX_CELLS)
}

private fun limitedCell(size: Dp): Dp {
  if (size.value >= MIN_CELL.value) return size
  reportMismatchOnce("a grid with cells of less than $MIN_CELL; that is used, the smallest a grid can have")
  return MIN_CELL
}

/** A page of no size leaves room for one more, so Compose would compose every page of the pager. */
private fun limitedPage(size: Dp): Dp {
  if (size.value >= MIN_CELL.value) return size
  reportMismatchOnce("a pager with pages of less than $MIN_CELL; that is used, the smallest a page can have")
  return MIN_CELL
}

/** The most steps of a slider: Compose makes an array of them, and draws a tick for each. */
private const val MAX_STEPS = 100_000

/** A slider's `steps` in the range a host can draw. Called by the generated renderers and state factories. */
@RedwoodCodegenApi
public fun limitedSteps(steps: Int): Int {
  if (steps in 0..MAX_STEPS) return steps
  reportMismatchOnce("a slider whose steps are not 0 to $MAX_STEPS; the nearest is used")
  return steps.coerceIn(0, MAX_STEPS)
}

/** MS4-38: a staggered grid's lanes. */
internal fun dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells.toCompose(): androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells = when (this) {
  is dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells.Fixed -> androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells.Fixed(limitedCells(count))
  is dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells.Adaptive ->
    limitedCell(minSize.toCompose()).let { SpacedStaggeredCells(androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells.Adaptive(it), it, fixed = false) }
  is dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells.FixedSize ->
    limitedCell(size.toCompose()).let { SpacedStaggeredCells(androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells.FixedSize(it), it, fixed = true) }
}

/** MS4-38: a pager's page size. */
internal fun dev.keliver.compose.foundation.pager.PageSize.toCompose(): androidx.compose.foundation.pager.PageSize = when (this) {
  dev.keliver.compose.foundation.pager.PageSize.Fill -> androidx.compose.foundation.pager.PageSize.Fill
  is dev.keliver.compose.foundation.pager.PageSize.Fixed -> androidx.compose.foundation.pager.PageSize.Fixed(limitedPage(pageSize.toCompose()))
}

/** MS4-17d: a `TextFieldState` field's line limits. */
internal fun dev.keliver.compose.foundation.text.input.TextFieldLineLimits.toCompose(): androidx.compose.foundation.text.input.TextFieldLineLimits = when (this) {
  dev.keliver.compose.foundation.text.input.TextFieldLineLimits.SingleLine -> androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine
  is dev.keliver.compose.foundation.text.input.TextFieldLineLimits.MultiLine ->
    androidx.compose.foundation.text.input.TextFieldLineLimits.MultiLine(limitedMinLines(minHeightInLines, maxHeightInLines), maxHeightInLines)
}

/** A popup's offset from where its alignment puts it. */
internal fun K_IntOffset.toCompose(): IntOffset = IntOffset(x, y)

@RedwoodCodegenApi
public fun K_DialogProperties.toCompose(): DialogProperties = DialogProperties(
  dismissOnBackPress = dismissOnBackPress,
  dismissOnClickOutside = dismissOnClickOutside,
  usePlatformDefaultWidth = usePlatformDefaultWidth,
)

@RedwoodCodegenApi
public fun K_PopupProperties.toCompose(): PopupProperties = PopupProperties(
  focusable = focusable,
  dismissOnBackPress = dismissOnBackPress,
  dismissOnClickOutside = dismissOnClickOutside,
  clippingEnabled = clippingEnabled,
)

@RedwoodCodegenApi
public fun K_ToggleableState.toCompose(): ToggleableState = when (this) {
  K_ToggleableState.On -> ToggleableState.On
  K_ToggleableState.Off -> ToggleableState.Off
  K_ToggleableState.Indeterminate -> ToggleableState.Indeterminate
}

@RedwoodCodegenApi
public fun K_FilterQuality.toCompose(): FilterQuality = when (this) {
  K_FilterQuality.None -> FilterQuality.None
  K_FilterQuality.Medium -> FilterQuality.Medium
  K_FilterQuality.High -> FilterQuality.High
  K_FilterQuality.Low -> FilterQuality.Low
  else -> unknownName("filter quality ${wireCode(value)}", FilterQuality.Low)
}

/** An int this host does not know is null, so no role is set (never Button); as [dev.keliver.calls.composeui] `roleOfInt`. */
internal fun K_Role.toCompose(): Role? = when (this) {
  K_Role.Button -> Role.Button
  K_Role.Checkbox -> Role.Checkbox
  K_Role.Switch -> Role.Switch
  K_Role.RadioButton -> Role.RadioButton
  K_Role.Tab -> Role.Tab
  K_Role.Image -> Role.Image
  K_Role.DropdownList -> Role.DropdownList
  K_Role.ValuePicker -> Role.ValuePicker
  K_Role.Carousel -> Role.Carousel
  else -> null
}

/**
 * Where a host reports what a newer guest sent that it does not know (an icon, a `*Defaults` factory)
 * and drew a fallback for instead. Each message is reported once per process ([SaidOnce]), and it can reach the log of a release app: it
 * holds no value a screen or a user gave and no error's message, which can quote one; a name from the wire goes through [wireName].
 */
internal object GeneratedMismatches {
  var sink: (String) -> Unit = { println("keliver-compose: $it") }
  private val said = SaidOnce()

  /** [onceAs]: what makes a later report the same one, for a message with a part that changes (a place in a list). */
  fun report(message: String, onceAs: String = message) = said.tell(onceAs, sink) { message }

  /** For tests: forget what was reported. */
  fun reset() = said.clear()
}

/**
 * The values library's reports (a name or form inside a value that this host does not know, [dev.keliver.compose.wire.WireMismatches])
 * go to this host's channel. The core widget factory calls it when the host is built, before any value is decoded.
 */
internal fun connectWireMismatches() {
  dev.keliver.compose.wire.WireMismatches.sink = { reportMismatchOnce(it) }
}

@PublishedApi // MS4-17h: the public inline `replayAs` reports through it
internal fun reportMismatchOnce(message: String): Unit = GeneratedMismatches.report(message)

/** An icon of the host's groups by its name, or an app's own icon as Compose builds it (§54). A placeholder, never a crash. */
@OptIn(RedwoodCodegenApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)
@Composable
internal fun K_ImageVector.toCompose(): ImageVector {
  if (!isOwn) return namedIcon(name)
  val paints = remember(this) { OwnIcons.brushes(this) }.map { it.toCompose() }
  val tint = tintColor.toCompose()
  return remember(this, paints, tint) { OwnIcons.get(this, paints, tint) }
}

/** An icon outside the host's icon groups renders a neutral placeholder, never a crash. */
@OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)
internal fun namedIcon(name: String): ImageVector = IconRegistry.resolve(name)
  ?: Icons.Filled.Info.also {
    // An icon that could not be read has been reported by the decoder, with the reason.
    if (name != dev.keliver.compose.ui.graphics.vector.ImageVectorCodec.UNREADABLE) {
      reportMismatchOnce("icon ${wireName(name)}: not in this host's icon groups; a placeholder instead")
    }
  }

/**
 * Host-owned state (§10): the real ScrollState lives where the scroll modifier renders (Compose's own
 * `rememberScrollState` saves its position). Each new command from the guest runs once: a command
 * carries its guest state's id and a sequence, and `CommandLedger` keeps the last sequence run per guest
 * state, so a host state made fresh under a live guest (a hoisted state across an `if`, a changed
 * modifier chain, a replayed frame) does not run it again. The effect is keyed on both, so swapping two
 * guest states whose sequences are equal still runs the new one's command. A wire without a state id
 * falls back to the id saved beside the state.
 */
@Composable
@RedwoodCodegenApi
public fun K_ScrollStateWire.toCompose(): ScrollState {
  // Keyed: two guest states that take turns in this place are two real states, each with its own position.
  val own = key(stateId) { rememberScrollState(initial) }
  // §45.9: every place that takes the guest's state shares one real state, as in Compose.
  val state = if (stateId == 0) own else sharedScrollState(stateId, own)
  var ran by rememberSaveable { mutableIntStateOf(0) }
  val command = command
  LaunchedEffect(stateId, command?.id) {
    if (command == null) return@LaunchedEffect
    if (stateId == 0) {
      if (command.id == ran) return@LaunchedEffect
      ran = command.id
    } else if (!dev.keliver.compose.remote.CommandLedger.claim(stateId, command.id)) {
      return@LaunchedEffect
    }
    if (command.animated) state.animateScrollTo(command.value) else state.scrollTo(command.value)
  }
  return state
}

/**
 * Host-owned state (§10): the real LazyListState lives where the list renders; each new scroll
 * command from the guest runs once on it, as the scroll modifier's do: `CommandLedger` keeps the last
 * sequence run per guest state id, so a subtree recreated from saved state (a lazy item, a back-stack
 * entry, a recreated activity) or made fresh under a live guest keeps the position the user scrolled
 * to instead of running the guest's last command again. The effect is keyed on the state id and the
 * sequence. A wire without a state id falls back to the id saved beside the state.
 */
@Composable
internal fun K_LazyListStateWire.toCompose(): LazyListState {
  // A kept (prepared) kind entry's list starts again at the wire's initial position at each visit: the entry is parked, not
  // disposed, so a state that outlived the park would open the next item where the last one was left. Null outside a kind's entry.
  // §45.9: another turn is another guest state on this list, and starts where that one was (its start position counts for the visit
  // it came in; the next visit starts at the initial one).
  val visit = LocalEntryVisit.current
  val state = key(turn) {
    val shownIn = remember { visit }
    key(visit) {
      val index = if (visit == shownIn) startIndex else initialIndex
      val offset = if (visit == shownIn) startOffset else initialOffset
      // A negative index or offset throws in Compose's list state.
      rememberLazyListState(index.coerceAtLeast(0), offset.coerceAtLeast(0))
    }
  }
  var ran by rememberSaveable { mutableIntStateOf(0) }
  val command = command
  LaunchedEffect(stateId, command?.id) {
    if (command == null) return@LaunchedEffect
    if (stateId == 0) {
      if (command.id == ran) return@LaunchedEffect
      ran = command.id
    } else if (!dev.keliver.compose.remote.CommandLedger.claim(stateId, command.id)) {
      return@LaunchedEffect
    }
    val index = command.index.coerceAtLeast(0)
    if (command.animated) state.animateScrollToItem(index, command.offset) else state.scrollToItem(index, command.offset)
  }
  return state
}

/** A border: solid, or made by the real `*Defaults` factory the guest recorded a call to. */
@Composable
@RedwoodCodegenApi
public fun K_BorderStroke.toCompose(): BorderStroke =
  call?.let { c -> if (c.up == 0) defaultsBorderStroke(c) else atPlace(c.up, "a border") { defaultsBorderStroke(c) } }
    ?: brush.let { b -> if (b is dev.keliver.compose.ui.graphics.SolidColor) BorderStroke(width.toCompose(), color.toCompose()) else BorderStroke(width.toCompose(), b.toCompose()) }

/** An icon's vector painter or a colour painter (the painters a guest can describe, §6). */
@Composable
@RedwoodCodegenApi
public fun K_Painter.toCompose(): Painter = when (this) {
  is K_VectorPainter -> rememberVectorPainter(image.toCompose())
  is K_ColorPainter -> ColorPainter(color.toCompose())
  is K_HostPainter -> HostResources.painter(name)
  is K_BundledPicturePainter -> bundledPicture(this)
  else -> ColorPainter(Color.Unspecified)
}

@Composable
@RedwoodCodegenApi
public fun K_ColorFilter.toCompose(): ColorFilter = ColorFilter.tint(color.toCompose(), blendMode.toCompose())

internal fun K_BlendMode.toCompose(): BlendMode = when (this) {
  K_BlendMode.Clear -> BlendMode.Clear
  K_BlendMode.Src -> BlendMode.Src
  K_BlendMode.Dst -> BlendMode.Dst
  K_BlendMode.SrcOver -> BlendMode.SrcOver
  K_BlendMode.DstOver -> BlendMode.DstOver
  K_BlendMode.DstIn -> BlendMode.DstIn
  K_BlendMode.SrcOut -> BlendMode.SrcOut
  K_BlendMode.DstOut -> BlendMode.DstOut
  K_BlendMode.SrcAtop -> BlendMode.SrcAtop
  K_BlendMode.DstAtop -> BlendMode.DstAtop
  K_BlendMode.Xor -> BlendMode.Xor
  K_BlendMode.Plus -> BlendMode.Plus
  K_BlendMode.Modulate -> BlendMode.Modulate
  K_BlendMode.Screen -> BlendMode.Screen
  K_BlendMode.Overlay -> BlendMode.Overlay
  K_BlendMode.Darken -> BlendMode.Darken
  K_BlendMode.Lighten -> BlendMode.Lighten
  K_BlendMode.ColorDodge -> BlendMode.ColorDodge
  K_BlendMode.ColorBurn -> BlendMode.ColorBurn
  K_BlendMode.Hardlight -> BlendMode.Hardlight
  K_BlendMode.Softlight -> BlendMode.Softlight
  K_BlendMode.Difference -> BlendMode.Difference
  K_BlendMode.Exclusion -> BlendMode.Exclusion
  K_BlendMode.Multiply -> BlendMode.Multiply
  K_BlendMode.Hue -> BlendMode.Hue
  K_BlendMode.Saturation -> BlendMode.Saturation
  K_BlendMode.Color -> BlendMode.Color
  K_BlendMode.Luminosity -> BlendMode.Luminosity
  K_BlendMode.SrcIn -> BlendMode.SrcIn
  else -> unknownName("blend mode ${wireCode(value)}", BlendMode.SrcIn)
}

/** The guest passed an explicit `null` where Compose's default is not null (design §5). */
internal fun Any.isExplicitNull(): Boolean = when (this) {
  is DefaultsValue -> call.isExplicitNull
  is K_BorderStroke -> call?.isExplicitNull == true
  else -> false
}

/** MS4-08: the same for a painter (`AsyncImage(fallback = null)`); public for the renderers of the groups based on core (coil). */
@OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)
@RedwoodCodegenApi
public fun K_Painter.isExplicitNull(): Boolean = this == K_Painter.ExplicitNull
