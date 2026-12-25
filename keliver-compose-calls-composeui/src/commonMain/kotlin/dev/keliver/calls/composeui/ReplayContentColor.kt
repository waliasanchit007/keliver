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
package dev.keliver.calls.composeui

import androidx.compose.ui.graphics.Color

/** The content colour further out than the widget whose block is replayed (docs/COMPOSE_GENERATOR_DESIGN.md §51, "Places"). */
public interface OuterContentColor {
  /** The one [up] places further out; null when there is no such place. */
  public fun contentColor(up: Int): Color?
}

/**
 * The content colour a replay resolves `LocalContentColor.current` to (review of #576): a recorded draw, layer or semantics call that names
 * it crosses as a reference, because the colour is the one where the widget is (a Button's `onPrimary`, a Surface's `onSurface`, a value a
 * `CompositionLocalProvider` gave), which the guest's theme snapshot does not know. The draw, layer or semantics modifier reads
 * `LocalContentColor.current` in composition and replays its block inside [provide]; every colour the block decodes (a brush's, a tint's,
 * a text style's included) resolves the reference from it. A replay is synchronous and a block drawn inside another (`drawContent()`) sets
 * its own colour and restores the outer one, so the colour is the innermost modifier's.
 */
public object ReplayContentColor {
  @PublishedApi internal var active: Boolean = false

  @PublishedApi internal var color: Color = Color.Unspecified

  @PublishedApi internal var further: OuterContentColor? = null

  /**
   * Runs [block] with [content] as the colour `LocalContentColor.current` resolves to, then restores the outer one. [outer] answers for a
   * colour the block's author read further out than the widget.
   */
  public inline fun <R> provide(content: Color, outer: OuterContentColor?, block: () -> R): R {
    val wasActive = active
    val was = color
    val wasFurther = further
    active = true
    color = content
    further = outer
    try {
      return block()
    } finally {
      active = wasActive
      color = was
      further = wasFurther
    }
  }

  /** [color], or the one [up] places further out; an unknown place is reported once and is the widget's own. */
  internal fun at(up: Int): Color {
    if (up == 0) return color
    return further?.contentColor(up) ?: color.also {
      ScopeReplayMismatches.report("a LocalContentColor.current in a draw, layer or semantics block was read in a place that is not around the widget; the widget's own is used")
    }
  }
}
