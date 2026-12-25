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
@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.platform.LocalFocusManager
import dev.keliver.compose.core.modifier.ExtraFocusManager
import dev.keliver.compose.core.modifier.ExtraFocusProperties
import dev.keliver.compose.core.modifier.ExtraFocusRequester
import dev.keliver.compose.core.modifier.ExtraFocusRestorer
import dev.keliver.compose.core.modifier.ExtraOnFocusChanged
import dev.keliver.compose.core.modifier.ExtraOnFocusEvent
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.focus.FocusRemoteMembers
import dev.keliver.widget.compose.LocalRootObjects
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/*
 * MS4-44: the host's half of focus (the guest's proxies are keliver-compose-core-compose's `Focus.kt`).
 * A `FocusRequester` is one host object per guest id, shared by every modifier that names it. Commands
 * are the generic remote objects' (RemoteHost: each runs once, by its sequence number); the host
 * acknowledges them on the modifier event path as payload words (`-1 - seq`) then the element's handle.
 */

/**
 * One root's requesters by the guest's id, reference counted by the modifiers that name them. Main thread only. Per root, as every
 * object the guest names: two guests in one process both have an `r1`, and one's `requestFocus` must not reach the other's field.
 */
internal class HostFocusRequesters {
  private class Entry(val requester: FocusRequester) {
    var count = 0
  }

  private val entries = HashMap<String, Entry>()

  fun acquire(id: String): FocusRequester {
    val e = entries.getOrPut(id) { Entry(FocusRequester()) }
    e.count++
    return e.requester
  }

  fun release(id: String) {
    val e = entries[id] ?: return
    if (--e.count <= 0) entries.remove(id)
  }

  companion object {
    /** For widgets outside any root ([HostRemoteObjects.Default] is the same case). */
    val Rootless = HostFocusRequesters()
  }
}

private object HostFocusRequestersKey

/** The host requester a guest names: `Default`, `Cancel`, a guest id, or null for "" (not set). */
@Composable
private fun rememberHostRequester(name: String): FocusRequester? {
  if (name.isEmpty()) return null
  if (name == FocusRemoteMembers.Default) return FocusRequester.Default
  if (name == FocusRemoteMembers.Cancel) return FocusRequester.Cancel
  val requesters = LocalRootObjects.current?.getOrPut(HostFocusRequestersKey) { HostFocusRequesters() } ?: HostFocusRequesters.Rootless
  val requester = remember(requesters, name) { requesters.acquire(name) }
  DisposableEffect(requesters, name) { onDispose { requesters.release(name) } }
  return requester
}

private fun direction(value: Int): FocusDirection = when (value) {
  1 -> FocusDirection.Next
  2 -> FocusDirection.Previous
  3 -> FocusDirection.Left
  4 -> FocusDirection.Right
  5 -> FocusDirection.Up
  6 -> FocusDirection.Down
  8 -> FocusDirection.Exit
  else -> FocusDirection.Enter
}

internal object FocusRequesterRemote : RemoteDispatcher<FocusRequester>, WaitsForShownContent {
  override fun read(state: FocusRequester, member: Int): JsonElement? = null

  override suspend fun invoke(state: FocusRequester, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? = when (member) {
    FocusRemoteMembers.RequestFocus -> {
      val d = args["direction"]?.jsonPrimitive?.int ?: 7
      if (d == 7) state.requestFocus() else state.requestFocus(direction(d))
      JsonNull
    }
    FocusRemoteMembers.CaptureFocus -> {
      state.captureFocus()
      JsonNull
    }
    FocusRemoteMembers.FreeFocus -> {
      state.freeFocus()
      JsonNull
    }
    FocusRemoteMembers.SaveFocusedChild -> {
      state.saveFocusedChild()
      JsonNull
    }
    FocusRemoteMembers.RestoreFocusedChild -> {
      state.restoreFocusedChild()
      JsonNull
    }
    else -> null
  }
}

internal object FocusManagerRemote : RemoteDispatcher<FocusManager>, OncePerChannel, WaitsForShownContent {
  override fun read(state: FocusManager, member: Int): JsonElement? = null

  override suspend fun invoke(state: FocusManager, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? = when (member) {
    FocusRemoteMembers.ClearFocus -> {
      state.clearFocus(args["force"]?.jsonPrimitive?.boolean ?: false)
      JsonNull
    }
    FocusRemoteMembers.MoveFocus -> {
      state.moveFocus(direction(args["direction"]?.jsonPrimitive?.int ?: 7))
      JsonNull
    }
    else -> null
  }
}

/**
 * A command that finished, failed or was cancelled is over for the guest: one payload word each
 * (`-1 - (seq * 4 + kind)`, kind 0 ran, 1 failed, 2 cancelled), then [handle]. A failed command (a
 * request to a requester no element has taken) is told as failed, so the guest can say so.
 */
internal fun acknowledge(handle: Int, owner: GeneratedWidget?): (RemoteReport) -> Unit = { report ->
  val sink = owner?.modifierEventSink
  if (sink != null) acknowledgements(report)?.let { sink.report(it, handle) }
}

/** A `FocusState` as one word: bit 0 `isFocused`, bit 1 `hasFocus`, bit 2 `isCaptured`. */
private fun word(s: FocusState): Int = (if (s.isFocused) 1 else 0) or (if (s.hasFocus) 2 else 0) or (if (s.isCaptured) 4 else 0)

@Composable
internal fun Modifier.applyExtraFocusRequester(e: ExtraFocusRequester, owner: GeneratedWidget?): Modifier {
  val requester = rememberHostRequester(e.requester.id) ?: return this
  // On two elements a request runs once and reaches both, as Compose's: the last of them has the focus.
  return focusRequester(hostedRemoteState(e.requester, FocusRequesterRemote, acknowledge(e.onReport, owner)) { requester })
}

internal fun Modifier.applyExtraOnFocusChanged(e: ExtraOnFocusChanged, owner: GeneratedWidget?): Modifier = onFocusChanged { s ->
  owner?.modifierEventSink?.report(intArrayOf(word(s)), e.onFocusChanged)
}

internal fun Modifier.applyExtraOnFocusEvent(e: ExtraOnFocusEvent, owner: GeneratedWidget?): Modifier = onFocusEvent { s ->
  owner?.modifierEventSink?.report(intArrayOf(word(s)), e.onFocusEvent)
}

@Composable
internal fun Modifier.applyExtraFocusProperties(e: ExtraFocusProperties, owner: GeneratedWidget?): Modifier {
  val next = rememberHostRequester(e.next)
  val previous = rememberHostRequester(e.previous)
  val up = rememberHostRequester(e.up)
  val down = rememberHostRequester(e.down)
  val left = rememberHostRequester(e.left)
  val right = rememberHostRequester(e.right)
  val start = rememberHostRequester(e.start)
  val end = rememberHostRequester(e.end)
  return focusProperties {
    if (e.canFocus >= 0) canFocus = e.canFocus == 1
    next?.let { this.next = it }
    previous?.let { this.previous = it }
    up?.let { this.up = it }
    down?.let { this.down = it }
    left?.let { this.left = it }
    right?.let { this.right = it }
    start?.let { this.start = it }
    end?.let { this.end = it }
  }
}

@Composable
internal fun Modifier.applyExtraFocusRestorer(e: ExtraFocusRestorer, owner: GeneratedWidget?): Modifier {
  val fallback = rememberHostRequester(e.fallback)
  return if (fallback == null || fallback === FocusRequester.Default) focusRestorer() else focusRestorer(fallback)
}

@Composable
internal fun Modifier.applyExtraFocusManager(e: ExtraFocusManager, owner: GeneratedWidget?): Modifier {
  val manager = LocalFocusManager.current
  key(e.manager.id) { RemoteHost(e.manager, manager, FocusManagerRemote, acknowledge(e.onReport, owner)) }
  return this
}
