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

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import kotlin.math.roundToInt

/**
 * The guest's `androidx.compose.ui.unit.Density`: the receiver of a per-frame `Modifier.offset { … }` lambda (MS4-51b,
 * docs/COMPOSE_GENERATOR_DESIGN.md §37, §37.2), so a same-source `offset { IntOffset(8.dp.roundToPx(), 0) }` compiles.
 *
 * **Its members** are Compose's unit conversions at the HOST's density: [density] (`LocalDensity.current.density`, which the
 * host also gives the guest as `UiConfiguration.density`), `Dp.toPx()`, `Dp.roundToPx()`, `Int.toDp()` and `Float.toDp()`.
 * The probe of a per-frame lambda runs with the host's density, so a conversion becomes a constant of the form; a change of
 * the host's density (a window moved to another display) is a change of state the probe read, so the lambda is probed
 * again. [fontScale] is the host's, as `UiConfiguration.fontScale` carries it (a change of it is a change of state, as the density's is).
 * **The `sp` conversions do not compile:** the host may scale text non-linearly (Android 14 and later), so `sp * fontScale` is not
 * always the host's own number; they are `@Deprecated(level = ERROR)` members with Keliver's message rather than give a value the host would not.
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

  /** The host's font scale (the user's text size setting), as `UiConfiguration.fontScale` carries it. */
  public val fontScale: Float

  // The conversions between `sp` and pixels: named, so a user gets Keliver's reason and not "Unresolved reference". The host
  // may scale text non-linearly (Android 14 and later), so `sp * fontScale` is not the host's own number at every size.
  @Deprecated(SP_MESSAGE, level = DeprecationLevel.ERROR)
  public fun TextUnit.toPx(): Nothing = error(SP_MESSAGE)

  @Deprecated(SP_MESSAGE, level = DeprecationLevel.ERROR)
  public fun TextUnit.roundToPx(): Nothing = error(SP_MESSAGE)

  @Deprecated(SP_MESSAGE, level = DeprecationLevel.ERROR)
  public fun TextUnit.toDp(): Nothing = error(SP_MESSAGE)

  @Deprecated(SP_MESSAGE, level = DeprecationLevel.ERROR)
  public fun Dp.toSp(): Nothing = error(SP_MESSAGE)
}

/**
 * Compose's `Density(density, fontScale)`: a value, equal to another with the same two numbers, so `remember(density) { … }` computes again
 * when one changes. `CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(1.2f))) { … }` has the
 * host measure that part of the screen with it (docs/COMPOSE_GENERATOR_DESIGN.md §61).
 */
@Stable
public fun Density(density: Float, fontScale: Float = 1f): Density = DensityValue(density, fontScale)

@Immutable
private data class DensityValue(
  override val density: Float,
  override val fontScale: Float,
) : Density {
  override fun toString(): String = "Density(density=$density, fontScale=$fontScale)"
}

private const val SP_MESSAGE: String =
  "Keliver: the `sp` conversions (`TextUnit.toPx()`, `TextUnit.roundToPx()`, `TextUnit.toDp()`, `Dp.toSp()`) are not available: the host may scale " +
    "text non-linearly, so the guest cannot compute the host's own number from `fontScale`. Use `dp`, read `fontScale` (the host's scale), " +
    "or let a `Text` size itself in `sp`."
