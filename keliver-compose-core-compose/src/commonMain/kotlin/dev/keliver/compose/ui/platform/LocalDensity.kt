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
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.hostDensity
import dev.keliver.compose.hostFontScale
import dev.keliver.compose.ui.unit.Density

/**
 * `LocalDensity.current` (design §46): the host's density and font scale, as `UiConfiguration` carries them. `with(LocalDensity.current)
 * { 8.dp.toPx() }`, `.density` and `.fontScale` are the host's numbers (the guest composes again when the user changes the display size or
 * the text size); the `sp` conversions are compile errors with their reason (the host may scale text non-linearly).
 *
 * Not a `ProvidableCompositionLocal`: a guest that provided its own density would change only what the guest reads, never what the host
 * lays out, which Compose's `provides` does. `provides` is a compile error that says so.
 */
@OptIn(RedwoodCodegenApi::class)
public object LocalDensity {
  public val current: Density
    @Composable get() = HostReadDensity(hostDensity, hostFontScale)

  @Deprecated(
    "Keliver: a guest cannot provide a density: the host lays the screen out at its own, so a provided one would change only what the guest reads. " +
      "Convert with the host's (`with(LocalDensity.current) { … }`) or use `dp`.",
    level = DeprecationLevel.ERROR,
  )
  public infix fun provides(value: Any?): Nothing = throw UnsupportedOperationException()
}

/**
 * The host's density and font scale as a VALUE, as Compose's `Density` is: a change of either gives a different instance (equality
 * on the two numbers), so `remember(density) { with(density) { 8.dp.toPx() } }` computes again. Built from the two snapshot reads in
 * [LocalDensity.current], so the composable that reads it composes again when they change.
 */
private data class HostReadDensity(
  override val density: Float,
  override val fontScale: Float,
) : Density
