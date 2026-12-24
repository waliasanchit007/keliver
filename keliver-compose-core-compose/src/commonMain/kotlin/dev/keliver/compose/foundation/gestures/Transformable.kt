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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.core.compose.ExtraTransformableImpl
import dev.keliver.compose.internal.ModifierWordsEventElement
import dev.keliver.compose.internal.reportUnknownKind
import dev.keliver.compose.ui.Modifier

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

/**
 * Compose's `Modifier.transformable(state, lockRotationOnZoomPan, enabled)`. Compose's overload with `canPan: (Offset) -> Boolean`
 * answers per gesture on the host (K13), so it is an error ([transformable] below).
 */
public fun Modifier.transformable(
  state: TransformableState,
  lockRotationOnZoomPan: Boolean = false,
  enabled: Boolean = true,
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
    ExtraTransformableImpl(lockRotationOnZoomPan = lockRotationOnZoomPan, enabled = enabled, onEvent = handle)
  },
)

private const val CAN_PAN =
  "Keliver: Modifier.transformable(canPan = …) answers per gesture on the host (K13), so the guest cannot give it. " +
    "Use transformable(state, lockRotationOnZoomPan, enabled) and clamp the pan in onTransformation. " +
    "(docs/COMPOSE_GENERATOR_DESIGN.md §41)"

@Deprecated(CAN_PAN, level = DeprecationLevel.ERROR)
public fun Modifier.transformable(
  state: TransformableState,
  canPan: (Offset) -> Boolean,
  lockRotationOnZoomPan: Boolean = false,
  enabled: Boolean = true,
): Modifier = throw UnsupportedOperationException(CAN_PAN)
