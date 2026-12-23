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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.foundation.text.input

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.remote.RemoteRestore
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The tags of the hand-written remote objects' classes (`RemoteObjectWire.type`). The generated ones take
 * the lock's small tags (`remotes` in each group's lock); these start at 1000 so the two never meet, and
 * are not in a lock: a hand-written class's wire is as stable as this file (the dispatcher on the host,
 * `TextFieldStateRemote`, reads the same numbers).
 */
@Suppress("ktlint:standard:property-naming")
@dev.keliver.compose.wire.KeliverGeneratedApi
public object HandWrittenRemoteTypes {
  public const val TextFieldState: Int = 1001

  /** MS4-44: `androidx.compose.ui.focus.FocusRequester` (keliver-compose-core-compose's proxy). */
  public const val FocusRequester: Int = 1002

  /** MS4-44: `androidx.compose.ui.focus.FocusManager`, a guest composition's `LocalFocusManager`. */
  public const val FocusManager: Int = 1003

  /** MS4-47 slice 2: `androidx.compose.material3.TopAppBarScrollBehavior` (keliver-compose-core-compose's `TopAppBarScrollBehavior`). */
  public const val TopAppBarScrollBehavior: Int = 1004

  /** MS4-47 slice 3: `androidx.compose.foundation.gestures.AnchoredDraggableState` (its wire rides `Modifier.anchoredDraggable`). */
  public const val AnchoredDraggableState: Int = 1005
}

/** MS4-47 slice 3: the commands of the guest's `AnchoredDraggableState`, by tag (its fields travel as event words, not by tag). */
@Suppress("ktlint:standard:property-naming")
@dev.keliver.compose.wire.KeliverGeneratedApi
public object AnchoredDraggableMembers {
  public const val AnimateTo: Int = 1
  public const val SnapTo: Int = 2

  /** MS4-47 remainder (design §41.4): `animateToWithDecay(target, velocity, snapSpec)`, answered with the consumed velocity. */
  public const val AnimateToWithDecay: Int = 3

  /** MS4-47 remainder (design §41.4): the state's offset, a per-frame member (`PerFrameForm`'s `m`). Outside the lock, as the class. */
  public const val Offset: Int = 4

  /**
   * U64 (17), design §41.4: the state's `lastVelocity`. Like [Offset] it is reported only once the guest has read it: the guest's first
   * read is a member of the wire's `observed` list (the read-signal channel), and the host's snapshot carries the field only then.
   */
  public const val LastVelocity: Int = 5

  /**
   * U64 (17): a marker the guest puts in the wire's `observed` list from the start. A guest that sets it reads [Offset] and [LastVelocity]
   * through the read signal, so the host may leave them out of the snapshot until they are observed; a guest from before the marker never
   * sets it, and the host reports both on every change as it always did.
   */
  public const val ReadGatedReports: Int = 6
}

/**
 * MS4-47 slice 2: the behaviour's report is its state's report inside field [NestedStateReport] (a `RemoteReport` as JSON); the
 * behaviour's own wire carries the state's `RemoteObjectWire` under `init["state"]` and its kind under `init["kind"]`.
 */
@Suppress("ktlint:standard:property-naming")
@dev.keliver.compose.wire.KeliverGeneratedApi
public object TopAppBarScrollBehaviorMembers {
  public const val NestedStateReport: Int = 1
}

/** The members of [TextFieldState] by tag: fields 1–3, commands 4–7. Shared with the host's dispatcher. */
@Suppress("ktlint:standard:property-naming")
@dev.keliver.compose.wire.KeliverGeneratedApi
public object TextFieldStateMembers {
  public const val Text: Int = 1
  public const val SelectionStart: Int = 2
  public const val SelectionEnd: Int = 3
  public const val SetTextAndPlaceCursorAtEnd: Int = 4
  public const val SetTextAndSelectAll: Int = 5
  public const val ClearText: Int = 6
  public const val SelectCharsIn: Int = 7
}

/**
 * The guest's proxy of the host's `androidx.compose.foundation.text.input.TextFieldState` (MS4-15), a remote
 * object (docs/COMPOSE_GENERIC_MECHANISMS.md section 1.2) written by hand: `edit { }` takes a lambda and
 * `text` is a `CharSequence`, which the generator's primitive wire does not carry, so the members the guest
 * needs are mapped by hand onto the same runtime ([RemoteObject]):
 *
 * - **Host to guest:** [text], [selectionStart] and [selectionEnd] follow what the user types on the host
 *   (observed from their first read, as the generated fields are: at most once a frame).
 * - **Guest to host:** [setTextAndPlaceCursorAtEnd], [setTextAndSelectAll], [clearText] and [selectCharsIn]
 *   are commands that are not awaited (as Compose's are synchronous); the new text reads back at once.
 * - **Process death:** the text is what the factory saves (once the host reports it still), and the host's
 *   state is created from it after a restore.
 *
 * Not mirrored: `edit { }`, `undoState`, `textAsFlow`, `selection` as a `TextRange`: a lambda and the
 * types the wire does not carry yet. A text field on this state is MS4-17's `TextField`/`BasicTextField`,
 * which binds the proxy with [wire] and [onHostReport] as every remote object's widget does.
 */
@Stable
public class TextFieldState(public val remote: RemoteObject) {
  /**
   * As Compose's `TextFieldState(initialText, initialSelection)`, with the selection as two offsets (an
   * interim form: the real `TextRange` mirror comes before the freeze). A state made here is not saved
   * for process death (use [rememberTextFieldState]); it works once a widget binds it.
   */
  public constructor(
    initialText: String = "",
    initialSelectionStart: Int = initialText.length,
    initialSelectionEnd: Int = initialSelectionStart,
  ) : this(
    newRemote().also { r ->
      r.seed(TextFieldStateMembers.Text, JsonPrimitive(initialText))
      r.seed(TextFieldStateMembers.SelectionStart, JsonPrimitive(initialSelectionStart.coerceIn(0, initialText.length)))
      r.seed(TextFieldStateMembers.SelectionEnd, JsonPrimitive(initialSelectionEnd.coerceIn(0, initialText.length)))
    },
  )

  /** The property the state's widget sends. */
  public val wire: RemoteObjectWire get() = remote.wire

  /** The widget's event: the host's report. */
  public fun onHostReport(report: RemoteReport) {
    remote.onHostReport(report)
  }

  /** The host's text, as last reported (what the user typed). */
  public val text: String get() = remote.read(TextFieldStateMembers.Text)?.jsonPrimitive?.contentOrNull ?: ""

  /**
   * The start of the host's selection (where it began: after [selectionEnd] for a reversed one; the cursor
   * when equal to it). Interim: it becomes `selection: TextRange` before the freeze.
   */
  public val selectionStart: Int get() = remote.read(TextFieldStateMembers.SelectionStart)?.jsonPrimitive?.intOrNull ?: text.length

  /** The end of the host's selection (where the cursor is). Interim, as [selectionStart]. */
  public val selectionEnd: Int get() = remote.read(TextFieldStateMembers.SelectionEnd)?.jsonPrimitive?.intOrNull ?: text.length

  @Deprecated("Keliver: TextFieldState.selection is a TextRange, which the wire does not carry yet; use selectionStart and selectionEnd", level = DeprecationLevel.ERROR)
  public val selection: Nothing get() = error("not remote")

  // MS4-17h2: Compose's own are EXTENSION functions (`import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd`), so
  // Google's samples import them by name; a member of the same name would make that import unresolved. The public extensions
  // are below the class; these are what they call.
  internal fun placeTextAtEnd(text: String) {
    set(TextFieldStateMembers.SetTextAndPlaceCursorAtEnd, text, text.length, text.length)
  }

  internal fun selectAllOf(text: String) {
    set(TextFieldStateMembers.SetTextAndSelectAll, text, 0, text.length)
  }

  internal fun emptyText() {
    sendIfBound(TextFieldStateMembers.ClearText, buildJsonObject {})
    readBack("", 0, 0)
  }

  /** Selects [start] until [end] (clamped by the host to the text). */
  public fun selectCharsIn(start: Int, end: Int) {
    sendIfBound(
      TextFieldStateMembers.SelectCharsIn,
      buildJsonObject {
        put("start", start)
        put("end", end)
      },
    )
    val length = text.length
    remote.preset(TextFieldStateMembers.SelectionStart, JsonPrimitive(start.coerceIn(0, length)))
    remote.preset(TextFieldStateMembers.SelectionEnd, JsonPrimitive(end.coerceIn(0, length)))
  }

  private fun set(command: Int, text: String, start: Int, end: Int) {
    sendIfBound(command, buildJsonObject { put("text", text) })
    readBack(text, start, end)
  }

  /**
   * Sends [command] to the host's state. While no field is composed for this state (`if (editing) TextField(s)
   * else Text(s.text)`, a draft restored into a collapsed field) there is no host state to command: the guest's own
   * copy is updated ([readBack]) and the wire's `init` carries it into the host state the field makes when it
   * is shown again (MS4-17, M2).
   */
  private fun sendIfBound(command: Int, args: kotlinx.serialization.json.JsonObject) {
    if (remote.isBound) {
      remote.send(command, args)
    } else {
      // A command queued while the field was composed and not yet run would replay over this edit when the field
      // is shown again (the new host state is made from `init`, then runs every queued command). All four commands
      // set the whole state, nothing awaits them, and `init` carries the result: drop them (review N2).
      remote.cancelPending()
    }
  }

  private fun readBack(text: String, start: Int, end: Int) {
    remote.preset(TextFieldStateMembers.Text, JsonPrimitive(text))
    remote.preset(TextFieldStateMembers.SelectionStart, JsonPrimitive(start))
    remote.preset(TextFieldStateMembers.SelectionEnd, JsonPrimitive(end))
  }
}

/**
 * Creates the proxy of a host `TextFieldState`, made there by `rememberTextFieldState(initialText)`. The
 * saved state keeps the text the host last reported still, and passes it back as `initialText` after a restore.
 */
@Composable
public fun rememberTextFieldState(initialText: String = ""): TextFieldState {
  val restore = rememberSaveable(saver = RemoteRestore.Saver) { RemoteRestore() }
  val remote = remember {
    newRemote(initialText).also { r ->
      r.seed(TextFieldStateMembers.Text, restore.saved?.get("initialText") ?: JsonPrimitive(initialText))
      restore.saved?.get("initialSelectionStart")?.let { r.seed(TextFieldStateMembers.SelectionStart, it) }
      restore.saved?.get("initialSelectionEnd")?.let { r.seed(TextFieldStateMembers.SelectionEnd, it) }
      restore.saved = null
      restore.live = {
        buildJsonObject {
          r.peek(TextFieldStateMembers.Text)?.let { put("initialText", it) }
          r.peek(TextFieldStateMembers.SelectionStart)?.let { put("initialSelectionStart", it) }
          r.peek(TextFieldStateMembers.SelectionEnd)?.let { put("initialSelectionEnd", it) }
        }
      }
    }
  }
  return remember(remote) { TextFieldState(remote) }
}

/** Replaces the text and places the cursor after it (Compose's `TextFieldState.setTextAndPlaceCursorAtEnd`, an extension). */
public fun TextFieldState.setTextAndPlaceCursorAtEnd(text: String) {
  placeTextAtEnd(text)
}

/** Replaces the text and selects all of it (Compose's extension). */
public fun TextFieldState.setTextAndSelectAll(text: String) {
  selectAllOf(text)
}

/** Empties the text (Compose's extension). */
public fun TextFieldState.clearText() {
  emptyText()
}

/**
 * The fields the guest saves and the host reports once still: the text and the selection. All three are
 * observed from creation, so a click handler's first read of `text` sees what the user typed.
 */
private val RestoredFields = listOf(TextFieldStateMembers.Text, TextFieldStateMembers.SelectionStart, TextFieldStateMembers.SelectionEnd)

private fun newRemote(initialText: String = ""): RemoteObject =
  RemoteObject(RemoteObject.nextId(), HandWrittenRemoteTypes.TextFieldState, "TextFieldState", RestoredFields, observeAtStart = RestoredFields) {
    buildJsonObject {
      put("initialText", peek(TextFieldStateMembers.Text) ?: JsonPrimitive(initialText))
      peek(TextFieldStateMembers.SelectionStart)?.let { put("initialSelectionStart", it) }
      peek(TextFieldStateMembers.SelectionEnd)?.let { put("initialSelectionEnd", it) }
    }
  }
