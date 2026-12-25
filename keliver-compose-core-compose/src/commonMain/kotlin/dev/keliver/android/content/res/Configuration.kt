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
package dev.keliver.android.content.res

import androidx.compose.runtime.Immutable

/**
 * What a guest has of Android's `android.content.res.Configuration`, as `LocalConfiguration.current` gives it: the size, the
 * orientation and the font scale. The size is that of the space the host gives the guest's content (`UiConfiguration.viewportSize`),
 * the screen's where the content fills it; the window's until the host has measured it. 0 only with a host that sends no size
 * (then [orientation] is [ORIENTATION_UNDEFINED]).
 *
 * The members a guest has no answer for are compile errors that name the way to it.
 */
@Immutable
public class Configuration internal constructor(
  public val screenWidthDp: Int,
  public val screenHeightDp: Int,
  public val fontScale: Float,
) {
  public val orientation: Int
    get() = when {
      screenWidthDp == 0 && screenHeightDp == 0 -> ORIENTATION_UNDEFINED
      screenWidthDp > screenHeightDp -> ORIENTATION_LANDSCAPE
      else -> ORIENTATION_PORTRAIT
    }

  @Deprecated("Keliver: the host does not send the smallest width of the screen. Use minOf(screenWidthDp, screenHeightDp).", level = DeprecationLevel.ERROR)
  public val smallestScreenWidthDp: Nothing get() = throw UnsupportedOperationException()

  @Deprecated("Keliver: use isSystemInDarkTheme() for the night mode; the host does not send the rest of uiMode.", level = DeprecationLevel.ERROR)
  public val uiMode: Nothing get() = throw UnsupportedOperationException()

  @Deprecated("Keliver: use LocalDensity.current.density (pixels per dp; densityDpi is 160 times it).", level = DeprecationLevel.ERROR)
  public val densityDpi: Nothing get() = throw UnsupportedOperationException()

  @Deprecated("Keliver: Android's LocaleList is not in a guest. Use LocalLocaleList.current of androidx.compose.ui.platform (the device's languages, the preferred one first).", level = DeprecationLevel.ERROR)
  public val locales: Nothing get() = throw UnsupportedOperationException()

  override fun equals(other: Any?): Boolean = other is Configuration &&
    other.screenWidthDp == screenWidthDp && other.screenHeightDp == screenHeightDp && other.fontScale == fontScale

  override fun hashCode(): Int = (screenWidthDp * 31 + screenHeightDp) * 31 + fontScale.hashCode()

  public companion object {
    public const val ORIENTATION_UNDEFINED: Int = 0
    public const val ORIENTATION_PORTRAIT: Int = 1
    public const val ORIENTATION_LANDSCAPE: Int = 2

    // Android's numbers, for a preview's `uiMode` (`@Preview(uiMode = Configuration.UI_MODE_NIGHT_YES)`). The guest's [uiMode]
    // stays an error: use `isSystemInDarkTheme()`.
    public const val UI_MODE_TYPE_MASK: Int = 0x0f
    public const val UI_MODE_TYPE_UNDEFINED: Int = 0x00
    public const val UI_MODE_TYPE_NORMAL: Int = 0x01
    public const val UI_MODE_NIGHT_MASK: Int = 0x30
    public const val UI_MODE_NIGHT_UNDEFINED: Int = 0x00
    public const val UI_MODE_NIGHT_NO: Int = 0x10
    public const val UI_MODE_NIGHT_YES: Int = 0x20
  }
}
