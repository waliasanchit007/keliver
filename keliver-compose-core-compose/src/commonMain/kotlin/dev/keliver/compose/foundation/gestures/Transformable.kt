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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.foundation.gestures

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.core.compose.ExtraTransformableImpl
import dev.keliver.compose.internal.ModifierWordsEventElement
import dev.keliver.compose.internal.reportUnknownKind
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.wire.KeliverGeneratedApi

/*
 * MS4-47 slice 2 (docs/COMPOSE_GENERATOR_DESIGN.md §41.1): Compose's `Modifier.transformable` with `rememberTransformableState`.
 * The gesture stays on the host, in Compose's own `transformable`; each zoom, pan and rotation change reaches the guest as an
 * event of exact floats (as `draggable`'s deltas) and calls the guest's `onTransformation`.
 */

/**
 * Compose's `TransformableState`, as far as a guest sees it: [isTransformInProgress], as the host last reported it (a guest frame
 * after the gesture started or ended). Made by [rememberTransformableState] or [TransformableState]: Compose's `transform { }` (a
 * suspend block with a `TransformScope`) is the host's own business, as `DraggableState.drag` is, and is not in the guest; one
 * that a screen implements itself is never told a gesture.
 */
public interface TransformableState {
  /** Whether a transformation is in progress on the host (a gesture, as last reported). */
  public val isTransformInProgress: Boolean
}

private class DefaultTransformableState(private val onTransformation: (Float, Offset, Float) -> Unit) : TransformableState {
  private var inProgress by mutableStateOf(false)
  override val isTransformInProgress: Boolean get() = inProgress

  fun dispatch(zoomChange: Float, panChange: Offset, rotationChange: Float) = onTransformation(zoomChange, panChange, rotationChange)

  fun progress(value: Boolean) {
    inProgress = value
  }
}

/** Compose's `TransformableState(onTransformation)`. */
public fun TransformableState(onTransformation: (zoomChange: Float, panChange: Offset, rotationChange: Float) -> Unit): TransformableState =
  DefaultTransformableState(onTransformation)

/**
 * Compose's `rememberTransformableState`: [onTransformation] is called, in the guest, with each change of a gesture the host
 * reports (the host has already moved nothing: a visual that follows the gesture reads the guest's state). The latest lambda is
 * the one called.
 */
@Composable
public fun rememberTransformableState(onTransformation: (zoomChange: Float, panChange: Offset, rotationChange: Float) -> Unit): TransformableState {
  val current = rememberUpdatedState(onTransformation)
  return remember { TransformableState { zoom, pan, rotation -> current.value(zoom, pan, rotation) } }
}

private const val KIND_TRANSFORM = 0
private const val KIND_PROGRESS = 1

private fun IntArray.float(at: Int): Float = Float.fromBits((this[at] shl 16) or (this[at + 1] and 0xFFFF))

/** Compose's `Modifier.transformable(state, lockRotationOnZoomPan, enabled)`: a pan is taken in every direction. */
public fun Modifier.transformable(
  state: TransformableState,
  lockRotationOnZoomPan: Boolean = false,
  enabled: Boolean = true,
): Modifier = transformableBy(state, lockRotationOnZoomPan, enabled) { PanAnswers.ALWAYS }

/**
 * Compose's `Modifier.transformable` with [canPan], which says whether a one-finger movement is this modifier's (a zoomed picture)
 * or its parent's (the pager's): `canPan = { scale > 1f }`, `{ it.x > 0f }`.
 *
 * The host asks at a touch and cannot wait for the guest, so [canPan] is asked in advance, for every direction (design §49), when
 * the widget composes and again when state it reads changes; it must not have side effects. A change is on the host a guest frame
 * later. The offset it is given is one pixel long: one that asks for a distance (`it.getDistance() > 20f`) is answered for one
 * pixel, and that is reported.
 */
public fun Modifier.transformable(
  state: TransformableState,
  canPan: (Offset) -> Boolean,
  lockRotationOnZoomPan: Boolean = false,
  enabled: Boolean = true,
): Modifier {
  // Derived: the widget that carries the modifier composes again when an answer changes, not at every change of what canPan reads.
  val answers = derivedStateOf { PanAnswers.ask(canPan) { AnimationMismatches.report(PAN_BY_DISTANCE) } }
  return transformableBy(state, lockRotationOnZoomPan, enabled) { answers.value }
}

private const val PAN_BY_DISTANCE =
  "Modifier.transformable's canPan gives another answer for a longer movement in the same direction. The host cannot ask it at a touch, " +
    "so it has the answers for a movement of one pixel in each direction (docs/COMPOSE_GENERATOR_DESIGN.md §49). If a short movement " +
    "must not pan, ignore it in onTransformation."

private fun Modifier.transformableBy(
  state: TransformableState,
  lockRotationOnZoomPan: Boolean,
  enabled: Boolean,
  canPan: () -> Int,
): Modifier = then(
  ModifierWordsEventElement(
    feature = null,
    what = "Modifier.transformable",
    lambda = { words ->
      val target = state as? DefaultTransformableState
      if (target != null && words.isNotEmpty()) {
        when (words[0]) {
          KIND_TRANSFORM -> if (words.size >= 9) {
            target.dispatch(words.float(1), Offset(words.float(3), words.float(5)), words.float(7))
          }
          KIND_PROGRESS -> if (words.size >= 2) target.progress(words[1] != 0)
          else -> reportUnknownKind("Modifier.transformable", words[0])
        }
      }
    },
  ) { handle ->
    ExtraTransformableImpl(lockRotationOnZoomPan = lockRotationOnZoomPan, enabled = enabled, onEvent = handle, canPan = canPan())
  },
)
