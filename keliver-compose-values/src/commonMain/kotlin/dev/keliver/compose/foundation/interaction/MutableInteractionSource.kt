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
package dev.keliver.compose.foundation.interaction

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.KeliverErrorStub
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * The guest's `androidx.compose.foundation.interaction.MutableInteractionSource` (docs/COMPOSE_GENERATOR_DESIGN.md §46).
 *
 * **What a guest can do with one:** make it (`remember { MutableInteractionSource() }`), hand it to a click
 * (`Modifier.clickable(interactionSource = …, indication = …) { }`, `selectable`, `toggleable`, `triStateToggleable`,
 * `combinedClickable`), and read the press with [collectIsPressedAsState]. The host owns the real source of every click (the
 * same press, the same ripple); once a guest reads the pressed state, each click that takes the source also tells the guest
 * when a finger goes down on it and when that press ends. **What a guest cannot do** is emit or collect interactions
 * (`interactions`, `emit`, `tryEmit` are not members), or read focus, hover or drag.
 *
 * A source handed to a widget's `interactionSource` parameter (`Button`) is a different, still refused, case (the widget's
 * overload names it).
 */
public sealed interface MutableInteractionSource

private class PressSource : MutableInteractionSource {
  /** Set once a guest reads the pressed state: only then do the clicks report presses. */
  var observed by mutableStateOf(false)

  /** The widgets this source is pressed on now. */
  var pressedOn by mutableStateOf(emptySet<Any>())
}

/** Compose's `MutableInteractionSource()`: a new source (see [MutableInteractionSource]). */
public fun MutableInteractionSource(): MutableInteractionSource = PressSource()

/** Whether a guest has read this source's pressed state: the click stubs then report presses. */
@KeliverGeneratedApi
public val MutableInteractionSource.isObserved: Boolean get() = (this as PressSource).observed

/** A finger is down on the element [on] that takes this source. */
@KeliverGeneratedApi
public fun MutableInteractionSource.press(on: Any) {
  val source = this as PressSource
  source.pressedOn = source.pressedOn + on
}

/** The press on [on] is over (released, cancelled, or the element left). */
@KeliverGeneratedApi
public fun MutableInteractionSource.release(on: Any) {
  val source = this as PressSource
  if (on in source.pressedOn) source.pressedOn = source.pressedOn - on
}

/**
 * Compose's `collectIsPressedAsState()`: true while a finger is down on a click that takes this source. The host reports the
 * press, so the state follows it by one round trip (a frame or two); a tap shorter than that, and a tap too short for the
 * host's scroll delay inside a list or a scrolling column (about 50 ms), shows nothing.
 */
@Composable
public fun MutableInteractionSource.collectIsPressedAsState(): State<Boolean> {
  val source = this as PressSource
  // Set here, in composition, not after it: the widget stubs composed next see it and report from their first composition.
  if (!Snapshot.withoutReadObservation { source.observed }) source.observed = true
  return remember(source) { derivedStateOf { source.pressedOn.isNotEmpty() } }
}

private const val READ_MESSAGE: String =
  "Keliver: only the pressed state of an interaction source can be read in the guest (collectIsPressedAsState): focus, hover and " +
    "drag live on the host, which does not report them here. For focus, use Modifier.onFocusChanged."

@KeliverErrorStub
@Deprecated(READ_MESSAGE, level = DeprecationLevel.ERROR)
public fun MutableInteractionSource.collectIsFocusedAsState(): Nothing = error(READ_MESSAGE)

@KeliverErrorStub
@Deprecated(READ_MESSAGE, level = DeprecationLevel.ERROR)
public fun MutableInteractionSource.collectIsHoveredAsState(): Nothing = error(READ_MESSAGE)

@KeliverErrorStub
@Deprecated(READ_MESSAGE, level = DeprecationLevel.ERROR)
public fun MutableInteractionSource.collectIsDraggedAsState(): Nothing = error(READ_MESSAGE)
