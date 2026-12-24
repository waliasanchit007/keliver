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
package dev.keliver.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.LocalLocaleList

/**
 * The settings of the device that a Compose host sends its guest in `UiConfiguration` beside the density and the insets
 * (docs/COMPOSE_GENERATOR_DESIGN.md §47): what the host's own Compose reads, so a guest reads what a native screen would.
 */
public class DeviceSettings internal constructor(
  /** `LocalLocaleList.current` as BCP 47 tags, the preferred language first (`UiConfiguration.languageTags`). */
  public val languageTags: List<String>,
  /** The device's 12 or 24-hour setting; null where the platform has none (`UiConfiguration.is24Hour`). */
  public val is24Hour: Boolean?,
  /**
   * The `MotionDurationScale` this composition's own animations run at (`UiConfiguration.motionDurationScale`): 0 when the user
   * turned animations off. 1 where Compose has none.
   */
  public val motionDurationScale: Double,
)

/** The device's settings; the caller composes again when they change. */
@Composable
public fun deviceSettings(): DeviceSettings {
  // The composition's effect context holds the element that Compose's own `Animatable` reads (Android's window recomposer
  // puts the "animator duration scale" setting there, as snapshot state).
  val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
  return DeviceSettings(
    languageTags = LocalLocaleList.current.map { it.toLanguageTag() },
    is24Hour = is24HourClock(),
    motionDurationScale = motion.toDouble(),
  )
}

/** The device's 12 or 24-hour setting, or null where the platform has none. */
@Composable
internal expect fun is24HourClock(): Boolean?
