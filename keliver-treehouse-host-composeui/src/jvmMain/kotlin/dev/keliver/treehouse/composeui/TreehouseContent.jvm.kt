/*
 * Copyright (C) 2023 Square, Inc.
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
package dev.keliver.treehouse.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.Size

internal actual fun platformScreenSize(): Size? = null

/**
 * The desktop has no system back. Tests provide a dispatcher that behaves as Android's does, so
 * [TreehouseContent]'s back gate is tested through its public API.
 */
internal val LocalDesktopBackDispatcher: ProvidableCompositionLocal<OnBackPressedDispatcher?> =
  staticCompositionLocalOf { null }

@Composable
internal actual fun platformOnBackPressedDispatcher(): OnBackPressedDispatcher {
  val provided = LocalDesktopBackDispatcher.current
  val none = remember {
    object : OnBackPressedDispatcher {
      override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable =
        object : Cancellable {
          override fun cancel() = Unit
        }
    }
  }
  return provided ?: none
}
