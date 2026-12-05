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
package dev.keliver.compose.foundation.text

import androidx.compose.runtime.Stable
import dev.keliver.compose.ui.text.input.ImeAction

/**
 * The guest's `androidx.compose.foundation.text.KeyboardActions` (MS4-17d, docs/COMPOSE_GENERATOR_DESIGN.md §30):
 * what a `String` text field does when the IME's action button is pressed. The handlers run in the guest, a
 * message after the press; the host's field runs Compose's own action for an action this has no handler for,
 * as Compose does. Equal when every handler is the same lambda, as Compose's.
 */
@Stable
public class KeyboardActions(
  public val onDone: (KeyboardActionScope.() -> Unit)? = null,
  public val onGo: (KeyboardActionScope.() -> Unit)? = null,
  public val onNext: (KeyboardActionScope.() -> Unit)? = null,
  public val onPrevious: (KeyboardActionScope.() -> Unit)? = null,
  public val onSearch: (KeyboardActionScope.() -> Unit)? = null,
  public val onSend: (KeyboardActionScope.() -> Unit)? = null,
) {
  override fun equals(other: Any?): Boolean = other is KeyboardActions &&
    onDone === other.onDone &&
    onGo === other.onGo &&
    onNext === other.onNext &&
    onPrevious === other.onPrevious &&
    onSearch === other.onSearch &&
    onSend === other.onSend

  override fun hashCode(): Int = listOf(onDone, onGo, onNext, onPrevious, onSearch, onSend).hashCode()

  public companion object {
    /** No handler: the host's field runs Compose's own action for every IME action. */
    @Stable
    public val Default: KeyboardActions = KeyboardActions()
  }
}

/** One handler for every IME action, as Compose's `KeyboardActions(onAny)`. */
public fun KeyboardActions(onAny: KeyboardActionScope.() -> Unit): KeyboardActions =
  KeyboardActions(onDone = onAny, onGo = onAny, onNext = onAny, onPrevious = onAny, onSearch = onAny, onSend = onAny)

/**
 * The guest's `androidx.compose.foundation.text.KeyboardActionScope`. [defaultKeyboardAction] asks the host's field
 * for Compose's own behaviour for [imeAction] (`Next` and `Previous` move the focus, `Done` hides the keyboard;
 * the others do nothing, as in Compose). It runs a message later, after the handler has returned.
 */
public interface KeyboardActionScope {
  public fun defaultKeyboardAction(imeAction: ImeAction)
}
