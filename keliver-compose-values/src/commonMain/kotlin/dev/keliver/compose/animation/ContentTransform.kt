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

package dev.keliver.compose.animation

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.animation.core.FiniteAnimationSpec
import dev.keliver.compose.animation.core.Transition
import dev.keliver.compose.animation.core.VisibilityThreshold
import dev.keliver.compose.animation.core.spring
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.IntSize
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.toCompact
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// MS4-20c (docs/COMPOSE_GENERATOR_DESIGN.md §36): the guest side of `AnimatedContent`'s transition. The guest evaluates
// `transitionSpec` itself, against `AnimatedContentTransitionScope` below, and sends the ContentTransform it returned as
// data (the same parts `AnimatedVisibility`'s `enter` and `exit` send); the host rebuilds the real one on its scope.

/** As `androidx.compose.animation.SizeTransform`: the host's size animation between the two contents. */
public interface SizeTransform {
  public val clip: Boolean
  public fun createAnimationSpec(initialSize: IntSize, targetSize: IntSize): FiniteAnimationSpec<IntSize>
}

private class SizeTransformImpl(
  override val clip: Boolean,
  private val sizeAnimationSpec: (initialSize: IntSize, targetSize: IntSize) -> FiniteAnimationSpec<IntSize>,
) : SizeTransform {
  override fun createAnimationSpec(initialSize: IntSize, targetSize: IntSize): FiniteAnimationSpec<IntSize> =
    sizeAnimationSpec(initialSize, targetSize)
}

private val defaultSizeSpring: FiniteAnimationSpec<IntSize> = spring(visibilityThreshold = IntSize.VisibilityThreshold)

/**
 * As `androidx.compose.animation.SizeTransform`. Sizes are measured on the host, so the guest cannot give
 * [sizeAnimationSpec] the real ones: it is called with three probe sizes when the transition is sent, and a spec that
 * differs between them (a keyframe placed by `initialSize`) is an error, not a silent guess.
 */
@Stable
public fun SizeTransform(
  clip: Boolean = true,
  sizeAnimationSpec: (initialSize: IntSize, targetSize: IntSize) -> FiniteAnimationSpec<IntSize> = { _, _ -> defaultSizeSpring },
): SizeTransform = SizeTransformImpl(clip, sizeAnimationSpec)

/**
 * As `androidx.compose.animation.ContentTransform`: what [targetContentEnter] and [initialContentExit] do while the
 * content changes, which is on top ([targetContentZIndex]) and how the size follows ([sizeTransform]).
 */
@Immutable
public class ContentTransform(
  public val targetContentEnter: EnterTransition,
  public val initialContentExit: ExitTransition,
  public var targetContentZIndex: Float = 0f,
  sizeTransform: SizeTransform? = SizeTransform(),
) {
  public var sizeTransform: SizeTransform? = sizeTransform
    private set

  /** As Compose's `using`: replaces the size transform (null for none). */
  public infix fun using(sizeTransform: SizeTransform?): ContentTransform {
    this.sizeTransform = sizeTransform
    return this
  }

  /** The transition as it travels: `{"enter":[…],"exit":[…],"z":0,"size":null|{"clip":true,"spec":{…}}}`. */
  @KeliverGeneratedApi
  public fun toWire(): JsonElement = buildJsonObject {
    put("enter", JsonArray(targetContentEnter.parts))
    put("exit", JsonArray(initialContentExit.parts))
    put("z", JsonPrimitive(targetContentZIndex.toCompact()))
    val size = sizeTransform
    put("size", if (size == null) JsonNull else sizeWire(size))
  }
}

private val sizeProbes = listOf(IntSize(0, 0) to IntSize(0, 0), IntSize(137, 91) to IntSize(412, 733), IntSize(1000, 2000) to IntSize(7, 3))

private fun sizeWire(size: SizeTransform): JsonElement {
  val specs = sizeProbes.map { (from, to) -> size.createAnimationSpec(from, to).wire.json }
  require(specs.all { it == specs.first() }) {
    "Keliver: a SizeTransform's spec depends on the sizes it is given, which are measured on the host and are not known " +
      "to the guest. Use one spec for every size, or choose it by the state (initialState and targetState of the transitionSpec)."
  }
  return buildJsonObject {
    put("clip", JsonPrimitive(size.clip))
    put("spec", specs.first())
  }
}

/** As `androidx.compose.animation.togetherWith`. */
@Stable
public infix fun EnterTransition.togetherWith(exit: ExitTransition): ContentTransform = ContentTransform(this, exit)

/**
 * As `androidx.compose.animation.AnimatedContentTransitionScope`: what `transitionSpec` is called on. [initialState] is the
 * target the previous content was shown for and [targetState] the new one (both are the guest's own values). A [Transition.Segment],
 * as in Compose, so `CartState.Expanded isTransitioningTo CartState.Collapsed` chooses the transition.
 */
public class AnimatedContentTransitionScope<S> internal constructor(
  override val initialState: S,
  override val targetState: S,
) : Transition.Segment<S> {
  /** As `AnimatedContentTransitionScope.SlideDirection`. */
  @Immutable
  public class SlideDirection private constructor(internal val code: Int) {
    override fun equals(other: Any?): Boolean = other is SlideDirection && other.code == code
    override fun hashCode(): Int = code
    override fun toString(): String = NAMES[code]

    public companion object {
      private val NAMES = listOf("Left", "Right", "Up", "Down", "Start", "End")
      public val Left: SlideDirection = SlideDirection(0)
      public val Right: SlideDirection = SlideDirection(1)
      public val Up: SlideDirection = SlideDirection(2)
      public val Down: SlideDirection = SlideDirection(3)
      public val Start: SlideDirection = SlideDirection(4)
      public val End: SlideDirection = SlideDirection(5)
    }
  }

  /**
   * As Compose's `slideIntoContainer` with the default `initialOffset` (the full container width or height): the host
   * makes the real call on its scope, where the container's size is known.
   */
  @Stable
  public fun slideIntoContainer(
    towards: SlideDirection,
    animationSpec: FiniteAnimationSpec<IntOffset> = defaultSlideSpring,
  ): EnterTransition = EnterTransition(listOf(part("slideIntoContainer", animationSpec, mapOf("towards" to JsonPrimitive(towards.code)))))

  /** As Compose's `slideOutOfContainer` with the default `targetOffset` (see [slideIntoContainer]). */
  @Stable
  public fun slideOutOfContainer(
    towards: SlideDirection,
    animationSpec: FiniteAnimationSpec<IntOffset> = defaultSlideSpring,
  ): ExitTransition = ExitTransition(listOf(part("slideOutOfContainer", animationSpec, mapOf("towards" to JsonPrimitive(towards.code)))))

  /**
   * As Compose's `slideIntoContainer` with an [initialOffset]: a line of the offset for a full slide, which the host knows and which is
   * negative to the right and down (see [slideInHorizontally]).
   */
  @Stable
  public fun slideIntoContainer(
    towards: SlideDirection,
    animationSpec: FiniteAnimationSpec<IntOffset> = defaultSlideSpring,
    initialOffset: (offsetForFullSlide: Int) -> Int,
  ): EnterTransition =
    EnterTransition(listOf(slideBy("slideIntoContainerBy", towards, animationSpec, slideOffset("slideIntoContainer's initialOffset", signed = true, initialOffset))))

  /** As Compose's `slideOutOfContainer` with a [targetOffset] (see [slideIntoContainer]). */
  @Stable
  public fun slideOutOfContainer(
    towards: SlideDirection,
    animationSpec: FiniteAnimationSpec<IntOffset> = defaultSlideSpring,
    targetOffset: (offsetForFullSlide: Int) -> Int,
  ): ExitTransition =
    ExitTransition(listOf(slideBy("slideOutOfContainerBy", towards, animationSpec, slideOffset("slideOutOfContainer's targetOffset", signed = true, targetOffset))))

  private fun slideBy(name: String, towards: SlideDirection, spec: FiniteAnimationSpec<IntOffset>, by: SlideOffset): JsonElement =
    part(name, spec, mapOf("towards" to JsonPrimitive(towards.code), "by" to by.toJson()))
}

private val defaultSlideSpring: FiniteAnimationSpec<IntOffset> = spring(visibilityThreshold = IntOffset.VisibilityThreshold)

/** The scope `AnimatedContent` calls `transitionSpec` on (the guest's runtime makes it; screens never do). */
@KeliverGeneratedApi
public fun <S> animatedContentTransitionScope(initialState: S, targetState: S): AnimatedContentTransitionScope<S> =
  AnimatedContentTransitionScope(initialState, targetState)

// MS4-48 slice 1 (design §42.2): `AnimatedContentScope` moved to keliver-compose-core-compose (the same package), because it
// extends the generated `AnimatedVisibilityScope`, as Compose's does, and that interface is core's.
