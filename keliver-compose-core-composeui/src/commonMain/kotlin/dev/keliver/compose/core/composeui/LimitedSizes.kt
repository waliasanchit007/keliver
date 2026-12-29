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

import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.AnimationVector2D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredHeightIn
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredSizeIn
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.requiredWidthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.isSatisfiedBy
import androidx.compose.ui.util.fastRoundToInt
import kotlin.math.roundToInt

/*
 * Compose's size modifiers, as the generated renderers call them. Compose keeps the width and the height of a measurement in one
 * number, so a very large size of one axis leaves less room for the other, and two that do not fit together throw while the host lays
 * out, where nothing can catch it. A length alone is limited by the converters ([limitedSizeLength]); here the axis beside a very large
 * one is limited to what fits. Every size up to [ORDINARY] goes to Compose's modifier as it is, and a larger one that fits is not changed.
 */

/** The longest size, which a layout has once; `limitedLength`'s other lengths may be taken twice, and are half of it. */
private const val LONGEST_SIZE = 50_000f

/** A length of a size modifier: `Infinity` is "no limit" there, and stays. */
internal fun Dp.limitedSizeLength(): Dp {
  if (value.isNaN() || value.isInfinite() || value in -LONGEST_SIZE..LONGEST_SIZE) return this
  reportMismatchOnce("a size of more than ${LONGEST_SIZE.toInt()} dp is limited to that")
  return Dp(value.coerceIn(-LONGEST_SIZE, LONGEST_SIZE))
}

/** At any density a screen has (up to 5), a length that fits beside every other a guest can send. */
private const val ORDINARY = 1_500f

private fun Dp.isLarge(): Boolean = value > ORDINARY && value != Float.POSITIVE_INFINITY

/** The most pixels beside [px] of the other axis: `Constraints` has 31 bits for the two, split 18+13, 16+15, 15+16 or 13+18. */
private fun roomBeside(px: Int): Int = when {
  px < 0x1FFF -> 0x3FFFE
  px < 0x7FFF -> 0xFFFE
  px < 0xFFFF -> 0x7FFE
  else -> 0x1FFE
}

/** The larger of the two that is a length: `Unspecified` and `Infinity` ask for no size. */
private fun largest(a: Dp, b: Dp): Dp = if (b.isLarge() && !(a.isLarge() && a > b)) b else a

/** Limits the height a very large [width] is measured with. [required]: the width is not held within the parent's. */
private fun Modifier.besideWidth(width: Dp, required: Boolean = false): Modifier = if (!width.isLarge()) {
  this
} else {
  layout { measurable, given ->
    val asked = width.roundToPx().let { if (required) it else it.coerceAtMost(given.maxWidth) }
    val placeable = measurable.measure(given.copy(minHeight = given.minHeight.fitted(asked), maxHeight = given.maxHeight.fitted(asked)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
  }
}

/** As [besideWidth], for the width beside a very large [height]. */
private fun Modifier.besideHeight(height: Dp, required: Boolean = false): Modifier = if (!height.isLarge()) {
  this
} else {
  layout { measurable, given ->
    val asked = height.roundToPx().let { if (required) it else it.coerceAtMost(given.maxHeight) }
    val placeable = measurable.measure(given.copy(minWidth = given.minWidth.fitted(asked), maxWidth = given.maxWidth.fitted(asked)))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
  }
}

private fun Int.fitted(beside: Int): Int {
  val room = roomBeside(beside)
  if (this == Constraints.Infinity || this <= room) return this
  reportMismatchOnce("a size too large in both directions for a layout to hold; one of them is limited")
  return room
}

internal fun Modifier.limitedWidth(width: Dp): Modifier = besideWidth(width).width(width)

internal fun Modifier.limitedHeight(height: Dp): Modifier = besideHeight(height).height(height)

internal fun Modifier.limitedSize(size: Dp): Modifier = if (size.isLarge()) limitedWidth(size).limitedHeight(size) else size(size)

internal fun Modifier.limitedSize(width: Dp, height: Dp): Modifier =
  if (width.isLarge() || height.isLarge()) limitedWidth(width).limitedHeight(height) else size(width, height)

internal fun Modifier.limitedWidthIn(min: Dp, max: Dp): Modifier = besideWidth(largest(min, max)).widthIn(min, max)

internal fun Modifier.limitedHeightIn(min: Dp, max: Dp): Modifier = besideHeight(largest(min, max)).heightIn(min, max)

internal fun Modifier.limitedSizeIn(minWidth: Dp, minHeight: Dp, maxWidth: Dp, maxHeight: Dp): Modifier =
  if (largest(minWidth, maxWidth).isLarge() || largest(minHeight, maxHeight).isLarge()) {
    limitedWidthIn(minWidth, maxWidth).limitedHeightIn(minHeight, maxHeight)
  } else {
    sizeIn(minWidth, minHeight, maxWidth, maxHeight)
  }

internal fun Modifier.limitedDefaultMinSize(minWidth: Dp, minHeight: Dp): Modifier = if (minWidth.isLarge() || minHeight.isLarge()) {
  besideWidth(minWidth).defaultMinSize(minWidth = minWidth).besideHeight(minHeight).defaultMinSize(minHeight = minHeight)
} else {
  defaultMinSize(minWidth, minHeight)
}

internal fun Modifier.limitedRequiredWidth(width: Dp): Modifier = besideWidth(width, required = true).requiredWidth(width)

internal fun Modifier.limitedRequiredHeight(height: Dp): Modifier = besideHeight(height, required = true).requiredHeight(height)

internal fun Modifier.limitedRequiredSize(size: Dp): Modifier =
  if (size.isLarge()) limitedRequiredWidth(size).limitedRequiredHeight(size) else requiredSize(size)

internal fun Modifier.limitedRequiredSize(width: Dp, height: Dp): Modifier =
  if (width.isLarge() || height.isLarge()) limitedRequiredWidth(width).limitedRequiredHeight(height) else requiredSize(width, height)

internal fun Modifier.limitedRequiredWidthIn(min: Dp, max: Dp): Modifier =
  besideWidth(largest(min, max), required = true).requiredWidthIn(min, max)

internal fun Modifier.limitedRequiredHeightIn(min: Dp, max: Dp): Modifier =
  besideHeight(largest(min, max), required = true).requiredHeightIn(min, max)

internal fun Modifier.limitedRequiredSizeIn(minWidth: Dp, minHeight: Dp, maxWidth: Dp, maxHeight: Dp): Modifier =
  if (largest(minWidth, maxWidth).isLarge() || largest(minHeight, maxHeight).isLarge()) {
    limitedRequiredWidthIn(minWidth, maxWidth).limitedRequiredHeightIn(minHeight, maxHeight)
  } else {
    requiredSizeIn(minWidth, minHeight, maxWidth, maxHeight)
  }

/** The longest side of one measurement: `Constraints` keeps at most 18 bits for one axis. */
internal const val LONGEST_MEASURED_SIDE = 0x3FFFE

/**
 * An animated size (a keyframe of `expandIn`, `SizeTransform` or `animateContentSize`, or a frame between keyframes) kept within what
 * one measurement can hold: each side at least 0, the width at most [LONGEST_MEASURED_SIDE], the height at most what fits beside it.
 * Every size Compose itself measured fits already, and stays as it is; a larger one would throw while the host lays out.
 */
@PublishedApi
internal fun fittedSize(width: Int, height: Int): IntSize {
  val w = width.coerceIn(0, LONGEST_MEASURED_SIDE)
  val h = height.coerceIn(0, roomBeside(w))
  if (w != width || h != height) reportMismatchOnce("an animated size too large for a layout to hold; it is limited")
  return IntSize(w, h)
}

/**
 * [fittedSize] of a frame's vector (`IntSize.VectorConverter`'s: width, height, in pixels). Below 0 (an easing that anticipates) is
 * left to the converter, which makes it 0 as before; NaN is 0.
 */
private fun fittedSizeVector(v: AnimationVector2D): AnimationVector2D {
  val longest = LONGEST_MEASURED_SIDE.toFloat()
  if (v.v1 <= longest && v.v2 <= roomBeside(v.v1.coerceIn(0f, longest).roundToInt()) && !v.v1.isNaN() && !v.v2.isNaN()) return v
  val w = if (v.v1.isNaN()) 0f else v.v1.coerceIn(0f, longest)
  val h = if (v.v2.isNaN()) 0f else v.v2.coerceIn(0f, roomBeside(w.roundToInt()).toFloat())
  reportMismatchOnce("an animated size too large for a layout to hold; it is limited")
  return AnimationVector2D(w, h)
}

/**
 * [spec] with every frame [fittedSize]: an easing that overshoots (its y up to 1,000) or a keyframe's own easing can take a size that
 * fits past what a layout holds, so the frame itself is limited, not only its keyframes. A spring is left as it is: its overshoot is
 * at most the distance between two sizes that fit, and Compose's transitions keep a spring (not their interruption spring) only when
 * the spec IS a `SpringSpec`.
 */
internal fun fittedSizeSpec(spec: FiniteAnimationSpec<IntSize>): FiniteAnimationSpec<IntSize> = if (spec is SpringSpec<*>) spec else FittedSizeSpec(spec)

internal class FittedSizeSpec(internal val inner: FiniteAnimationSpec<IntSize>) : FiniteAnimationSpec<IntSize> {
  override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<IntSize, V>): VectorizedFiniteAnimationSpec<V> =
    FittedVectorized(inner.vectorize(converter))

  override fun equals(other: Any?): Boolean = other is FittedSizeSpec && other.inner == inner
  override fun hashCode(): Int = inner.hashCode() + 1
}

private class FittedVectorized<V : AnimationVector>(private val inner: VectorizedFiniteAnimationSpec<V>) : VectorizedFiniteAnimationSpec<V> {
  @Suppress("UNCHECKED_CAST")
  override fun getValueFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V {
    val v = inner.getValueFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)
    return if (v is AnimationVector2D) fittedSizeVector(v) as V else v
  }

  override fun getVelocityFromNanos(playTimeNanos: Long, initialValue: V, targetValue: V, initialVelocity: V): V =
    inner.getVelocityFromNanos(playTimeNanos, initialValue, targetValue, initialVelocity)

  override fun getDurationNanos(initialValue: V, targetValue: V, initialVelocity: V): Long =
    inner.getDurationNanos(initialValue, targetValue, initialVelocity)

  override fun getEndVelocity(initialValue: V, targetValue: V, initialVelocity: V): V =
    inner.getEndVelocity(initialValue, targetValue, initialVelocity)
}

/** Of a size [limitedAspectRatio] had to limit, the longer side: two sides of it fit in one measurement. */
private const val LONGEST_BY_RATIO = 32_000

/**
 * Compose's `aspectRatio`, which measures its content at exactly the size the ratio makes of one side, however long the other becomes.
 * Where that size fits, nothing changes. Where it does not, the content gets a smaller one of the same ratio.
 */
internal fun Modifier.limitedAspectRatio(ratio: Float, matchHeightConstraintsFirst: Boolean): Modifier = layout { measurable, given ->
  val asked = given.sizeOfRatio(ratio, matchHeightConstraintsFirst)
  val placeable = measurable.measure(
    if (asked.width <= roomBeside(0) && asked.height <= roomBeside(asked.width)) {
      given
    } else {
      reportMismatchOnce("an aspectRatio that makes a side too long for a layout to hold; the size is limited, the ratio kept")
      if (ratio < 1f) {
        Constraints(maxWidth = (LONGEST_BY_RATIO * ratio).toInt().coerceAtMost(asked.width), maxHeight = MOST_OF_BOTH)
      } else {
        Constraints(maxWidth = MOST_OF_BOTH, maxHeight = (LONGEST_BY_RATIO / ratio).toInt().coerceAtMost(asked.height))
      }
    },
  )
  layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}.aspectRatio(ratio, matchHeightConstraintsFirst)

/** The most pixels both axes of one measurement can have. */
private const val MOST_OF_BOTH = 0x7FFE

/** The size Compose's `aspectRatio` finds, by its own steps: the first of the four sides that makes a size within [this], else the first at all. */
private fun Constraints.sizeOfRatio(ratio: Float, matchHeightConstraintsFirst: Boolean): IntSize {
  fun ofWidth(width: Int) = IntSize(width, (width / ratio).fastRoundToInt()).takeIf { width != Constraints.Infinity && it.height > 0 }
  fun ofHeight(height: Int) = IntSize((height * ratio).fastRoundToInt(), height).takeIf { height != Constraints.Infinity && it.width > 0 }
  val sizes = if (matchHeightConstraintsFirst) {
    listOf(ofHeight(maxHeight), ofWidth(maxWidth), ofHeight(minHeight), ofWidth(minWidth))
  } else {
    listOf(ofWidth(maxWidth), ofHeight(maxHeight), ofWidth(minWidth), ofHeight(minHeight))
  }
  return sizes.firstOrNull { it != null && isSatisfiedBy(it) } ?: sizes.firstOrNull { it != null } ?: IntSize.Zero
}
