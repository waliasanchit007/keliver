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
package dev.keliver.activity.compose

import androidx.compose.runtime.Composable
import dev.keliver.compose.BackHandler as KeliverBackHandler

/**
 * As `androidx.activity.compose.BackHandler`: [onBack] runs when the user goes back, while [enabled]. The last enabled handler
 * composed wins, a new [onBack] is used without registering again, and a handler that leaves the composition is removed. It is
 * [dev.keliver.compose.BackHandler], which the host routes from its own back dispatcher (`androidx.activity`'s on Android), so a
 * screen of a retained back stack does not take a press while it is hidden.
 */
@Composable
public fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
  KeliverBackHandler(enabled = enabled, onBack = onBack)
}
