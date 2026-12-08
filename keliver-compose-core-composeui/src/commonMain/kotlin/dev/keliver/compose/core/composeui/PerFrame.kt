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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.CompiledPerFrameForm
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameFormException
import dev.keliver.compose.wire.PerFrameInput
import kotlin.math.roundToInt

/*
 * MS4-51b (docs/PER_FRAME_LAMBDAS.md §6, docs/COMPOSE_GENERATOR_DESIGN.md §37): the host's half of a per-frame value
 * lambda. The guest sent the lambda's FORM ([PerFrameForm]); the renderer passes Compose a lambda that reads the form's
 * input (the real `animate*AsState` of the guest's animated reference, run here) and evaluates the form. Compose reads
 * that lambda in its own phase (draw for a progress indicator, placement for `offset {}`), so a moving input invalidates
 * that phase only, as natively, and nothing crosses the bridge while it moves. Per frame: one snapshot read, a segment
 * lookup (at most 4 comparisons), one multiply and one add in `Float`, an optional `roundToInt()`.
 *
 * A form this host cannot evaluate (a newer grammar, a malformed one) draws the guest's value at composition (its
 * fallback) and is reported once.
 */

/** The decoded form, or its fallback when this host cannot evaluate it. */
private class HostForm(val compiled: CompiledPerFrameForm?, val fallback: FloatArray)

@Composable
private fun hostForm(form: PerFrameForm?, components: Int): HostForm = remember(form) {
  if (form == null) {
    HostForm(null, FloatArray(components))
  } else {
    try {
      HostForm(form.compile(), form.fallback()!!)
    } catch (e: PerFrameFormException) {
      reportMismatchOnce(e.message ?: "a per-frame form this host cannot evaluate")
      HostForm(null, form.fallback()?.takeIf { it.size == components } ?: FloatArray(components))
    }
  }
}

/** The host's copy of the form's input: the guest's animated reference, animated here. Null for a constant form. */
@Composable
private fun inputState(input: PerFrameInput?): State<Float>? {
  if (input == null) return null
  return if (input.type == PerFrameForm.INPUT_DP) {
    val dp = animatedDpState(input.ref, Dp(input.target))
    remember(dp) {
      object : State<Float> {
        override val value: Float get() = dp.value.value
      }
    }
  } else {
    animatedFloatState(input.ref, input.target)
  }
}

/** `LinearProgressIndicator(progress = { … })`'s lambda, from the guest's form. */
@Composable
internal fun rememberHostPerFrameFloat(form: PerFrameForm?): () -> Float {
  val h = hostForm(form, 1)
  val c = h.compiled
  val input = inputState(c?.input)
  return remember(h, input) {
    when {
      c == null -> h.fallback[0].let { fb -> { fb } }
      input == null -> c.eval(0, 0f).let { k -> { k } }
      else -> {
        { c.eval(0, input.value) }
      }
    }
  }
}

/** `Modifier.offset { … }`'s lambda, from the guest's form: each component a rounded line or a constant. */
@Composable
internal fun rememberHostPerFrameIntOffset(form: PerFrameForm?): Density.() -> IntOffset {
  val h = hostForm(form, 2)
  val c = h.compiled
  val input = inputState(c?.input)
  return remember(h, input) {
    when {
      c == null -> IntOffset(h.fallback[0].roundToInt(), h.fallback[1].roundToInt()).let { fb -> { fb } }
      input == null -> IntOffset(c.evalInt(0, 0f), c.evalInt(1, 0f)).let { k -> { k } }
      else -> {
        {
          val x = input.value
          IntOffset(c.evalInt(0, x), c.evalInt(1, x))
        }
      }
    }
  }
}
