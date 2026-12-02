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
package dev.keliver.compose.extras

import androidx.compose.runtime.Composable
import dev.keliver.compose.core.compose.ExtraSlotPlaceholder

/**
 * What a generated stub passes where Compose passes a composable to place (K8, MS4-09): the host
 * renders the real one (`BasicTextField`'s `innerTextField`) where this is. Not for screens: a screen
 * calls the `innerTextField` its `decorationBox` is given.
 */
@Composable
internal fun SlotPlaceholder(slot: String) {
  ExtraSlotPlaceholder(slot = slot)
}
