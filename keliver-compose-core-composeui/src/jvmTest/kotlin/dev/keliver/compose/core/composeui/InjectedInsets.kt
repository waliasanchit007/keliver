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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets

/** The window's insets a test makes the host report, in pixels. */
internal class InjectedInsets(val top: Int, val bottom: Int, val left: Int, val right: Int, val ime: Int)

/** Provides [insets] as the platform's own window insets, so Compose's `WindowInsets.statusBars`, `ime` and the rest read them. */
@OptIn(InternalComposeUiApi::class)
@Composable
internal fun WithInjectedInsets(insets: InjectedInsets, content: @Composable () -> Unit) {
  CompositionLocalProvider(
    LocalPlatformWindowInsets provides object : PlatformWindowInsets {
      override val statusBars: PlatformInsets get() = PlatformInsets(top = insets.top)
      override val navigationBars: PlatformInsets get() = PlatformInsets(bottom = insets.bottom)
      override val ime: PlatformInsets get() = PlatformInsets(bottom = insets.ime)
      override val displayCutout: PlatformInsets get() = PlatformInsets(left = insets.left, right = insets.right)
    },
    content,
  )
}
