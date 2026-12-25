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
package dev.keliver.compose.foundation.layout

import androidx.compose.runtime.Stable
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.hostLayoutDirection
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.DpSize
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.dp
import dev.keliver.ui.LayoutDirection

/*
 * Compose's modifiers that are another modifier with its arguments arranged: the guest arranges them, so the host needs no
 * entry of its own for them (docs/COMPOSE_GENERATOR_DESIGN.md §53).
 */

/**
 * As Compose's `Modifier.absolutePadding`: [left] is left whatever the layout direction. The host pads start and end, which the guest
 * chooses by the host's direction; the composition that builds the modifier is composed again when the direction changes.
 *
 * Not `@Stable`, though Compose's is: Compose reads the direction at layout, this reads it here. With `@Stable` the compiler takes a call
 * with constant arguments for a constant and skips the composable it is given to when only the direction changed.
 */
@OptIn(RedwoodCodegenApi::class)
public fun Modifier.absolutePadding(left: Dp = 0.dp, top: Dp = 0.dp, right: Dp = 0.dp, bottom: Dp = 0.dp): Modifier =
  if (hostLayoutDirection == LayoutDirection.Rtl) {
    padding(start = right, top = top, end = left, bottom = bottom)
  } else {
    padding(start = left, top = top, end = right, bottom = bottom)
  }

/** As Compose's `Modifier.absoluteOffset(x, y)`: a positive [x] is to the right whatever the layout direction. */
@Stable
public fun Modifier.absoluteOffset(x: Dp = 0.dp, y: Dp = 0.dp): Modifier = absoluteOffset { IntOffset(x.roundToPx(), y.roundToPx()) }

/** As Compose's `Modifier.size(DpSize)`. */
@Stable
public fun Modifier.size(size: DpSize): Modifier = size(size.width, size.height)

/** As Compose's `Modifier.requiredSize(DpSize)`. */
@Stable
public fun Modifier.requiredSize(size: DpSize): Modifier = requiredSize(size.width, size.height)
