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
@file:OptIn(KeliverGeneratedApi::class, KeliverGuestNestedScrollConnection::class)

package dev.keliver.compose.material3

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.foundation.text.input.TopAppBarScrollBehaviorMembers
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.input.nestedscroll.HostNestedScrollConnection
import dev.keliver.compose.ui.input.nestedscroll.KeliverGuestNestedScrollConnection
import dev.keliver.compose.ui.input.nestedscroll.NestedScrollConnection
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * MS4-47 slice 2 (docs/COMPOSE_GENERATOR_DESIGN.md §41.1): Material 3's top app bar scroll behaviours.
 *
 * A behaviour is a nested-scroll connection over the bar's `TopAppBarState`: both run on the host, in Compose's own
 * `TopAppBarDefaults.*ScrollBehavior`. The guest's [TopAppBarScrollBehavior] is a hand-written remote object (class tag
 * `HandWrittenRemoteTypes.TopAppBarScrollBehavior`) whose wire carries its kind and its state's wire. The app bar that takes it
 * (`TopAppBar(scrollBehavior = …)`) makes the real behaviour over the real state and registers its connection under this
 * object's id in the root's registry, which is what `Modifier.nestedScroll(behavior.nestedScrollConnection)` names. The guest's
 * [state] is the ordinary `TopAppBarState` proxy (G2: its fields are observed, not answered): the behaviour's report carries the
 * state's own report inside it.
 */

/** Compose's `TopAppBarScrollBehavior`, as far as a guest sees it: its [state] (observed fields) and the host's connection. */
public class TopAppBarScrollBehavior internal constructor(
  /** The bar's state: `heightOffset`, `contentOffset`, `collapsedFraction` and the others are the host's, as last reported. */
  public val state: TopAppBarState,
  internal val kind: Int,
) {
  internal val remote: RemoteObject = RemoteObject(RemoteObject.nextId(), HandWrittenRemoteTypes.TopAppBarScrollBehavior, "TopAppBarScrollBehavior") {
    buildJsonObject {
      put("kind", JsonPrimitive(kind))
      // The state's own wire (its observed fields and commands), read when this is bound, so a change recomposes the bar.
      put("state", Json.encodeToJsonElement(RemoteObjectWire.serializer(), state.remote.wire))
    }
  }

  /** Whether the bar stays where it is (`pinnedScrollBehavior`); the other two collapse. */
  public val isPinned: Boolean get() = kind == KIND_PINNED

  /**
   * The host's connection for this behaviour: pass it to `Modifier.nestedScroll`. It names the connection the app bar made on the
   * host; a guest cannot implement one (`NestedScrollConnection` is an opt-in error for implementers).
   */
  public val nestedScrollConnection: NestedScrollConnection = HostNestedScrollConnection(remote.id)

  /** The widget's event: the host's report, which carries the state's own report. */
  internal fun onHostReport(report: RemoteReport) {
    val nested = report.fields[TopAppBarScrollBehaviorMembers.NestedStateReport] ?: return
    state.onHostReport(Json.decodeFromJsonElement(RemoteReport.serializer(), nested))
  }

  internal companion object {
    const val KIND_PINNED = 0
    const val KIND_ENTER_ALWAYS = 1
    const val KIND_EXIT_UNTIL_COLLAPSED = 2
  }
}

@Composable
private fun rememberScrollBehavior(state: TopAppBarState, kind: Int): TopAppBarScrollBehavior {
  val behavior = remember(state, kind) { TopAppBarScrollBehavior(state, kind) }
  // The state is bound through the behaviour (it is no widget's parameter): its observed fields are recorded and its commands
  // wait on the wire (a command waits for the bar to bind, as in Compose a scroll waits for layout).
  state.remote.bind()
  return behavior
}

/**
 * Compose's `TopAppBarDefaults.pinnedScrollBehavior`, `enterAlwaysScrollBehavior` and `exitUntilCollapsedScrollBehavior`, as members
 * of the generated `TopAppBarDefaults` (the generator's `objectSupertypes`). Compose's other parameters (`canScroll`, the snap and
 * fling specs) are decided per scroll on the host, so they stay errors (the overloads below); the host's defaults apply.
 */
public interface TopAppBarScrollBehaviors {
  @Composable
  public fun pinnedScrollBehavior(state: TopAppBarState = rememberTopAppBarState()): TopAppBarScrollBehavior =
    rememberScrollBehavior(state, TopAppBarScrollBehavior.KIND_PINNED)

  @Composable
  public fun enterAlwaysScrollBehavior(state: TopAppBarState = rememberTopAppBarState()): TopAppBarScrollBehavior =
    rememberScrollBehavior(state, TopAppBarScrollBehavior.KIND_ENTER_ALWAYS)

  @Composable
  public fun exitUntilCollapsedScrollBehavior(state: TopAppBarState = rememberTopAppBarState()): TopAppBarScrollBehavior =
    rememberScrollBehavior(state, TopAppBarScrollBehavior.KIND_EXIT_UNTIL_COLLAPSED)

  @Deprecated(ARGUMENTS_MESSAGE, level = DeprecationLevel.ERROR)
  @Suppress("ktlint:compose:param-order-check") // the error overloads take `state` first with a default, so a call without it still reaches the message
  @Composable
  public fun pinnedScrollBehavior(state: TopAppBarState = rememberTopAppBarState(), canScroll: () -> Boolean): TopAppBarScrollBehavior =
    throw UnsupportedOperationException(ARGUMENTS_MESSAGE)

  @Deprecated(ARGUMENTS_MESSAGE, level = DeprecationLevel.ERROR)
  @Suppress("ktlint:compose:param-order-check")
  @Composable
  public fun enterAlwaysScrollBehavior(
    state: TopAppBarState = rememberTopAppBarState(),
    canScroll: () -> Boolean,
    snapAnimationSpec: Any? = null,
    flingAnimationSpec: Any? = null,
  ): TopAppBarScrollBehavior = throw UnsupportedOperationException(ARGUMENTS_MESSAGE)

  @Deprecated(ARGUMENTS_MESSAGE, level = DeprecationLevel.ERROR)
  @Suppress("ktlint:compose:param-order-check")
  @Composable
  public fun exitUntilCollapsedScrollBehavior(
    state: TopAppBarState = rememberTopAppBarState(),
    canScroll: () -> Boolean,
    snapAnimationSpec: Any? = null,
    flingAnimationSpec: Any? = null,
  ): TopAppBarScrollBehavior = throw UnsupportedOperationException(ARGUMENTS_MESSAGE)
}

private const val ARGUMENTS_MESSAGE =
  "Keliver: a top app bar scroll behaviour takes only its state in the guest. canScroll, snapAnimationSpec and flingAnimationSpec " +
    "run per scroll on the host (K13), so the host's own defaults apply (Compose's). Leave them out; to turn the collapse off, " +
    "use pinnedScrollBehavior. (docs/COMPOSE_GENERATOR_DESIGN.md §41)"
