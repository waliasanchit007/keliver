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
@file:Suppress("UNUSED_PARAMETER")

package dev.keliver.compose.foundation.gestures

import androidx.compose.runtime.Composable
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.ui.Modifier

/*
 * MS4-47 (docs/COMPOSE_GENERATOR_DESIGN.md §41, K13): `rememberScrollableState { delta -> consumed }` answers how much of
 * the delta it used, in the same call, to the gesture that is running on the host; the guest is a message away and cannot
 * answer. So the guest forms are errors, with Compose's own signatures (so a call fails on the deprecation and its message
 * and not on a type mismatch), whose message names what to use instead. `Modifier.scrollable` with a state that is not the
 * guest's own is an error: with a `ScrollState` (`rememberScrollState()`) its own message ("not yet", typed overloads) until a
 * host-owned state can carry it; any other state (a lazy list's, which has no `scrollable` overload here) gets the K13 message.
 */

private const val CONSUME =
  "Keliver: a scrollable state's consumeScrollDelta must answer how much of the delta it used in the same call, while the " +
    "gesture runs on the host and the guest is a message away (K13), so it cannot be a guest lambda. To react to a drag, " +
    "use Modifier.draggable(rememberDraggableState { delta -> … }, orientation): each delta reaches your callback as an " +
    "event (nothing is consumed). To scroll content, use verticalScroll or horizontalScroll with rememberScrollState(), " +
    "or LazyColumn or LazyRow with rememberLazyListState(), whose firstVisibleItemIndex and firstVisibleItemScrollOffset " +
    "you can read. (docs/COMPOSE_GENERATOR_DESIGN.md §41)"

private const val NOT_YET =
  "Keliver: Modifier.scrollable over a ScrollState (rememberScrollState()) is not built yet " +
    "(MS4-47 remainder). Until then use verticalScroll or horizontalScroll with rememberScrollState(), or " +
    "LazyColumn or LazyRow, which scroll on the host, or react to a drag with Modifier.draggable. " +
    "(docs/COMPOSE_GENERATOR_DESIGN.md §41)"

/**
 * Compose's `ScrollableState`, as a name only: the guest has no scrollable state of its own to make (the factories below
 * are errors), so this is the type the error stubs of its extension functions (`scrollBy`, …) are written on.
 */
public interface ScrollableState

@Deprecated(CONSUME, level = DeprecationLevel.ERROR)
@Composable
public fun rememberScrollableState(consumeScrollDelta: (Float) -> Float): Nothing = throw UnsupportedOperationException(CONSUME)

@Suppress("ktlint:standard:function-naming")
@Deprecated(CONSUME, level = DeprecationLevel.ERROR)
public fun ScrollableState(consumeScrollDelta: (Float) -> Float): Nothing = throw UnsupportedOperationException(CONSUME)

// A host-owned state is not a K13 case (nothing here must answer a delta): a typed overload resolves before the `Any?` one,
// so it says "not yet", and a later real implementation of these takes the call without renumbering anything.
@Deprecated(NOT_YET, level = DeprecationLevel.ERROR)
public fun Modifier.scrollable(
  state: ScrollState,
  orientation: Orientation,
  enabled: Boolean = true,
  reverseDirection: Boolean = false,
  flingBehavior: Any? = null,
  interactionSource: MutableInteractionSource? = null,
): Modifier = throw UnsupportedOperationException(NOT_YET)

@Deprecated(NOT_YET, level = DeprecationLevel.ERROR)
public fun Modifier.scrollable(
  state: ScrollState,
  orientation: Orientation,
  overscrollEffect: Any?,
  enabled: Boolean = true,
  reverseDirection: Boolean = false,
  flingBehavior: Any? = null,
  interactionSource: MutableInteractionSource? = null,
  bringIntoViewSpec: Any? = null,
): Modifier = throw UnsupportedOperationException(NOT_YET)

@Deprecated(CONSUME, level = DeprecationLevel.ERROR)
public fun Modifier.scrollable(
  state: Any?,
  orientation: Orientation,
  enabled: Boolean = true,
  reverseDirection: Boolean = false,
  flingBehavior: Any? = null,
  interactionSource: MutableInteractionSource? = null,
): Modifier = throw UnsupportedOperationException(CONSUME)

@Deprecated(CONSUME, level = DeprecationLevel.ERROR)
public fun Modifier.scrollable(
  state: Any?,
  orientation: Orientation,
  overscrollEffect: Any?,
  enabled: Boolean = true,
  reverseDirection: Boolean = false,
  flingBehavior: Any? = null,
  interactionSource: MutableInteractionSource? = null,
  bringIntoViewSpec: Any? = null,
): Modifier = throw UnsupportedOperationException(CONSUME)
