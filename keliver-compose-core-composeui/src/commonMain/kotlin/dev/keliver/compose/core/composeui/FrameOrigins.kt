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

import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.WideNavigationRailState
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import dev.keliver.compose.remote.RemoteObjectWire
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/*
 * NF5 (docs/SHOW_BEFORE_COMPUTE.md 2.3, condition 5; MS4-36 slice 2b): the origin of each non-null host-state handle the
 * core group's `frameRules.origins` records. A generated renderer keeps the host state it resolved and answers
 * `ScrollOrigin.atOrigin` with `atFrameOrigin(wire)` of it; the recorder stores the widget only then, and the replay builds a
 * FRESH state from the stored wire, so a fresh state must be the state that was drawn. Each rule says the same thing in
 * three parts: the host state is at rest at its first value; the wire's factory arguments ask for no other first value (a
 * guest that started the state elsewhere is a preset, which is data); and no command of the guest is still on the wire
 * (a replay would run it again). Anything else is not an origin, and the frame is not recorded.
 */

/**
 * [RemoteObjectWire.commands] is empty and every argument in [initKeys] is absent, null or [default]. A null wire is a handle
 * the guest did not send (a defaulted `state`): the host's own fresh state, with nothing to check.
 */
internal fun RemoteObjectWire?.isFresh(initKeys: Set<String> = emptySet(), default: (String) -> String? = { null }): Boolean =
  this == null || commands.isEmpty() &&
    initKeys.all { key ->
      val value = init[key]
      value == null || value is JsonNull || (value is JsonPrimitive && value.content == default(key))
    }

/** A closed drawer, at rest, that the guest did not ask to start open. Shell keeps nothing of it but its name and codes. */
internal fun DrawerState.atFrameOrigin(wire: RemoteObjectWire?): Boolean =
  currentValue == DrawerValue.Closed &&
    targetValue == DrawerValue.Closed &&
    !isAnimationRunning &&
    wire.isFresh(setOf("initialValue")) { DrawerValue.Closed.name }

/** A row at rest, not swiped, that the guest did not ask to start dismissed. */
internal fun SwipeToDismissBoxState.atFrameOrigin(wire: RemoteObjectWire?): Boolean =
  currentValue == SwipeToDismissBoxValue.Settled &&
    targetValue == SwipeToDismissBoxValue.Settled &&
    dismissDirection == SwipeToDismissBoxValue.Settled &&
    wire.isFresh(setOf("initialValue")) { SwipeToDismissBoxValue.Settled.name }

/** A box not pulled and not animating back. (Whether it is refreshing is the box's `isRefreshing`, `@BlocksFrameWhenTrue`.) */
@OptIn(ExperimentalMaterial3Api::class)
internal fun PullToRefreshState.atFrameOrigin(wire: RemoteObjectWire?): Boolean =
  distanceFraction == 0f && !isAnimating && wire.isFresh()

/** A host with no snackbar showing and no `showSnackbar` command on the wire (a message is data, and a replay would show it again). */
internal fun SnackbarHostState.atFrameOrigin(wire: RemoteObjectWire?): Boolean =
  currentSnackbarData == null && wire.isFresh()

/** A rail at rest, collapsed, that the guest did not ask to start expanded. */
internal fun WideNavigationRailState.atFrameOrigin(wire: RemoteObjectWire?): Boolean =
  currentValue == WideNavigationRailValue.Collapsed &&
    targetValue == WideNavigationRailValue.Collapsed &&
    !isAnimating &&
    wire.isFresh(setOf("initialValue")) { WideNavigationRailValue.Collapsed.name }
