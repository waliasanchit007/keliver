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

import androidx.compose.animation.AnimatedContentTransitionScope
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
import androidx.compose.animation.slideIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOut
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
import dev.keliver.calls.composeui.limitedLength
import dev.keliver.compose.animation.EnterTransition as K_EnterTransition
import dev.keliver.compose.animation.ExitTransition as K_ExitTransition
import dev.keliver.compose.animation.SlideOffset
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.animation.core.DecodedSpec
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.core.modifier.ExtraAnimated
import dev.keliver.compose.wire.WireNumbers
import dev.keliver.compose.wire.wireName
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalFrameReplay
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * Gate B-e (docs/COMPOSE_GENERATOR_DESIGN.md §10), hand-written once: the host's half of animated
 * references and the converters of the animation mirrors. An animated argument is wrapped in the
 * real `animate*AsState` (a transition's value in `animateTransitionValue`, which runs it as Compose's
 * `Transition` does, MS4-20e), so the animation runs on the host's frame clock exactly as native
 * Compose runs it.
 */

/**
 * A spec as it travelled, as the real spec for [T] (its visibility threshold decoded for [T]). An animated size's spec keeps every
 * frame within what a layout can hold ([fittedSizeSpec]).
 */
@Suppress("UNCHECKED_CAST")
internal inline fun <reified T> AnimationSpecWire.toCompose(): FiniteAnimationSpec<T> {
  val spec = toAnimationSpec<T>()
  // The guest's types keep an infinite spec out of a finite parameter; an old or hand-made bundle may not.
  val finite = spec as? FiniteAnimationSpec<T>
    ?: tween<T>().also { reportMismatchOnce("an infinite animation spec where Compose needs a finite one; a tween instead") }
  return if (T::class == IntSize::class) fittedSizeSpec(finite as FiniteAnimationSpec<IntSize>) as FiniteAnimationSpec<T> else finite
}

/** As [toCompose] for a parameter that takes any [AnimationSpec] (`animate*AsState`, an infinite transition). */
internal inline fun <reified T> AnimationSpecWire.toAnimationSpec(): AnimationSpec<T> = composeSpec(this) { threshold<T>(it) }

/**
 * A keyframe's value or a spring's threshold, read as [T] through [WireNumbers]: a `Float` or `Dp` that is not finite throws (the
 * spec is then a tween, reported, by [composeSpec]); an `IntSize` is kept within what a layout can hold ([fittedSize]).
 */
@Suppress("UNCHECKED_CAST")
@PublishedApi
internal inline fun <reified T> threshold(json: JsonElement): T? = when (T::class) {
  Float::class -> WireNumbers.finiteFloat(json, "an animation's keyframe or threshold") as T
  Dp::class -> Dp(WireNumbers.finiteFloat(json, "an animation's keyframe or threshold")) as T
  IntSize::class -> json.jsonArray.let { fittedSize(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int) } as T
  IntOffset::class -> json.jsonArray.let { IntOffset(it[0].jsonPrimitive.int, it[1].jsonPrimitive.int) } as T
  // Only a keyframe's value reads a colour (a spring has no threshold for one): its bits, as a string.
  Color::class -> Color(json.jsonPrimitive.content.toULong()) as T
  else -> null
}

/**
 * The curve of a guest's easing, as Compose's own `CubicBezierEasing` takes it: every finite x passes unchanged (an honest
 * `CubicBezierEasing(-0.2f, 0f, 1.2f, 1f)` animates as in Compose).
 *
 * What a faulty guest can send, measured over Compose 1.12's curve (`RawWireValuesTest`): a NaN throws when the curve is made; an
 * infinite x makes every frame throw; a finite x far outside 0..1 can make Compose's root search find no solution at some fractions
 * (both x at 100, at 0.0001; both near -9.7, at 0.999), which throws while the curve runs, a frame later and out of reach of
 * [composeSpec]'s catch. So a point that is not finite (or fewer than four) gives a linear curve, and a frame that Compose cannot
 * evaluate is linear at that frame ([GuardedEasing]); both reported once. A huge y gives a huge value (an animated size of 1e37
 * overflows layout), so y is kept within [EASING_Y_LIMIT].
 */
internal fun easingOf(e: List<Float>?): Easing {
  if (e == null) return LinearEasing
  if (e.size < 4 || e.any { !it.isFinite() }) {
    reportMismatchOnce("an easing curve this host cannot draw; linear instead")
    return LinearEasing
  }
  val (x1, y1, x2, y2) = e
  if (y1 !in -EASING_Y_LIMIT..EASING_Y_LIMIT || y2 !in -EASING_Y_LIMIT..EASING_Y_LIMIT) {
    reportMismatchOnce("an easing curve with a point out of range; it is kept in range")
  }
  val curve = CubicBezierEasing(x1, y1.coerceIn(-EASING_Y_LIMIT, EASING_Y_LIMIT), x2, y2.coerceIn(-EASING_Y_LIMIT, EASING_Y_LIMIT))
  // Inside 0..1 Compose's search always finds its root: the curve as Compose has it, nothing in between.
  return if (x1 in 0f..1f && x2 in 0f..1f) curve else GuardedEasing(curve)
}

/** [curve] at each fraction; linear at a fraction where Compose finds no solution (it throws), reported once. */
internal class GuardedEasing(private val curve: CubicBezierEasing) : Easing {
  override fun transform(fraction: Float): Float = try {
    curve.transform(fraction)
  } catch (e: IllegalArgumentException) {
    reportMismatchOnce("an easing curve Compose cannot evaluate at some fractions; linear there")
    fraction
  }

  override fun equals(other: Any?): Boolean = other is GuardedEasing && other.curve == curve

  override fun hashCode(): Int = curve.hashCode()
}

/** Far beyond any real curve's overshoot (CSS's own examples stay within a few units), and far from where a Float overflows. */
private const val EASING_Y_LIMIT = 1_000f

/**
 * A command's optional `animationSpec`; null, reported once, for one this host cannot read: the call is then made without it. One
 * that can be read and throws while it runs fails its command (the guest's call throws `RemoteCommandException`); the app goes on.
 */
internal fun floatSpecOrNull(json: JsonElement): AnimationSpec<Float>? = try {
  composeDecoded(AnimationSpecWire(json).decode()) { threshold<Float>(it) }
} catch (e: RuntimeException) {
  reportMismatchOnce("an animation spec this host cannot read (${e::class.simpleName}); Compose's default instead")
  null
}

@PublishedApi
internal fun <T> composeSpec(wire: AnimationSpecWire, value: (JsonElement) -> T?): AnimationSpec<T> = try {
  composeDecoded(wire.decode(), value)
} catch (e: RuntimeException) {
  // Never thrown: a newer guest's spec (or keyframe value) a released host cannot read.
  reportMismatchOnce("an animation spec this host cannot read (${e::class.simpleName}); a tween instead")
  tween()
}

/** A repeat's inner animation: a form that does not give one with a duration (an unknown kind decodes to a spring) is a tween. */
private fun <T> nested(d: DecodedSpec, value: (JsonElement) -> T?): DurationBasedAnimationSpec<T> =
  composeDecoded<T>(d, value) as? DurationBasedAnimationSpec<T>
    ?: tween<T>().also { reportMismatchOnce("a repeated animation spec without a duration; a tween instead") }

private fun DecodedSpec.hasNoLength(): Boolean = when (this) {
  is DecodedSpec.Tween -> durationMillis + delay <= 0
  is DecodedSpec.Snap -> delay <= 0
  is DecodedSpec.Keyframes -> durationMillis + delay <= 0
  else -> false // A spring or a repeat inside a repeat is a tween ([nested]), which has a length.
}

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
  is DecodedSpec.Repeatable -> if (d.animation.hasNoLength()) {
    // Compose divides by the repeated animation's length: it ends at once instead.
    reportMismatchOnce("a repeated animation of no length; it ends at once")
    snap()
  } else {
    repeatable(
      d.iterations.coerceAtLeast(1), // Compose refuses fewer.
      nested(d.animation, value),
      if (d.reverse) RepeatMode.Reverse else RepeatMode.Restart,
      StartOffset(d.offsetMillis, if (d.fastForward) StartOffsetType.FastForward else StartOffsetType.Delay),
    )
  }
  is DecodedSpec.Infinite -> infiniteRepeatable(
    nested(d.animation, value),
    if (d.reverse) RepeatMode.Reverse else RepeatMode.Restart,
    StartOffset(d.offsetMillis, if (d.fastForward) StartOffsetType.FastForward else StartOffsetType.Delay),
  )
}

/**
 * The spec of an infinite transition's reference (`infiniteTo` set), or null, reported, when it has none or one that is not
 * `infiniteRepeatable`: the caller then holds the value it was sent (never thrown in the host).
 */
internal inline fun <reified T> AnimationSpecWire?.toInfiniteSpec(): InfiniteRepeatableSpec<T>? {
  val spec = this?.toAnimationSpec<T>() as? InfiniteRepeatableSpec<T>
  if (spec == null) reportMismatchOnce("an infinite transition's reference without an infiniteRepeatable spec; the value is held")
  return spec
}

/** The animated references at the end of a widget's own chain (they name the widget's parameters). */
internal fun KeliverModifier.trailingAnimated(): List<ExtraAnimated> {
  var trailing = emptyList<ExtraAnimated>()
  forEachUnscoped { e -> trailing = if (e is ExtraAnimated) trailing + e else emptyList() }
  return trailing
}

/**
 * What the guest's animation mirrors report ([AnimationMismatches]: a custom Easing, MS4-21's untracked
 * animated value) goes to the same channel as the other mismatches this host reports, as RecordedDraw.kt
 * does for the replay's unknown commands (MS4-22). This reaches a guest that runs in this process (the
 * same-source tests, the editor's canvas); a guest in Zipline has its own copy of the object, whose
 * reports stay in its console (the println fallback) until a guest-to-host report call exists.
 */
@Composable
private fun ReportAnimationMismatchesToTheHost() {
  remember { AnimationMismatches.sink = { reportMismatchOnce(it) } }
}

/**
 * The last reference a parameter received and the target it came with. The guest sends a reference
 * only for a value the read log matched (Q3); a widget that recomposes on its own state, or whose
 * slot composes in a later pass, receives the same value with no read behind it and so no reference.
 * While that value is still the last target the animation is kept (an animation in progress goes on
 * and the next target animates), rather than ending at once.
 */
private class LastReference {
  var ref: AnimatedRef? = null
  var target: Any? = null

  /** The debug label of [ref] (it travels beside the reference, not in it: MS4-36 slice 2). */
  var label: String? = null

  fun resolve(found: ExtraAnimated?, value: Any): AnimatedRef? {
    if (found != null) {
      ref = found.ref
      label = found.label.ifEmpty { null }
      target = value
      return found.ref
    }
    if (ref != null && target == value) return ref
    ref = null
    label = null
    target = null
    return null
  }
}

// The animation is NOT keyed by the reference's id: a parameter whose reference changes id (two
// equal-target values whose reads were matched the other way round, or another value passed to it)
// keeps its animation and takes the new spec, instead of jumping to its target (H2 of #380's review).

// Compose's `Transition` interruption springs (`TransitionAnimationState.interruptionSpec`): `spring` with the
// type's entry in `VisibilityThresholdMap` (Float 0.01, Dp 0.1); a Color's converter has no entry, so plain `spring()`.
private val floatInterruption: FiniteAnimationSpec<Float> = spring(visibilityThreshold = 0.01f)
private val dpInterruption: FiniteAnimationSpec<Dp> = spring(visibilityThreshold = Dp.VisibilityThreshold)
private val colorInterruption: FiniteAnimationSpec<Color> = spring()

/**
 * MS4-20e: a value of `updateTransition` (its reference marked `"tr":<id>`), run as Compose's `Transition` runs one
 * (`TransitionAnimationState`, Compose 1.12), where `animate*AsState` would differ in three ways:
 * - a new target while the value is still running animates with [interruptionSpec] (`spring(visibilityThreshold)`)
 *   unless the new spec is a spring (`updateAnimation`'s `isInterrupted`);
 * - that new animation starts at the LAST frame's time (Transition `delayed`s it by its play time, so at the next frame
 *   it is a frame in), from that frame's value and velocity;
 * - the velocity is carried as the raw vector (`Animatable.animateTo` passes it as a `T`, and a Color's converter
 *   clamps it on the way), and is kept after the value settles, as the transition keeps it.
 * `AnimationState.animateTo` does all three with Compose's own frame code: it starts the animation from the state's
 * value and velocity vector, `sequentialAnimation` starts it at the state's last frame time, and cancelling the
 * previous run leaves both as they were. Targets arrive as `animateValueAsState`'s do (a SideEffect into a conflated
 * channel), so a target set in a frame is picked up where `animate*AsState` picks it up.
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
      // Running = the transition's `!isFinished` (the state stops running on its last frame).
      val interrupted = state.isRunning
      val next = if (interrupted && spec !is SpringSpec<*>) interruptionSpec else spec
      // Depends on first-in-first-out dispatch: the cancelled run's handler (which clears `isRunning` unless another
      // animation started) must run before the new run's first frame, as it does on today's dispatchers.
      run?.cancel()
      run = launch { state.animateTo(newTarget, next, sequentialAnimation = interrupted) }
    }
  }
  return state
}

@Composable
internal fun Float.animated(refs: List<ExtraAnimated>, name: String): Float {
  ReportAnimationMismatchesToTheHost()
  val last = remember { LastReference() }
  val ref = last.resolve(refs.lastOrNull { it.param == name }, this) ?: return this
  return animatedFloatState(ref, this, last.label).value
}

/** True while a stored frame is being drawn (`CachedFrameContent` provides it). */
@OptIn(KeliverFrameWidgetApi::class)
@Composable
private fun inFrameReplay(): Boolean = LocalFrameReplay.current

/** A constant `State` of [value] (an infinite loop held at its start inside a replayed frame); it follows the guest's value if that changes. */
@Composable
internal fun frameReplaySnapped(value: Float): State<Float> = rememberUpdatedState(value)

/**
 * The host's animation of [ref] towards [target], as the State Compose returns (MS4-51b reads it in a later phase: a
 * per-frame form's input, PerFrame.kt): `animateFloatAsState`, an infinite transition's value, or a transition's.
 */
@Composable
internal fun animatedFloatState(ref: AnimatedRef, target: Float, debugLabel: String? = null): State<Float> {
  val threshold = ref.visibilityThreshold ?: 0.01f
  // One call whatever the spec: two branches would be two composition groups, and a parameter whose
  // reference switches between the default spec and an explicit one would restart at its target.
  // The default is what Compose's own animateFloatAsState uses (spring with the threshold).
  val spec = remember(ref.spec, threshold) { ref.spec?.toAnimationSpec<Float>() ?: spring(visibilityThreshold = threshold) }
  val label = debugLabel ?: "FloatAnimation"
  // MS4-20b: an infinite transition's value (the guest sent the initial one; the reference carries the other end).
  ref.infiniteTo?.let { to ->
    val infinite = remember(ref.spec) { ref.spec.toInfiniteSpec<Float>() }
    // An end that is not finite (`"to":1e999`) is held as a loop this host cannot read is.
    val end = WireNumbers.finiteFloatOrNull(to)
    // MS4-36 slice 2c: a replayed frame is inert and shows the loop at its start (the value the guest sent): a timer that runs in
    // a stored frame would start at the replay and again at the hand-off, so it is held (frameReplaySnapped). A loop this host
    // cannot read is held the same way.
    if (infinite == null || end == null || inFrameReplay()) return frameReplaySnapped(target)
    return rememberInfiniteTransition().animateFloat(target, end, infinite, label)
  }
  // MS4-20e: a transition's value (a parameter whose reference switches between a transition's and another kind
  // changes branch, so it starts again at its target, as a parameter switching to an infinite transition does).
  if (ref.transition != 0) return animateTransitionValue(target, Float.VectorConverter, spec, floatInterruption)
  return animateFloatAsState(target, spec, threshold, label)
}

@Composable
internal fun Dp.animated(refs: List<ExtraAnimated>, name: String): Dp = animated(refs, name, ::limitedLength)

/** As [animated], for a length of a size modifier (`toComposeSize`). */
@Composable
internal fun Dp.animatedSize(refs: List<ExtraAnimated>, name: String): Dp = animated(refs, name, Dp::limitedSizeLength)

/** The target was limited where it was decoded; a spec (its easing, a keyframe) can take the value past it, so [limited] comes again. */
@Composable
private inline fun Dp.animated(refs: List<ExtraAnimated>, name: String, limited: (Dp) -> Dp): Dp {
  ReportAnimationMismatchesToTheHost()
  val last = remember { LastReference() }
  val ref = last.resolve(refs.lastOrNull { it.param == name }, this) ?: return this
  return limited(animatedDpState(ref, this, last.label).value)
}

/** As [animatedFloatState], for a `Dp`. */
@Composable
internal fun animatedDpState(ref: AnimatedRef, target: Dp, debugLabel: String? = null): State<Dp> {
  // The default is Compose's dpDefaultSpring: spring(visibilityThreshold = Dp.VisibilityThreshold).
  val spec = remember(ref.spec) { ref.spec?.toAnimationSpec<Dp>() ?: spring(visibilityThreshold = Dp.VisibilityThreshold) }
  val label = debugLabel ?: "DpAnimation"
  if (ref.transition != 0) return animateTransitionValue(target, Dp.VectorConverter, spec, dpInterruption)
  return animateDpAsState(target, spec, label)
}

@Composable
internal fun Color.animated(refs: List<ExtraAnimated>, name: String): Color {
  ReportAnimationMismatchesToTheHost()
  val last = remember { LastReference() }
  val ref = last.resolve(refs.lastOrNull { it.param == name }, this) ?: return this
  return animatedColorState(ref, this, last.label).value
}

/** As [animatedFloatState], for a `Color`. */
@Composable
internal fun animatedColorState(ref: AnimatedRef, target: Color, debugLabel: String? = null): State<Color> {
  // The default is Compose's colorDefaultSpring: spring().
  val spec = remember(ref.spec) { ref.spec?.toAnimationSpec<Color>() ?: spring() }
  val label = debugLabel ?: "ColorAnimation"
  ref.infiniteTo?.let { to ->
    val infinite = remember(ref.spec) { ref.spec.toInfiniteSpec<Color>() }
    val end = (to as? JsonPrimitive)?.content?.toULongOrNull()
    if (infinite == null || end == null || inFrameReplay()) return rememberUpdatedState(target) // held, as animatedFloatState's
    return rememberInfiniteTransition().animateColor(target, Color(end), infinite, label)
  }
  if (ref.transition != 0) {
    // As Transition.animateColor: the converter of the target's colour space.
    val converter = remember(target.colorSpace) { Color.VectorConverter(target.colorSpace) }
    return animateTransitionValue(target, converter, spec, colorInterruption)
  }
  return animateColorAsState(target, spec, label)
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

  /** An alpha, a scale or a bias: one that is not finite throws, and [readPart] uses no transition for the part, reported. */
  fun float(key: String): Float = WireNumbers.finiteFloat(args[key], "a transition's $key")
  fun bool(key: String): Boolean = args.getValue(key).jsonPrimitive.boolean
  fun alignment(key: String): BiasAlignment =
    args.getValue(key).jsonArray.let { BiasAlignment(WireNumbers.finiteFloat(it[0], "a transition's bias"), WireNumbers.finiteFloat(it[1], "a transition's bias")) }

  /** A `slideIntoContainer` or `slideOutOfContainer` direction, by the guest's `SlideDirection.code`. */
  fun slideDirection(): AnimatedContentTransitionScope.SlideDirection? = when (args["towards"]?.jsonPrimitive?.int) {
    0 -> AnimatedContentTransitionScope.SlideDirection.Left
    1 -> AnimatedContentTransitionScope.SlideDirection.Right
    2 -> AnimatedContentTransitionScope.SlideDirection.Up
    3 -> AnimatedContentTransitionScope.SlideDirection.Down
    4 -> AnimatedContentTransitionScope.SlideDirection.Start
    5 -> AnimatedContentTransitionScope.SlideDirection.End
    // A missing or unknown direction (a newer guest): the caller reports it and uses no transition for the part.
    else -> null
  }

  /** The offset of a `slideIn` or `slideOut`; throws for a line this host cannot read, before the transition is made. */
  fun slideBy(): (IntSize) -> IntOffset {
    val x = SlideOffset.fromJson(args["x"])
    val y = SlideOffset.fromJson(args["y"])
    return { size -> IntOffset(x.at(size.width), y.at(size.height)) }
  }
}

/** [part] of an enter transition, or none (reported) for a part this host cannot read: never thrown. */
private fun <T> readPart(part: JsonElement, none: T, read: (Part) -> T): T = try {
  read(Part(part))
} catch (e: RuntimeException) {
  none.also { GeneratedMismatches.report("a transition part this host cannot read (${e::class.simpleName})") }
}

/**
 * The parts as the real transition. [scope] is the `AnimatedContent`'s own (MS4-20c), which the parts that name the
 * container (`slideIntoContainer`) need; an `AnimatedVisibility` has none, and such a part is reported there.
 */
internal fun K_EnterTransition.toCompose(scope: AnimatedContentTransitionScope<*>? = null): EnterTransition = parts.fold(EnterTransition.None) { acc, json ->
  acc + readPart(json, EnterTransition.None) { p ->
    when (p.name) {
      "fadeIn" -> fadeIn(p.spec.toCompose(), p.float("alpha"))
      "scaleIn" -> scaleIn(p.spec.toCompose(), p.float("scale"))
      "expandIn" -> expandIn(p.spec.toCompose(), p.alignment("from"), p.bool("clip"))
      "expandVertically" -> expandVertically(p.spec.toCompose(), BiasAlignment.Vertical(p.float("from")), p.bool("clip"))
      "expandHorizontally" -> expandHorizontally(p.spec.toCompose(), BiasAlignment.Horizontal(p.float("from")), p.bool("clip"))
      "slideInVertically" -> slideInVertically(p.spec.toCompose())
      "slideIntoContainer" -> p.slideDirection().let { direction ->
        if (scope != null && direction != null) {
          scope.slideIntoContainer(direction, p.spec.toCompose<IntOffset>())
        } else {
          EnterTransition.None.also { GeneratedMismatches.report("enter transition slideIntoContainer (outside AnimatedContent, or an unknown direction)") }
        }
      }
      // Every slide with an offset lambda (§48): the lambda as the lines the guest found it to be.
      "slideIn" -> p.slideBy().let { by -> slideIn(p.spec.toCompose()) { by(it) } }
      "slideIntoContainerBy" -> p.slideDirection().let { direction ->
        val by = SlideOffset.fromJson(p.args.getValue("by"))
        if (scope != null && direction != null) {
          scope.slideIntoContainer(direction, p.spec.toCompose<IntOffset>()) { by.at(it) }
        } else {
          EnterTransition.None.also { GeneratedMismatches.report("enter transition slideIntoContainer (outside AnimatedContent, or an unknown direction)") }
        }
      }
      else -> EnterTransition.None.also { GeneratedMismatches.report("enter transition ${wireName(p.name)}") }
    }
  }
}

internal fun K_ExitTransition.toCompose(scope: AnimatedContentTransitionScope<*>? = null): ExitTransition = parts.fold(ExitTransition.None) { acc, json ->
  acc + readPart(json, ExitTransition.None) { p ->
    when (p.name) {
      "fadeOut" -> fadeOut(p.spec.toCompose(), p.float("alpha"))
      "scaleOut" -> scaleOut(p.spec.toCompose(), p.float("scale"))
      "shrinkOut" -> shrinkOut(p.spec.toCompose(), p.alignment("to"), p.bool("clip"))
      "shrinkVertically" -> shrinkVertically(p.spec.toCompose(), BiasAlignment.Vertical(p.float("to")), p.bool("clip"))
      "shrinkHorizontally" -> shrinkHorizontally(p.spec.toCompose(), BiasAlignment.Horizontal(p.float("to")), p.bool("clip"))
      "slideOutVertically" -> slideOutVertically(p.spec.toCompose())
      "slideOutOfContainer" -> p.slideDirection().let { direction ->
        if (scope != null && direction != null) {
          scope.slideOutOfContainer(direction, p.spec.toCompose<IntOffset>())
        } else {
          ExitTransition.None.also { GeneratedMismatches.report("exit transition slideOutOfContainer (outside AnimatedContent, or an unknown direction)") }
        }
      }
      "slideOut" -> p.slideBy().let { by -> slideOut(p.spec.toCompose()) { by(it) } }
      "slideOutOfContainerBy" -> p.slideDirection().let { direction ->
        val by = SlideOffset.fromJson(p.args.getValue("by"))
        if (scope != null && direction != null) {
          scope.slideOutOfContainer(direction, p.spec.toCompose<IntOffset>()) { by.at(it) }
        } else {
          ExitTransition.None.also { GeneratedMismatches.report("exit transition slideOutOfContainer (outside AnimatedContent, or an unknown direction)") }
        }
      }
      else -> ExitTransition.None.also { GeneratedMismatches.report("exit transition ${wireName(p.name)}") }
    }
  }
}
