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
import dev.keliver.compose.core.compose.ExtraScrollableImpl
import dev.keliver.compose.foundation.OverscrollEffect
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.internal.interactionReport
import dev.keliver.compose.ui.Modifier

/*
 * MS4-47 (docs/COMPOSE_GENERATOR_DESIGN.md §41, K13): `rememberScrollableState { delta -> consumed }` answers how much of
 * the delta it used, in the same call, to the gesture that is running on the host; the guest is a message away and cannot
 * answer. So the guest forms are errors, with Compose's own signatures (so a call fails on the deprecation and its message
 * and not on a type mismatch), whose message names what to use instead. `Modifier.scrollable(ScrollState, …)` is real since
 * slice 3 (§41.2); with any other state (a lazy list's) it is the K13 error below.
 */

private const val CONSUME =
  "Keliver: a scrollable state's consumeScrollDelta must answer how much of the delta it used in the same call, while the " +
    "gesture runs on the host and the guest is a message away (K13), so it cannot be a guest lambda. To react to a drag, " +
    "use Modifier.draggable(rememberDraggableState { delta -> … }, orientation): each delta reaches your callback as an " +
    "event (nothing is consumed). To scroll content, use verticalScroll or horizontalScroll with rememberScrollState(), " +
    "or LazyColumn or LazyRow with rememberLazyListState(), whose firstVisibleItemIndex and firstVisibleItemScrollOffset " +
    "you can read. (docs/COMPOSE_GENERATOR_DESIGN.md §41)"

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

// A host-owned state is not a K13 case (nothing here must answer a delta): a typed overload resolves before the `Any?` one.
// MS4-47 slice 3 (§41.2): `scrollable(ScrollState, …)` is Compose's own `scrollable` on the host, over the real state the
// state's wire makes (the wire `verticalScroll` carries). The host has one real state per widget that takes the guest's: a
// `ScrollState` given to a `scrollable` and to a `verticalScroll` on DIFFERENT widgets scrolls two host states (and the guest
// cannot read `value`: the host does not report it), so give it to the one widget whose gesture and layout are the scroll.
/**
 * Compose's `Modifier.scrollable(state, orientation, enabled, reverseDirection, flingBehavior, interactionSource)` over a
 * [ScrollState]. [flingBehavior] is not sent (the host's default applies); [interactionSource] is told the host's drag
 * (`collectIsDraggedAsState`, design §46b).
 */
public fun Modifier.scrollable(
  state: ScrollState,
  orientation: Orientation,
  enabled: Boolean = true,
  reverseDirection: Boolean = false,
  flingBehavior: FlingBehavior? = null,
  interactionSource: MutableInteractionSource? = null,
): Modifier = then(interactionReport(interactionSource)).then(scrollableElement(state, orientation, enabled, reverseDirection))

/** As above, with Compose's `overscrollEffect` and `bringIntoViewSpec` (neither has a guest value: only null is possible). */
public fun Modifier.scrollable(
  state: ScrollState,
  orientation: Orientation,
  overscrollEffect: OverscrollEffect?,
  enabled: Boolean = true,
  reverseDirection: Boolean = false,
  flingBehavior: FlingBehavior? = null,
  interactionSource: MutableInteractionSource? = null,
  bringIntoViewSpec: Any? = null,
): Modifier = then(interactionReport(interactionSource)).then(scrollableElement(state, orientation, enabled, reverseDirection))

private fun scrollableElement(state: ScrollState, orientation: Orientation, enabled: Boolean, reverseDirection: Boolean): Modifier =
  ExtraScrollableImpl(state = state.wire, orientation = orientation.ordinal, enabled = enabled, reverseDirection = reverseDirection)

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
