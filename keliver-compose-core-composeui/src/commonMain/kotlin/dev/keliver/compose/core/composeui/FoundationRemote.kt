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
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.setTextAndSelectAll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.TextRange
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.foundation.text.input.TextFieldStateMembers
import dev.keliver.compose.foundation.text.input.TopAppBarScrollBehaviorMembers
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

// The hand-written remote objects of foundation (MS4-15), on the host: what the generator cannot write
// for a class whose members take a lambda (`TextFieldState.edit`) or a type the wire does not carry
// (`CharSequence`, `TextRange`). The guest's proxies are in keliver-compose-values; the generated
// classes' registry is `GeneratedRemoteObjects`, this one is for the classes with a hand-written proxy.

/** `TextFieldState`'s fields and commands by the tags of [TextFieldStateMembers]. */
internal object TextFieldStateRemote : RemoteDispatcher<TextFieldState> {
  override fun read(state: TextFieldState, member: Int): JsonElement? = when (member) {
    TextFieldStateMembers.Text -> JsonPrimitive(state.text.toString())
    TextFieldStateMembers.SelectionStart -> JsonPrimitive(state.selection.start)
    TextFieldStateMembers.SelectionEnd -> JsonPrimitive(state.selection.end)
    else -> null
  }

  override suspend fun invoke(state: TextFieldState, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? = when (member) {
    TextFieldStateMembers.SetTextAndPlaceCursorAtEnd -> {
      state.setTextAndPlaceCursorAtEnd(args.getValue("text").jsonPrimitive.content)
      JsonNull
    }
    TextFieldStateMembers.SetTextAndSelectAll -> {
      state.setTextAndSelectAll(args.getValue("text").jsonPrimitive.content)
      JsonNull
    }
    TextFieldStateMembers.ClearText -> {
      state.edit { replace(0, length, "") }
      JsonNull
    }
    TextFieldStateMembers.SelectCharsIn -> {
      state.edit {
        val length = length
        selection = TextRange(args.getValue("start").jsonPrimitive.int.coerceIn(0, length), args.getValue("end").jsonPrimitive.int.coerceIn(0, length))
      }
      JsonNull
    }
    else -> null
  }
}

/**
 * The real state for a hand-written class's [wire], or null for a class this host does not know. A widget
 * that takes such a state (MS4-17's text fields) calls it as the generated renderers call the creator of
 * their state's class (`GeneratedRemoteObjects.host<Class>`).
 */
@Composable
internal fun handWrittenRemoteHost(wire: RemoteObjectWire, report: (RemoteReport) -> Unit): Any? = when (wire.type) {
  HandWrittenRemoteTypes.TextFieldState -> key(wire.id) {
    val text = (wire.init["initialText"] as? JsonPrimitive)?.contentOrNull ?: ""
    val start = (wire.init["initialSelectionStart"] as? JsonPrimitive)?.intOrNull
    val end = (wire.init["initialSelectionEnd"] as? JsonPrimitive)?.intOrNull
    val selection = if (start != null && end != null) {
      TextRange(start.coerceIn(0, text.length), end.coerceIn(0, text.length))
    } else {
      TextRange(text.length)
    }
    val state = rememberTextFieldState(initialText = text, initialSelection = selection)
    RemoteHost(wire, state, TextFieldStateRemote, report)
    state
  }
  HandWrittenRemoteTypes.TopAppBarScrollBehavior -> hostTopAppBarScrollBehavior(wire, report)
  else -> null
}

/**
 * MS4-47 slice 2 (design §41): the real scroll behaviour for a guest's behaviour [wire]. It carries its kind and the wire of the
 * guest's `TopAppBarState`; the real state is made here (the generated creator), over which Compose's own behaviour is made, and its
 * connection is registered under the behaviour's id in the root's registry, where the guest's `Modifier.nestedScroll(
 * behavior.nestedScrollConnection)` resolves it. The state's own reports travel inside the behaviour's report
 * ([TopAppBarScrollBehaviorMembers.NestedStateReport]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun hostTopAppBarScrollBehavior(wire: RemoteObjectWire, report: (RemoteReport) -> Unit): TopAppBarScrollBehavior? =
  key(wire.id) { keyedTopAppBarScrollBehavior(wire, report) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun keyedTopAppBarScrollBehavior(wire: RemoteObjectWire, report: (RemoteReport) -> Unit): TopAppBarScrollBehavior? {
  val stateWire = (wire.init["state"] as? JsonObject)?.let { runCatching { Json.decodeFromJsonElement(RemoteObjectWire.serializer(), it) }.getOrNull() }
    ?: return null
  val currentReport by rememberUpdatedState(report)
  val state = GeneratedRemoteObjects.hostTopAppBarState(stateWire) { nested ->
    currentReport(RemoteReport(fields = mapOf(TopAppBarScrollBehaviorMembers.NestedStateReport to Json.encodeToJsonElement(RemoteReport.serializer(), nested))))
  } ?: return null
  val kind = when ((wire.init["kind"] as? JsonPrimitive)?.intOrNull) {
    1 -> TopAppBarScrollKind.EnterAlways
    2 -> TopAppBarScrollKind.ExitUntilCollapsed
    else -> TopAppBarScrollKind.Pinned
  }
  val behavior = rememberTopAppBarScrollBehavior(kind, state)
  val registry = currentNestedScrollRegistry()
  DisposableEffect(registry, wire.id, behavior) {
    registry?.register(wire.id, behavior.nestedScrollConnection)
    onDispose { registry?.unregister(wire.id, behavior.nestedScrollConnection) }
  }
  return behavior
}
