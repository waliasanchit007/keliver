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
package dev.keliver.compose.core.composeui.samples.guest

import androidx.compose.runtime.Composable
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Box
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.items
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.dp

// MS4-20c's `animateItem` samples (docs/COMPOSE_GENERATOR_DESIGN.md §36.2): the native copy differs only in its imports.

/** The list at each step: 0 the start, 1 an item added at the top, 2 an item removed from the middle, 3 the rest moved. */
private val orders = listOf(
  listOf(1, 2, 3, 4),
  listOf(5, 1, 2, 3, 4),
  listOf(5, 1, 3, 4),
  listOf(4, 3, 1, 5),
)

private fun colorOf(id: Int): Color = when (id % 5) {
  0 -> Color(0xFF6750A4)
  1 -> Color(0xFF7D5260)
  2 -> Color(0xFF386A20)
  3 -> Color(0xFF3366CC)
  else -> Color(0xFFCC6633)
}

/** `animateItem()` with Compose's default specs. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimateItemDefaultPanel(step: Int) {
  LazyColumn(Modifier.size(200.dp, 240.dp)) {
    items(orders[step], key = { it }) { id -> Box(Modifier.animateItem().size(200.dp, 40.dp).background(colorOf(id))) }
  }
}

/** All three specs given, each a different tween (fade in 300 ms, placement 150, fade out 450), so a swap of two specs differs. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimateItemSpecsPanel(step: Int) {
  LazyColumn(Modifier.size(200.dp, 240.dp)) {
    items(orders[step], key = { it }) { id ->
      Box(
        Modifier
          .animateItem(fadeInSpec = tween(300), placementSpec = tween(150), fadeOutSpec = tween(450))
          .size(200.dp, 40.dp)
          .background(colorOf(id)),
      )
    }
  }
}

/** An explicit `null` for both fades (no fade in, no fade out), a tween for the placement. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimateItemNullFadesPanel(step: Int) {
  LazyColumn(Modifier.size(200.dp, 240.dp)) {
    items(orders[step], key = { it }) { id ->
      Box(
        Modifier
          .animateItem(fadeInSpec = null, placementSpec = tween(300), fadeOutSpec = null)
          .size(200.dp, 40.dp)
          .background(colorOf(id)),
      )
    }
  }
}

/** An explicit `null` for the placement (an item jumps to its place), Compose's fades. */
@Suppress("ktlint:compose:modifier-missing-check")
@Composable
fun AnimateItemNullPlacementPanel(step: Int) {
  LazyColumn(Modifier.size(200.dp, 240.dp)) {
    items(orders[step], key = { it }) { id ->
      Box(Modifier.animateItem(placementSpec = null).size(200.dp, 40.dp).background(colorOf(id)))
    }
  }
}
