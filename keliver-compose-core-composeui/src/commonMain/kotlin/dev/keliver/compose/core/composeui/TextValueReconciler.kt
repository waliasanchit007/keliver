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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.launch

/**
 * The text of a `TextField(value: String, onValueChange)` (MS4-17, review H1 and N1) or of its `TextFieldValue` overload (U76), kept on the
 * host. The rules are [TextFieldMachine]'s; this is its place in a composition: recomposition, the guest's `onValueChange`, the frame.
 *
 * Compose's `String` overload draws `value` and applies the next keystroke to what it draws, so a value that comes
 * back a message later loses keystrokes (type `a` then `b` before the guest answers: the guest sees `"a"`, then
 * `"b"`) and resets the IME's composing region. The guest always answers a message later, so the renderers (the
 * config key `reconcileStringValue`) call the `TextFieldValue` overload with this instead.
 *
 * **The guest acknowledges.** The guest's wrapper counts the value-change events its handler has run (`answered`)
 * and sends the count with `value`, so the guest redraws, and the host learns it answered, even when the handler
 * left the state as it was (a digits filter, a length cap, `onValueChange = {}`).
 *
 * A `String` field reports text changes only: selection and composition stay on the host. A `TextFieldValue` field reports a change of text or
 * of the composing region at once (an IME's commit must reach the guest before its Send), and a change of selection alone (a caret move, a
 * drag) on a later frame, only the latest, and not while the guest has an unanswered event. What is held (that, or a merged text) goes
 * at once before anything else the field sends (a keyboard action, a modifier's event: [flushHeld]) and when the field leaves.
 *
 * The caret of a `String` field when the guest's text differs from what the user typed: at the end it stays at the end (`123456` formatted to
 * `12345-6`: after the 6; Compose keeps the offset, before the 6, and the next digit goes there), anywhere else it keeps its offset, as Compose's
 * does. One moved while the guest had not answered stays beside its character (rule 9).
 *
 * A field that left the host's composition while the guest's widget stayed (a lazy list item scrolled out and back) comes back with a new
 * object, but the guest's count went on: it starts at what the guest had already answered (`initialAnswered`), so the first keystroke
 * is not taken for one the guest has handled (review R1).
 */
internal class ReconciledText private constructor(
  initial: TextFieldValue,
  initialAnswered: Int,
  values: Boolean,
  private val frames: FrameScheduler,
) {
  /** A `String` field's (the text only crosses). [frames] times a merged text's send. */
  constructor(initial: String, initialAnswered: Int, frames: FrameScheduler) : this(TextFieldValue(initial), initialAnswered, false, frames)

  /** A `TextFieldValue` field's. [frames] times the coalesced selection reports and a merged text's send. */
  constructor(initial: TextFieldValue, initialAnswered: Int, frames: FrameScheduler) : this(initial, initialAnswered, true, frames)

  private val machine = TextFieldMachine(initial, initialAnswered, values)
  private var tick by mutableIntStateOf(0)
  private var flushScheduled = false

  /** The guest's `onValueChange`, current as of the last composition. */
  private var send: (TextFieldValue) -> Unit = {}

  /** The value the field draws for the guest's [guest] text and [answered] count. Reads [tick], so typing recomposes. */
  fun current(guest: String, answered: Int, onValueChange: (String) -> Unit): TextFieldValue =
    currentValue(TextFieldValue(guest), answered) { onValueChange(it.text) }

  /**
   * The value a `TextFieldValue` field draws for the guest's [guest] value and [answered] count. Reads [tick]. The only place where an answer changes
   * what is shown: what this returns is drawn, so the next key is typed into it.
   */
  fun currentValue(guest: TextFieldValue, answered: Int, onValueChange: (TextFieldValue) -> Unit): TextFieldValue {
    tick
    send = onValueChange
    machine.answer(answered, guest)
    if (machine.waiting) scheduleFlush()
    machine.settle()
    if (machine.waiting || machine.forgets) scheduleFlush()
    return machine.shown
  }

  /** What the field calls for each change: the keystroke, a selection move, the IME's composing region. */
  val onValueChange: (TextFieldValue) -> Unit = { new ->
    machine.edit(new).forEach { send(it) }
    if (machine.selectionHeld) scheduleFlush()
    tick++
  }

  /** [onValueChange] of a field that reports its text only (`BasicTextField(value: String)`): Compose keeps the caret, and this finds it. */
  val onTextChange: (String) -> Unit = { new -> onValueChange(TextFieldValue(new, TextRange(caretAfterEdit(machine.shown.text, new)))) }

  // The callback runs after its frame's recomposition: it sends what is held, and only asks for the recomposition that adopts an answer.
  private fun scheduleFlush() {
    if (flushScheduled) return
    flushScheduled = true
    frames.onNextFrame { nanos ->
      flushScheduled = false
      machine.frame(nanos).forEach { send(it) }
      if (machine.due) tick++
      if (machine.waiting || machine.forgets) scheduleFlush()
    }
  }

  /**
   * Sends what is held back now, whatever the guest has answered: before the field's other events and when it leaves. [action]: before a key of
   * the keyboard that may empty the field ([mayEmptyField]); a size, the focus or a key event of a modifier is not one.
   */
  fun flushHeld(action: Boolean) {
    machine.flush(action).forEach { send(it) }
    if (action && machine.forgets) scheduleFlush()
  }

  /** Whether a selection move waits to be sent (for tests). */
  internal val hasPendingSelection: Boolean get() = machine.selectionHeld

  /** Whether a coming frame can still change the field or send something (for tests). */
  internal val unsettled: Boolean get() = machine.waiting || machine.due

  /** The events not yet handled by the guest, as of [answered] (for tests). */
  internal fun unanswered(answered: Int): Int = (machine.sent - answered).coerceAtLeast(0)
}

/** The reconciled text of a `String` field the renderer draws ([ReconciledText]). */
@Composable
internal fun rememberReconciledText(value: String, answered: Int, onValueChange: (String) -> Unit): ReconciledFieldValue {
  val frames = rememberFrames()
  val text = remember { ReconciledText(value, answered, frames) }
  DisposableEffect(text) { onDispose { text.flushHeld(action = false) } }
  return ReconciledFieldValue(text.current(value, answered, onValueChange), text.onValueChange, text::flushHeld)
}

/**
 * The reconciled text of a field Compose has only with a `String` (`SearchBarDefaults.InputField(query, onQueryChange)`): Compose keeps the caret,
 * so when the guest's text differs from what the user typed the caret stays at its offset, also at the end, as in native Compose.
 */
@Composable
internal fun rememberReconciledString(value: String, answered: Int, onValueChange: (String) -> Unit): ReconciledFieldString {
  val frames = rememberFrames()
  val text = remember { ReconciledText(value, answered, frames) }
  DisposableEffect(text) { onDispose { text.flushHeld(action = false) } }
  return ReconciledFieldString(text.current(value, answered, onValueChange).text, text.onTextChange, text::flushHeld)
}

/** Where the caret is after the user made [new] of [old]: behind what was typed. Of the places a repeated letter allows, the last one. */
internal fun caretAfterEdit(old: String, new: String): Int {
  val shorter = minOf(old.length, new.length)
  var prefix = 0
  while (prefix < shorter && old[prefix] == new[prefix]) prefix++
  var suffix = 0
  while (suffix < shorter - prefix && old[old.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix++
  return new.length - suffix
}

/** The composition's frame clock as a [FrameScheduler]. */
@Composable
private fun rememberFrames(): FrameScheduler {
  val scope = rememberCoroutineScope()
  return remember(scope) {
    FrameScheduler { block ->
      scope.launch { block(withFrameNanos { it }) }
    }
  }
}

/**
 * The reconciled value of a `TextFieldValue` field the renderer draws (U76, [ReconciledText]). Annotations in the guest's text do not cross
 * (the wire is plain text), so a value is plain; the selection and composition are the user's while the guest has not answered.
 */
@Composable
internal fun rememberReconciledValue(value: TextFieldValue, answered: Int, onValueChange: (TextFieldValue) -> Unit): ReconciledFieldValue {
  val frames = rememberFrames()
  val text = remember { ReconciledText(value, answered, frames) }
  DisposableEffect(text) { onDispose { text.flushHeld(action = false) } }
  return ReconciledFieldValue(text.currentValue(value, answered, onValueChange), text.onValueChange, text::flushHeld)
}

/**
 * When the next frame is, and its time: the reconciler sends a held selection or a merged text then, and measures its waits by it (a test supplies
 * its own; the field's is the composition's frame clock).
 */
internal fun interface FrameScheduler {
  fun onNextFrame(block: (nanos: Long) -> Unit)
}

/** What the renderer passes to the `TextFieldValue` overload: the generated code reads `value`, `onValueChange` and `flush`. */
internal class ReconciledFieldValue(val value: TextFieldValue, val onValueChange: (TextFieldValue) -> Unit, val flush: (action: Boolean) -> Unit)

/** The same for a field that has only a `String` overload ([rememberReconciledString]). */
internal class ReconciledFieldString(val value: String, val onValueChange: (String) -> Unit, val flush: (action: Boolean) -> Unit)
