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

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp

/*
 * The numbers of a layout that are not a size: counts, fractions, and the lengths a widget of Compose's adds up, divides by or takes
 * twice. Compose throws on some while it composes or lays out, where nothing can catch it, or never ends. Each is kept to what Compose
 * can lay out, and reported once; every value Compose lays out in an ordinary screen stays as it is.
 */

/** More lines than any screen shows; a text's height is a line's times this. */
private const val MAX_LEAST_LINES = 1_000

/** A text's `minLines`, not over its [maxLines] (Compose refuses that). */
internal fun limitedMinLines(minLines: Int, maxLines: Int): Int {
  val kept = minLines.coerceIn(1, maxLines)
  if (kept <= MAX_LEAST_LINES) return kept
  reportMismatchOnce("a text of at least more than $MAX_LEAST_LINES lines; it is given the room of $MAX_LEAST_LINES")
  return MAX_LEAST_LINES
}

/** `fillParentMax*`: a part of the list's size, or some times it. */
internal fun Float.asParentFraction(): Float {
  if (this in 0f..10f) return this
  reportMismatchOnce("a fillParentMax fraction outside 0 to 10; the nearest is used")
  return if (isNaN()) 1f else coerceIn(0f, 10f)
}

/** A text's baseline shift, in heights of its font. */
internal fun Float.asBaselineShift(): Float {
  if (this in -10f..10f) return this
  reportMismatchOnce("a baseline shift of more than 10 times the text's size is limited to that")
  return coerceIn(-10f, 10f)
}

private fun Dp.within(least: Float, most: Float, what: String): Dp {
  if (value.isNaN() || value in least..most) return this
  reportMismatchOnce(what)
  return Dp(value.coerceIn(least, most))
}

/** The spacing of every `Arrangement.spacedBy`: a `Row` or a `Column` adds it up over its children. The lazy lists and grids take the same one. */
internal fun Dp.asSpacing(): Dp = within(-1_000f, 1_000f, "a spacing of more than 1000 dp is limited to that")

/** A segmented row's `space` is how far its buttons overlap; below zero, the gap between them, of which the buttons must be left some room. */
internal fun Dp.asSegmentedSpace(): Dp = within(-32f, 1_000f, "a segmented button row's space outside -32 to 1000 dp; the nearest is used")

internal fun Dp.asTabWidth(): Dp = within(0f, Float.POSITIVE_INFINITY, "a tab row's minTabWidth below 0; it is 0")

/** The padding before and after the tabs: below zero, together not more than one tab takes back. */
internal fun Dp.asTabRowEdge(minTabWidth: Dp): Dp {
  val tab = if (minTabWidth.value > 0f) minTabWidth.value else 0f
  return within(-tab / 2, Float.POSITIVE_INFINITY, "a tab row's edgePadding takes away more than a tab; it is limited to that")
}

/**
 * An app bar's `expandedHeight`, which Compose refuses below the collapsed one. An unspecified height is the bar's default ([expanded],
 * [collapsedByDefault]) before Compose compares them, and so it is here.
 */
internal fun Dp.notBelowCollapsed(collapsed: Dp, expanded: Dp, collapsedByDefault: Dp): Dp {
  val least = if (collapsed.value.isNaN()) collapsedByDefault else collapsed
  val asked = if (value.isNaN()) expanded else this
  if (asked.value >= least.value) return this
  reportMismatchOnce("an app bar's expandedHeight is less than its collapsedHeight; it is as high as that")
  return least
}

/**
 * The width of the items of a browse or an uncontained carousel. Compose lays out a width of 0 (a screen that measures first has it for
 * one frame) with an item or a few, but can run out of memory at a part of a dp.
 */
internal fun Dp.asCarouselItem(): Dp {
  if (value >= 1f || value == 0f) return this
  reportMismatchOnce("a carousel's item width below 1 dp; it is 0")
  return Dp(0f)
}

/** A hero carousel's `maxItemWidth`. Below 1 dp it shows nothing ([roomForItems]), and Compose must not work with it. */
internal fun Dp.asLargestCarouselItem(): Dp = if (value < 1f) Dp(1f) else this

/** A carousel's spacing may let its items overlap, by up to half of one; by 20 dp where the width of an item is left to Compose. */
internal fun Dp.asCarouselSpacing(item: Dp): Dp =
  within(-(if (item.value.isNaN()) 40f else item.value.coerceAtLeast(1f)) / 2, Float.POSITIVE_INFINITY, "a carousel's items overlap by more than half; they overlap by half")

internal fun Dp.asLeastSmallItem(): Dp {
  if (value >= 0f) return this
  reportMismatchOnce("a carousel's minSmallItemWidth below 0 or not given; it is 0")
  return Dp(0f)
}

/** [least]: the carousel's `minSmallItemWidth`, which Compose refuses above the most. */
internal fun Dp.asMostSmallItem(least: Dp): Dp {
  val from = if (least.value > 0f) least.value else 0f
  if (!(value < from)) return this
  reportMismatchOnce("a carousel's maxSmallItemWidth is less than its minSmallItemWidth; it is as wide as that")
  return Dp(from)
}

/**
 * Every carousel's, all of which take a content padding. Compose cannot lay one out whose padding, before or after, is as wide as the
 * carousel, which is known only when it is measured, nor a hero carousel whose `maxItemWidth` ([largestItem]) is less than 1 dp: it
 * takes the room it is given and shows nothing. Equal for equal values, so a new composition alone measures nothing again.
 */
internal fun Modifier.roomForItems(padding: PaddingValues, largestItem: Dp = Dp.Unspecified): Modifier = this then RoomForItems(padding, largestItem)

private data class RoomForItems(private val padding: PaddingValues, private val largestItem: Dp) : ModifierNodeElement<RoomForItemsNode>() {
  override fun create() = RoomForItemsNode(padding, largestItem)

  override fun update(node: RoomForItemsNode) {
    node.padding = padding
    node.largestItem = largestItem
  }
}

private class RoomForItemsNode(var padding: PaddingValues, var largestItem: Dp) :
  Modifier.Node(),
  LayoutModifierNode {
  override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
    val widest = maxOf(padding.calculateStartPadding(layoutDirection).roundToPx(), padding.calculateEndPadding(layoutDirection).roundToPx())
    val padded = widest > 0 && widest >= constraints.maxWidth
    val noItem = largestItem.value < 1f
    if (!padded && !noItem) {
      val placeable = measurable.measure(constraints)
      return layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
    // No width, of the carousel or of its largest item, is no mistake: a screen that measures first has it for one frame.
    if (constraints.maxWidth > 0 && largestItem.value != 0f) {
      reportMismatchOnce(
        if (noItem) {
          "a hero carousel's maxItemWidth is below 1 dp; nothing is shown"
        } else {
          "a carousel's contentPadding is as wide as the carousel, so it has no room for an item; nothing is shown"
        },
      )
    }
    return layout(if (constraints.hasBoundedWidth) constraints.maxWidth else constraints.minWidth, constraints.minHeight) {}
  }
}

private fun reportNoCells() =
  reportMismatchOnce("a grid's spacing below 0 takes away its cells; it has one cell to a line")

/**
 * Compose's cells of a width, which divide a line by the width and the spacing together. Where a spacing below zero leaves nothing of
 * that, one cell, as Compose's `Adaptive` has where it leaves less than nothing. [fixed]: the cell keeps its width.
 */
internal data class SpacedCells(private val cells: GridCells, private val width: Dp, private val fixed: Boolean) : GridCells {
  override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
    val cell = width.roundToPx()
    if (cell + spacing > 0) return with(cells) { calculateCrossAxisCellSizes(availableSize, spacing) }
    reportNoCells()
    return listOf(if (fixed) minOf(cell, availableSize) else availableSize)
  }
}

/** As [SpacedCells], for a staggered grid. */
internal data class SpacedStaggeredCells(private val cells: StaggeredGridCells, private val width: Dp, private val fixed: Boolean) : StaggeredGridCells {
  override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): IntArray {
    val cell = width.roundToPx()
    if (cell + spacing > 0) return with(cells) { calculateCrossAxisCellSizes(availableSize, spacing) }
    reportNoCells()
    return intArrayOf(if (fixed) minOf(cell, availableSize) else availableSize)
  }
}
