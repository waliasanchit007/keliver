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

package dev.keliver.compose.animation.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.KeliverGeneratedApi

/*
 * MS4-20b (docs/COMPOSE_GENERATOR_DESIGN.md §10): `updateTransition` and `rememberInfiniteTransition`, with the
 * `animate*` of each, as animated references through the read log (AnimatedReferences.kt).
 *
 * `updateTransition(target)` is a guest object holding the target the guest passed (exact, and the guest's own)
 * and the one before it (the segment's `initialState`). Its `animateFloat`, `animateDp` and `animateColor` return
 * the State an `animate*AsState` returns: the value the lambda gives for the target, read through the log, with a
 * reference carrying the spec `transitionSpec` gave for the segment and the transition's id (`"tr":<id>`). The host
 * runs the animation where the value is used, so nothing crosses while it runs.
 *
 * What the transition owns on the host and the guest cannot read (`currentState`, `isRunning`,
 * `totalDurationNanos`, `playTimeNanos`, `createChildTransition`, `AnimatedVisibility(transition)`) is an error
 * stub with a message, never a stale value. The guest's segment is Compose's (the previous target to the new one;
 * a `transitionSpec` that branches on `initialState`, retargeted A → B → C mid-flight with spring specs, gives
 * frames identical to native's: AnimationFamilyTest). A value retargeted while it is still moving is animated
 * as Compose's transition does (MS4-20e): the host, seeing the mark, replaces a non-spring spec with
 * `spring(visibilityThreshold)` (Compose's `interruptionSpec`) and keeps the velocity
 * (docs/COMPOSE_GENERATOR_DESIGN.md §28).
 *
 * `rememberInfiniteTransition().animateFloat(initial, target, infiniteRepeatable(...))` is the host's: the guest
 * value is [initial] (what Compose's has at time zero), the reference carries the other end, and the host runs
 * the real infinite transition. A guest read after the first frame is still [initial]: the live value is the
 * host's and does not cross. Pass it to a parameter that animates (alpha, size, offset, rotate, scale, background);
 * any other use is reported by the audit, as `animate*AsState`'s.
 */

/** As `androidx.compose.animation.core.Transition`. Built by [updateTransition]. */
public class Transition<S> internal constructor(
  initialState: S,
  /** What the call was labelled; unused on the guest. */
  public val label: String?,
) {
  private val target = mutableStateOf(initialState)
  private var previous: S = initialState

  /** MS4-20e: what the host is told this transition is (`AnimatedRef.transition`): one id per transition, from 1. */
  internal val id: Int = nextTransitionId++
  private var last: S = initialState

  /** M1 of #402's review: how many times the target state has changed (`AnimatedRef.segment`, wire `"seg"`); 0 until the first change. */
  internal var segments: Int = 0
    private set

  /** The state the transition is going to: the one the guest passed, exactly. */
  public val targetState: S get() = target.value

  /** As `Transition.Segment`: from the previous target to the current one. */
  public val segment: Segment<S> get() = SegmentImpl(previous, target.value)

  @Deprecated(
    "Keliver: 'currentState' is the state the host's animation has settled at, which the host owns and does not report to the guest. " +
      "Use 'targetState' (the state you passed), or keep your own state.",
    level = DeprecationLevel.ERROR,
  )
  public val currentState: S get() = throw UnsupportedOperationException()

  @Deprecated(
    "Keliver: 'isRunning' is the host's animation state and is not reported to the guest. Keep your own state.",
    level = DeprecationLevel.ERROR,
  )
  public val isRunning: Boolean get() = throw UnsupportedOperationException()

  @Deprecated(
    "Keliver: the transition's time is the host's frame clock and is not reported to the guest.",
    level = DeprecationLevel.ERROR,
  )
  public val playTimeNanos: Long get() = throw UnsupportedOperationException()

  @Deprecated(
    "Keliver: child transitions and the transition-taking AnimatedVisibility/AnimatedContent run on the host and are not generated yet. " +
      "Animate each value with this transition's animateFloat, animateDp and animateColor.",
    level = DeprecationLevel.ERROR,
  )
  public fun <T> createChildTransition(label: String = "ChildTransition", transformToChildState: @Composable (parentState: S) -> T): Transition<T> =
    throw UnsupportedOperationException()

  internal fun update(newTarget: S) {
    if (newTarget != last) {
      previous = last
      last = newTarget
      segments++
    }
    target.value = newTarget
  }

  /** As `Transition.Segment`. */
  public interface Segment<S> {
    public val initialState: S
    public val targetState: S

    public infix fun S.isTransitioningTo(targetState: S): Boolean = this == initialState && targetState == this@Segment.targetState
  }

  private class SegmentImpl<S>(override val initialState: S, override val targetState: S) : Segment<S>
}

// One guest runs on one thread (QuickJS); the ids need only differ within it.
private var nextTransitionId = 1

/** As `androidx.compose.animation.core.updateTransition`. */
@Composable
public fun <T> updateTransition(targetState: T, label: String? = null): Transition<T> {
  val transition = remember { Transition(targetState, label) }
  transition.update(targetState)
  return transition
}

private val transitionFloatDefault: FiniteAnimationSpec<Float> = spring(visibilityThreshold = 0.01f)

/** As `androidx.compose.animation.core.animateFloat` on a transition. */
@Composable
public fun <S> Transition<S>.animateFloat(
  transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<Float> = { transitionFloatDefault },
  label: String = "FloatAnimation",
  targetValueByState: @Composable (state: S) -> Float,
): State<Float> {
  val spec = segment.transitionSpec()
  return floatReference(targetValueByState(targetState), spec, 0.01f, label, transition = id, segment = segments)
}

/** As `androidx.compose.animation.core.animateDp` on a transition. */
@Composable
public fun <S> Transition<S>.animateDp(
  transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<Dp> = { spring(visibilityThreshold = Dp.VisibilityThreshold) },
  label: String = "DpAnimation",
  targetValueByState: @Composable (state: S) -> Dp,
): State<Dp> {
  val spec = segment.transitionSpec()
  return dpReference(targetValueByState(targetState), spec, label, transition = id, segment = segments)
}

/** Shared with `dev.keliver.compose.animation.animateColor` on a transition. */
@KeliverGeneratedApi
@Composable
public fun <S> transitionColorReference(
  transition: Transition<S>,
  transitionSpec: @Composable Transition.Segment<S>.() -> FiniteAnimationSpec<Color>,
  label: String,
  targetValueByState: @Composable (state: S) -> Color,
): State<Color> {
  val spec = transition.segment.transitionSpec()
  return colorReference(targetValueByState(transition.targetState), spec, false, label, transition = transition.id, segment = transition.segments)
}

/** As `androidx.compose.animation.core.InfiniteTransition`. Built by [rememberInfiniteTransition]; it holds nothing on the guest. */
public class InfiniteTransition internal constructor(public val label: String?)

/** As `androidx.compose.animation.core.rememberInfiniteTransition`. */
@Composable
public fun rememberInfiniteTransition(label: String = "InfiniteTransition"): InfiniteTransition = remember { InfiniteTransition(label) }

/**
 * As `InfiniteTransition.animateFloat`. The guest reads [initialValue]; the host animates it to [targetValue].
 */
@Composable
public fun InfiniteTransition.animateFloat(
  initialValue: Float,
  targetValue: Float,
  animationSpec: InfiniteRepeatableSpec<Float>,
  label: String = "FloatAnimation",
): State<Float> {
  val state = remember { LoggedState(initialValue, FloatReadHandle()) }
  return animatedReference(state, initialValue) { id ->
    AnimatedRef(id, animationSpec.wire, null, label.takeIf { it != "FloatAnimation" }, keyframeValueJson(targetValue))
  }
}

/** Shared with `dev.keliver.compose.animation.animateColor` on an infinite transition. */
@KeliverGeneratedApi
@Composable
public fun infiniteColorReference(
  initialValue: Color,
  targetValue: Color,
  animationSpec: InfiniteRepeatableSpec<Color>,
  label: String,
): State<Color> {
  val state = remember { LoggedState(initialValue, ColorReadHandle()) }
  return animatedReference(state, initialValue) { id ->
    AnimatedRef(id, animationSpec.wire, null, label.takeIf { it != "ColorAnimation" }, keyframeValueJson(targetValue))
  }
}
