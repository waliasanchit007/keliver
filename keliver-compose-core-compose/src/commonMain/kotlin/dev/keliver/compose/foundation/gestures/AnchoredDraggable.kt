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
@file:Suppress("UNUSED_PARAMETER")

package dev.keliver.compose.foundation.gestures

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.animation.core.AnimationSpec
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.core.compose.ExtraAnchoredDraggableImpl
import dev.keliver.compose.foundation.OverscrollEffect
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.foundation.text.input.AnchoredDraggableMembers
import dev.keliver.compose.foundation.text.input.HandWrittenRemoteTypes
import dev.keliver.compose.internal.ModifierRemoteElement
import dev.keliver.compose.internal.interactionReport
import dev.keliver.compose.internal.reportUnknownKind
import dev.keliver.compose.remote.PerFrameField
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.Modifier
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.put

/*
 * MS4-47 slice 3 (docs/COMPOSE_GENERATOR_DESIGN.md §41.2): Compose's `Modifier.anchoredDraggable` with `AnchoredDraggableState`
 * and `DraggableAnchors {}`. The drag, the settle and the fling are Compose's own on the host, over a real
 * `AnchoredDraggableState` the host makes from this object's wire (a remote object carried on the modifier, as the focus
 * requester is). The guest's state is a MIRROR: the anchors and the commands (`animateTo`, `snapTo`) go to the host; the host's
 * `currentValue`, `settledValue`, `targetValue`, `offset`, `lastVelocity` and `isAnimationRunning` come back as one event of
 * words after each frame they change in (exact floats), so a guest reads them a guest frame after the host moved. An anchor's
 * VALUE (`T`) never crosses: each distinct value is given a small integer the first time the guest sees it, and the host's
 * state is over those integers.
 */

/** Structure that represents the anchors of an [AnchoredDraggableState] (Compose's `DraggableAnchors`). */
public interface DraggableAnchors<T> {
  /** The number of anchors. */
  public val size: Int

  /** The position of [anchor], or [Float.NaN] if it has none. */
  public fun positionOf(anchor: T): Float

  /** Whether [anchor] has a position. */
  public fun hasPositionFor(anchor: T): Boolean

  /** The anchor closest to [position], or null if there are none. */
  public fun closestAnchor(position: Float): T?

  /** The anchor closest to [position] searching upwards or downwards, or null if there are none. */
  public fun closestAnchor(position: Float, searchUpwards: Boolean): T?

  /** The smallest position, or [Float.NaN] if there are no anchors. */
  public fun minPosition(): Float

  /** The biggest position, or [Float.NaN] if there are no anchors. */
  public fun maxPosition(): Float

  /** The anchor at [index], or null. */
  public fun anchorAt(index: Int): T?

  /** The position at [index], or [Float.NaN]. */
  public fun positionAt(index: Int): Float
}

/** Iterates over all the anchors. */
public inline fun <T> DraggableAnchors<T>.forEach(block: (key: T, position: Float) -> Unit) {
  for (i in 0 until size) {
    val key = requireNotNull(anchorAt(i)) { "There was no key at index $i. Please report a bug." }
    block(key, positionAt(i))
  }
}

/** Compose's `DraggableAnchorsConfig`: the builder of [DraggableAnchors]. */
public class DraggableAnchorsConfig<T> {
  internal val keys = mutableListOf<T>()
  internal val positions = mutableListOf<Float>()

  /** Sets the anchor position for this anchor. */
  @Suppress("BuilderSetStyle")
  public infix fun T.at(position: Float) {
    keys.add(this)
    positions.add(position)
  }
}

/** Compose's `DraggableAnchors { A at 0f; B at 100f }`. */
public fun <T : Any> DraggableAnchors(builder: DraggableAnchorsConfig<T>.() -> Unit): DraggableAnchors<T> {
  val config = DraggableAnchorsConfig<T>().apply(builder)
  return DefaultDraggableAnchors(config.keys.toList(), config.positions.toFloatArray())
}

private fun <T> emptyDraggableAnchors(): DefaultDraggableAnchors<T> = DefaultDraggableAnchors(emptyList(), FloatArray(0))

private class DefaultDraggableAnchors<T>(private val keys: List<T>, private val anchors: FloatArray) : DraggableAnchors<T> {
  init {
    require(keys.size == anchors.size) { "DraggableAnchors were constructed with inconsistent key-value sizes. Keys: $keys | Anchors: ${anchors.toList()}" }
  }

  override fun positionOf(anchor: T): Float {
    val index = keys.indexOf(anchor)
    return if (index in anchors.indices) anchors[index] else Float.NaN
  }

  override fun hasPositionFor(anchor: T): Boolean = keys.indexOf(anchor) != -1

  override fun closestAnchor(position: Float): T? {
    var minAnchorIndex = -1
    var minDistance = Float.POSITIVE_INFINITY
    anchors.forEachIndexed { index, anchorPosition ->
      val distance = abs(position - anchorPosition)
      if (distance <= minDistance) {
        minAnchorIndex = index
        minDistance = distance
      }
    }
    return keys.getOrNull(minAnchorIndex)
  }

  override fun closestAnchor(position: Float, searchUpwards: Boolean): T? {
    var minAnchorIndex = -1
    var minDistance = Float.POSITIVE_INFINITY
    anchors.forEachIndexed { index, anchorPosition ->
      val delta = if (searchUpwards) anchorPosition - position else position - anchorPosition
      val distance = if (delta < 0) Float.POSITIVE_INFINITY else delta
      if (distance <= minDistance) {
        minAnchorIndex = index
        minDistance = distance
      }
    }
    return keys.getOrNull(minAnchorIndex)
  }

  override fun minPosition(): Float = anchors.minOrNull() ?: Float.NaN

  override fun maxPosition(): Float = anchors.maxOrNull() ?: Float.NaN

  override val size: Int = anchors.size

  override fun anchorAt(index: Int): T? = keys.getOrNull(index)

  override fun positionAt(index: Int): Float = if (index in anchors.indices) anchors[index] else Float.NaN

  override fun equals(other: Any?): Boolean =
    this === other || (other is DefaultDraggableAnchors<*> && keys == other.keys && anchors.contentEquals(other.anchors))

  override fun hashCode(): Int = 31 * keys.hashCode() + anchors.contentHashCode()

  override fun toString(): String = buildString {
    append("DraggableAnchors(anchors={")
    for (i in 0 until size) {
      append("${anchorAt(i)}=${positionAt(i)}")
      if (i < size - 1) append(", ")
    }
    append("})")
  }
}

private const val NOT_IN_THE_GUEST =
  "Keliver: AnchoredDraggableState's anchoredDrag { }, settle and dispatchRawDelta run inside the host's gesture and answer it " +
    "in the same call (K13), so they are not in the guest. Use animateTo(target) or snapTo(target) to move the state, and " +
    "Modifier.anchoredDraggable to let the user drag it. (docs/COMPOSE_GENERATOR_DESIGN.md §41.2)"

private const val DECAY_SPEC =
  "Keliver: animateToWithDecay(decayAnimationSpec = …) is not in the guest: a DecayAnimationSpec has no guest value " +
    "(`exponentialDecay` and the others are not in the generated API). Leave it out: the host decays with Compose's own default, " +
    "`exponentialDecay()`. (docs/COMPOSE_GENERATOR_DESIGN.md §41.4)"

private const val START_DRAG_IMMEDIATELY =
  "Keliver: Modifier.anchoredDraggable(startDragImmediately = …) is deprecated in Compose and is not in the guest: the host's " +
    "gesture decides it (it catches an animation in progress). Leave it out. (docs/COMPOSE_GENERATOR_DESIGN.md §41.2)"

/**
 * Compose's `AnchoredDraggableDefaults`: [SnapAnimationSpec], [PositionalThreshold] and [flingBehavior]. The default decay spec is the
 * host's (`exponentialDecay()`); a guest cannot name another (a `DecayAnimationSpec` has no guest value).
 */
public object AnchoredDraggableDefaults {
  /** The default spec for snapping, a tween spec. */
  public val SnapAnimationSpec: AnimationSpec<Float> = tween()

  /** The default positional threshold, 50% of the distance. */
  public val PositionalThreshold: (Float) -> Float = { distance -> distance / 2f }

  /**
   * Compose's `AnchoredDraggableDefaults.flingBehavior`: the settle after a drag by Compose's own rule on the host (the next anchor in
   * the fling's direction past 125 dp/s, else the one past [positionalThreshold] of the distance between the two anchors the offset is
   * between). Pass it to [anchoredDraggable] as `flingBehavior`. The host asks [positionalThreshold] at the end of a drag and needs the
   * answer at once (K13), so the guest answers BEFORE it is asked: the host's only questions are the distances between neighbouring
   * anchors (and 0), so [positionalThreshold] is evaluated at each and the answers are sent with the modifier. It must therefore be
   * a pure function of its argument (it is evaluated whenever the anchors change, never at the drag). The result has its own type:
   * only the guest's [anchoredDraggable] overloads that take it accept it (Compose's `TargetedFlingBehavior` has no guest value).
   */
  public fun <T> flingBehavior(
    state: AnchoredDraggableState<T>,
    positionalThreshold: (totalDistance: Float) -> Float = PositionalThreshold,
    animationSpec: AnimationSpec<Float> = SnapAnimationSpec,
  ): AnchoredFlingBehavior<T> = AnchoredFlingBehavior(state, positionalThreshold, animationSpec)
}

/**
 * What [AnchoredDraggableDefaults.flingBehavior] returns in the guest: the thresholds of one state, which [anchoredDraggable] sends to
 * the host (design §41.4). Not Compose's `TargetedFlingBehavior`, which has no guest value.
 */
public class AnchoredFlingBehavior<T> internal constructor(
  internal val state: AnchoredDraggableState<T>,
  internal val positionalThreshold: (totalDistance: Float) -> Float,
  internal val animationSpec: AnimationSpec<Float>,
) {
  /**
   * The wire's `fling` (a JSON object, evaluated now, reading the state's anchors): `pt` = `[[distance, threshold], …]` for the distance
   * between each two neighbouring anchor positions and 0, which are the only distances the host's settle asks about; `spec` = the
   * snap spec.
   */
  internal fun json(): String {
    val positions = (0 until state.anchors.size).map { state.anchors.positionAt(it) }.filter { !it.isNaN() }.distinct().sorted()
    val distances = (listOf(0f) + positions.zipWithNext { a, b -> abs(b - a) }).distinct()
    return buildJsonObject {
      put("pt", JsonArray(distances.map { d -> JsonArray(listOf(JsonPrimitive(d), JsonPrimitive(positionalThreshold(d)))) }))
      put("spec", animationSpec.wire.json)
    }.toString()
  }

  /**
   * Equal when it is for the same state and sends the same thing (the evaluated table and the spec), not when it is the same object: the
   * lambdas of a new one made on each recomposition are new objects, and an unequal modifier would recompose the stub each time (#497).
   */
  override fun equals(other: Any?): Boolean = this === other || (other is AnchoredFlingBehavior<*> && state === other.state && json() == other.json())

  override fun hashCode(): Int = 31 * state.hashCode() + json().hashCode()
}

/**
 * Compose's `AnchoredDraggableState`: the state of [anchoredDraggable]. Its [anchors] and its commands ([animateTo], [snapTo]) go to the
 * host's real state; its fields are the host's, as last reported (a guest frame after the host moved), so a visual that follows the drag
 * reads them one frame late; a per-frame lambda (`Modifier.offset { … }`, `progress = { … }`) that reads [offset], [requireOffset] or [progress] is
 * the host's offset each frame instead (§41.4). Pass it to one
 * [anchoredDraggable] at a time. [T] needs a stable `equals` and `hashCode` (an enum, an `Int`, a data class): each distinct value is kept,
 * with its id, for the life of the state, so values made fresh on each update with identity equality would accumulate.
 */
@Stable
public class AnchoredDraggableState<T>(initialValue: T) {
  /** Compose's constructor with anchors: the offset is at [initialValue]'s anchor at once. */
  public constructor(initialValue: T, anchors: DraggableAnchors<T>) : this(initialValue) {
    this.anchors = anchors
    snapLocally(initialValue)
  }

  // The value ids: the host's state is over these integers (index in [keys]); a value keeps its id for the life of the state.
  private val keys = ArrayList<T>()
  private val ids = HashMap<T, Int>()

  private fun idOf(value: T): Int = ids.getOrPut(value) {
    keys.add(value)
    keys.size - 1
  }

  private fun valueOf(id: Int): T? = if (id in keys.indices) keys[id] else null

  init {
    idOf(initialValue)
  }

  /**
   * The anchors' target the last [updateAnchors] asked the host to settle at, as a value id (-1: the host chooses). Cleared once a host
   * report echoes [anchorsGeneration] (or a later one), so a host state made later (the modifier left composition and came back) is not
   * given it again.
   */
  private var anchorsTarget: Int by mutableStateOf(-1)

  /**
   * Which [updateAnchors] call the wire carries (1, 2, …; 0 before any). The host echoes the number of the anchors it has APPLIED as the
   * report's last word, and [anchorsTarget] is cleared only by a report that echoes this one or a later one: a report sent before the
   * host composed the new anchors (it comes every frame during a drag or an animation) must not clear a target the host has not seen.
   */
  private var anchorsGeneration: Int by mutableStateOf(0)

  // U64 (17): `ReadGatedReports` is observed from the start (it tells the host this guest reads offset and velocity through the read
  // signal); `Offset` and `LastVelocity` join `observed` only when a read outside a per-frame lambda signals them.
  internal val remote: RemoteObject = RemoteObject(
    RemoteObject.nextId(),
    HandWrittenRemoteTypes.AnchoredDraggableState,
    "AnchoredDraggableState",
    observeAtStart = listOf(AnchoredDraggableMembers.ReadGatedReports),
  ) {
    buildJsonObject {
      // Where a host state made NOW starts: the current value, as Compose's hoisted state keeps its position when the modifier leaves
      // composition and comes back. Read without observation: the wire is not rebuilt on each value change.
      put("initial", Snapshot.withoutReadObservation { idOf(currentValue) })
      put("target", anchorsTarget)
      put("gen", anchorsGeneration)
      val a = anchors
      put(
        "anchors",
        JsonArray(
          (0 until a.size).map { i ->
            // The ids of the values, in the anchors' order: the host builds its own `DraggableAnchors<Int>` from them.
            @Suppress("UNCHECKED_CAST")
            JsonArray(listOf(JsonPrimitive(idOf(a.anchorAt(i) as T)), JsonPrimitive(a.positionAt(i))))
          },
        ),
      )
    }
  }.also {
    // MS4-47 remainder (design §41.4): the offset is a per-frame input. A per-frame lambda that reads `offset`, `requireOffset()` or
    // `progress(from, to)` is probed over it and the host evaluates the form against its own state each frame (HostRemoteObjects).
    it.perFrame(
      AnchoredDraggableMembers.Offset,
      PerFrameField("AnchoredDraggableState.offset", -16777216f, 16777216f, -1000f, 1000f),
    )
  }

  /** The offset a read sees: the probe's value inside a per-frame lambda's probe, else the guest's copy. */
  private fun offsetNow(): Float {
    remote.probedFloat(AnchoredDraggableMembers.Offset)?.let { return it }
    // U64 (17): the first read outside a per-frame lambda asks the host to report the offset (no state is written here).
    remote.observe(AnchoredDraggableMembers.Offset)
    return offsetState
  }

  /**
   * Whether [offsetState] is the host's offset as last reported (or a local snap). False after a report that left the offset out
   * (nobody had read it): the guest's copy is then only where the state last rested.
   */
  private var offsetFresh = true

  /** The current value: the closest anchor the state has passed through (as the host last reported it). */
  public var currentValue: T by mutableStateOf(initialValue)
    private set

  /** The value the state is settled at: the same as [currentValue] unless the state is moving across several anchors. */
  public var settledValue: T by mutableStateOf(initialValue)
    private set

  private var target: T by mutableStateOf(initialValue)

  /** The target value: the closest value to the offset; the current value when nothing is in progress. */
  public val targetValue: T get() = target

  /** The current offset, or [Float.NaN] until the anchors are first set. */
  public val offset: Float get() = offsetNow()

  private var offsetState: Float by mutableFloatStateOf(Float.NaN)

  private fun moveOffsetTo(value: Float) {
    offsetFresh = true
    offsetState = value
    // The newest value known, for a per-frame lambda's discovery pass (never observed: RemoteObject.peek).
    if (!value.isNaN()) remote.preset(AnchoredDraggableMembers.Offset, JsonPrimitive(value))
  }

  /**
   * The offset; fails if it was read before the anchors were set. In a per-frame lambda (`Modifier.offset { IntOffset(
   * state.requireOffset().roundToInt(), 0) }`) it is the host's offset each frame, as in Compose (design §41.4).
   */
  public fun requireOffset(): Float {
    remote.probedFloat(AnchoredDraggableMembers.Offset)?.let { return it }
    remote.observe(AnchoredDraggableMembers.Offset)
    check(!offsetState.isNaN()) {
      "The offset was read before being initialized. Did you access the offset in a phase before layout, like effects or composition?"
    }
    return offsetState
  }

  private var animating: Boolean by mutableStateOf(false)

  /** Whether an animation is in progress on the host (as last reported). */
  public val isAnimationRunning: Boolean get() = animating

  /** The velocity of the last known animation (as last reported). */
  public val lastVelocity: Float
    get() {
      remote.observe(AnchoredDraggableMembers.LastVelocity)
      return velocityState
    }

  private var velocityState: Float by mutableFloatStateOf(0f)

  /** The anchors, as last given to [updateAnchors]. */
  public var anchors: DraggableAnchors<T> by mutableStateOf(emptyDraggableAnchors())
    private set

  /**
   * The fraction of the offset between [from] and [to], within 0..1, or 1 if they are the same. In a per-frame lambda (`LinearProgressIndicator(
   * progress = { state.progress(A, B) })`) it is the clamped line the host evaluates each frame: Compose's own snap of a fraction within 1e-6
   * of 0 or 1 (a branch the host cannot evaluate) is left out there, a difference under 1e-6 of the bar (design §41.4).
   */
  public fun progress(from: T, to: T): Float {
    val fromOffset = anchors.positionOf(from)
    val toOffset = anchors.positionOf(to)
    val probed = remote.probedFloat(AnchoredDraggableMembers.Offset)
    if (probed == null) remote.observe(AnchoredDraggableMembers.Offset)
    val currentOffset = (probed ?: offsetState).coerceIn(min(fromOffset, toOffset), max(fromOffset, toOffset))
    val fraction = (currentOffset - fromOffset) / (toOffset - fromOffset)
    if (probed != null && !fraction.isNaN()) return fraction.coerceIn(0f, 1f)
    return if (!fraction.isNaN()) {
      if (fraction < 1e-6f) {
        0f
      } else if (fraction > 1 - 1e-6f) {
        1f
      } else {
        abs(fraction)
      }
    } else {
      1f
    }
  }

  /** The progress from [settledValue] to [targetValue] (Compose deprecated it for [progress] with two values). */
  @Deprecated("Use the progress function to query the progress between two specified anchors.", ReplaceWith("progress(state.settledValue, state.targetValue)"))
  public val progress: Float
    get() {
      val a = anchors.positionOf(settledValue)
      val b = anchors.positionOf(targetValue)
      val distance = abs(b - a)
      return if (!distance.isNaN() && distance > 1e-6f) {
        val p = (requireOffset() - a) / (b - a)
        if (p < 1e-6f) {
          0f
        } else if (p > 1 - 1e-6f) {
          1f
        } else {
          p
        }
      } else {
        1f
      }
    }

  /**
   * Updates the anchors; the host's state settles at the closest anchor to its offset (Compose's default target). If nothing is in
   * progress the guest's mirror snaps at once, as Compose's does.
   */
  public fun updateAnchors(newAnchors: DraggableAnchors<T>) {
    update(newAnchors, explicit = false, newTarget = null)
  }

  /** As [updateAnchors], settling at [newTarget]. */
  public fun updateAnchors(newAnchors: DraggableAnchors<T>, newTarget: T) {
    update(newAnchors, explicit = true, newTarget = newTarget)
  }

  @Suppress("UNCHECKED_CAST")
  private fun update(newAnchors: DraggableAnchors<T>, explicit: Boolean, newTarget: T?) {
    if (anchors == newAnchors) return
    // Where the state is, for the default target: the offset as the host last reported it, or (nobody has read the offset, so the host
    // left it out) where the current value rests under the anchors it had.
    val basis = if (offsetFresh) offsetState else anchors.positionOf(currentValue)
    anchors = newAnchors
    anchorsGeneration++
    anchorsTarget = if (explicit) idOf(newTarget as T) else -1
    if (!animating) {
      // Compose's `trySnapTo(newTarget)`: the default target is the closest anchor to the offset, else the target value.
      val chosen = if (explicit) newTarget as T else (if (!basis.isNaN()) newAnchors.closestAnchor(basis) else null) ?: targetValue
      snapLocally(chosen)
    }
  }

  private fun snapLocally(value: T) {
    val position = anchors.positionOf(value)
    if (!position.isNaN()) moveOffsetTo(position)
    currentValue = value
    settledValue = value
    target = value
  }

  /**
   * The host's snapshot: word 0 the kind (1), then the ids of the current, settled and target values, the offset and the last
   * velocity as exact floats (two 16-bit words each), then whether an animation runs, then the number of the anchors the host has applied.
   */
  internal fun onHostReport(words: IntArray) {
    if (words.isNotEmpty() && words[0] != KIND_SNAPSHOT) return reportUnknownKind("Modifier.anchoredDraggable", words[0])
    if (words.size < 9) return
    valueOf(words[1])?.let { currentValue = it }
    valueOf(words[2])?.let { settledValue = it }
    valueOf(words[3])?.let { target = it }
    // Word 10 (U64 (17)): which of the offset and the velocity the host has put in this report (bit 0, bit 1). A host from before it
    // always reports both.
    val flags = if (words.size > 10) words[10] else FLAG_OFFSET or FLAG_VELOCITY
    val offsetReported = flags and FLAG_OFFSET != 0
    val reported = Float.fromBits((words[4] shl 16) or (words[5] and 0xFFFF))
    if (offsetReported) {
      // A host with no anchors yet has no offset: never overwrite a position the guest already knows with it.
      if (!reported.isNaN()) moveOffsetTo(reported)
    } else if (words[8] == 0) {
      // Nobody has read the offset, so the host left it out. Not animating is NOT "at rest": Compose's isAnimationRunning is false
      // during a finger drag too. The copy is set to the current value's anchor (not fresh), so a first read mid-drag presents that
      // anchor, possibly far from the finger, until the host's first report arrives: one guest-host round trip (measured: 2 frames,
      // `AnchoredReadGateTest` case 4). No guest-side value can be right sooner, as the host alone knows the offset.
      val rest = anchors.positionOf(currentValue)
      if (!rest.isNaN()) {
        offsetState = rest
        offsetFresh = false
      }
    } else {
      offsetFresh = false
    }
    if (flags and FLAG_VELOCITY != 0) velocityState = Float.fromBits((words[6] shl 16) or (words[7] and 0xFFFF))
    // The host has applied THESE anchors (its last word echoes this generation or a later one): an explicit target is applied, not to
    // be given to a host state made later. A report with an offset alone is not enough: it may predate the new anchors. (The host
    // sends nothing before its anchors are set, so a report that leaves the offset out is sent with them set.)
    val appliedGeneration = if (words.size > 9) words[9] else 0
    if ((!offsetReported || !reported.isNaN()) && anchorsTarget != -1 && appliedGeneration >= anchorsGeneration) anchorsTarget = -1
    animating = words[8] != 0
  }

  internal suspend fun animateToHost(targetValue: T, animationSpec: AnimationSpec<Float>) {
    remote.call(
      AnchoredDraggableMembers.AnimateTo,
      buildJsonObject {
        put("target", idOf(targetValue))
        put("spec", animationSpec.wire.json)
      },
    )
    snapLocally(targetValue)
  }

  internal suspend fun snapToHost(targetValue: T) {
    remote.call(AnchoredDraggableMembers.SnapTo, buildJsonObject { put("target", idOf(targetValue)) })
    snapLocally(targetValue)
  }

  /** Runs the host's `animateToWithDecay` (the default decay) and returns the velocity it consumed; the mirror is then at [targetValue]. */
  internal suspend fun animateToWithDecayHost(targetValue: T, velocity: Float, snapAnimationSpec: AnimationSpec<Float>): Float {
    val consumed = remote.call(
      AnchoredDraggableMembers.AnimateToWithDecay,
      buildJsonObject {
        put("target", idOf(targetValue))
        put("velocity", velocity)
        put("spec", snapAnimationSpec.wire.json)
      },
    )
    snapLocally(targetValue)
    return (consumed as? JsonPrimitive)?.floatOrNull ?: 0f
  }

  @Deprecated(NOT_IN_THE_GUEST, level = DeprecationLevel.ERROR)
  public suspend fun anchoredDrag(block: Any?): Nothing = throw UnsupportedOperationException(NOT_IN_THE_GUEST)

  @Deprecated(NOT_IN_THE_GUEST, level = DeprecationLevel.ERROR)
  public suspend fun anchoredDrag(targetValue: T, block: Any?): Nothing = throw UnsupportedOperationException(NOT_IN_THE_GUEST)

  @Deprecated(NOT_IN_THE_GUEST, level = DeprecationLevel.ERROR)
  public suspend fun settle(animationSpec: AnimationSpec<Float>): Nothing = throw UnsupportedOperationException(NOT_IN_THE_GUEST)

  @Deprecated(NOT_IN_THE_GUEST, level = DeprecationLevel.ERROR)
  public fun dispatchRawDelta(delta: Float): Float = throw UnsupportedOperationException(NOT_IN_THE_GUEST)

  public companion object {
    internal const val KIND_SNAPSHOT: Int = 1
    private const val FLAG_OFFSET: Int = 1
    private const val FLAG_VELOCITY: Int = 2

    /** Compose's `Saver()`: the current value is saved, the state restored at it. */
    public fun <T : Any> Saver(): Saver<AnchoredDraggableState<T>, T> = Saver(
      save = { it.currentValue },
      restore = { AnchoredDraggableState(it) },
    )
  }
}

/** Compose's `snapTo`: moves to [targetValue] without an animation; waits for the host's state (a modifier that carries this state). */
public suspend fun <T> AnchoredDraggableState<T>.snapTo(targetValue: T) {
  snapToHost(targetValue)
}

/** Compose's `animateTo`: animates to [targetValue] with [animationSpec]; cancelled as in Compose when a drag starts. */
public suspend fun <T> AnchoredDraggableState<T>.animateTo(
  targetValue: T,
  animationSpec: AnimationSpec<Float> = AnchoredDraggableDefaults.SnapAnimationSpec,
) {
  animateToHost(targetValue, animationSpec)
}

/**
 * Compose's `animateToWithDecay`: like [animateTo], but a fling velocity high enough to reach [targetValue] decays there (the host's
 * `exponentialDecay()`); returns the velocity consumed. The decay spec cannot be given (error overload below).
 */
public suspend fun <T> AnchoredDraggableState<T>.animateToWithDecay(
  targetValue: T,
  velocity: Float,
  snapAnimationSpec: AnimationSpec<Float> = AnchoredDraggableDefaults.SnapAnimationSpec,
): Float = animateToWithDecayHost(targetValue, velocity, snapAnimationSpec)

@Deprecated(DECAY_SPEC, level = DeprecationLevel.ERROR)
public suspend fun <T> AnchoredDraggableState<T>.animateToWithDecay(
  targetValue: T,
  velocity: Float,
  snapAnimationSpec: AnimationSpec<Float>,
  decayAnimationSpec: Any?,
): Float = throw UnsupportedOperationException(DECAY_SPEC)

private data class AnchoredSettings(val orientation: Orientation, val enabled: Boolean, val reverse: Int, val fling: AnchoredFlingBehavior<*>?)

private fun <T> Modifier.anchored(
  state: AnchoredDraggableState<T>,
  orientation: Orientation,
  enabled: Boolean,
  reverse: Int,
  fling: AnchoredFlingBehavior<T>?,
  interactionSource: MutableInteractionSource?,
): Modifier {
  require(fling == null || fling.state === state) {
    "Keliver: the AnchoredDraggableDefaults.flingBehavior given to Modifier.anchoredDraggable was made for another AnchoredDraggableState."
  }
  return then(interactionReport(interactionSource)).then(
    ModifierRemoteElement(
      feature = null,
      what = "Modifier.anchoredDraggable",
      remote = state.remote,
      onReport = state::onHostReport,
      settings = AnchoredSettings(orientation, enabled, reverse, fling),
      factory = { wire, handle ->
        ExtraAnchoredDraggableImpl(
          state = wire,
          orientation = orientation.ordinal,
          enabled = enabled,
          reverseDirection = reverse,
          onEvent = handle,
          fling = fling?.json() ?: "",
        )
      },
    ),
  )
}

/**
 * Compose's `Modifier.anchoredDraggable(state, orientation, enabled, …)`: the gesture and the settle are Compose's own on the host.
 * [interactionSource] is told the host's drag (`collectIsDraggedAsState`, design §46b). [overscrollEffect] and [flingBehavior] can only
 * be null here (their types have no guest value); the host's default fling applies.
 */
public fun <T> Modifier.anchoredDraggable(
  state: AnchoredDraggableState<T>,
  orientation: Orientation,
  enabled: Boolean = true,
  interactionSource: MutableInteractionSource? = null,
  overscrollEffect: OverscrollEffect? = null,
  flingBehavior: FlingBehavior? = null,
): Modifier = anchored(state, orientation, enabled, -1, null, interactionSource)

/** As above with [reverseDirection] given (otherwise horizontal drags reverse in a right-to-left layout). */
public fun <T> Modifier.anchoredDraggable(
  state: AnchoredDraggableState<T>,
  reverseDirection: Boolean,
  orientation: Orientation,
  enabled: Boolean = true,
  interactionSource: MutableInteractionSource? = null,
  overscrollEffect: OverscrollEffect? = null,
  flingBehavior: FlingBehavior? = null,
): Modifier = anchored(state, orientation, enabled, if (reverseDirection) 1 else 0, null, interactionSource)

/**
 * As the first overload with the guest's [AnchoredDraggableDefaults.flingBehavior] (its thresholds go to the host with the modifier;
 * design §41.4). The same call site as Compose's: `flingBehavior = AnchoredDraggableDefaults.flingBehavior(state, …)`. Required here, so
 * a call that leaves it out or passes null keeps the overloads above.
 */
public fun <T> Modifier.anchoredDraggable(
  state: AnchoredDraggableState<T>,
  orientation: Orientation,
  enabled: Boolean = true,
  interactionSource: MutableInteractionSource? = null,
  overscrollEffect: OverscrollEffect? = null,
  flingBehavior: AnchoredFlingBehavior<T>,
): Modifier = anchored(state, orientation, enabled, -1, flingBehavior, interactionSource)

/** As above with [reverseDirection] given. */
public fun <T> Modifier.anchoredDraggable(
  state: AnchoredDraggableState<T>,
  reverseDirection: Boolean,
  orientation: Orientation,
  enabled: Boolean = true,
  interactionSource: MutableInteractionSource? = null,
  overscrollEffect: OverscrollEffect? = null,
  flingBehavior: AnchoredFlingBehavior<T>,
): Modifier = anchored(state, orientation, enabled, if (reverseDirection) 1 else 0, flingBehavior, interactionSource)

@Deprecated(START_DRAG_IMMEDIATELY, level = DeprecationLevel.ERROR)
public fun <T> Modifier.anchoredDraggable(
  state: AnchoredDraggableState<T>,
  orientation: Orientation,
  enabled: Boolean = true,
  interactionSource: MutableInteractionSource? = null,
  overscrollEffect: OverscrollEffect? = null,
  startDragImmediately: Boolean,
  flingBehavior: FlingBehavior? = null,
): Modifier = throw UnsupportedOperationException(START_DRAG_IMMEDIATELY)

@Deprecated(START_DRAG_IMMEDIATELY, level = DeprecationLevel.ERROR)
public fun <T> Modifier.anchoredDraggable(
  state: AnchoredDraggableState<T>,
  reverseDirection: Boolean,
  orientation: Orientation,
  enabled: Boolean = true,
  interactionSource: MutableInteractionSource? = null,
  overscrollEffect: OverscrollEffect? = null,
  startDragImmediately: Boolean,
  flingBehavior: FlingBehavior? = null,
): Modifier = throw UnsupportedOperationException(START_DRAG_IMMEDIATELY)
