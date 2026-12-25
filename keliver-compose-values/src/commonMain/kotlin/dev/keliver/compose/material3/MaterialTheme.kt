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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.material3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.isSpecified
import dev.keliver.compose.ui.text.TextStyle
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.LocalPlace

/**
 * The guest's `MaterialTheme`. A screen that provides no theme gets the host's: every value is a reference the host resolves
 * under its own theme (docs/COMPOSE_GENERATOR_DESIGN.md §7). Inside `MaterialTheme(colorScheme = …) { }` these are what that call
 * was given, as in Compose (§51).
 */
public object MaterialTheme {
  public val colorScheme: ColorScheme
    @Composable @ReadOnlyComposable
    get() = LocalScopeColorScheme.current

  public val typography: Typography
    @Composable @ReadOnlyComposable
    get() = LocalScopeTypography.current

  public val shapes: Shapes
    @Composable @ReadOnlyComposable
    get() = LocalScopeShapes.current
}

/**
 * As `androidx.compose.material3.contentColorFor`: the theme's "on" colour for a theme colour
 * (`primary` → `onPrimary`), else `LocalContentColor.current` (see [ColorScheme.contentColorFor]). As a parameter's default
 * (`Surface`'s `contentColor`) the host evaluates it itself (design §5).
 */
@Composable
@ReadOnlyComposable
public fun contentColorFor(backgroundColor: Color): Color {
  val on = MaterialTheme.colorScheme.contentColorFor(backgroundColor)
  return if (on.isSpecified) on else LocalContentColor.current
}

private const val NO_DEFAULT = "Keliver: this local's value is the host's where the widget renders, so a guest cannot know whether one was already provided. Use `provides`."
private const val NO_COMPUTED = "Keliver: this local's value is the host's where the widget renders, so it cannot be computed in the guest from the one it replaces. Use `provides` with `.current`."

/**
 * `LocalTextStyle.current` is the host's text style of the place where it is READ, as in Compose: a style read outside a Button and used
 * inside it stays the outer one (docs/COMPOSE_GENERATOR_DESIGN.md §51, "Places"). A read of its fields answers what the enclosing
 * `ProvideTextStyle`, `LocalTextStyle provides …` or library slot gives.
 */
public object LocalTextStyle {
  public val current: TextStyle
    @Composable @ReadOnlyComposable
    get() = LocalPlace.current.textStyle(LocalScopeTypography.current)

  public infix fun provides(value: TextStyle): HostProvidedValue = HostProvidedValue(textStyle = value)

  @Deprecated(NO_DEFAULT, level = DeprecationLevel.ERROR)
  public infix fun providesDefault(value: TextStyle): Nothing = throw UnsupportedOperationException(NO_DEFAULT)

  @Deprecated(NO_COMPUTED, level = DeprecationLevel.ERROR)
  public infix fun providesComputed(compute: Any?): Nothing = throw UnsupportedOperationException(NO_COMPUTED)
}

/**
 * `LocalContentColor.current` is the host's content colour of the place where it is READ, as in Compose (§51, "Places"); inside
 * `CompositionLocalProvider(LocalContentColor provides …)` it is what was provided.
 */
public object LocalContentColor {
  public val current: Color
    @Composable @ReadOnlyComposable
    get() = LocalPlace.current.contentColor

  public infix fun provides(value: Color): HostProvidedValue = HostProvidedValue(contentColor = value)

  @Deprecated(NO_DEFAULT, level = DeprecationLevel.ERROR)
  public infix fun providesDefault(value: Color): Nothing = throw UnsupportedOperationException(NO_DEFAULT)

  @Deprecated(NO_COMPUTED, level = DeprecationLevel.ERROR)
  public infix fun providesComputed(compute: Any?): Nothing = throw UnsupportedOperationException(NO_COMPUTED)
}

/** As `androidx.compose.material3.LocalMinimumInteractiveComponentSize`: 48 dp unless this guest provided another (`Dp.Unspecified`: none). */
public object LocalMinimumInteractiveComponentSize {
  public val current: Dp
    @Composable @ReadOnlyComposable
    get() = LocalScopeMinimumSize.current

  public infix fun provides(value: Dp): HostProvidedValue = HostProvidedValue(minimumInteractiveComponentSize = value)

  @Deprecated(NO_DEFAULT, level = DeprecationLevel.ERROR)
  public infix fun providesDefault(value: Dp): Nothing = throw UnsupportedOperationException(NO_DEFAULT)

  @Deprecated(NO_COMPUTED, level = DeprecationLevel.ERROR)
  public infix fun providesComputed(compute: Any?): Nothing = throw UnsupportedOperationException(NO_COMPUTED)
}
