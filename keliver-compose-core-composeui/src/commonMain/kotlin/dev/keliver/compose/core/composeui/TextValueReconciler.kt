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
 * **The guest's own change while the user typed on** (U76, the chat case). The host keeps the text of each event it
 * sent, T(n). When the guest's value for `answered = n < sent` differs from T(n), the guest changed it (a clear on
 * send, a formatter, a rejected character): that change and the user's later typing are applied together
 * ([mergeTextChanges]) if they do not overlap, and the result is sent as the next event. Answers to events sent before
 * it are then stale (the guest will overwrite its state with them, then with the merged one) and are ignored. If they
 * overlap, the user's typing wins. A value that is an earlier text the guest had not shown before is a late echo (a
 * guest that applies the value a frame later), not a change.
 *
 * Selection-only changes stay local and are not counted. A field that left the host's composition while the guest's
 * widget stayed (a lazy list item scrolled out and back) comes back with a new [ReconciledText] but the guest's
 * count went on: the count of [sent] starts at what the guest had already answered (`initialAnswered`), so the
 * first keystroke is not taken for one the guest has handled (review R1). `answered >= sent` (not `==`) is for a
 * guest that has answered events this host object never sent.
 */
internal class ReconciledText private constructor(
  initial: TextFieldValue,
  initialAnswered: Int,
  /** U76: a `TextFieldValue` field (the guest owns selection and composition too) rather than a `String` one. */
  private val values: Boolean,
  private val frames: FrameScheduler,
) {
  /** A `String` field's (the text only crosses; selection and composition stay on the host). [frames] times a merged text's send. */
  constructor(initial: String, initialAnswered: Int = 0, frames: FrameScheduler = FrameScheduler { it() }) :
    this(TextFieldValue(initial), initialAnswered, false, frames)

  /** A `TextFieldValue` field's (U76): see the section below. [frames] times the coalesced selection reports and a merged text's send. */
  constructor(initial: TextFieldValue, initialAnswered: Int, frames: FrameScheduler) : this(initial, initialAnswered, true, frames)

  private var tick by mutableIntStateOf(0)
  private var local = initial

  /** The events sent to the guest (text changes for a `String` field; every one sent for a value field), counted from what it had already answered. */
  private var sent = initialAnswered

  /** Where the text goes: the guest's `onValueChange`, current as of the last composition. */
  private var send: (String) -> Unit = {}

  /** A value field's `onValueChange`, current as of the last composition. */
  private var sendValue: (TextFieldValue) -> Unit = {}

  /**
   * A value field: the last value the host and the guest agree on, that is the last one sent, or the guest's own change adopted. A
   * guest value equal to it is the guest's echo (or no change), not an answer that changes the field.
   */
  private var agreed = initial

  /** A value field: a selection move not yet sent (at most one per frame; a text or composition event carries it and supersedes it). */
  private var pending = false
  private var flushScheduled = false

  /** The guest's last acknowledgement: selection moves are held while it is behind [sent]. */
  private var lastAnswered = initialAnswered

  /** The text of each event sent, by its number (the newest [HISTORY]); the starting text counts as the one already answered. */
  private val history = linkedMapOf(initialAnswered to initial.text)

  /** The last guest text and count seen: an answer is judged once. */
  private var seenGuest = initial.text
  private var seenAnswered = initialAnswered

  /** The number of the first event that carries a merged text: the guest's answers to earlier ones are stale. */
  private var rebasedAt = 0

  /** A merged text is in the field and not yet sent. */
  private var mergePending = false

  /** The value the field draws for the guest's [guest] text and [answered] count. Reads [tick], so typing recomposes. */
  fun current(guest: String, answered: Int, onValueChange: (String) -> Unit): TextFieldValue {
    tick
    send = onValueChange
    sync(guest, answered)
    return local
  }

  /** The value a `TextFieldValue` field draws for the guest's [guest] value and [answered] count (U76). Reads [tick]. */
  fun currentValue(guest: TextFieldValue, answered: Int, onValueChange: (TextFieldValue) -> Unit): TextFieldValue {
    tick
    sendValue = onValueChange
    syncValue(guest, answered)
    return local
  }

  /** What the field calls for each change: the keystroke, a selection move, the IME's composing region. */
  val onValueChange: (TextFieldValue) -> Unit = { new ->
    if (values) {
      changed(new)
    } else {
      val textChanged = new.text != local.text
      local = new
      if (textChanged) sendText(new.text)
    }
    tick++
  }

  // A value field. A change of text or of the composing region (a keystroke, a deletion, a paste, an IME's composing text or its
  // commit) is sent at once, with the selection as it is then, and is counted: an IME's commit followed by its own Send must reach
  // the guest before the Send. A change of selection alone (a caret move, a drag) is kept and sent on a later frame, only the
  // latest of them, and not while the guest has an unanswered event (a slow guest queues them behind a keystroke). It is sent
  // at once, unanswered or not, before anything else the field sends (a keyboard action, a modifier's event: [flushHeld]) and when the
  // field leaves.
  private fun changed(new: TextFieldValue) {
    val old = local
    if (new == old) return
    local = new
    if (new.text != old.text || new.composition != old.composition) {
      sendNow(new)
    } else if (!pending) {
      pending = true
      scheduleFlush()
    }
  }

  private fun scheduleFlush() {
    if (flushScheduled) return
    flushScheduled = true
    frames.onNextFrame { flush() }
  }

  private fun sendNow(value: TextFieldValue) {
    pending = false
    agreed = value
    count(value.text)
    sendValue(value)
  }

  private fun sendText(text: String) {
    count(text)
    send(text)
  }

  private fun count(text: String) {
    mergePending = false
    sent++
    history[sent] = text
    if (history.size > HISTORY) history.remove(history.keys.first())
  }

  /** The frame's turn: send a merged text, or the latest selection unless the guest still has an unanswered event (it then waits). */
  internal fun flush() {
    flushScheduled = false
    if (mergePending || lastAnswered >= sent) flushHeld()
  }

  /** Sends what is held back now, whatever the guest has answered: before the field's other events and when it leaves. */
  fun flushHeld() {
    if (mergePending) {
      if (values) sendNow(local) else sendText(local.text)
    } else if (pending && local != agreed) {
      sendNow(local)
    } else {
      pending = false
    }
  }

  // The guest's value [guest] after it handled event [answered], which is not the last one sent: see the class doc.
  private fun merge(guest: String, answered: Int) {
    val shown = seenGuest
    val judged = guest == shown && answered == seenAnswered
    seenGuest = guest
    seenAnswered = answered
    if (judged || answered < rebasedAt) return
    val base = history[answered] ?: return
    if (guest == base) return
    // A text the guest had not shown, equal to an earlier one: a late echo of it.
    if (guest != shown && guest.isNotEmpty() && history.any { it.key < answered && it.value == guest }) return
    val merged = mergeTextChanges(base, guest, local) ?: return
    if (merged.text == local.text) return
    local = merged
    rebasedAt = sent + 1
    mergePending = true
    scheduleFlush()
  }

  /** Whether a selection move waits to be sent (for tests). */
  internal val hasPendingSelection: Boolean get() = pending

  // The guest's answer, for a value field. While it has not answered the last event the local value is kept, whatever the guest's
  // value is. Once it has, a value equal to the one last agreed is its echo and changes nothing (so a caret moved since, and an IME's
  // composing region, stay). Another value is the guest's own edit (a formatted number, a cursor placed at the end, a rejected
  // character, a reset, select-all on focus) and is adopted whole, selection and composition as the guest gave them, as Compose does
  // for a value it is handed; but a selection move of the user's not yet sent is newer than the guest's selection over the same text,
  // so it stays.
  internal fun syncValue(guest: TextFieldValue, answered: Int) {
    lastAnswered = answered
    if (answered < sent || mergePending) {
      merge(guest.text, answered)
      return
    }
    seenGuest = guest.text
    seenAnswered = answered
    if (guest != agreed) {
      agreed = guest
      if (guest != local) {
        val keepSelection = pending && guest.text == local.text
        local = if (keepSelection) guest.copy(selection = local.selection, composition = local.composition) else guest
        if (!keepSelection) pending = false
      }
    }
    if (pending) scheduleFlush()
  }

  /** The text changes not yet handled by the guest, as of [answered] (for tests). */
  internal fun unanswered(answered: Int): Int = (sent - answered).coerceAtLeast(0)

  internal fun sync(guest: String, answered: Int) {
    lastAnswered = answered
    if (answered < sent || mergePending) {
      merge(guest, answered)
      return
    }
    seenGuest = guest
    seenAnswered = answered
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
  val frames = rememberFrames()
  val text = remember { ReconciledText(value, answered, frames) }
  DisposableEffect(text) { onDispose { text.flushHeld() } }
  return ReconciledFieldValue(text.current(value, answered, onValueChange), text.onValueChange, text::flushHeld)
}

/** The composition's frame clock as a [FrameScheduler]. */
@Composable
private fun rememberFrames(): FrameScheduler {
  val scope = rememberCoroutineScope()
  return remember(scope) {
    FrameScheduler { block ->
      scope.launch {
        withFrameNanos { }
        block()
      }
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
  DisposableEffect(text) { onDispose { text.flushHeld() } }
  return ReconciledFieldValue(text.currentValue(value, answered, onValueChange), text.onValueChange, text::flushHeld)
}

/** The texts kept for [ReconciledText]'s merge: more events than a slow guest is ever behind. */
private const val HISTORY = 128

/** When the next frame is: the reconciler sends a held selection or a merged text then (a test supplies its own; the field's is the composition's frame clock). */
internal fun interface FrameScheduler {
  fun onNextFrame(block: () -> Unit)
}

/** What the renderer passes to the `TextFieldValue` overload: the generated code reads `value`, `onValueChange` and `flush`. */
internal class ReconciledFieldValue(val value: TextFieldValue, val onValueChange: (TextFieldValue) -> Unit, val flush: () -> Unit)
