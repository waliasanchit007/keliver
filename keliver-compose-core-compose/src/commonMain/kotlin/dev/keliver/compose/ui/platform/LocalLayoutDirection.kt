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
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.LocalHostLayoutDirection
import dev.keliver.compose.ui.unit.LayoutDirection
import dev.keliver.ui.LayoutDirection as HostLayoutDirection

/**
 * `LocalLayoutDirection.current`: the host's layout direction where it shows the guest's content, as `UiConfiguration.layoutDirection`
 * carries it. The reader is composed again when it changes.
 *
 * Not a `ProvidableCompositionLocal`: a guest that provided its own would change only what the guest reads, never how the host lays
 * out, which Compose's `provides` does. `provides` is a compile error that says so.
 */
@OptIn(RedwoodCodegenApi::class)
public object LocalLayoutDirection {
  public val current: LayoutDirection
    @Composable @ReadOnlyComposable
    get() = if (LocalHostLayoutDirection.current == HostLayoutDirection.Rtl) LayoutDirection.Rtl else LayoutDirection.Ltr

  @Deprecated(
    "Keliver: a guest cannot provide a layout direction: the host lays the screen out in its own, so a provided one would change only what the " +
      "guest reads. Provide it in the host app, around the content.",
    level = DeprecationLevel.ERROR,
  )
  public infix fun provides(value: Any?): Nothing = throw UnsupportedOperationException()
}
