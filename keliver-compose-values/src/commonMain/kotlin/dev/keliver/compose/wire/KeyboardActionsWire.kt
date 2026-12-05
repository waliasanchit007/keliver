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
package dev.keliver.compose.wire

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/**
 * MS4-17d (docs/COMPOSE_GENERATOR_DESIGN.md §30): a text field's IME-action handlers, as they cross. The guest's
 * handlers (`KeyboardActions(onDone = { … })`, `onKeyboardAction = KeyboardActionHandler { … }`) stay in the guest;
 * the wire says which actions have one ([handled], a bit per [ImeActionCode]), and the widget's event
 * (`<parameter>Event`) carries the action the host's field ran. A handler that asks for Compose's own behaviour
 * (`defaultKeyboardAction(ImeAction.Next)`, `performDefaultAction()`) increments [defaultRequests] and names the
 * action in [defaultAction]; the host runs it on the field once per increment, a message after the event.
 */
@Immutable
@Serializable
public data class KeyboardActionsWire(
  val handled: Int = 0,
  val defaultRequests: Int = 0,
  val defaultAction: Int = ImeActionCode.NONE,
)

/** The IME actions a handler can be for, as the wire numbers them (a bit each in [KeyboardActionsWire.handled]). */
public object ImeActionCode {
  public const val NONE: Int = -1
  public const val DONE: Int = 0
  public const val GO: Int = 1
  public const val NEXT: Int = 2
  public const val PREVIOUS: Int = 3
  public const val SEARCH: Int = 4
  public const val SEND: Int = 5

  /** Every action, for `KeyboardActions(onAny = …)` and for a `KeyboardActionHandler`. */
  public const val ALL: Int = 0b111111

  public fun bit(code: Int): Int = if (code in DONE..SEND) 1 shl code else 0
}
