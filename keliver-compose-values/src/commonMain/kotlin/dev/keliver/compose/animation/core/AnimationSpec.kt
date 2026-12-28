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
@file:Suppress("ktlint:standard:property-naming")
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.animation.core

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.ui.unit.IntSize
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.SaidOnce
import dev.keliver.compose.wire.WireDepth
import dev.keliver.compose.wire.WireNumbers
import dev.keliver.compose.wire.toCompact
import dev.keliver.compose.wire.unknownForm
import kotlin.math.abs
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/*
 * Gate B-e (docs/COMPOSE_GENERATOR_DESIGN.md §10): the guest mirrors of Compose's finite animation
 * specs and easings, written by hand like the other value codecs (§6). A spec travels as a short
 * JSON value the host turns into the real spec; the guest also runs them itself, for `Animatable`
 * on its own frame clock. `keyframes`, `repeatable` and `infiniteRepeatable` came with MS4-20b (they
 * travel as data; `Animatable` on the guest's clock runs only tween, spring and snap). Not mirrored:
 * custom `Easing` lambdas (a custom easing is reported when it is sent, not at compile time).
 */

/** The guest mirror of `androidx.compose.animation.core.Easing`. */
@Stable
public fun interface Easing {
  public fun transform(fraction: Float): Float
}

/**
 * The guest mirror of `androidx.compose.animation.core.CubicBezierEasing`. Travels as `[a,b,c,d]`;
 * the guest's own curve (for `Animatable`) solves for the parameter numerically, so a guest-side
 * frame can differ from Compose's by a rounding step.
 */
@Immutable
public class CubicBezierEasing(
  private val a: Float,
  private val b: Float,
  private val c: Float,
  private val d: Float,
) : Easing {
  internal val points: List<Float> get() = listOf(a, b, c, d)

  private fun bezier(p1: Float, p2: Float, t: Float): Float {
    val u = 1f - t
    return 3f * u * u * t * p1 + 3f * u * t * t * p2 + t * t * t
  }

  override fun transform(fraction: Float): Float {
    if (fraction <= 0f) return 0f
    if (fraction >= 1f) return 1f
    // Bisection on x(t) = fraction; x is monotonic for control points in [0, 1].
    var lo = 0f
    var hi = 1f
    var t = fraction
    repeat(32) {
      val x = bezier(a, c, t)
      if (abs(x - fraction) < 1e-6f) return bezier(b, d, t)
      if (x < fraction) lo = t else hi = t
      t = (lo + hi) / 2f
    }
    return bezier(b, d, t)
  }

  override fun equals(other: Any?): Boolean = other is CubicBezierEasing && points == other.points
  override fun hashCode(): Int = points.hashCode()
  override fun toString(): String = "CubicBezierEasing($a, $b, $c, $d)"
}

@Stable public val FastOutSlowInEasing: Easing = CubicBezierEasing(0.4f, 0.0f, 0.2f, 1.0f)

@Stable public val LinearOutSlowInEasing: Easing = CubicBezierEasing(0.0f, 0.0f, 0.2f, 1.0f)

@Stable public val FastOutLinearInEasing: Easing = CubicBezierEasing(0.4f, 0.0f, 1.0f, 1.0f)

@Stable public val LinearEasing: Easing = LinearEasingImpl

private object LinearEasingImpl : Easing {
  override fun transform(fraction: Float): Float = fraction
  override fun toString(): String = "LinearEasing"
}

/** As `androidx.compose.animation.core.AnimationConstants`. */
public object AnimationConstants {
  public const val DefaultDurationMillis: Int = 300
  public const val UnspecifiedTime: Long = Long.MIN_VALUE
}

/** As `androidx.compose.animation.core.Spring`: the same constants. */
public object Spring {
  public const val StiffnessHigh: Float = 10_000f
  public const val StiffnessMedium: Float = 1500f
  public const val StiffnessMediumLow: Float = 400f
  public const val StiffnessLow: Float = 200f
  public const val StiffnessVeryLow: Float = 50f
  public const val DampingRatioHighBouncy: Float = 0.2f
  public const val DampingRatioMediumBouncy: Float = 0.5f
  public const val DampingRatioLowBouncy: Float = 0.75f
  public const val DampingRatioNoBouncy: Float = 1f
  public const val DefaultDisplacementThreshold: Float = 0.01f
}

/** The guest mirror of `androidx.compose.animation.core.AnimationSpec`. */
public interface AnimationSpec<T>

/** The guest mirror of `androidx.compose.animation.core.FiniteAnimationSpec`. */
public interface FiniteAnimationSpec<T> : AnimationSpec<T>

/** The guest mirror of `androidx.compose.animation.core.DurationBasedAnimationSpec`. */
public interface DurationBasedAnimationSpec<T> : FiniteAnimationSpec<T>

@Immutable
public class TweenSpec<T>(
  public val durationMillis: Int = AnimationConstants.DefaultDurationMillis,
  public val delay: Int = 0,
  public val easing: Easing = FastOutSlowInEasing,
) : DurationBasedAnimationSpec<T> {
  override fun equals(other: Any?): Boolean =
    other is TweenSpec<*> && other.durationMillis == durationMillis && other.delay == delay && other.easing == easing
  override fun hashCode(): Int = (durationMillis * 31 + easing.hashCode()) * 31 + delay
}

@Immutable
public class SpringSpec<T>(
  public val dampingRatio: Float = Spring.DampingRatioNoBouncy,
  public val stiffness: Float = Spring.StiffnessMedium,
  public val visibilityThreshold: T? = null,
) : FiniteAnimationSpec<T> {
  override fun equals(other: Any?): Boolean =
    other is SpringSpec<*> &&
      other.dampingRatio == dampingRatio &&
      other.stiffness == stiffness &&
      other.visibilityThreshold == visibilityThreshold
  override fun hashCode(): Int = ((visibilityThreshold?.hashCode() ?: 0) * 31 + dampingRatio.hashCode()) * 31 + stiffness.hashCode()
}

@Immutable
public class SnapSpec<T>(public val delay: Int = 0) : DurationBasedAnimationSpec<T> {
  override fun equals(other: Any?): Boolean = other is SnapSpec<*> && other.delay == delay
  override fun hashCode(): Int = delay
}

@Stable
public fun <T> tween(
  durationMillis: Int = AnimationConstants.DefaultDurationMillis,
  delayMillis: Int = 0,
  easing: Easing = FastOutSlowInEasing,
): TweenSpec<T> = TweenSpec(durationMillis, delayMillis, easing)

@Stable
public fun <T> spring(
  dampingRatio: Float = Spring.DampingRatioNoBouncy,
  stiffness: Float = Spring.StiffnessMedium,
  visibilityThreshold: T? = null,
): SpringSpec<T> = SpringSpec(dampingRatio, stiffness, visibilityThreshold)

@Stable
public fun <T> snap(delayMillis: Int = 0): SnapSpec<T> = SnapSpec(delayMillis)

// -------------------------------------------------------------------------------------------------
// MS4-20b: keyframes, repeatable and infiniteRepeatable. Plain data like tween and spring: the host
// rebuilds the real spec, so each runs on the host's frame clock.

/** As `androidx.compose.animation.core.RepeatMode`. */
public enum class RepeatMode { Restart, Reverse }

/** As `androidx.compose.animation.core.StartOffsetType`. */
@Immutable
public class StartOffsetType private constructor(internal val code: Int) {
  override fun equals(other: Any?): Boolean = other is StartOffsetType && other.code == code
  override fun hashCode(): Int = code
  override fun toString(): String = if (code == 0) "Delay" else "FastForward"

  public companion object {
    public val Delay: StartOffsetType = StartOffsetType(0)
    public val FastForward: StartOffsetType = StartOffsetType(1)
  }
}

/** As `androidx.compose.animation.core.StartOffset`. */
@Immutable
public class StartOffset(public val offsetMillis: Int, public val offsetType: StartOffsetType = StartOffsetType.Delay) {
  override fun equals(other: Any?): Boolean = other is StartOffset && other.offsetMillis == offsetMillis && other.offsetType == offsetType
  override fun hashCode(): Int = offsetMillis * 31 + offsetType.hashCode()
  override fun toString(): String = "StartOffset($offsetMillis, $offsetType)"
}

/** As `androidx.compose.animation.core.KeyframesSpec.KeyframeEntity`. */
public class KeyframeEntity<T> internal constructor(
  internal val value: T,
  internal val timestamp: Int?,
  internal val fraction: Float?,
) {
  internal var easing: Easing = LinearEasing
  internal var easingSet: Boolean = false
}

/** As `androidx.compose.animation.core.KeyframesSpec`: built by [keyframes], sent as the entries it holds. */
@Immutable
public class KeyframesSpec<T>(internal val config: KeyframesSpecConfig<T>) : DurationBasedAnimationSpec<T> {
  /** As `KeyframesSpec.KeyframesSpecConfig`. */
  public class KeyframesSpecConfig<T> {
    public var durationMillis: Int = AnimationConstants.DefaultDurationMillis
    public var delayMillis: Int = 0
    internal val entries: MutableList<KeyframeEntity<T>> = ArrayList()

    public infix fun T.at(timeStamp: Int): KeyframeEntity<T> = KeyframeEntity(this, timeStamp, null).also { entries += it }

    public infix fun T.atFraction(fraction: Float): KeyframeEntity<T> = KeyframeEntity(this, null, fraction).also { entries += it }

    public infix fun KeyframeEntity<T>.using(easing: Easing): KeyframeEntity<T> = also {
      it.easing = easing
      it.easingSet = true
    }
  }

  /**
   * MS4-20d: the wire form, built on first use (`equals` compares it, per pass). A spec is not changed once built:
   * `keyframes { }` runs its block once. Known limit: a caller who builds a [KeyframesSpec] from a
   * [KeyframesSpecConfig] and changes the config afterwards, and passes the same instance again, gets the first wire
   * form (and the animated reference's cache, which matches the same instance, keeps the old reference). Build a new
   * spec to change one, as Compose's immutable specs require.
   */
  internal var cachedWire: JsonElement? = null

  override fun equals(other: Any?): Boolean = other is KeyframesSpec<*> && other.wireJson() == wireJson()
  override fun hashCode(): Int = wireJson().hashCode()
}

@Stable
public fun <T> keyframes(init: KeyframesSpec.KeyframesSpecConfig<T>.() -> Unit): KeyframesSpec<T> =
  KeyframesSpec(KeyframesSpec.KeyframesSpecConfig<T>().apply(init))

/** As `androidx.compose.animation.core.RepeatableSpec`. */
@Immutable
public class RepeatableSpec<T>(
  public val iterations: Int,
  public val animation: DurationBasedAnimationSpec<T>,
  public val repeatMode: RepeatMode = RepeatMode.Restart,
  public val initialStartOffset: StartOffset = StartOffset(0),
) : FiniteAnimationSpec<T> {
  init {
    require(iterations >= 1) { "Iterations count can't be less than 1, got $iterations." }
  }

  override fun equals(other: Any?): Boolean = other is RepeatableSpec<*> &&
    other.iterations == iterations &&
    other.animation == animation &&
    other.repeatMode == repeatMode &&
    other.initialStartOffset == initialStartOffset
  override fun hashCode(): Int = ((iterations * 31 + animation.hashCode()) * 31 + repeatMode.hashCode()) * 31 + initialStartOffset.hashCode()
}

/** As `androidx.compose.animation.core.InfiniteRepeatableSpec`: an [AnimationSpec], not a finite one. */
@Immutable
public class InfiniteRepeatableSpec<T>(
  public val animation: DurationBasedAnimationSpec<T>,
  public val repeatMode: RepeatMode = RepeatMode.Restart,
  public val initialStartOffset: StartOffset = StartOffset(0),
) : AnimationSpec<T> {
  override fun equals(other: Any?): Boolean = other is InfiniteRepeatableSpec<*> &&
    other.animation == animation &&
    other.repeatMode == repeatMode &&
    other.initialStartOffset == initialStartOffset
  override fun hashCode(): Int = (animation.hashCode() * 31 + repeatMode.hashCode()) * 31 + initialStartOffset.hashCode()
}

@Stable
public fun <T> repeatable(
  iterations: Int,
  animation: DurationBasedAnimationSpec<T>,
  repeatMode: RepeatMode = RepeatMode.Restart,
  initialStartOffset: StartOffset = StartOffset(0),
): RepeatableSpec<T> = RepeatableSpec(iterations, animation, repeatMode, initialStartOffset)

@Stable
public fun <T> infiniteRepeatable(
  animation: DurationBasedAnimationSpec<T>,
  repeatMode: RepeatMode = RepeatMode.Restart,
  initialStartOffset: StartOffset = StartOffset(0),
): InfiniteRepeatableSpec<T> = InfiniteRepeatableSpec(animation, repeatMode, initialStartOffset)

/** As `androidx.compose.animation.core.VisibilityThreshold` for [IntSize]. */
public val IntSize.Companion.VisibilityThreshold: IntSize get() = IntSize(1, 1)

/** As `androidx.compose.animation.core.VisibilityThreshold` for [IntOffset]. */
public val IntOffset.Companion.VisibilityThreshold: IntOffset get() = IntOffset(1, 1)

/** As `androidx.compose.animation.core.VisibilityThreshold` for [Dp]. */
public val Dp.Companion.VisibilityThreshold: Dp get() = Dp(0.1f)

/**
 * What a spec sends: `{"tween":[duration,delay,easing]}`, `{"spring":[damping,stiffness],"vt":…}`
 * or `{"snap":delay}`. An easing is `"linear"` or `[a,b,c,d]`; a visibility threshold is a number
 * (Float, Dp) or `[x,y]` (IntSize, IntOffset).
 *
 * @form animation-spec v1
 */
@Immutable
@Serializable(with = AnimationSpecWireCodec::class)
public class AnimationSpecWire(public val json: JsonElement) {
  override fun equals(other: Any?): Boolean = other is AnimationSpecWire && other.json == json
  override fun hashCode(): Int = json.hashCode()
  override fun toString(): String = json.toString()

  /**
   * MS4-20c (design §36.2): whether this is [ExplicitNull], the guest's explicit `null` for a nullable spec whose default is
   * not null (`animateItem(fadeInSpec = null)`: no fade). The host asks before it decodes.
   */
  public fun isExplicitNull(): Boolean = json == NULL_JSON

  public companion object {
    /** An explicit `null`: an object, not `JsonNull`, so no protocol path reads it as an absent property. */
    public val ExplicitNull: AnimationSpecWire = AnimationSpecWire(JsonObject(mapOf("null" to JsonPrimitive(1))))
    private val NULL_JSON: JsonElement = ExplicitNull.json
  }
}

@KeliverGeneratedApi
public object AnimationSpecWireCodec : JsonCodec<AnimationSpecWire>("dev.keliver.compose.AnimationSpec") {
  override fun toJson(value: AnimationSpecWire): JsonElement = value.json
  override fun fromJson(json: JsonElement): AnimationSpecWire = AnimationSpecWire(json)
  override fun harmless(): AnimationSpecWire = AnimationSpecWire.ExplicitNull
}

/** The spec as it travels. */
public val AnimationSpec<*>.wire: AnimationSpecWire get() = AnimationSpecWire(specJson(this))

/**
 * What the guest's animation mirrors could not send as written (a custom Easing): reported once
 * per message, and the screen keeps running with a fallback, never a crash in composition.
 */
@KeliverGeneratedApi
public object AnimationMismatches {
  public var sink: (String) -> Unit = { println("keliver-compose: $it") }
  private val said = SaidOnce()

  public fun report(message: String): Unit = said.tell(message, sink) { message }

  /** For tests: forget what was reported. */
  public fun reset(): Unit = said.clear()
}

private fun easingJson(easing: Easing): JsonElement = when (easing) {
  LinearEasing -> JsonPrimitive("linear")
  is CubicBezierEasing -> JsonArray(easing.points.map { JsonPrimitive(it.toCompact()) })
  else -> {
    // Easing is a fun interface, so a lambda compiles; it runs per frame and cannot travel.
    AnimationMismatches.report(
      "a custom Easing runs per frame and cannot be sent to the host; FastOutSlowInEasing (tween's default) instead. " +
        "Use CubicBezierEasing or a named easing.",
    )
    easingJson(FastOutSlowInEasing)
  }
}

private fun thresholdJson(value: Any?): JsonElement? = when (value) {
  null -> null
  is Float -> JsonPrimitive(value.toCompact())
  is Dp -> JsonPrimitive(value.value.toCompact())
  is IntSize -> JsonArray(listOf(JsonPrimitive(value.width), JsonPrimitive(value.height)))
  is IntOffset -> JsonArray(listOf(JsonPrimitive(value.x), JsonPrimitive(value.y)))
  else -> null
}

private fun specJson(spec: AnimationSpec<*>): JsonElement = when (spec) {
  is TweenSpec<*> -> buildJsonObject {
    put("tween", JsonArray(listOf(JsonPrimitive(spec.durationMillis), JsonPrimitive(spec.delay), easingJson(spec.easing))))
  }
  is SpringSpec<*> -> buildJsonObject {
    put("spring", JsonArray(listOf(JsonPrimitive(spec.dampingRatio.toCompact()), JsonPrimitive(spec.stiffness.toCompact()))))
    thresholdJson(spec.visibilityThreshold)?.let { put("vt", it) }
  }
  is SnapSpec<*> -> buildJsonObject { put("snap", spec.delay) }
  is KeyframesSpec<*> -> buildJsonObject {
    val c = spec.config
    val entries = c.entries.map { e ->
      val position = if (e.timestamp != null) JsonPrimitive(e.timestamp) else JsonPrimitive(e.fraction!!.toCompact())
      JsonArray(
        listOf(JsonPrimitive(if (e.timestamp != null) 0 else 1), position, keyframeValueJson(e.value)) +
          (if (e.easingSet) listOf(easingJson(e.easing)) else emptyList()),
      )
    }
    put("keyframes", JsonArray(listOf(JsonPrimitive(c.durationMillis), JsonPrimitive(c.delayMillis), JsonArray(entries))))
  }
  is RepeatableSpec<*> -> buildJsonObject {
    put(
      "repeat",
      JsonArray(
        listOf(JsonPrimitive(spec.iterations), specJson(spec.animation), JsonPrimitive(spec.repeatMode.ordinal)) +
          startOffsetJson(spec.initialStartOffset),
      ),
    )
  }
  is InfiniteRepeatableSpec<*> -> buildJsonObject {
    put(
      "infinite",
      JsonArray(listOf(specJson(spec.animation), JsonPrimitive(spec.repeatMode.ordinal)) + startOffsetJson(spec.initialStartOffset)),
    )
  }
  else -> throw IllegalArgumentException("Keliver: ${spec::class.simpleName} is not in the generated API. Use tween, spring, snap, keyframes, repeatable or infiniteRepeatable.")
}

/** The parts of a spec's wire form, decoded (the host builds the real spec from them). Not Compose API: the host's decoder uses it, a screen does not. */
@KeliverGeneratedApi
public sealed interface DecodedSpec {
  @KeliverGeneratedApi
  public class Tween(public val durationMillis: Int, public val delay: Int, public val easing: List<Float>?) : DecodedSpec

  @KeliverGeneratedApi
  public class Spring(public val dampingRatio: Float, public val stiffness: Float, public val threshold: JsonElement?) : DecodedSpec

  @KeliverGeneratedApi
  public class Snap(public val delay: Int) : DecodedSpec

  /** One keyframe: at [timestamp] ms, or at [fraction] of the duration; [easing] only when [easingSet] (null is linear). */
  @KeliverGeneratedApi
  public class Keyframe(
    public val timestamp: Int?,
    public val fraction: Float?,
    public val value: JsonElement,
    public val easingSet: Boolean,
    public val easing: List<Float>?,
  )

  @KeliverGeneratedApi
  public class Keyframes(public val durationMillis: Int, public val delay: Int, public val entries: List<Keyframe>) : DecodedSpec

  @KeliverGeneratedApi
  public class Repeatable(
    public val iterations: Int,
    public val animation: DecodedSpec,
    public val reverse: Boolean,
    public val offsetMillis: Int,
    public val fastForward: Boolean,
  ) : DecodedSpec

  @KeliverGeneratedApi
  public class Infinite(
    public val animation: DecodedSpec,
    public val reverse: Boolean,
    public val offsetMillis: Int,
    public val fastForward: Boolean,
  ) : DecodedSpec
}

private fun startOffsetJson(o: StartOffset): List<JsonElement> = listOf(JsonPrimitive(o.offsetMillis), JsonPrimitive(o.offsetType.code))

/**
 * A keyframe's value on the wire, by what it is: a `Float` or `Dp` as a number, an `IntSize` or `IntOffset` as
 * `[x, y]`, a `Color` as its bits (a string: they do not fit a JSON number). The host reads it back as the
 * animated parameter's own type. A theme colour is the host's to resolve and cannot be a keyframe.
 */
internal fun keyframeValueJson(value: Any?): JsonElement = when (value) {
  is Float -> JsonPrimitive(value.toCompact())
  is Dp -> JsonPrimitive(value.value.toCompact())
  is IntSize -> JsonArray(listOf(JsonPrimitive(value.width), JsonPrimitive(value.height)))
  is IntOffset -> JsonArray(listOf(JsonPrimitive(value.x), JsonPrimitive(value.y)))
  is dev.keliver.compose.ui.graphics.Color -> {
    require(!value.isReference) { "Keliver: a theme colour is resolved on the host and cannot be a keyframe value; use a literal Color." }
    JsonPrimitive(value.value.toString())
  }
  else -> throw IllegalArgumentException("Keliver: a keyframe value of ${value?.let { it::class.simpleName }} cannot be sent to the host (Float, Dp, IntSize, IntOffset and Color can).")
}

internal fun KeyframesSpec<*>.wireJson(): JsonElement = cachedWire ?: specJson(this).also { cachedWire = it }

private fun decodeEasing(e: JsonElement): List<Float>? = if (e is JsonArray) e.map { it.jsonPrimitive.float } else null

private fun decodeSpec(json: JsonElement): DecodedSpec {
  val o = json as JsonObject
  o["keyframes"]?.jsonArray?.let { a ->
    val entries = a[2].jsonArray.map { eJson ->
      val e = eJson.jsonArray
      val byTime = e[0].jsonPrimitive.int == 0
      DecodedSpec.Keyframe(
        timestamp = if (byTime) e[1].jsonPrimitive.int else null,
        fraction = if (byTime) null else WireNumbers.finiteFloat(e[1], "a keyframe's fraction"),
        value = e[2],
        easingSet = e.size > 3,
        easing = if (e.size > 3) decodeEasing(e[3]) else null,
      )
    }
    return DecodedSpec.Keyframes(a[0].jsonPrimitive.int, a[1].jsonPrimitive.int, entries)
  }
  o["repeat"]?.jsonArray?.let { a ->
    return DecodedSpec.Repeatable(a[0].jsonPrimitive.int, decodeSpec(a[1]), a[2].jsonPrimitive.int == 1, a[3].jsonPrimitive.int, a[4].jsonPrimitive.int == 1)
  }
  o["infinite"]?.jsonArray?.let { a ->
    return DecodedSpec.Infinite(decodeSpec(a[0]), a[1].jsonPrimitive.int == 1, a[2].jsonPrimitive.int, a[3].jsonPrimitive.int == 1)
  }
  return decodeBasic(o)
}

/**
 * The spec, decoded. A spec nested deeper than [WireDepth.MAX] (`repeat` inside `repeat`, which only a faulty guest sends; a spec
 * can arrive in a remote command's arguments, which no codec checks) throws before the decoding, which calls itself per level, and
 * so does what the host builds from it: the host's fallback takes it as any spec it cannot read.
 */
public fun AnimationSpecWire.decode(): DecodedSpec {
  require(WireDepth.isWithin(json)) { "an animation spec nested deeper than ${WireDepth.MAX} levels" }
  return decodeSpec(json)
}

private fun decodeBasic(o: JsonObject): DecodedSpec {
  o["tween"]?.jsonArray?.let { a ->
    val e = a[2]
    return DecodedSpec.Tween(a[0].jsonPrimitive.int, a[1].jsonPrimitive.int, if (e is JsonArray) e.map { it.jsonPrimitive.float } else null)
  }
  o["spring"]?.jsonArray?.let { a ->
    // Compose refuses a negative damping ratio and a stiffness that is not positive when the animation STARTS, out of reach of the
    // host's fallback for a spec it cannot read; refused here, as a spec this side cannot decode.
    val dampingRatio = WireNumbers.finiteFloat(a[0], "a spring's damping ratio")
    val stiffness = WireNumbers.finiteFloat(a[1], "a spring's stiffness")
    require(dampingRatio >= 0f && stiffness > 0f) { "Keliver: a spring with damping ratio $dampingRatio and stiffness $stiffness" }
    return DecodedSpec.Spring(dampingRatio, stiffness, o["vt"])
  }
  o["snap"]?.let { return DecodedSpec.Snap(it.jsonPrimitive.int) }
  check("null" !in o) { "AnimationSpecWire.ExplicitNull is a marker, not a spec: ask isExplicitNull() before decode() ($o)" }
  return unknownForm("an animation spec", o.keys.firstOrNull().orEmpty(), DecodedSpec.Spring(1f, 1500f, null))
}
