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

  /** Runs [block] with [content] as the colour `LocalContentColor.current` resolves to, then restores the outer one. */
  public inline fun <R> provide(content: Color, block: () -> R): R {
    val wasActive = active
    val was = color
    active = true
    color = content
    try {
      return block()
    } finally {
      active = wasActive
      color = was
    }
  }
}
