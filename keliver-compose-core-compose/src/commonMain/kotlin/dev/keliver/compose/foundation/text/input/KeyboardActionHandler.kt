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
package dev.keliver.compose.foundation.text.input

/**
 * The guest's `androidx.compose.foundation.text.input.KeyboardActionHandler` (MS4-17d,
 * docs/COMPOSE_GENERATOR_DESIGN.md §30): what a `TextFieldState` field does when the IME's action button is
 * pressed, instead of its own action. It runs in the guest, a message after the press. [onKeyboardAction]'s
 * `performDefaultAction` asks the host's field for its own action (the focus moves on `Next`, the keyboard hides
 * on `Done`); that runs a message later, after the handler has returned.
 */
public fun interface KeyboardActionHandler {
  public fun onKeyboardAction(performDefaultAction: () -> Unit)
}
