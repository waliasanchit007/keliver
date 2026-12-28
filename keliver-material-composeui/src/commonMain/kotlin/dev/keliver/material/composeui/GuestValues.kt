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
package dev.keliver.material.composeui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The guest's numbers reach these renderers as it sent them. Compose throws on some of them while it composes, lays out or draws,
 * where nothing catches it and the app ends; a faulty guest must at most draw its own screen wrong. These keep them in range, with the
 * limits core's renderers have (core composeui's `LimitedSizes.kt`, calls composeui's `LimitedLengths.kt`).
 */

/**
 * A distance Compose needs at least 0 (a corner, a padding, a border): a negative one is 0. At most [MAX_GUEST_DISTANCE_DP], which on
 * both sides (a padding) is within the 262,142 pixels `Constraints` holds of one axis at any density up to 5.
 */
internal val Int.guestDistance: Dp get() = coerceIn(0, MAX_GUEST_DISTANCE_DP).dp

/** About twenty screens, core's limit for a length. */
internal const val MAX_GUEST_DISTANCE_DP = 25_000

/**
 * A width or height, at most [MAX_GUEST_SIZE_DP]. One that large fits a layout only with a small other axis: give it with [guestWidth],
 * [guestHeight] or [guestSquare], which limit the other axis to what fits.
 */
internal val Int.guestSize: Dp get() = coerceIn(0, MAX_GUEST_SIZE_DP).dp

/** Core's longest size: 250,000 pixels at density 5, under the 262,142 `Constraints` holds of one axis. */
internal const val MAX_GUEST_SIZE_DP = 50_000

/**
 * A thickness (a divider's): at most [MAX_GUEST_THICKNESS_DP], which at density 5 is 7,500 pixels, so any length fits beside it in
 * `Constraints` (at most 8,190 pixels beside the longest axis).
 */
internal val Int.guestThickness: Dp get() = coerceIn(0, MAX_GUEST_THICKNESS_DP).dp

internal const val MAX_GUEST_THICKNESS_DP = 1_500

/** A text size: 0 to [MAX_GUEST_FONT_SP], core's limit (a screen tall, for one line). Compose's layout throws on a larger one. */
internal val Int.guestFontSize: TextUnit get() = coerceIn(0, MAX_GUEST_FONT_SP).sp

internal const val MAX_GUEST_FONT_SP = 1_000

/** A grid's cells to a line: 1 to [MAX_GUEST_CELLS], core's limit. Compose makes an array of them while it measures. */
internal val Int.guestCells: Int get() = coerceIn(1, MAX_GUEST_CELLS)

internal const val MAX_GUEST_CELLS = 10_000

/** A repeated animation's length: Compose divides by it, so one of no length runs for one millisecond. */
internal val Int.guestDurationMillis: Int get() = coerceAtLeast(1)

/** A selected index among [count] (a tab row's): Compose looks it up among the tabs, so one out of range is the nearest. */
internal fun Int.guestIndexAmong(count: Int): Int = coerceIn(0, (count - 1).coerceAtLeast(0))

/** Compose's `width` of [widthDp] ([guestSize]), with the height beside it limited to what `Constraints` can hold with it. */
internal fun Modifier.guestWidth(widthDp: Int): Modifier {
  val width = widthDp.guestSize
  return besideWidth(width).width(width)
}

/** Compose's `height` of [heightDp] ([guestSize]), with the width beside it limited to what `Constraints` can hold with it. */
internal fun Modifier.guestHeight(heightDp: Int): Modifier {
  val height = heightDp.guestSize
  return besideHeight(height).height(height)
}

/** A square of [sizeDp] ([guestSize]); two very large axes cannot both be held, and the second is limited to what fits. */
internal fun Modifier.guestSquare(sizeDp: Int): Modifier = guestWidth(sizeDp).guestHeight(sizeDp)

/** At most this, a size is measured as Compose's modifier measures it, with nothing more: 7,500 pixels at density 5. */
private const val ORDINARY_DP = 1_500f

/** The most pixels beside [px] of the other axis: `Constraints` has 31 bits for the two, split 18+13, 16+15, 15+16 or 13+18. */
private fun roomBeside(px: Int): Int = when {
  px < 0x1FFF -> 0x3FFFE
  px < 0x7FFF -> 0xFFFE
  px < 0xFFFF -> 0x7FFE
  else -> 0x1FFE
}

private fun Int.fitted(beside: Int): Int {
  val room = roomBeside(beside)
  return if (this == Constraints.Infinity || this <= room) this else room
}

private fun Modifier.besideWidth(width: Dp): Modifier = if (width.value <= ORDINARY_DP) {
  this
} else {
  layout { measurable, given ->
    val asked = width.roundToPx().coerceAtMost(given.maxWidth)
    val placeable = measurable.measure(given.copy(minHeight = given.minHeight.fitted(asked), maxHeight = given.maxHeight.fitted(asked)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
  }
}

private fun Modifier.besideHeight(height: Dp): Modifier = if (height.value <= ORDINARY_DP) {
  this
} else {
  layout { measurable, given ->
    val asked = height.roundToPx().coerceAtMost(given.maxHeight)
    val placeable = measurable.measure(given.copy(minWidth = given.minWidth.fitted(asked), maxWidth = given.maxWidth.fitted(asked)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
  }
}
