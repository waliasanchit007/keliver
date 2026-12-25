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

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// Design §32.1: one guest state is ONE real state on the host, however many widgets take it (a drawer and its sheet, two pagers, a
// time picker and the time input that replaces it), as in Compose. The widgets of one root find it by the guest's id.

/**
 * Whether the content is on its way out ([RenderKept]: an `AnimatedContent`'s or a `Crossfade`'s old content, drawn until its exit has run).
 * The guest has removed its widgets, so it hears nothing they report and sends them no command.
 */
internal val LocalContentLeaving = compositionLocalOf { false }

/** One real state, the widgets ([RemotePlace]) that draw with it, and what belongs to the state and not to one of them. */
internal class SharedRemoteState(init: JsonObject) {
  /** The real state: made by the first place, in the composition that made this. */
  var state: Any? = null

  /** The guest's newest `init`, which the lambdas a state was made with read (`pageCount`): any place the guest still has brings it. */
  var init: JsonObject by mutableStateOf(init)

  /** The widgets that take the state now, the oldest first. */
  val places = ArrayList<RemotePlace>()

  /** The one place that runs the guest's commands and reports the fields. */
  var reporter: RemotePlace? by mutableStateOf(null)
    private set

  /** What each command came to while the guest still has it on the wire: the next reporter says it again and does not run it again. */
  val outcomes = HashMap<Int, RemoteReport>()

  /** After a place came, left or began to leave: the reporter stays, unless it is gone, or on its way out while another place is not. */
  fun chooseReporter() {
    val now = reporter
    if (now != null && !now.leaving && now in places) return
    reporter = places.firstOrNull { !it.leaving } ?: now?.takeIf { it in places } ?: places.firstOrNull()
  }
}

/** One widget that takes a shared state, from its first composition until it leaves. */
internal class RemotePlace(
  private val registry: HostRemoteObjects,
  private val key: Any,
  init: JsonObject,
  leaving: Boolean,
) : RememberObserver {
  val shared: SharedRemoteState = registry.sharedStates.getOrPut(key) { SharedRemoteState(init) }

  /** Whether this place makes the real state: it is the first. */
  val makes: Boolean = shared.places.isEmpty()

  /** [LocalContentLeaving], as of the newest composition. */
  var leaving: Boolean = leaving
    set(value) {
      if (field == value) return
      field = value
      shared.chooseReporter()
    }

  init {
    // While composing, not once applied: a widget that takes the place of another in one frame (`if`/`else`) joins before that one
    // leaves, so the state stays.
    shared.places += this
    shared.chooseReporter()
  }

  private fun leave() {
    shared.places -= this
    shared.chooseReporter()
    if (shared.places.isEmpty() && registry.sharedStates[key] === shared) registry.sharedStates.remove(key)
  }

  override fun onRemembered() {}
  override fun onForgotten() = leave()
  override fun onAbandoned() = leave()
}

/**
 * The real state of the guest's [wire], shared by every widget of the root that takes it: the first makes it with [make], whose
 * argument reads the guest's newest `init`, and it lives until the last of them leaves. One of them (the first, then the next) runs the
 * commands and reports, so each command runs and is answered once.
 */
@Composable
@RedwoodCodegenApi
public fun <S : Any> hostedRemoteState(
  wire: RemoteObjectWire,
  dispatcher: RemoteDispatcher<S>,
  report: (RemoteReport) -> Unit,
  make: @Composable (init: () -> JsonObject) -> S,
): S = hostedRemoteState(wire, dispatcher, report, reportStart = false, make = make)

/** [hostedRemoteState] with [RemoteHostReporting]'s own arguments (a state that scrolls). */
@Composable
@RedwoodCodegenApi
internal fun <S : Any> hostedRemoteState(
  wire: RemoteObjectWire,
  dispatcher: RemoteDispatcher<S>,
  report: (RemoteReport) -> Unit,
  reportStart: Boolean,
  compareBy: (member: Int, value: JsonElement, observed: List<Int>) -> Any = { _, v, _ -> v },
  make: @Composable (init: () -> JsonObject) -> S,
): S {
  // Keyed by the guest's id: a widget that receives another state of the same class gets that one (and its commands). The class is its
  // dispatcher, the one object there is of it: a class tag repeats between the groups, and a state of another class must not be found.
  return key(dispatcher, wire.id) {
    val registry = currentHostRemoteObjects()
    val leaving = LocalContentLeaving.current
    val place = remember(registry) { RemotePlace(registry, dispatcher to wire.id, wire.init, leaving) }
    place.leaving = leaving
    val shared = place.shared
    if (!leaving) shared.init = wire.init
    if (place.makes) {
      val made = make { shared.init }
      if (shared.state == null) shared.state = made
    }
    @Suppress("UNCHECKED_CAST")
    val state = shared.state as S
    if (shared.reporter === place) {
      // A place that takes over says where the state is: the one before may have left with a change it had not reported.
      RemoteHostReporting(
        wire,
        state,
        dispatcher,
        reportStart = reportStart || !place.makes,
        report = report,
        compareBy = compareBy,
        outcomes = shared.outcomes,
      )
    } else {
      RegisterPerFrameMembers(wire, state, dispatcher)
    }
    state
  }
}
