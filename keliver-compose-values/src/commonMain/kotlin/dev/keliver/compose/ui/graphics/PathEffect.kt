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
package dev.keliver.compose.ui.graphics

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.KeliverErrorStub

/** An effect as the recorder reads it (the way [BrushCodec] reads a brush): the kind and its parts. */
@dev.keliver.compose.wire.KeliverGeneratedApi
public object PathEffectCodec {
  public class Parts(
    /** `corner`, `dash` or `chain`. */
    public val kind: String,
    public val radius: Float,
    public val intervals: List<Float>,
    public val phase: Float,
    public val outer: PathEffect?,
    public val inner: PathEffect?,
  )

  public fun parts(v: PathEffect): Parts = Parts(v.kind.name.lowercase(), v.radius, v.intervals.toList(), v.phase, v.outer, v.inner)
}

/**
 * The guest's `androidx.compose.ui.graphics.PathEffect`, one class (design §45.6): Compose's own API,
 * [cornerPathEffect], [dashPathEffect] and [chainPathEffect]. `stampedPathEffect` is an error stub (its
 * shape is a `Path`, which has no value form here).
 *
 * `Stroke(pathEffect = …)` and the draw members' `pathEffect` take it. A corner or chain effect crosses as the
 * call the host already replays; a dash effect has no call yet (its `FloatArray` has no form in the call
 * records), so a draw that carries one is refused at the call with a message that says so, never drawn without it.
 */
@Immutable
public class PathEffect private constructor(
  internal val kind: Kind,
  internal val radius: Float = 0f,
  internal val intervals: FloatArray = EmptyIntervals,
  internal val phase: Float = 0f,
  internal val outer: PathEffect? = null,
  internal val inner: PathEffect? = null,
) {
  internal enum class Kind { Corner, Dash, Chain }

  override fun equals(other: Any?): Boolean = other is PathEffect &&
    other.kind == kind &&
    other.radius == radius &&
    other.intervals.contentEquals(intervals) &&
    other.phase == phase &&
    other.outer == outer &&
    other.inner == inner

  override fun hashCode(): Int {
    var h = kind.hashCode()
    h = h * 31 + radius.hashCode()
    h = h * 31 + intervals.contentHashCode()
    h = h * 31 + phase.hashCode()
    h = h * 31 + (outer?.hashCode() ?: 0)
    return h * 31 + (inner?.hashCode() ?: 0)
  }

  override fun toString(): String = when (kind) {
    Kind.Corner -> "PathEffect.cornerPathEffect($radius)"
    Kind.Dash -> "PathEffect.dashPathEffect(${intervals.joinToString(prefix = "[", postfix = "]")}, $phase)"
    Kind.Chain -> "PathEffect.chainPathEffect($outer, $inner)"
  }

  public companion object {
    private val EmptyIntervals = FloatArray(0)

    /** Compose's `PathEffect.cornerPathEffect(radius)`. */
    @Stable
    public fun cornerPathEffect(radius: Float): PathEffect = PathEffect(Kind.Corner, radius = radius)

    /** Compose's `PathEffect.dashPathEffect(intervals, phase)`: an even count of at least two lengths, as Compose requires. */
    @Stable
    public fun dashPathEffect(intervals: FloatArray, phase: Float = 0f): PathEffect {
      require(intervals.size >= 2 && intervals.size % 2 == 0) { "dashPathEffect needs an even number of intervals, at least two (got ${intervals.size})" }
      return PathEffect(Kind.Dash, intervals = intervals.copyOf(), phase = phase)
    }

    /** Compose's `PathEffect.chainPathEffect(outer, inner)`. */
    @Stable
    public fun chainPathEffect(outer: PathEffect, inner: PathEffect): PathEffect = PathEffect(Kind.Chain, outer = outer, inner = inner)

    /** Not available: its shape is a `Path`, which has no value form in the guest. */
    @KeliverErrorStub
    @Deprecated(
      "Keliver: `PathEffect.stampedPathEffect` is not available: its stamp is a Path, which does not cross as a value. Draw the stamps with drawPath or a dash/corner effect.",
      level = DeprecationLevel.ERROR,
    )
    public fun stampedPathEffect(shape: Any? = null, advance: Float = 0f, phase: Float = 0f, style: Any? = null): Nothing = error("stampedPathEffect is not available")
  }
}
