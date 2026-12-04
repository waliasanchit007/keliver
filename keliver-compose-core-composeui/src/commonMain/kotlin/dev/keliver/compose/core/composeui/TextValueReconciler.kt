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
 * The text of a `TextField(value: String, onValueChange)` (MS4-17, H1), kept on the host.
 *
 * Compose's `String` overload draws `value` and applies the next keystroke to what it draws, so a value that comes
 * back a message later loses keystrokes (type `a` then `b` before the guest answers: the guest sees `"a"`, then
 * `"b"`) and resets the IME's composing region on every redraw. The guest always answers a message later, so the
 * renderers (the config key `reconcileStringValue`) call the `TextFieldValue` overload with this instead:
 *
 * - the user's typing updates the local [TextFieldValue] (text, selection, composition) at once;
 * - each text change goes to the guest, and the text sent is remembered, in order ([pending]);
 * - a guest value equal to a pending one is an echo: it and every older one are dropped from [pending] and the local
 *   value is kept (so the composition survives, and a newer keystroke is not undone);
 * - a guest value that differs from every pending one, and from the previous guest value, is the guest's own change
 *   (a filter, an uppercase, a reset): it is adopted, the selection is clamped, and [pending] is cleared.
 *
 * A guest that **refuses** a change by leaving its value as it was sends no value, so there is nothing to tell the
 * host: the typed text stays on screen (docs/COMPOSE_GENERATOR_DESIGN.md §25). Selection-only changes stay local.
 */
internal class ReconciledText(initial: String) {
  private var tick by mutableIntStateOf(0)
  private var local = TextFieldValue(initial)
  private var lastGuest = initial
  private val pending = ArrayDeque<String>()

  /** Where the text goes: the guest's `onValueChange`, current as of the last composition. */
  private var send: (String) -> Unit = {}

  /** The value the field draws for the guest's [guest] text: reconciled by [sync]. Reads [tick], so typing recomposes. */
  fun current(guest: String, onValueChange: (String) -> Unit): TextFieldValue {
    tick
    send = onValueChange
    sync(guest)
    return local
  }

  /** What the field calls for each change: the keystroke, a selection move, the IME's composing region. */
  val onValueChange: (TextFieldValue) -> Unit = { new ->
    val textChanged = new.text != local.text
    local = new
    if (textChanged) {
      pending.addLast(new.text)
      send(new.text)
    }
    tick++
  }

  /** The texts sent and not yet echoed, oldest first (for tests). */
  internal val pendingTexts: List<String> get() = pending.toList()

  internal fun sync(guest: String) {
    val changed = guest != lastGuest
    lastGuest = guest
    // A recomposition with the guest's old value (an unrelated property changed): nothing arrived. The pending texts
    // stay: their echoes are still on the way (a stale one is dropped by the next match).
    if (!changed) return
    val index = pending.indexOf(guest)
    if (index >= 0) {
      repeat(index + 1) { pending.removeFirst() }
      return
    }
    if (guest == local.text) {
      pending.clear()
      return
    }
    adopt(guest)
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
    pending.clear()
  }
}

/** The reconciled text of a `String` field the renderer draws ([ReconciledText]). */
@Composable
internal fun rememberReconciledText(value: String, onValueChange: (String) -> Unit): ReconciledFieldValue {
  val text = remember { ReconciledText(value) }
  return ReconciledFieldValue(text.current(value, onValueChange), text.onValueChange)
}

/** What the renderer passes to the `TextFieldValue` overload: the generated code reads `value` and `onValueChange`. */
internal class ReconciledFieldValue(val value: TextFieldValue, val onValueChange: (TextFieldValue) -> Unit)
