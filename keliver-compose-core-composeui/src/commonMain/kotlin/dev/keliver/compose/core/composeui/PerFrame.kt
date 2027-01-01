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
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.wire.CompiledPerFrameForm
import dev.keliver.compose.wire.CompiledRecordedDraw
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameFormException
import dev.keliver.compose.wire.PerFrameInput
import dev.keliver.compose.wire.PerFrameLayerForm
import dev.keliver.compose.wire.PerFrameRemoteInput
import dev.keliver.compose.wire.RecordedDrawForm
import dev.keliver.compose.wire.RecordedDrawInput
import dev.keliver.compose.wire.WireNumbers
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray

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
      val compiled = form.compile()
      compiled.input?.let(::checkInput)
      compiled.input2?.let(::checkInput)
      compiled.input3?.let(::checkInput)
      HostForm(compiled, form.fallback()!!)
    } catch (e: PerFrameFormException) {
      reportMismatchOnce("a per-frame form this host cannot evaluate (${e.reason}); drawn at its value at rest")
      HostForm(null, form.fallback()?.takeIf { it.size == components } ?: FloatArray(components))
    } catch (e: Exception) {
      // The input's animation cannot be set up here (a spec this host cannot decode, an infinite transition without its
      // spec): the fallback, as for a form it cannot decode, never a crash in composition (review of #422).
      reportMismatchOnce("Keliver: a per-frame form's input cannot be animated on this host (${e::class.simpleName}); drawn at its value at rest")
      HostForm(null, form.fallback()?.takeIf { it.size == components } ?: FloatArray(components))
    }
  }
}

/**
 * What [animatedFloatState]/[animatedDpState] would decode for [input], decoded once outside composition: their errors (a
 * spec that does not decode, an infinite transition's reference without an infinite spec or without its other end) throw
 * here, where [hostForm] turns them into the fallback, instead of in the composable.
 */
private fun checkInput(input: PerFrameInput) {
  val ref = input.ref
  // [toAnimationSpec] never throws (it falls back to a tween); a form input's unreadable spec holds the form instead.
  ref.spec?.decode()
  if (input.type == PerFrameForm.INPUT_DP) {
    ref.spec?.toAnimationSpec<Dp>()
  } else {
    ref.spec?.toAnimationSpec<Float>()
    ref.infiniteTo?.let { to ->
      checkNotNull(ref.spec.toInfiniteSpec<Float>())
      // `"to":1e999` is infinite: with a line of slope 0 the form's value would be NaN, which `roundToInt()` refuses while placing.
      WireNumbers.finiteFloat(to, "an infinite transition's other end")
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

/**
 * The form's input as Compose reads it in its phase: the host's run of the guest's animated reference, or (version 2,
 * design §37.1) a remote object's per-frame field read from this root's registry, NaN when the object is not bound here or
 * has no value yet (the form then draws its fallback). Null for a constant form.
 */
@Composable
private fun inputReader(c: CompiledPerFrameForm?): (() -> Float)? = readerOf(c?.input, c?.remote)

/** The SECOND input of a two-input form (design §37.4), read as the first is: an animation run here, or a remote field. */
@Composable
private fun secondReader(c: CompiledPerFrameForm?): (() -> Float)? = readerOf(c?.input2, c?.remote2)

/** The THIRD input of a three-input form (design §37.4 (D)). */
@Composable
private fun thirdReader(c: CompiledPerFrameForm?): (() -> Float)? = readerOf(c?.input3, c?.remote3)

@Composable
private fun readerOf(input: PerFrameInput?, remote: PerFrameRemoteInput?): (() -> Float)? {
  val animated = inputState(input)
  val registry = hostRemoteReader()
  return remember(animated, remote, registry) {
    when {
      animated != null -> {
        { animated.value }
      }
      remote != null -> {
        { registry(remote.obj, remote.cls, remote.member) }
      }
      else -> null
    }
  }
}

/** A recorded drawing: its commands at rest and, when it follows values the host moves, how (docs/MOVING_DRAWINGS.md). */
private class HostDrawing(val still: JsonArray, val moving: CompiledRecordedDraw?)

private fun hostDrawing(text: String): HostDrawing? {
  var leftOut = false
  val all = parseBlock(text) { leftOut = true } ?: return null
  val form = RecordedDrawForm.formOf(all) ?: return HostDrawing(all, null)
  val still = JsonArray(all.dropLast(1))
  // The form counts the guest's commands, and some of them are not here. It has been reported.
  if (leftOut) return HostDrawing(still, null)
  return try {
    val moving = RecordedDrawForm.compile(form, still)
    for (i in moving.inputs) i.ref?.let { if (i.isColor) checkColor(it) else checkInput(PerFrameInput(it, i.type, i.target)) }
    HostDrawing(still, moving)
  } catch (e: PerFrameFormException) {
    reportMismatchOnce("a recorded drawing's form this host cannot evaluate (${e.reason}); drawn at rest")
    HostDrawing(still, null)
  } catch (e: Exception) {
    reportMismatchOnce("Keliver: a value a recorded drawing follows cannot be animated on this host (${e::class.simpleName}); drawn at rest")
    HostDrawing(still, null)
  }
}

private fun checkColor(ref: AnimatedRef) {
  ref.spec?.decode()
  ref.spec?.toAnimationSpec<Color>()
  if (ref.infiniteTo != null) checkNotNull(ref.spec.toInfiniteSpec<Color>())
}

/** Puts a moving value where [CompiledRecordedDraw.at] reads it; called in the draw phase, so that only the drawing follows it. */
private fun interface DrawInput {
  fun read(into: FloatArray, at: Int)
}

/**
 * The commands of the recorded block [text] as they are now, to be called in the draw phase; null when nothing is recorded. The
 * animations it follows run here from the first recording that names them, so that the next target starts from where they are.
 */
@Composable
internal fun rememberHostDrawing(text: String): (() -> JsonArray)? {
  val drawing = remember(text) { hostDrawing(text) }
  // An animation belongs to the guest's value and not to its place among the inputs.
  val inputs = drawing?.moving?.inputs.orEmpty().map { i -> key(i.ref?.id, i.remote?.obj, i.remote?.member) { drawInput(i) } }
  return remember(drawing, inputs) {
    val moving = drawing?.moving
    when {
      drawing == null -> null
      moving == null || !moving.moves -> {
        { drawing.still }
      }
      else -> {
        val values = FloatArray(inputs.size * RecordedDrawForm.SLOTS)
        val commands = {
          for (i in inputs.indices) inputs[i].read(values, i * RecordedDrawForm.SLOTS)
          moving.at(values) ?: drawing.still
        }
        commands
      }
    }
  }
}

@Composable
private fun drawInput(input: RecordedDrawInput): DrawInput {
  if (input.isColor) {
    val color = animatedColorState(input.ref!!, Color(input.color))
    return remember(color) {
      DrawInput { into, at ->
        val c = color.value.convert(ColorSpaces.Srgb)
        into[at] = c.alpha
        into[at + 1] = c.red
        into[at + 2] = c.green
        into[at + 3] = c.blue
      }
    }
  }
  val number = readerOf(input.ref?.let { PerFrameInput(it, input.type, input.target) }, input.remote)!!
  return remember(number) { DrawInput { into, at -> into[at] = number() } }
}

/** `LinearProgressIndicator(progress = { … })`'s lambda, from the guest's form. */
@Composable
internal fun rememberHostPerFrameFloat(form: PerFrameForm?): () -> Float {
  val h = hostForm(form, 1)
  val c = h.compiled
  val input = inputReader(c)
  val input2 = secondReader(c)
  val input3 = thirdReader(c)
  return remember(h, input, input2, input3) {
    val fb = h.fallback[0]
    // A value that is not finite (an infinite remote field times a slope of 0) is the fallback, as a NaN input is.
    when {
      c == null -> {
        { fb }
      }
      input == null -> WireNumbers.finiteOr(c.eval(0, 0f), fb).let { k -> { k } }
      input3 != null -> {
        // Three inputs (design §37.4 (D)).
        {
          val x = input()
          val y = input2!!()
          val z = input3()
          if (x.isNaN() || y.isNaN() || z.isNaN()) fb else WireNumbers.finiteOr(c.eval3(0, x, y, z), fb)
        }
      }
      input2 != null -> {
        // Two inputs (design §37.4): both read here, in the phase that reads the value.
        {
          val x = input()
          val y = input2()
          if (x.isNaN() || y.isNaN()) fb else WireNumbers.finiteOr(c.eval2(0, x, y), fb)
        }
      }
      else -> {
        {
          val x = input()
          if (x.isNaN()) fb else WireNumbers.finiteOr(c.eval(0, x), fb)
        }
      }
    }
  }
}

/** `Modifier.offset { … }`'s lambda, from the guest's form: each component a rounded line or a constant. */
@Composable
internal fun rememberHostPerFrameIntOffset(form: PerFrameForm?): Density.() -> IntOffset {
  val h = hostForm(form, 2)
  val c = h.compiled
  val input = inputReader(c)
  val input2 = secondReader(c)
  return remember(h, input, input2) {
    val fallback = IntOffset(h.fallback[0].roundToInt(), h.fallback[1].roundToInt())
    when {
      c == null -> {
        { fallback }
      }
      input == null -> IntOffset(c.evalInt(0, 0f), c.evalInt(1, 0f)).let { k -> { k } }
      input2 != null -> {
        // Two inputs (design §37.4 (E)): both read here, in the placement phase; the rounded components round as native does.
        {
          val x = input()
          val y = input2()
          val ix = if (x.isNaN() || y.isNaN()) null else c.evalInt2OrNull(0, x, y)
          val iy = if (ix == null) null else c.evalInt2OrNull(1, x, y)
          if (ix == null || iy == null) fallback else IntOffset(ix, iy)
        }
      }
      else -> {
        // A NaN value (an infinite input times a slope of 0), which `roundToInt()` refuses, is the fallback, as for two inputs.
        {
          val x = input()
          val ix = if (x.isNaN()) null else c.evalIntOrNull(0, x)
          val iy = if (ix == null) null else c.evalIntOrNull(1, x)
          if (ix == null || iy == null) fallback else IntOffset(ix, iy)
        }
      }
    }
  }
}

/**
 * `Modifier.graphicsLayer { … }`'s per-frame setters (MS4-51b slice 2b, design §37.2): a block that sets the layer's alpha,
 * translation, scale or rotation from a host value sends a `Layer:` form beside its recorded commands. The returned function
 * sets each named setter on the real scope from the form's value for the input, and the caller runs it INSIDE the
 * `graphicsLayer {}` block after the replay, so Compose reads the input in the layer phase: a moving input invalidates that
 * phase only, as natively, and nothing crosses while it moves. Null when the form is absent or this host cannot evaluate it
 * (reported once; the layer keeps the recording at rest).
 */
@Composable
internal fun rememberHostPerFrameLayer(form: PerFrameForm?): ((GraphicsLayerScope) -> Unit)? {
  if (form == null) return null
  val h = hostForm(form, form.fallback()?.size ?: 0)
  val c = h.compiled ?: return null
  val names = remember(c) { PerFrameLayerForm.names(c.ctor) } ?: return null
  val input = inputReader(c)
  val input2 = secondReader(c)
  val input3 = thirdReader(c)
  return remember(h, input, input2, input3, names) {
    { scope ->
      val x = if (input == null) 0f else input()
      val y = if (input2 == null) 0f else input2()
      val z = if (input3 == null) 0f else input3()
      for (i in names.indices) {
        val v = when {
          x.isNaN() || y.isNaN() || z.isNaN() -> h.fallback[i]
          input3 != null -> WireNumbers.finiteOr(c.eval3(i, x, y, z), h.fallback[i])
          input2 != null -> WireNumbers.finiteOr(c.eval2(i, x, y), h.fallback[i])
          else -> WireNumbers.finiteOr(c.eval(i, x), h.fallback[i])
        }
        when (names[i]) {
          "alpha" -> scope.alpha = v
          "translationX" -> scope.translationX = v
          "translationY" -> scope.translationY = v
          "scaleX" -> scope.scaleX = v
          "scaleY" -> scope.scaleY = v
          "rotationX" -> scope.rotationX = v
          "rotationY" -> scope.rotationY = v
          "rotationZ" -> scope.rotationZ = v
        }
      }
    }
  }
}
