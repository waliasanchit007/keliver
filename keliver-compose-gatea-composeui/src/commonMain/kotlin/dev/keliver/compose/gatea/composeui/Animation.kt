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

package dev.keliver.compose.gatea.composeui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.VectorConverter
import androidx.compose.animation.animateColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.DurationBasedAnimationSpec
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteRepeatableSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.repeatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.animation.EnterTransition as K_EnterTransition
import dev.keliver.compose.animation.ExitTransition as K_ExitTransition
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.animation.core.DecodedSpec
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.gatea.modifier.ExtraAnimated
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * Gate B-e (docs/COMPOSE_GENERATOR_DESIGN.md §10), hand-written once: the host's half of animated
 * references and the converters of the animation mirrors. An animated argument is wrapped in the
 * real `animate*AsState` (a transition's value in `animateTransitionValue`), so the animation runs on the host's
 * frame clock exactly as native Compose runs it.
 */

/** A spec as it travelled, as the real spec for [T] (its visibility threshold decoded for [T]). */
internal inline fun <reified T> AnimationSpecWire.toCompose(): FiniteAnimationSpec<T> {
  val spec = toAnimationSpec<T>()
  // The guest's types keep an infinite spec out of a finite parameter; an old or hand-made bundle may not.
  return spec as? FiniteAnimationSpec<T> ?: error("Keliver: an infinite animation spec cannot be used where Compose needs a finite one")
}

/** As [toCompose] for a parameter that takes any [AnimationSpec] (`animate*AsState`, an infinite transition). */
internal inline fun <reified T> AnimationSpecWire.toAnimationSpec(): AnimationSpec<T> = composeSpec(this) { threshold<T>(it) }

@Suppress("UNCHECKED_CAST")
@PublishedApi
internal inline fun <reified T> threshold(json: JsonElement): T? = when (T::class) {
  Float::class -> json.jsonPrimitive.float as T
  Dp::class -> Dp(json.jsonPrimitive.float) as T
  IntSize::class -> json.jsonArray.let { IntSize(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int) } as T
  IntOffset::class -> json.jsonArray.let { IntOffset(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int) } as T
  // Only a keyframe's value reads a colour (a spring has no threshold for one): its bits, as a string.
  Color::class -> Color(json.jsonPrimitive.content.toULong()) as T
  else -> null
}

private fun easingOf(e: List<Float>?): Easing = e?.let { CubicBezierEasing(it[0], it[1], it[2], it[3]) } ?: LinearEasing

@PublishedApi
internal fun <T> composeSpec(wire: AnimationSpecWire, value: (JsonElement) -> T?): AnimationSpec<T> = composeDecoded(wire.decode(), value)

private fun <T> composeDecoded(d: DecodedSpec, value: (JsonElement) -> T?): AnimationSpec<T> = when (d) {
  is DecodedSpec.Tween -> tween(d.durationMillis, d.delay, easingOf(d.easing))
  is DecodedSpec.Spring -> spring(d.dampingRatio, d.stiffness, d.threshold?.let(value))
  is DecodedSpec.Snap -> snap(d.delay)
  is DecodedSpec.Keyframes -> keyframes {
    durationMillis = d.durationMillis
    delayMillis = d.delay
    for (k in d.entries) {
      val v = value(k.value) ?: error("Keliver: a keyframe value of this animation's type cannot be read on the host")
      val entry = if (k.timestamp != null) v at k.timestamp!! else v atFraction k.fraction!!
      if (k.easingSet) entry using easingOf(k.easing)
    }
  }
  is DecodedSpec.Repeatable -> repeatable(
    d.iterations,
    composeDecoded<T>(d.animation, value) as DurationBasedAnimationSpec<T>,
    if (d.reverse) RepeatMode.Reverse else RepeatMode.Restart,
    StartOffset(d.offsetMillis, if (d.fastForward) StartOffsetType.FastForward else StartOffsetType.Delay),
  )
  is DecodedSpec.Infinite -> infiniteRepeatable(
    composeDecoded<T>(d.animation, value) as DurationBasedAnimationSpec<T>,
    if (d.reverse) RepeatMode.Reverse else RepeatMode.Restart,
    StartOffset(d.offsetMillis, if (d.fastForward) StartOffsetType.FastForward else StartOffsetType.Delay),
  )
}

/** The spec of an infinite transition's reference (`infiniteTo` set), or a Keliver error naming what the bundle sent. */
internal inline fun <reified T> AnimationSpecWire?.toInfiniteSpec(): InfiniteRepeatableSpec<T> {
  val sent = this ?: error("Keliver: an infinite transition's reference carries no animation spec (the guest bundle and this host disagree)")
  return sent.toAnimationSpec<T>() as? InfiniteRepeatableSpec<T>
    ?: error("Keliver: an infinite transition's reference carries a spec that is not infiniteRepeatable: $sent")
}

/** The animated references at the end of a widget's own chain (they name the widget's parameters). */
internal fun KeliverModifier.trailingAnimated(): List<ExtraAnimated> {
  var trailing = emptyList<ExtraAnimated>()
  forEachUnscoped { e -> trailing = if (e is ExtraAnimated) trailing + e else emptyList() }
  return trailing
}

/** See the core host's `LastReference`: keeps an animation while no reference arrives and the value is still the last target. */
private class LastReference {
  var ref: AnimatedRef? = null
  var target: Any? = null

  fun resolve(found: AnimatedRef?, value: Any): AnimatedRef? {
    if (found != null) {
      ref = found
      target = value
      return found
    }
    if (ref != null && target == value) return ref
    ref = null
    target = null
    return null
  }
}

// Not keyed by the reference's id: a changed id on the same parameter keeps the animation and takes the new spec.

// Compose `Transition`'s interruption springs (see the core host): Float 0.01, Dp 0.1, Color plain `spring()`.
private val floatInterruption: FiniteAnimationSpec<Float> = spring(visibilityThreshold = 0.01f)
private val dpInterruption: FiniteAnimationSpec<Dp> = spring(visibilityThreshold = Dp.VisibilityThreshold)
private val colorInterruption: FiniteAnimationSpec<Color> = spring()

/**
 * The core host's `animateTransitionValue` (MS4-20e): a value of `updateTransition` run as Compose's `Transition`
 * runs one (the interruption spring for a non-spring spec retargeted while running, the start at the last frame's
 * time, the velocity as the raw vector). See the core host for the mechanism.
 */
@Composable
private fun <T, V : AnimationVector> animateTransitionValue(
  targetValue: T,
  typeConverter: TwoWayConverter<T, V>,
  animationSpec: AnimationSpec<T>,
  interruptionSpec: FiniteAnimationSpec<T>,
): State<T> {
  val state = remember { AnimationState(typeConverter, targetValue) }
  val spec by rememberUpdatedState(animationSpec)
  val channel = remember { Channel<T>(Channel.CONFLATED) }
  SideEffect { channel.trySend(targetValue) }
  LaunchedEffect(channel) {
    var target = targetValue
    var run: Job? = null
    for (newTarget in channel) {
      if (newTarget == target) continue
      target = newTarget
      val interrupted = state.isRunning
      val next = if (interrupted && spec !is SpringSpec<*>) interruptionSpec else spec
      // Depends on first-in-first-out dispatch (see the core host).
      run?.cancel()
      run = launch { state.animateTo(newTarget, next, sequentialAnimation = interrupted) }
    }
  }
  return state
}

@Composable
internal fun Float.animated(refs: List<ExtraAnimated>, name: String): Float {
  val last = remember { LastReference() }
  val ref = last.resolve(refs.lastOrNull { it.param == name }?.ref, this) ?: return this
  val target = this
  val threshold = ref.visibilityThreshold ?: 0.01f
  // One call whatever the spec (see the core host); the default is Compose's own (spring with the threshold).
  val spec = remember(ref.spec, threshold) { ref.spec?.toAnimationSpec<Float>() ?: spring(visibilityThreshold = threshold) }
  val label = ref.label ?: "FloatAnimation"
  // MS4-20b: an infinite transition's value (the guest sent the initial one; the reference carries the other end).
  ref.infiniteTo?.let { to ->
    val infinite = remember(ref.spec) { ref.spec.toInfiniteSpec<Float>() }
    return rememberInfiniteTransition().animateFloat(target, to.jsonPrimitive.float, infinite, label).value
  }
  // MS4-20e: a transition's value (see the core host).
  if (ref.transition != 0) return animateTransitionValue(target, Float.VectorConverter, spec, floatInterruption).value
  return animateFloatAsState(target, spec, threshold, label).value
}

@Composable
internal fun Dp.animated(refs: List<ExtraAnimated>, name: String): Dp {
  val last = remember { LastReference() }
  val ref = last.resolve(refs.lastOrNull { it.param == name }?.ref, this) ?: return this
  val target = this
  val spec = remember(ref.spec) { ref.spec?.toAnimationSpec<Dp>() ?: spring(visibilityThreshold = Dp.VisibilityThreshold) }
  val label = ref.label ?: "DpAnimation"
  if (ref.transition != 0) return animateTransitionValue(target, Dp.VectorConverter, spec, dpInterruption).value
  return animateDpAsState(target, spec, label).value
}

@Composable
internal fun Color.animated(refs: List<ExtraAnimated>, name: String): Color {
  val last = remember { LastReference() }
  val ref = last.resolve(refs.lastOrNull { it.param == name }?.ref, this) ?: return this
  val target = this
  val spec = remember(ref.spec) { ref.spec?.toAnimationSpec<Color>() ?: spring() }
  val label = ref.label ?: "ColorAnimation"
  ref.infiniteTo?.let { to ->
    val infinite = remember(ref.spec) { ref.spec.toInfiniteSpec<Color>() }
    return rememberInfiniteTransition().animateColor(target, Color(to.jsonPrimitive.content.toULong()), infinite, label).value
  }
  if (ref.transition != 0) {
    val converter = remember(target.colorSpace) { Color.VectorConverter(target.colorSpace) }
    return animateTransitionValue(target, converter, spec, colorInterruption).value
  }
  return animateColorAsState(target, spec, label).value
}

// -------------------------------------------------------------------------------------------------
// Enter and exit transitions: the parts the guest combined, combined again with the real `+`.

private class Part(json: JsonElement) {
  val name: String
  val args: JsonObject

  init {
    val (n, a) = (json as JsonObject).entries.single()
    name = n
    args = a.jsonObject
  }

  val spec: AnimationSpecWire get() = AnimationSpecWire(args.getValue("spec"))
  fun float(key: String): Float = args.getValue(key).jsonPrimitive.float
  fun bool(key: String): Boolean = args.getValue(key).jsonPrimitive.boolean
  fun alignment(key: String): BiasAlignment = args.getValue(key).jsonArray.let { BiasAlignment(it[0].jsonPrimitive.float, it[1].jsonPrimitive.float) }
}

internal fun K_EnterTransition.toCompose(): EnterTransition = parts.fold(EnterTransition.None) { acc, json ->
  val p = Part(json)
  acc + when (p.name) {
    "fadeIn" -> fadeIn(p.spec.toCompose(), p.float("alpha"))
    "scaleIn" -> scaleIn(p.spec.toCompose(), p.float("scale"))
    "expandIn" -> expandIn(p.spec.toCompose(), p.alignment("from"), p.bool("clip"))
    "expandVertically" -> expandVertically(p.spec.toCompose(), BiasAlignment.Vertical(p.float("from")), p.bool("clip"))
    "expandHorizontally" -> expandHorizontally(p.spec.toCompose(), BiasAlignment.Horizontal(p.float("from")), p.bool("clip"))
    "slideInVertically" -> slideInVertically(p.spec.toCompose())
    else -> EnterTransition.None.also { GeneratedMismatches.report("enter transition ${p.name}") }
  }
}

internal fun K_ExitTransition.toCompose(): ExitTransition = parts.fold(ExitTransition.None) { acc, json ->
  val p = Part(json)
  acc + when (p.name) {
    "fadeOut" -> fadeOut(p.spec.toCompose(), p.float("alpha"))
    "scaleOut" -> scaleOut(p.spec.toCompose(), p.float("scale"))
    "shrinkOut" -> shrinkOut(p.spec.toCompose(), p.alignment("to"), p.bool("clip"))
    "shrinkVertically" -> shrinkVertically(p.spec.toCompose(), BiasAlignment.Vertical(p.float("to")), p.bool("clip"))
    "shrinkHorizontally" -> shrinkHorizontally(p.spec.toCompose(), BiasAlignment.Horizontal(p.float("to")), p.bool("clip"))
    "slideOutVertically" -> slideOutVertically(p.spec.toCompose())
    else -> ExitTransition.None.also { GeneratedMismatches.report("exit transition ${p.name}") }
  }
}
