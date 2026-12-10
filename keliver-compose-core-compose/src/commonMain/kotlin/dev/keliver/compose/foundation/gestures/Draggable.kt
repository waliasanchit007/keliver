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
package dev.keliver.compose.foundation.gestures

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.core.compose.ExtraDraggableImpl
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.internal.ModifierWordsEventElement
import dev.keliver.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/*
 * MS4-47 (docs/COMPOSE_GENERATOR_DESIGN.md §41): Compose's `Modifier.draggable` with `rememberDraggableState`. The gesture
 * stays on the host, in Compose's own `draggable`; each delta, the start and the stop reach the guest as an event
 * (payload words, then the handle: ExtraDraggable) and call the guest's lambdas. Hand-written, as the semantics actions
 * are: the lambdas are the guest's own, the wire element carries only the gesture's settings.
 */

/** Compose's `Orientation`: the axis of a drag (the guest's own copy: the same-source rewrite maps the import here). */
public enum class Orientation { Vertical, Horizontal }

/**
 * Compose's `DraggableState`: where a drag's deltas go. The guest's has only [dispatchRawDelta]: Compose's `drag { }`
 * (a suspend block with a `DragScope`) is the host's own business and is not in the guest (KNOWN_BUGS U64).
 */
public interface DraggableState {
  /** One delta, in pixels, along the modifier's orientation. */
  public fun dispatchRawDelta(delta: Float)
}

/** Compose's `DraggableState(onDelta)`. */
public fun DraggableState(onDelta: (Float) -> Unit): DraggableState = DefaultDraggableState(onDelta)

private class DefaultDraggableState(private val onDelta: (Float) -> Unit) : DraggableState {
  override fun dispatchRawDelta(delta: Float) = onDelta(delta)
}

/**
 * Compose's `rememberDraggableState`: [onDelta] is called, in the guest, with each delta of a drag the host reports (one
 * guest frame after the finger moved, as every event; the host has already moved nothing: a visual that follows the drag
 * reads the guest's state). The latest [onDelta] is the one called.
 */
@Composable
public fun rememberDraggableState(onDelta: (Float) -> Unit): DraggableState {
  val current = rememberUpdatedState(onDelta)
  return remember { DraggableState { current.value(it) } }
}

private val NoDragStarted: suspend CoroutineScope.(Offset) -> Unit = {}
private val NoDragStopped: suspend CoroutineScope.(Float) -> Unit = {}

/**
 * Where [draggable]'s `onDragStarted` and `onDragStopped` run: Compose launches them in the modifier node's scope,
 * concurrently with the drag (it never waits for them), so the guest launches them in a scope of its own, on
 * `Dispatchers.Unconfined` (up to its first suspension each runs inside the event). One that is still running when the
 * modifier leaves the composition is not cancelled (KNOWN_BUGS U64).
 */
private val gestureScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

private const val KIND_DELTA = 0
private const val KIND_STARTED = 1
private const val KIND_STOPPED = 2

/** A float the host sent as two 16-bit words: exact. */
private fun IntArray.float(at: Int): Float = Float.fromBits((this[at] shl 16) or (this[at + 1] and 0xFFFF))

/**
 * Compose's `Modifier.draggable` (the overload with `startDragImmediately: Boolean`). [state] gets each delta; [onDragStarted]
 * and [onDragStopped] are called when the drag starts (with its start position) and ends (with its release velocity), and
 * run in the guest as launched coroutines ([gestureScope]). A callback left at its default is not asked for: the host sends
 * only the reports that are wanted.
 */
public fun Modifier.draggable(
  state: DraggableState,
  orientation: Orientation,
  enabled: Boolean = true,
  interactionSource: MutableInteractionSource? = null,
  startDragImmediately: Boolean = false,
  onDragStarted: suspend CoroutineScope.(startedPosition: Offset) -> Unit = NoDragStarted,
  onDragStopped: suspend CoroutineScope.(velocity: Float) -> Unit = NoDragStopped,
  reverseDirection: Boolean = false,
): Modifier = then(
  ModifierWordsEventElement(
    feature = null,
    what = "Modifier.draggable",
    lambda = { words ->
      if (words.isNotEmpty()) {
        when (words[0]) {
          KIND_DELTA -> if (words.size >= 3) state.dispatchRawDelta(words.float(1))
          KIND_STARTED -> if (words.size >= 5) {
            val position = Offset(words.float(1), words.float(3))
            gestureScope.launch { onDragStarted(position) }
          }
          KIND_STOPPED -> if (words.size >= 3) {
            val velocity = words.float(1)
            gestureScope.launch { onDragStopped(velocity) }
          }
        }
      }
    },
  ) { handle ->
    ExtraDraggableImpl(
      orientation = orientation.ordinal,
      enabled = enabled,
      startDragImmediately = startDragImmediately,
      reverseDirection = reverseDirection,
      onStarted = onDragStarted !== NoDragStarted,
      onStopped = onDragStopped !== NoDragStopped,
      onEvent = handle,
    )
  },
)
