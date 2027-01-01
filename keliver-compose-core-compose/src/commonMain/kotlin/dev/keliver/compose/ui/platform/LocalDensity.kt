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

package dev.keliver.compose.ui.platform

import androidx.compose.runtime.Composable
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.hostDensity
import dev.keliver.compose.hostFontScale
import dev.keliver.compose.material3.GuestThemeScope
import dev.keliver.compose.material3.HostProvidedValue
import dev.keliver.compose.ui.unit.Density
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * `LocalDensity.current` (design §46): the host's density and font scale, as `UiConfiguration` carries them, or what the nearest
 * `LocalDensity provides …` around this call gave. `with(LocalDensity.current) { 8.dp.toPx() }`, `.density` and `.fontScale` are the
 * numbers the host lays this part out with (the guest composes again when the user changes the display size or the text size); the `sp`
 * conversions are compile errors with their reason (the host may scale text non-linearly).
 *
 * [provides] goes to `CompositionLocalProvider`, as in Compose, and the HOST provides the density too (§61): everything below is measured
 * with it. It is not a `ProvidableCompositionLocal`: provided by the guest's own runtime alone it would change only what the guest reads.
 */
@OptIn(RedwoodCodegenApi::class)
public object LocalDensity {
  public val current: Density
    @Composable get() = GuestThemeScope.density ?: Density(hostDensity, hostFontScale)

  /** `CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale.coerceAtMost(1.2f))) { … }`. */
  public infix fun provides(value: Density): HostProvidedValue = GuestThemeScope.provideDensity(value)
}
