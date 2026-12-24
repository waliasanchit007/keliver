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

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable

/**
 * activity-compose's own `BackHandler`, so a window's back goes where native Compose's goes: a dialog and a sheet are a
 * `ComponentDialog` with a dispatcher of its own, whose dismissal is older than this handler. Nothing where there is no owner.
 */
@Composable
internal actual fun WindowBackHandler(enabled: Boolean, onBack: () -> Unit) {
  if (LocalOnBackPressedDispatcherOwner.current == null) return
  BackHandler(enabled, onBack)
}
