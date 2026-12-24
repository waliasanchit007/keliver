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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-17d (docs/COMPOSE_GENERATOR_DESIGN.md §30): a text field's IME-action handlers, as they cross. The guest's
 * handlers (`KeyboardActions(onDone = { … })`, `onKeyboardAction = KeyboardActionHandler { … }`) stay in the guest;
 * the wire says which actions have one ([handled], a bit per [ImeActionCode]), and the widget's event
 * (`<parameter>Event`) carries the action the host's field ran. A handler that asks for Compose's own behaviour
 * (`defaultKeyboardAction(ImeAction.Next)`, `performDefaultAction()`) increments [defaultRequests] and names the
 * action in [defaultAction]; the host runs it on the field once per unseen request, a message after the event.
 *
 * Wire: `[handled, defaultRequests, defaultAction]`, an array, and not a data class (no `copy`, no `componentN`), so a
 * field can be appended after the freeze: keep this three-argument constructor then as a secondary one (it is in the
 * API dumps), and let a newer host read the new element with `getOrNull(3)` so it accepts an older guest. An older
 * host reads the first three and ignores the rest.
 *
 * @form keyboard-actions v1
 */
@Immutable
@Serializable(with = KeyboardActionsWire.Codec::class)
public class KeyboardActionsWire(
  public val handled: Int = 0,
  public val defaultRequests: Int = 0,
  public val defaultAction: Int = ImeActionCode.NONE,
) {
  override fun equals(other: Any?): Boolean = other is KeyboardActionsWire &&
    other.handled == handled &&
    other.defaultRequests == defaultRequests &&
    other.defaultAction == defaultAction

  override fun hashCode(): Int = 31 * (31 * handled + defaultRequests) + defaultAction
  override fun toString(): String = "KeyboardActionsWire($handled, $defaultRequests, $defaultAction)"

  @KeliverGeneratedApi
  public object Codec : JsonCodec<KeyboardActionsWire>("dev.keliver.compose.wire.KeyboardActionsWire") {
    override fun harmless(): KeyboardActionsWire = KeyboardActionsWire()
    override fun toJson(value: KeyboardActionsWire): JsonElement =
      JsonArray(listOf(JsonPrimitive(value.handled), JsonPrimitive(value.defaultRequests), JsonPrimitive(value.defaultAction)))

    override fun fromJson(json: JsonElement): KeyboardActionsWire {
      val a = json.jsonArray
      return KeyboardActionsWire(a[0].jsonPrimitive.int, a[1].jsonPrimitive.int, a[2].jsonPrimitive.int)
    }
  }
}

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
