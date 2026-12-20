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
package dev.keliver.compose.internal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.text.KeyboardActionScope
import dev.keliver.compose.foundation.text.KeyboardActions
import dev.keliver.compose.foundation.text.input.KeyboardActionHandler
import dev.keliver.compose.ui.text.input.ImeAction
import dev.keliver.compose.wire.ImeActionCode
import dev.keliver.compose.wire.KeyboardActionsWire

/**
 * MS4-17d (docs/COMPOSE_GENERATOR_DESIGN.md §30): a text field's IME-action handlers bound to its widget. The
 * generated stub sends [wire] (which actions have a handler, and the default actions asked for) and takes the
 * host's event ([onEvent], the action the field ran). Reading [wire] reads the request count, so a handler that
 * asks for Compose's default recomposes the stub and the request reaches the host.
 */
@Stable
public class KeyboardActionBinding internal constructor() {
  internal var actions: KeyboardActions? = null
  internal var handler: KeyboardActionHandler? = null
  private var requests by mutableIntStateOf(0)
  private var requested by mutableIntStateOf(ImeActionCode.NONE)

  public val wire: KeyboardActionsWire
    get() {
      val a = actions
      val handled = when {
        a != null -> listOf(a.onDone, a.onGo, a.onNext, a.onPrevious, a.onSearch, a.onSend)
          .withIndex().sumOf { (code, f) -> if (f != null) ImeActionCode.bit(code) else 0 }
        handler != null -> ImeActionCode.ALL
        else -> 0
      }
      return KeyboardActionsWire(handled, requests, requested)
    }

  private fun request(code: Int) {
    if (code == ImeActionCode.NONE) return
    requested = code
    requests++
  }

  /** The host's field ran the IME action [code]: the guest's handler for it runs. */
  public fun onEvent(code: Int) {
    actions?.let { a ->
      val f = when (code) {
        ImeActionCode.DONE -> a.onDone
        ImeActionCode.GO -> a.onGo
        ImeActionCode.NEXT -> a.onNext
        ImeActionCode.PREVIOUS -> a.onPrevious
        ImeActionCode.SEARCH -> a.onSearch
        ImeActionCode.SEND -> a.onSend
        else -> null
      }
      f?.invoke(
        object : KeyboardActionScope {
          override fun defaultKeyboardAction(imeAction: ImeAction) = request(codeOf(imeAction))
        },
      )
    }
    // Compose does not tell a handler which action ran; `performDefaultAction` is the field's own action, which the
    // host knows and runs (ALL: "whatever the field's action is").
    handler?.onKeyboardAction { request(ImeActionCode.ALL) }
  }

  private fun codeOf(imeAction: ImeAction): Int = when (imeAction) {
    ImeAction.Done -> ImeActionCode.DONE
    ImeAction.Go -> ImeActionCode.GO
    ImeAction.Next -> ImeActionCode.NEXT
    ImeAction.Previous -> ImeActionCode.PREVIOUS
    ImeAction.Search -> ImeActionCode.SEARCH
    ImeAction.Send -> ImeActionCode.SEND
    // Default, None and Unspecified have no default behaviour in Compose.
    else -> ImeActionCode.NONE
  }
}

/** The binding of a `String` field's `keyboardActions` (the generated stubs call this). */
@Composable
public fun rememberKeyboardActionsBinding(actions: KeyboardActions): KeyboardActionBinding =
  remember { KeyboardActionBinding() }.also { it.actions = actions }

/** The binding of a `TextFieldState` field's `onKeyboardAction` (the generated stubs call this). */
@Composable
public fun rememberKeyboardActionHandlerBinding(handler: KeyboardActionHandler?): KeyboardActionBinding =
  remember { KeyboardActionBinding() }.also { it.handler = handler }
