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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * The text of a `TextField(value: String, onValueChange)` (MS4-17, review H1 and N1), kept on the host.
 *
 * Compose's `String` overload draws `value` and applies the next keystroke to what it draws, so a value that comes
 * back a message later loses keystrokes (type `a` then `b` before the guest answers: the guest sees `"a"`, then
 * `"b"`) and resets the IME's composing region. The guest always answers a message later, so the renderers (the
 * config key `reconcileStringValue`) call the `TextFieldValue` overload with this instead.
 *
 * **The guest acknowledges.** The guest's wrapper counts the value-change events its handler has run (`answered`)
 * and sends the count with `value`, so the guest redraws, and the host learns it answered, even when the handler
 * left the state as it was (a digits filter, a length cap, `onValueChange = {}`). The host counts the text changes
 * it sent ([sent]):
 *
 * - while `answered < sent` the guest has not handled the last keystroke: the local [TextFieldValue] (text,
 *   selection, composition) is kept, whatever the guest's `value` is, so typing faster than a round trip loses
 *   nothing and an echo of an older keystroke does not undo a newer one;
 * - once `answered >= sent` the guest's `value` is its answer to the last keystroke: when it differs from the local
 *   text it is adopted (a filter, a cap, an uppercase, a reset), the selection clamped (a caret at the end stays at
 *   the end) and the composition dropped; when it is equal the local value stays, composition included.
 *
 * Selection-only changes stay local and are not counted. A field that left the host's composition while the guest's
 * widget stayed (a lazy list item scrolled out and back) comes back with a new [ReconciledText] but the guest's
 * count went on: the count of [sent] starts at what the guest had already answered (`initialAnswered`), so the
 * first keystroke is not taken for one the guest has handled (review R1). `answered >= sent` (not `==`) is for a
 * guest that has answered events this host object never sent.
 */
internal class ReconciledText(initial: String, initialAnswered: Int = 0) {
  private var tick by mutableIntStateOf(0)
  private var local = TextFieldValue(initial)

  /** The text changes sent to the guest, counted from what it had already answered when this object was made. */
  private var sent = initialAnswered

  /** Where the text goes: the guest's `onValueChange`, current as of the last composition. */
  private var send: (String) -> Unit = {}

  /** The value the field draws for the guest's [guest] text and [answered] count. Reads [tick], so typing recomposes. */
  fun current(guest: String, answered: Int, onValueChange: (String) -> Unit): TextFieldValue {
    tick
    send = onValueChange
    sync(guest, answered)
    return local
  }

  /** What the field calls for each change: the keystroke, a selection move, the IME's composing region. */
  val onValueChange: (TextFieldValue) -> Unit = { new ->
    val textChanged = new.text != local.text
    local = new
    if (textChanged) {
      sent++
      send(new.text)
    }
    tick++
  }

  /** The text changes not yet handled by the guest, as of [answered] (for tests). */
  internal fun unanswered(answered: Int): Int = (sent - answered).coerceAtLeast(0)

  internal fun sync(guest: String, answered: Int) {
    if (answered < sent) return
    if (guest != local.text) adopt(guest)
  }

  private fun adopt(guest: String) {
    val old = local.selection
    val caretAtEnd = old.collapsed && old.end >= local.text.length
    val selection = if (caretAtEnd) {
      TextRange(guest.length)
    } else {
      TextRange(old.start.coerceAtMost(guest.length), old.end.coerceAtMost(guest.length))
    }
    // The composition is the old text's: it does not apply to the guest's.
    local = TextFieldValue(guest, selection)
  }
}

/** The reconciled text of a `String` field the renderer draws ([ReconciledText]). */
@Composable
internal fun rememberReconciledText(value: String, answered: Int, onValueChange: (String) -> Unit): ReconciledFieldValue {
  val text = remember { ReconciledText(value, answered) }
  return ReconciledFieldValue(text.current(value, answered, onValueChange), text.onValueChange)
}

/** What the renderer passes to the `TextFieldValue` overload: the generated code reads `value` and `onValueChange`. */
internal class ReconciledFieldValue(val value: TextFieldValue, val onValueChange: (TextFieldValue) -> Unit)
