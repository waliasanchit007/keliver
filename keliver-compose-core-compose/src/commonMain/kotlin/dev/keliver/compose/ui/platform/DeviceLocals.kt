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
package dev.keliver.compose.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import dev.keliver.compose.LocalUiConfiguration
import dev.keliver.compose.ui.text.intl.Locale
import dev.keliver.compose.ui.text.intl.LocaleList
import dev.keliver.compose.ui.unit.LayoutDirection
import dev.keliver.ui.LayoutDirection as HostLayoutDirection

/*
 * Compose's `LocalLocale`, `LocalLocaleList` and `LocalLayoutDirection` (docs/COMPOSE_GENERATOR_DESIGN.md §47): the host's own, as
 * `UiConfiguration` carries them. A guest reads them; it cannot provide them, for LocalDensity's reason (the host lays out and draws
 * the text), and `provides` says so.
 */

/** `LocalLocale.current`: the device's preferred language. */
public object LocalLocale {
  public val current: Locale
    @Composable @ReadOnlyComposable
    get() = Locale.current

  @Deprecated(NO_PROVIDES_LOCALE, level = DeprecationLevel.ERROR)
  public infix fun provides(value: Any?): Nothing = throw UnsupportedOperationException()
}

/** `LocalLocaleList.current`: the device's languages, the preferred one first. */
public object LocalLocaleList {
  public val current: LocaleList
    @Composable @ReadOnlyComposable
    get() = LocaleList.current

  @Deprecated(NO_PROVIDES_LOCALE, level = DeprecationLevel.ERROR)
  public infix fun provides(value: Any?): Nothing = throw UnsupportedOperationException()
}

/** `LocalLayoutDirection.current`: the direction the host lays the screen out in. */
public object LocalLayoutDirection {
  public val current: LayoutDirection
    @Composable @ReadOnlyComposable
    get() = if (LocalUiConfiguration.current.layoutDirection == HostLayoutDirection.Rtl) LayoutDirection.Rtl else LayoutDirection.Ltr

  @Deprecated(
    "Keliver: a guest cannot provide a layout direction: the host lays the screen out in its own, so a provided one would change only what " +
      "the guest reads. Use absoluteOffset, or order the children of a Row yourself.",
    level = DeprecationLevel.ERROR,
  )
  public infix fun provides(value: Any?): Nothing = throw UnsupportedOperationException()
}

private const val NO_PROVIDES_LOCALE =
  "Keliver: a guest cannot provide a locale: the host draws the text in its own, so a provided one would change only what the guest reads. " +
    "Set `localeList` in a TextStyle to draw a text for another language."
