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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotId
import androidx.compose.runtime.withFrameNanos
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.toCompact
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/*
 * Animated references (docs/COMPOSE_GENERATOR_DESIGN.md §10, Gate B-e), read through the READ LOG
 * (Q3, the owner's choice of 2026-12-04; MS4-20a): `animate*AsState` in the guest does not animate.
 * It returns a State whose value is the EXACT target, so guest logic behaves as Compose's does at
 * rest (`if (alpha == 0f)`, `== target`, `when (color)`). Each read through that State appends the
 * call site and the value to the guest's [AnimatedReadLog]. A generated stub, for each parameter the
 * host animates, matches the value it received against the log by exact equality and consumes the
 * entry: on a match it sends the value plus, before its modifier element (or at the end of a
 * widget's chain), an `ExtraAnimated` element naming the parameter and carrying the call site's
 * reference (an id, the spec and the label). The host's renderer wraps that argument in the real
 * `animate*AsState`, keyed by the id, so the animation runs on the host's frame clock and nothing
 * crosses the bridge while it runs: one change per new target. The wire is the one tagging used.
 *
 * What the log cannot see (Q3's trade-off, docs/GATE_B_RESULTS.md): a value read in one composition
 * pass and used in another (read in an effect, a callback or an earlier frame, and kept) has no
 * entry to match, so its use shows the target at once: a missing animation, which is visible, and
 * which the audit below reports. Arithmetic on a read value (`1f - alpha`, `size * 2`) gives a
 * plain value, as before; so does passing it to a parameter that does not animate. A host that
 * declares `keliver.animationAudit@1` (in its debug builds) has the guest report each read that no
 * stub consumed (MS4-21's audit, on the log: [ReadHandle.report]). A plain value equal to a value
 * read in the same pass is taken as animated (the log's false positive; harmless at rest, since a
 * newly keyed host animation starts at its target). A host built before Gate B-e does not know
 * `ExtraAnimated` and ignores it: it renders the target with no animation.
 */

/** What travels for one animated value: `{"id":3,"spec":…,"vt":0.01,"label":"…"}`. */
@Immutable
@Serializable(with = AnimatedRefCodec::class)
public class AnimatedRef(
  public val id: Int,
  /** The spec, or null for the `animate*AsState` function's own default (the host then omits it). */
  public val spec: AnimationSpecWire?,
  /** `animateFloatAsState`'s visibility threshold, when it is not the default. */
  public val visibilityThreshold: Float? = null,
  public val label: String? = null,
) {
  override fun equals(other: Any?): Boolean = other is AnimatedRef &&
    other.id == id &&
    other.spec == spec &&
    other.visibilityThreshold == visibilityThreshold &&
    other.label == label
  override fun hashCode(): Int = id * 31 + (spec?.hashCode() ?: 0)
  override fun toString(): String = "AnimatedRef(id=$id, spec=$spec, label=$label)"
}

public object AnimatedRefCodec : JsonCodec<AnimatedRef>("dev.keliver.compose.AnimatedRef") {
  override fun toJson(value: AnimatedRef): JsonElement = buildJsonObject {
    put("id", value.id)
    value.spec?.let { put("spec", it.json) }
    value.visibilityThreshold?.let { put("vt", JsonPrimitive(it.toCompact())) }
    value.label?.let { put("label", it) }
  }

  override fun fromJson(json: JsonElement): AnimatedRef {
    val o = json as JsonObject
    return AnimatedRef(
      id = o["id"]!!.jsonPrimitive.int,
      spec = o["spec"]?.let { AnimationSpecWire(it) },
      visibilityThreshold = o["vt"]?.jsonPrimitive?.float,
      label = o["label"]?.jsonPrimitive?.content,
    )
  }
}

internal const val FLOAT_READ = 0
internal const val DP_READ = 1
internal const val COLOR_READ = 2

/**
 * The guest's read log (Q3): the reads of animated values in the current composition pass, which
 * the generated stubs consume.
 *
 * **A pass** is one snapshot: the Recomposer composes each composition, each frame, in a snapshot
 * of its own, so the log is per composition and per frame without a hook in the frame loop. The
 * first read or match in a new snapshot ends the previous pass: its entries are audited (when the
 * host asked) and dropped, so a read in frame N is never matched in frame N+1 and the log never
 * grows across frames. Reads outside composition (an effect, a callback) share the global
 * snapshot, which may not advance for many frames; [CAPACITY] bounds them.
 *
 * **Matching** is exact: the same kind (`Float`, `Dp`, `Color`) and the same value (a `Float`'s
 * bits and, on Kotlin/JS where a `Float` is an unrounded double, its double too; so `-0f` is not
 * `0f`). The most recent unconsumed entry wins, so a read passed at once (`Modifier.alpha(alpha)`,
 * the delegate's read just before the stub) finds its own entry even when an earlier read of an
 * equal value is still pending; a stub with two animated parameters matches them last first (the
 * generator emits them in that order), because its arguments were read first to last. When no
 * unconsumed entry matches, the most recent consumed one does: a value read once into a local and
 * passed to two parameters animates at both.
 */
@KeliverGeneratedApi
public object AnimatedReadLog {
  /**
   * More reads than this in one pass end it early (the oldest reads' stubs then miss, and the audit
   * reports them). Only reads outside composition can reach it in practice (a loop on the guest's
   * clock that reads an animated value each frame while no composition runs).
   */
  internal const val CAPACITY: Int = 1024

  internal class Entry(val handle: ReadHandle<*>, val float: Float, val color: ULong) {
    /** How many generated stubs matched this read. */
    var consumptions: Int = 0
  }

  private var nextId = 1
  internal val entries: ArrayList<Entry> = ArrayList()

  /** The snapshot of the pass the entries belong to (a `Long`, a `Double` on Kotlin/JS). */
  private var pass: SnapshotId? = null
  private var unlogged = 0

  internal fun newId(): Int = nextId++

  /** How many reads the log holds (tests). */
  internal val size: Int get() = entries.size

  internal fun append(handle: ReadHandle<*>, float: Float, color: ULong) {
    if (unlogged > 0) return
    enterPass()
    if (entries.size >= CAPACITY) flush()
    entries += Entry(handle, float, color)
  }

  /** The reference of a read of [value] in this pass, consumed; null for a plain value. */
  public fun consume(value: Float): AnimatedRef? = match(FLOAT_READ, value, 0UL)
  public fun consume(value: Dp): AnimatedRef? = match(DP_READ, value.value, 0UL)
  public fun consume(value: Color): AnimatedRef? = match(COLOR_READ, 0f, value.value)

  /**
   * Runs [block] with reads of animated values appending nothing: they still return the exact
   * target. For guest code that evaluates a lambda for its own use (MS4-51's fallback and probes),
   * whose reads no stub will consume.
   */
  public fun <R> unlogged(block: () -> R): R {
    unlogged++
    try {
      return block()
    } finally {
      unlogged--
    }
  }

  private fun match(type: Int, float: Float, color: ULong): AnimatedRef? {
    // Most stubs run with no read in the log (a screen without animation): no snapshot lookup.
    if (entries.isEmpty()) return null
    enterPass()
    var consumed: Entry? = null
    for (i in entries.indices.reversed()) {
      val e = entries[i]
      if (e.handle.type != type) continue
      if (type == COLOR_READ) {
        if (e.color != color) continue
      } else if (!sameFloat(e.float, float)) {
        continue
      }
      if (e.consumptions == 0) {
        e.consumptions = 1
        return e.handle.ref
      }
      if (consumed == null) consumed = e
    }
    val e = consumed ?: return null
    e.consumptions++
    return e.handle.ref
  }

  private fun enterPass() {
    val current = Snapshot.current.snapshotId
    if (current != pass) {
      flush()
      pass = current
    }
  }

  /**
   * Ends the pass: audits its reads, for call sites whose host asked (MS4-21), and drops them. Run
   * by the next pass, and a frame after each new target of an audited call site.
   */
  internal fun flush() {
    if (entries.isEmpty()) return
    var audited: LinkedHashMap<ReadHandle<*>, IntArray>? = null
    for (e in entries) {
      val h = e.handle
      if (!h.audit || h.reported) continue
      val map = audited ?: LinkedHashMap<ReadHandle<*>, IntArray>().also { audited = it }
      val counts = map.getOrPut(h) { IntArray(2) }
      counts[0]++
      if (e.consumptions > 0) counts[1]++
    }
    entries.clear()
    audited?.forEach { (h, counts) -> if (counts[1] < counts[0]) h.report(reads = counts[0], reached = counts[1]) }
  }

  /** Two floats the same to the bit (so `-0f` is not `0f`), and on Kotlin/JS the same double. */
  private fun sameFloat(a: Float, b: Float): Boolean = a == b && a.toBits() == b.toBits()
}

/**
 * One `animate*AsState` call site: its current reference, and MS4-21's audit state. Internal (not
 * private) so that AnimatedReferencesTest can drive it without a composition.
 */
internal abstract class ReadHandle<T>(val type: Int) {
  val id: Int = AnimatedReadLog.newId()

  /** The reference a matched read sends: this call site's id, spec and label, as last composed. */
  var ref: AnimatedRef = AnimatedRef(id, null)

  /** Whether the host declares `keliver.animationAudit@1`, as last composed. */
  var audit: Boolean = false

  /** Whether this call site's unconsumed read was reported; once is enough. */
  var reported: Boolean = false
    private set

  /** What the call is named in a report. */
  abstract val kind: String

  /** Appends a read of [value] to the log, unless the host could not animate to it. */
  abstract fun log(value: T)

  /**
   * MS4-21's untracked-value check, on the log: each read of the value through its State should
   * reach a parameter the host animates ([ANIMATED_PARAMETERS]) as itself, where a generated stub
   * consumes it in the same composition pass. A read that did not went through arithmetic or a
   * comparison, was passed to a parameter that does not animate, or was kept and used in a later
   * pass: either way the host shows the target at once. Called when a pass in which this call site
   * had [reads] reads, only [reached] of them consumed, ends; reported to [AnimationMismatches] once
   * per call site.
   */
  fun report(reads: Int, reached: Int) {
    if (reported) return
    reported = true
    val r = ref
    val name = r.label?.let { "'$it' " } ?: ""
    val unlabelled = if (r.label == null) " Give the call a `label = \"…\"` so that its reports can be told apart." else ""
    val outcome = if (reached == 0) {
      "never reached a parameter the host animates"
    } else {
      "reached a parameter the host animates only ${times(reached)}"
    }
    AnimationMismatches.report(
      "the animated value ${name}of $kind was read ${times(reads)} in one composition pass but $outcome, so at least " +
        "one use shows the target at once instead of animating. Either it went " +
        "through arithmetic or a comparison (`1f - alpha`, `size * 2`, `alpha > 0.5f`), which gives a plain value, or " +
        "it was passed to a parameter that does not animate (`Text(color = …)`, `Icon(tint = …)`, `Modifier.border`, " +
        "a property set inside `graphicsLayer { alpha = … }`), or it was read before the composition pass that uses it " +
        "(in an effect, a callback or an earlier frame) and kept, which the guest cannot match to its use. The host " +
        "animates it only at $ANIMATED_PARAMETERS. Pass the value itself to one of them where you read it, or give the " +
        "derived value its own $kind.$unlabelled",
    )
  }

  private fun times(n: Int): String = if (n == 1) "once" else "$n times"
}

// A target that is not finite (NaN, ±Infinity, Dp.Unspecified, Dp.Infinity) or Color.Unspecified is
// read exactly and never logged: the host gets it with no animation, as it did under tagging.

internal class FloatReadHandle : ReadHandle<Float>(FLOAT_READ) {
  override val kind get() = "animateFloatAsState"
  override fun log(value: Float) {
    if (value.isFinite()) AnimatedReadLog.append(this, value, 0UL)
  }
}

internal class DpReadHandle : ReadHandle<Dp>(DP_READ) {
  override val kind get() = "animateDpAsState"
  override fun log(value: Dp) {
    if (value.value.isFinite()) AnimatedReadLog.append(this, value.value, 0UL)
  }
}

internal class ColorReadHandle : ReadHandle<Color>(COLOR_READ) {
  override val kind get() = "animateColorAsState"
  override fun log(value: Color) {
    if (value != Color.Unspecified) AnimatedReadLog.append(this, 0f, value.value)
  }
}

/** The State an animated reference returns: as `rememberUpdatedState`'s, logging each read. */
internal class LoggedState<T>(initial: T, val handle: ReadHandle<T>) : State<T> {
  private val inner = mutableStateOf(initial)
  fun set(value: T) {
    inner.value = value
  }

  override val value: T
    get() = inner.value.also { handle.log(it) }
}

private val defaultFloatAnimation: SpringSpec<Float> = spring()
private val dpDefaultSpring: SpringSpec<Dp> = spring(visibilityThreshold = Dp.VisibilityThreshold)

@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
private fun <T> animatedReference(state: LoggedState<T>, target: T, ref: (Int) -> AnimatedRef): State<T> {
  val handle = state.handle
  handle.ref = ref(handle.id)
  state.set(target)
  // MS4-21's audit runs only for a host that declares it (its debug builds). Without it no report
  // and no extra frame; the log itself runs either way. The set is static for a composition.
  handle.audit = KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current
  if (handle.audit && !handle.reported) {
    // A frame after each new target, end the pass so that its unconsumed reads are reported even
    // if no composition follows (otherwise the next pass ends it).
    LaunchedEffect(target) {
      withFrameNanos { }
      AnimatedReadLog.flush()
    }
  }
  return state
}

/**
 * As `androidx.compose.animation.core.animateFloatAsState`, as an animated reference: the host runs
 * the animation where the value is used (a generated parameter), so a guest read gets the target.
 */
@Composable
public fun animateFloatAsState(
  targetValue: Float,
  animationSpec: AnimationSpec<Float> = defaultFloatAnimation,
  visibilityThreshold: Float = 0.01f,
  label: String = "FloatAnimation",
): State<Float> {
  val state = remember { LoggedState(targetValue, FloatReadHandle()) }
  return animatedReference(state, targetValue) { id ->
    AnimatedRef(
      id,
      if (animationSpec === defaultFloatAnimation) null else animationSpec.wire,
      visibilityThreshold.takeIf { it != 0.01f },
      label.takeIf { it != "FloatAnimation" },
    )
  }
}

/** As `androidx.compose.animation.core.animateDpAsState`, as an animated reference. */
@Composable
public fun animateDpAsState(
  targetValue: Dp,
  animationSpec: AnimationSpec<Dp> = dpDefaultSpring,
  label: String = "DpAnimation",
): State<Dp> {
  val state = remember { LoggedState(targetValue, DpReadHandle()) }
  return animatedReference(state, targetValue) { id ->
    AnimatedRef(id, if (animationSpec === dpDefaultSpring) null else animationSpec.wire, null, label.takeIf { it != "DpAnimation" })
  }
}

@Deprecated(
  "Keliver: 'finishedListener' runs when the host's animation ends, which is not reported to the guest yet (Gate B-e). " +
    "Leave it out, or animate on the guest's frame clock with Animatable in a LaunchedEffect, which needs " +
    "@OptIn(KeliverGuestClockedAnimation::class) because it sends one change over the bridge per frame.",
  level = DeprecationLevel.ERROR,
)
@Composable
public fun animateFloatAsState(
  targetValue: Float,
  animationSpec: AnimationSpec<Float> = defaultFloatAnimation,
  visibilityThreshold: Float = 0.01f,
  label: String = "FloatAnimation",
  finishedListener: ((Float) -> Unit)?,
): State<Float> = throw UnsupportedOperationException()

@Deprecated(
  "Keliver: 'finishedListener' runs when the host's animation ends, which is not reported to the guest yet (Gate B-e). " +
    "Leave it out, or animate on the guest's frame clock with Animatable in a LaunchedEffect, which needs " +
    "@OptIn(KeliverGuestClockedAnimation::class) because it sends one change over the bridge per frame.",
  level = DeprecationLevel.ERROR,
)
@Composable
public fun animateDpAsState(
  targetValue: Dp,
  animationSpec: AnimationSpec<Dp> = dpDefaultSpring,
  label: String = "DpAnimation",
  finishedListener: ((Dp) -> Unit)?,
): State<Dp> = throw UnsupportedOperationException()

/** Shared with `dev.keliver.compose.animation.animateColorAsState`. */
@KeliverGeneratedApi
@Composable
public fun animatedColorReference(targetValue: Color, animationSpec: AnimationSpec<Color>, isDefault: Boolean, label: String): State<Color> {
  val state = remember { LoggedState(targetValue, ColorReadHandle()) }
  return animatedReference(state, targetValue) { id ->
    AnimatedRef(id, if (isDefault) null else animationSpec.wire, null, label.takeIf { it != "ColorAnimation" })
  }
}
