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
package dev.keliver.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.compositionLocalWithComputedDefaultOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import dev.keliver.RedwoodCodegenApi
import dev.keliver.ui.LayoutDirection
import dev.keliver.ui.Margin
import dev.keliver.ui.Size
import dev.keliver.ui.UiConfiguration
import dev.keliver.ui.dp

/**
 * Provide various configurations of the UI.
 * This value will be bound automatically.
 * Custom values should only be provided into a composition for testing purposes!
 *
 * @see UiConfiguration.Companion.current
 */
public val LocalUiConfiguration: ProvidableCompositionLocal<UiConfiguration> =
  compositionLocalOf {
    throw AssertionError("UiConfiguration was not provided!")
  }

/**
 * Expose various configuration properties of the host.
 *
 * @see UiConfiguration
 */
@Suppress("unused") // Emulating a CompositionLocal.
public val UiConfiguration.Companion.current: UiConfiguration
  @Composable
  @ReadOnlyComposable
  get() = LocalUiConfiguration.current

/**
 * The insets of the viewport that the composition is not safe for content because it is obscured
 * by the system.
 *
 * To avoid double-consuming insets, consume them using [ConsumeInsets].
 */
public val LocalViewInsets: ProvidableCompositionLocal<Margin> =
  compositionLocalWithComputedDefaultOf {
    LocalUiConfiguration.currentValue.viewInsets
  }

/**
 * Consume [LocalViewInsets] for the execution of [block]. This will consume all available insets
 * unless [maximumValue] is set.
 *
 * The parameter to [block] is the actual insets that were consumed.
 *
 * Note that this function **does not** apply to the code preceding or following the caller, so it
 * is possible for insets to be consumed multiple times. In layouts like `Box`, this may be the
 * desired behavior.
 */
@Composable
public fun ConsumeInsets(
  maximumValue: Margin? = null,
  block: @Composable (Margin) -> Unit,
) {
  val previous = LocalViewInsets.current

  val consumed: Margin
  val updated: Margin
  if (maximumValue != null) {
    consumed = previous.coerceAtMost(maximumValue)
    updated = previous - consumed
  } else {
    consumed = previous
    updated = Margin.Zero
  }

  CompositionLocalProvider(LocalViewInsets provides updated) {
    block(consumed)
  }
}

private fun Margin.coerceAtMost(maximumValue: Margin): Margin {
  return Margin(
    start = start.value.coerceAtMost(maximumValue.start.value).dp,
    end = end.value.coerceAtMost(maximumValue.end.value).dp,
    top = top.value.coerceAtMost(maximumValue.top.value).dp,
    bottom = bottom.value.coerceAtMost(maximumValue.bottom.value).dp,
  )
}

private val hostDensityState = mutableFloatStateOf(1f)

/**
 * The host's `LocalDensity.density`, as `UiConfiguration.density` carries it (the host sets one from the other), kept as
 * snapshot state by the composition so a per-frame lambda made outside composition (`Modifier.offset { 8.dp.roundToPx() }`,
 * MS4-51b slice 2b, docs/COMPOSE_GENERATOR_DESIGN.md §37.2) converts units at the host's scale and is probed again when it
 * changes. 1 until a composition has set it. Only the composition writes it (tests set it).
 *
 * @suppress For generated code usage only.
 */
@RedwoodCodegenApi
public var hostDensity: Float
  get() = hostDensityState.floatValue
  set(value) {
    if (hostDensityState.floatValue != value) hostDensityState.floatValue = value
  }

private val hostFontScaleState = mutableFloatStateOf(1f)

/**
 * The host's `LocalDensity.current.fontScale`, as `UiConfiguration.fontScale` carries it: snapshot state, as [hostDensity] is, so a
 * guest that reads `LocalDensity.current.fontScale` (or a per-frame lambda that does) is composed (probed) again when the user changes
 * the text size. 1 until a composition has set it. Only the composition writes it (tests set it).
 *
 * @suppress For generated code usage only.
 */
@RedwoodCodegenApi
public var hostFontScale: Float
  get() = hostFontScaleState.floatValue
  set(value) {
    if (hostFontScaleState.floatValue != value) hostFontScaleState.floatValue = value
  }

private val hostLanguageTagsState = mutableStateOf<List<String>>(emptyList())

/**
 * The device's languages, as `UiConfiguration.languageTags` carries them (design §47): snapshot state, as [hostDensity] is, because
 * Compose's `Locale.current` is read outside composition too. Empty until a composition has set it. Only the composition writes it
 * (tests set it).
 *
 * @suppress For generated code usage only.
 */
@RedwoodCodegenApi
public var hostLanguageTags: List<String>
  get() = hostLanguageTagsState.value
  set(value) {
    if (hostLanguageTagsState.value != value) hostLanguageTagsState.value = value
  }

private val hostMotionDurationScaleState = mutableFloatStateOf(1f)

/**
 * The host's `MotionDurationScale`, as `UiConfiguration.motionDurationScale` carries it (design §47): what the guest's own
 * `Animatable` multiplies a duration by, read at every frame, as Compose's does. 1 until a composition has set it, and for a value
 * that is no scale (negative, not a number). Only the composition writes it (tests set it).
 *
 * @suppress For generated code usage only.
 */
@RedwoodCodegenApi
public var hostMotionDurationScale: Float
  get() = hostMotionDurationScaleState.floatValue
  set(value) {
    val scale = if (value >= 0f && value < Float.POSITIVE_INFINITY) value else 1f
    if (hostMotionDurationScaleState.floatValue != scale) hostMotionDurationScaleState.floatValue = scale
  }

private val hostLayoutDirectionState = mutableStateOf(LayoutDirection.Ltr)

/**
 * The host's layout direction, as `UiConfiguration.layoutDirection` carries it: snapshot state, as [hostDensity] is, for a plain function
 * that cannot read a composition local (`Modifier.absolutePadding(left = …)` is start or end by it). The composition that builds the
 * modifier is composed again when it changes. Only the composition writes it (tests set it).
 *
 * @suppress For generated code usage only.
 */
@RedwoodCodegenApi
public var hostLayoutDirection: LayoutDirection
  get() = hostLayoutDirectionState.value
  set(value) {
    if (hostLayoutDirectionState.value != value) hostLayoutDirectionState.value = value
  }

/**
 * [UiConfiguration.darkMode], [UiConfiguration.layoutDirection] and [UiConfiguration.viewportSize] of this composition, each a local
 * of its own: what `isSystemInDarkTheme()`, `LocalLayoutDirection`, `LocalWindowInfo` and `LocalConfiguration` of the generated API
 * read. A host may send a configuration per frame while the keyboard moves (its insets), and a screen that reads one of these at its
 * root must not compose again for that: a reader is composed again only when the value it reads changes. The composition provides
 * them; where nothing does (a test that provides [LocalUiConfiguration] alone), each is read from the configuration.
 *
 * @suppress For generated code usage only.
 */
@RedwoodCodegenApi
public val LocalHostDarkMode: ProvidableCompositionLocal<Boolean> =
  compositionLocalWithComputedDefaultOf { LocalUiConfiguration.currentValue.darkMode }

/** @suppress For generated code usage only. See [LocalHostDarkMode]. */
@RedwoodCodegenApi
public val LocalHostLayoutDirection: ProvidableCompositionLocal<LayoutDirection> =
  compositionLocalWithComputedDefaultOf { LocalUiConfiguration.currentValue.layoutDirection }

/** @suppress For generated code usage only. See [LocalHostDarkMode]. Null where the host sends none; the Compose hosts send the window's until the content is measured. */
@RedwoodCodegenApi
public val LocalHostViewportSize: ProvidableCompositionLocal<Size?> =
  compositionLocalWithComputedDefaultOf { LocalUiConfiguration.currentValue.viewportSize }

private operator fun Margin.minus(other: Margin): Margin {
  return Margin(
    start = (start.value - other.start.value).dp,
    end = (end.value - other.end.value).dp,
    top = (top.value - other.top.value).dp,
    bottom = (bottom.value - other.bottom.value).dp,
  )
}
