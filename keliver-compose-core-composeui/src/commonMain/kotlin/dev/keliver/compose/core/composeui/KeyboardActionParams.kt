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

import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.input.ImeAction
import dev.keliver.compose.wire.ImeActionCode
import dev.keliver.compose.wire.KeyboardActionsWire

/**
 * MS4-17d (docs/COMPOSE_GENERATOR_DESIGN.md §30): a `String` field's `keyboardActions` on the host. A handler for
 * each action the guest handles ([KeyboardActionsWire.handled]) sends the action's code to the guest ([send], the
 * widget's event); an action the guest does not handle has no handler, so Compose runs its own, as it does for
 * `KeyboardActions.Default`. Each increment of [KeyboardActionsWire.defaultRequests] (the guest's handler called
 * `defaultKeyboardAction`) runs Compose's default for the action it names, on the scope of the last action, after
 * the frame that carried it. The same `KeyboardActions` while the handled actions are the same, so a guest's new
 * lambdas do not recompose the field. Not sent (a guest from before MS4-17d): `KeyboardActions.Default`.
 */
@Composable
internal fun rememberHostKeyboardActions(wire: KeyboardActionsWire?, send: (Int) -> Unit): KeyboardActions {
  val latestSend by rememberUpdatedState(send)
  val last = remember { LastScope() }
  val handled = wire?.handled ?: 0
  val actions = remember(handled) {
    if (handled == 0) {
      KeyboardActions.Default
    } else {
      fun on(code: Int): (KeyboardActionScope.() -> Unit)? = if (handled and ImeActionCode.bit(code) == 0) {
        null
      } else {
        {
          last.scope = this
          latestSend(code)
        }
      }
      KeyboardActions(
        onDone = on(ImeActionCode.DONE),
        onGo = on(ImeActionCode.GO),
        onNext = on(ImeActionCode.NEXT),
        onPrevious = on(ImeActionCode.PREVIOUS),
        onSearch = on(ImeActionCode.SEARCH),
        onSend = on(ImeActionCode.SEND),
      )
    }
  }
  RunDefaultRequests(wire, last) { code -> imeActionOf(code)?.let { last.scope?.defaultKeyboardAction(it) } }
  return actions
}

/**
 * U76: whether the guest's handler of this key may empty the field, so that an empty text after it is a clear (`TextFieldMachine`, rule 5): Send, Done, Go
 * and Search. Next and Previous go to another field.
 */
internal fun mayEmptyField(code: Int): Boolean = code != ImeActionCode.NEXT && code != ImeActionCode.PREVIOUS

/**
 * MS4-17d (§30): a `TextFieldState` field's `onKeyboardAction` on the host. With a guest handler (any bit of
 * [KeyboardActionsWire.handled]), Compose's `KeyboardActionHandler` sends the event (Compose does not tell a handler
 * which action ran, so neither does this: [ImeActionCode.NONE]) and keeps `performDefaultAction`; each increment of
 * [KeyboardActionsWire.defaultRequests] (the guest called it) runs it after the frame that carried it. Without one,
 * or not sent: null, so the field runs its own action.
 */
@Composable
internal fun rememberHostKeyboardActionHandler(wire: KeyboardActionsWire?, send: (Int) -> Unit): KeyboardActionHandler? {
  val latestSend by rememberUpdatedState(send)
  val last = remember { LastScope() }
  val handles = (wire?.handled ?: 0) != 0
  val handler = remember(handles) {
    if (!handles) {
      null
    } else {
      KeyboardActionHandler { performDefaultAction ->
        last.performDefault = performDefaultAction
        latestSend(ImeActionCode.NONE)
      }
    }
  }
  RunDefaultRequests(wire, last) { last.performDefault?.invoke() }
  return handler
}

/** What the field passed its last action's handler: Compose's defaults run on it (focus, keyboard). */
internal class LastScope {
  var scope: KeyboardActionScope? = null
  var performDefault: (() -> Unit)? = null

  /** The request count already run; the first one seen is never replayed (a guest's count from before this field). */
  var seen: Int = -1
}

@Composable
internal fun RunDefaultRequests(wire: KeyboardActionsWire?, last: LastScope, run: (code: Int) -> Unit) {
  val requests = wire?.defaultRequests ?: 0
  val action = wire?.defaultAction ?: ImeActionCode.NONE
  SideEffect {
    val before = last.seen
    last.seen = requests
    if (before < 0 || requests <= before) return@SideEffect
    // One run per unseen request. The wire names the last requested action only, so requests of one guest frame
    // for different actions all run that one (design §30). At most MAX_DEFAULT_REQUESTS a frame: the count is the
    // guest's, and each run is real focus or keyboard work on the UI thread, where the guest's time limit does not reach.
    val unseen = requests - before
    if (unseen > MAX_DEFAULT_REQUESTS) {
      reportMismatchOnce("more keyboard default actions in one frame than a user can ask for; $MAX_DEFAULT_REQUESTS are run")
    }
    repeat(minOf(unseen, MAX_DEFAULT_REQUESTS)) { run(action) }
  }
}

/** A user presses a keyboard's action key a few times a second at most, and a guest frame is one host frame or a few. */
internal const val MAX_DEFAULT_REQUESTS = 8

/** The Compose action of a wire code, or null for one with no default behaviour. */
internal fun imeActionOf(code: Int): ImeAction? = when (code) {
  ImeActionCode.DONE -> ImeAction.Done
  ImeActionCode.GO -> ImeAction.Go
  ImeActionCode.NEXT -> ImeAction.Next
  ImeActionCode.PREVIOUS -> ImeAction.Previous
  ImeActionCode.SEARCH -> ImeAction.Search
  ImeActionCode.SEND -> ImeAction.Send
  else -> null
}
