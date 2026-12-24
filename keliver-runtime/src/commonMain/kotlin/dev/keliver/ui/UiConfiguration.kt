/*
 * Copyright (C) 2022 Square, Inc.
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
package dev.keliver.ui

import dev.drewhamilton.poko.Poko
import kotlinx.serialization.Serializable

@Serializable
@Poko
public class UiConfiguration(
  /**
   * True if the device is configured to use a dark color palette.
   */
  public val darkMode: Boolean = false,

  /**
   * The insets of the host window, independent of where the Redwood composition is positioned
   * within it. The Redwood composition is not responsible for consuming these insets.
   */
  @get:Deprecated("obsoleted by viewInsets")
  public val safeAreaInsets: Margin = Margin.Zero,

  /**
   * The insets of the viewport that the composition is responsible for consuming.
   *
   * This may be zero if the host view isn't attached to a view hierarchy and therefore doesn't
   * know its insets.
   *
   * See https://developer.android.com/develop/ui/views/layout/edge-to-edge
   */
  public val viewInsets: Margin = Margin.Zero,

  /**
   * The size of the viewport into which the composition is rendering. This could be as lage as the
   * entire screen or as small as an individual view within a larger native screen.
   *
   * This does not offer any information on the size of the individual composables which are
   * rendering within the composition, but is the frame into which they will render. The root
   * composable if stretching to fill the viewport will match this size.
   *
   * A null viewport size indicates it has not been resolved yet.
   */
  public val viewportSize: Size? = null,
  /**
   * The density of the display. This can be used to convert [Dp] within other properties back to
   * raw pixels, if needed.
   */
  public val density: Double = 1.0,
  /**
   * The device's layout direction. This defines whether `Start` alignment means left (as in
   * [LayoutDirection.Ltr]) or right (as in [LayoutDirection.Rtl]), and conversely whether `End`
   * alignment means right or left.
   */
  public val layoutDirection: LayoutDirection = LayoutDirection.Ltr,
  /**
   * The host's theme as numbers, for a guest that reads a theme value (docs/COMPOSE_GENERATOR_DESIGN.md §44).
   * Null from a host without `keliver.themeSnapshot@1`.
   */
  public val theme: ThemeSnapshot? = null,
  /**
   * The host's font scale: `LocalDensity.current.fontScale` (the user's text size setting; 1 is the default size). It
   * makes the guest's `LocalDensity.current.fontScale` and the `sp` conversions (`TextUnit.toPx()`, `Dp.toSp()`) the host's,
   * as `density` does for `dp`. A host that does not send it (one built before this field) leaves 1.0, which is the
   * default size, and a guest built before it never reads it.
   */
  public val fontScale: Double = 1.0,
  /**
   * The device's languages as BCP 47 tags (`hi-IN`), the preferred one first: what the guest's `Locale.current`,
   * `LocaleList.current` and `LocalLocale.current` read. Empty from a host that does not send them (one built before this
   * field): the guest then reads the undetermined language `und`.
   */
  public val languageTags: List<String> = emptyList(),
  /**
   * The device's 12 or 24-hour setting: true for 24 hours. Null when the host does not know it (a host built before this
   * field, a desktop, a browser). Compose has no common name for it, so a guest reads it here:
   * `UiConfiguration.current.is24Hour`.
   */
  public val is24Hour: Boolean? = null,
  /**
   * The host's `MotionDurationScale` (Android's "animator duration scale" and "remove animations" settings): what the
   * duration of an animation is multiplied by. The guest's own `Animatable` runs at it, as Compose's does: 0 ends an animation
   * at its first frame. The animations the host runs (`animate*AsState`, transitions) follow the setting themselves. 1, the
   * normal speed, from a host that does not send it.
   */
  public val motionDurationScale: Double = 1.0,
) {
  public fun copy(
    darkMode: Boolean = this.darkMode,
    safeAreaInsets: Margin = this.safeAreaInsets,
    viewInsets: Margin = this.viewInsets,
    viewportSize: Size? = this.viewportSize,
    density: Double = this.density,
    layoutDirection: LayoutDirection = this.layoutDirection,
    theme: ThemeSnapshot? = this.theme,
    fontScale: Double = this.fontScale,
    languageTags: List<String> = this.languageTags,
    is24Hour: Boolean? = this.is24Hour,
    motionDurationScale: Double = this.motionDurationScale,
  ): UiConfiguration = UiConfiguration(
    darkMode = darkMode,
    safeAreaInsets = safeAreaInsets,
    viewInsets = viewInsets,
    viewportSize = viewportSize,
    density = density,
    layoutDirection = layoutDirection,
    theme = theme,
    fontScale = fontScale,
    languageTags = languageTags,
    is24Hour = is24Hour,
    motionDurationScale = motionDurationScale,
  )

  /**
   * The constructor of 0.4.1, before [theme] and the fields after it existed. Hidden from source, kept in the binary so that a host
   * compiled against 0.4.1 still links.
   */
  @Deprecated("Binary compatibility with 0.4.1; use the constructor with theme.", level = DeprecationLevel.HIDDEN)
  public constructor(
    darkMode: Boolean = false,
    safeAreaInsets: Margin = Margin.Zero,
    viewInsets: Margin = Margin.Zero,
    viewportSize: Size? = null,
    density: Double = 1.0,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
  ) : this(darkMode, safeAreaInsets, viewInsets, viewportSize, density, layoutDirection, null, 1.0, emptyList(), null, 1.0)

  /** `copy` of 0.4.1, before [theme] and the fields after it existed: hidden from source, kept in the binary. */
  @Deprecated("Binary compatibility with 0.4.1; use copy with theme.", level = DeprecationLevel.HIDDEN)
  public fun copy(
    darkMode: Boolean = this.darkMode,
    safeAreaInsets: Margin = this.safeAreaInsets,
    viewInsets: Margin = this.viewInsets,
    viewportSize: Size? = this.viewportSize,
    density: Double = this.density,
    layoutDirection: LayoutDirection = this.layoutDirection,
  ): UiConfiguration = copy(
    darkMode = darkMode,
    safeAreaInsets = safeAreaInsets,
    viewInsets = viewInsets,
    viewportSize = viewportSize,
    density = density,
    layoutDirection = layoutDirection,
    theme = theme,
    fontScale = fontScale,
    languageTags = languageTags,
    is24Hour = is24Hour,
    motionDurationScale = motionDurationScale,
  )

  public companion object
}
