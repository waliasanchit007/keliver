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
package dev.keliver.compose.ui.unit

import kotlin.math.roundToInt

/**
 * The guest's `androidx.compose.ui.unit.Density`: the receiver of a per-frame `Modifier.offset { … }` lambda (MS4-51b,
 * docs/COMPOSE_GENERATOR_DESIGN.md §37, §37.2), so a same-source `offset { IntOffset(8.dp.roundToPx(), 0) }` compiles.
 *
 * **Its members** are Compose's unit conversions at the HOST's density: [density] (`LocalDensity.current.density`, which the
 * host also gives the guest as `UiConfiguration.density`), `Dp.toPx()`, `Dp.roundToPx()`, `Int.toDp()` and `Float.toDp()`.
 * The probe of a per-frame lambda runs with the host's density, so a conversion becomes a constant of the form; a change of
 * the host's density (a window moved to another display) is a change of state the probe read, so the lambda is probed
 * again. **`fontScale` and the `sp` conversions do not compile:** the guest does not know the host's font scale, so they are
 * `@Deprecated(level = ERROR)` members with Keliver's message rather than give a value the host would not.
 */
public interface Density {
  /** The host's density: pixels per `dp`. */
  public val density: Float

  /** `dp` in pixels, as Compose's `Density.toPx()`. */
  public fun Dp.toPx(): Float = value * density

  /** `dp` in whole pixels, as Compose's `Density.roundToPx()` (the nearest, ties up; `Int.MAX_VALUE` for infinity). */
  public fun Dp.roundToPx(): Int {
    val px = toPx()
    // Compose: `Dp.Unspecified` (NaN) is 0, not an exception.
    return if (px.isNaN()) {
      0
    } else if (px.isInfinite()) {
      Int.MAX_VALUE
    } else {
      px.roundToInt()
    }
  }

  /** Pixels in `dp`. */
  public fun Int.toDp(): Dp = Dp(this / density)

  /** Pixels in `dp`. */
  public fun Float.toDp(): Dp = Dp(this / density)

  // The conversions that need the host's font scale: named, so a user gets Keliver's reason and not "Unresolved reference".
  @Deprecated(FONT_SCALE_MESSAGE, level = DeprecationLevel.ERROR)
  public val fontScale: Nothing get() = error(FONT_SCALE_MESSAGE)

  @Deprecated(FONT_SCALE_MESSAGE, level = DeprecationLevel.ERROR)
  public fun TextUnit.toPx(): Nothing = error(FONT_SCALE_MESSAGE)

  @Deprecated(FONT_SCALE_MESSAGE, level = DeprecationLevel.ERROR)
  public fun TextUnit.roundToPx(): Nothing = error(FONT_SCALE_MESSAGE)

  @Deprecated(FONT_SCALE_MESSAGE, level = DeprecationLevel.ERROR)
  public fun Dp.toSp(): Nothing = error(FONT_SCALE_MESSAGE)
}

private const val FONT_SCALE_MESSAGE: String =
  "Keliver: `Density.fontScale` and the `sp` conversions (`TextUnit.toPx()`, `TextUnit.roundToPx()`, `Dp.toSp()`) are not available " +
    "in a per-frame lambda: the guest does not know the host's font scale. Use `dp`, or read the scale on the host."
