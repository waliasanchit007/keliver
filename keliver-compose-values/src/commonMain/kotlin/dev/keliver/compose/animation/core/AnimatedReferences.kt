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
import dev.keliver.compose.perframe.MovingValue
import dev.keliver.compose.perframe.PerFrameBudget
import dev.keliver.compose.perframe.PerFrameProbes
import dev.keliver.compose.perframe.hasArrived
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.unit.Dp
import dev.keliver.compose.wire.JsonCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.WireNumbers
import dev.keliver.compose.wire.toCompact
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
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
 * `animate*AsState`, once per parameter of its element (not keyed by the id: a changed reference on
 * the same parameter keeps the animation and takes the new spec), so the animation runs on the
 * host's frame clock and nothing crosses the bridge while it runs: one change per new target. The
 * wire is the one tagging used.
 *
 * What the log cannot see (Q3's trade-off, docs/GATE_B_RESULTS.md): a value read in one composition
 * pass and used in another (read in an effect, a callback or an earlier frame, and kept; or a slot
 * composed in a later pass with a new value) has no entry to match, so its use shows the target at
 * once: a missing animation. The audit below reports it when the read was made in a composition
 * pass (a slot's), not when it was made in the global snapshot (an effect or a callback, which the
 * audit does not look at). A value that a child recomposing alone receives again is kept by the
 * host (it remembers the parameter's last reference and target). Arithmetic on a read value
 * (`1f - alpha`, `size * 2`) gives a plain value, as before; so does passing it to a parameter that
 * does not animate. A host that declares `keliver.animationAudit@1` (in its debug builds) has the
 * guest report each read that no stub consumed (MS4-21's audit, on the log: [ReadHandle.report]).
 * A plain value equal to a value read in the same pass is taken as animated (the log's false
 * positive), so a plain value that follows animated targets (it equals the read at each pass) animates
 * with them, and one that switches between two call sites' targets read in the same pass, or a
 * parameter that switches between two animated sources, now animates where Compose would jump. A plain
 * value that changes to something no read matches snaps. A host built before Gate B-e does not know
 * `ExtraAnimated` and ignores it: it renders the target with no animation.
 */

/**
 * What travels for one animated value: `{"id":3,"spec":…,"vt":0.01}`. [label] is the guest's own (audit messages, re-probe
 * on a change) and does not cross in this value (MS4-36 slice 2): the host reads it as null.
 */
@Immutable
@Serializable(with = AnimatedRefCodec::class)
public class AnimatedRef(
  public val id: Int,
  /** The spec, or null for the `animate*AsState` function's own default (the host then omits it). */
  public val spec: AnimationSpecWire?,
  /** `animateFloatAsState`'s visibility threshold, when it is not the default. */
  public val visibilityThreshold: Float? = null,
  public val label: String? = null,
  /**
   * MS4-20b: set for a value of `rememberInfiniteTransition().animate*`: the other end (a number, or a Color's bits
   * as a string, as a keyframe value travels). The value sent with the reference is the initial one; the host runs
   * the infinite animation from it to this, with [spec] (an infinite spec).
   */
  @property:KeliverGeneratedApi public val infiniteTo: JsonElement? = null,
  /**
   * MS4-20e: for a value of `updateTransition(…).animate*`, the id (1 or more) of its transition (wire `"tr":<id>`);
   * 0, and absent on the wire, for anything else. The host runs a marked value as Compose's `Transition` runs one: a
   * new target while the value is still moving animates with `spring(visibilityThreshold)` when the segment's spec is
   * not a spring (its `interruptionSpec`), from the last frame, with the velocity. Without it (an `animate*AsState`,
   * or a guest built before the key) the host keeps the spec, as `animate*AsState` does. The id tells the values of
   * one transition apart from another's; the host does not use it yet (design §28, the sibling-running case).
   */
  @property:KeliverGeneratedApi public val transition: Int = 0,
  /**
   * MS4-20e (M1 of #402's review): with [transition], how many times that transition's target STATE has changed on the
   * guest (wire `"seg":<n>`, written only when non-zero). Compose re-creates every value of a transition on a state
   * change, even one whose own target is unchanged (design §28, KNOWN_BUGS U47); the host sees only its value's target,
   * so this is what a later host-only fix keys on. The host decodes it and does not act on it yet.
   */
  @property:KeliverGeneratedApi public val segment: Int = 0,
) {
  override fun equals(other: Any?): Boolean = other is AnimatedRef &&
    other.id == id &&
    other.spec == spec &&
    other.visibilityThreshold == visibilityThreshold &&
    other.label == label &&
    other.infiniteTo == infiniteTo &&
    other.transition == transition &&
    other.segment == segment
  override fun hashCode(): Int = id * 31 + (spec?.hashCode() ?: 0)
  override fun toString(): String = "AnimatedRef(id=$id, spec=$spec, label=$label${if (transition != 0) ", transition=$transition" else ""})"
}

/**
 * An animated value's reference as it crosses: `{"id":n,"spec":…,"vt":…,"to":…,"tr":n,"seg":n}`, the last four written only when set;
 * a reader ignores a key it does not know.
 *
 * @form animated-ref v1
 */
@KeliverGeneratedApi
public object AnimatedRefCodec : JsonCodec<AnimatedRef>("dev.keliver.compose.AnimatedRef") {
  /** An id no animation has, with a `snap`: the host takes the value it is sent, without animating. */
  override fun harmless(): AnimatedRef = AnimatedRef(-1, AnimationSpecWire(buildJsonObject { put("snap", 0) }))
  override fun toJson(value: AnimatedRef): JsonElement = buildJsonObject {
    put("id", value.id)
    value.spec?.let { put("spec", it.json) }
    value.visibilityThreshold?.let { put("vt", JsonPrimitive(it.toCompact())) }
    // MS4-36 slice 2: the debug label does NOT cross inside the value (it is guest-chosen text that is never drawn, and
    // a `Shell` frame keeps whatever `@StyleToken` carries). `ExtraAnimated` sends it as its own `@NeverCached` property;
    // a per-frame form drops it (the host's inspector name is then the default).
    value.infiniteTo?.let { put("to", it) }
    if (value.transition != 0) put("tr", value.transition)
    if (value.segment != 0) put("seg", value.segment)
  }

  override fun fromJson(json: JsonElement): AnimatedRef {
    val o = json as JsonObject
    return AnimatedRef(
      id = o["id"]!!.jsonPrimitive.int,
      spec = o["spec"]?.let { AnimationSpecWire(it) },
      // A threshold that is not finite would keep a spring running for ever (NaN) or end it at once: the reference is not read.
      visibilityThreshold = o["vt"]?.let { WireNumbers.finiteFloat(it, "an animated reference's threshold") },
      infiniteTo = o["to"],
      transition = o["tr"]?.jsonPrimitive?.int ?: 0,
      segment = o["seg"]?.jsonPrimitive?.int ?: 0,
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
 * value and sign of zero, compared as a double, which on Kotlin/JS, where a `Float` is an
 * unrounded double, is the whole value; so `-0f` is not `0f`). The most recent unconsumed entry
 * wins, so a read passed at once (`Modifier.alpha(alpha)`, the delegate's read just before the
 * stub) finds its own entry even when an earlier read of an equal value is still pending; a stub
 * with two animated parameters matches them last first (the generator emits them in that order),
 * because its arguments were read first to last. When no unconsumed entry matches, the most recent
 * consumed one does: a value read once into a local and passed to two parameters animates at both.
 * Equal targets of two call sites are ambiguous: values read as a, b and used in the same order
 * swap references. The host carries an animation across a changed reference on the same parameter,
 * so the effect is a changed spec, not a jump (docs/GATE_B_RESULTS.md).
 *
 * **Limits of the pass model, written down:**
 * - One thread. The log is one object per guest; two guests composing on two threads of one
 *   process would end each other's passes. A guest runs on one thread (QuickJS), and the
 *   same-source tests run one at a time.
 * - A nested snapshot taken inside a composition (Compose advances the composing snapshot's id
 *   when it takes one) ends the pass at the next read or match, so a stub after it misses. No
 *   guest construct does this today.
 * - Reaching [CAPACITY] inside a composition ends the pass early; the dropped reads are not
 *   audited (their stubs may not have run yet).
 *
 * **Cost.** The log is three buckets, one per kind, of parallel primitive arrays that are reused
 * across passes (no entry object per read). A stub scans only its kind's bucket, from the end, and
 * returns at once when the log is empty.
 */
@KeliverGeneratedApi
public object AnimatedReadLog {
  /**
   * More reads than this in one pass end it early (the oldest reads' stubs then miss). Only reads
   * outside composition can reach it in practice (a loop on the guest's clock that reads an
   * animated value each frame while no composition runs).
   */
  internal const val CAPACITY: Int = 1024

  /** The reads of one kind in the pass: parallel arrays, reused. */
  private class Bucket {
    var size = 0
    var handles = arrayOfNulls<ReadHandle<*>>(8)

    /** A `Float` or `Dp`'s value as a double. */
    var numbers = DoubleArray(8)

    /** A `Color`'s bits. */
    var colors = LongArray(8)

    /** How many generated stubs matched each read. */
    var uses = IntArray(8)

    /** Whether the audit counts each read (its call site was audited and watched when read). */
    var audited = BooleanArray(8)

    fun add(handle: ReadHandle<*>, number: Double, color: Long, audit: Boolean) {
      if (size == handles.size) {
        val n = size * 2
        handles = handles.copyOf(n)
        numbers = numbers.copyOf(n)
        colors = colors.copyOf(n)
        uses = uses.copyOf(n)
        audited = audited.copyOf(n)
      }
      handles[size] = handle
      numbers[size] = number
      colors[size] = color
      uses[size] = 0
      audited[size] = audit
      size++
    }

    fun clear() {
      for (i in 0 until size) handles[i] = null
      size = 0
    }
  }

  private val buckets = arrayOf(Bucket(), Bucket(), Bucket())
  private var total = 0

  private var nextId = 1

  /** The snapshot of the pass the entries belong to (a `Long`, a `Double` on Kotlin/JS). */
  private var pass: SnapshotId? = null

  /** Depth of [unlogged] blocks. */
  @PublishedApi
  internal var unloggedDepth: Int = 0

  internal fun newId(): Int = nextId++

  /**
   * MS4-20d's dev-time audit: more than this many animated values first composed in ONE composition pass (an opening
   * screen) are reported once, for a host that declares `keliver.animationAudit@1`. **K = 2 is PROVISIONAL and
   * noise-tolerant**, to be set again from B1's A12 case: each value costs about 0.12 ms of guest time in QuickJS on
   * the Mac, which is an ESTIMATED 1.5 ms on a Galaxy A12 (the Mac's time at ratio 12, not measured), against a
   * headroom of about 2.6 ms that comes from one screen (NF5's G <= 25 ms, R0's simple open at 22.4). On those
   * estimates one value fits and two do not, but a warning at K = 1 would fire on almost every animated screen, so
   * the audit allows two. A warning only: nothing is capped (Compose has no cap), and a host that does not declare the
   * audit counts nothing.
   */
  internal var openAuditThreshold: Int = 2

  private var openPass: SnapshotId? = null
  private var openCount = 0
  private val openLabels = ArrayList<String>()

  /**
   * A call site's first composition, in an audited host: counts it against its pass, and reports the one past the
   * threshold (with the labels of the first few call sites, so the report says which screen).
   */
  internal fun callSiteOpened(label: String? = null) {
    val current = Snapshot.current.snapshotId
    if (current != openPass) {
      openPass = current
      openCount = 0
      openLabels.clear()
    }
    if (label != null && openLabels.size < 4) openLabels += label
    if (++openCount == openAuditThreshold + 1) {
      val named = if (openLabels.isEmpty()) "" else " (the first labelled: ${openLabels.joinToString(", ") { "'$it'" }})"
      AnimationMismatches.report(
        "more than $openAuditThreshold animated values (animate*AsState, updateTransition, rememberInfiniteTransition) were " +
          "first composed in one composition pass, as on an opening screen$named. Each costs about 0.12 ms of guest time on " +
          "a fast machine and an estimated 1.5 ms on a Galaxy A12 (the machine's time at ratio 12, not measured), and an " +
          "open there has about 2.6 ms of headroom (NF5's G <= 25 ms). The threshold of $openAuditThreshold is provisional. " +
          "Nothing is capped: give the values that never change a plain value, or animate fewer at once (a list's rows " +
          "composed in a later pass are counted again, per pass).",
      )
    }
  }

  /** How many reads the log holds (tests). */
  internal val size: Int get() = total

  internal fun append(handle: ReadHandle<*>, number: Double, color: Long) {
    if (unloggedDepth > 0) return
    enterPass()
    if (total >= CAPACITY) flush(report = false)
    // Audited only when read in a composition pass: reads in an effect body or a callback are not
    // composition, and no stub is meant to consume them.
    val audit = handle.audit && handle.watching && !handle.reported && inCompositionPass()
    buckets[handle.type].add(handle, number, color, audit)
    total++
  }

  /** The reference of a read of [value] in this pass, consumed; null for a plain value. */
  public fun consume(value: Float): AnimatedRef? = match(FLOAT_READ, value.toDouble(), 0L)
  public fun consume(value: Dp): AnimatedRef? = match(DP_READ, value.value.toDouble(), 0L)
  public fun consume(value: Color): AnimatedRef? = match(COLOR_READ, 0.0, value.value.toLong())

  /**
   * Runs [block] with reads of animated values appending nothing, and [consume] matching nothing:
   * they still return the exact target. For guest code that evaluates a lambda for its own use
   * (MS4-51's fallback and probes), whose reads no stub will consume.
   */
  public inline fun <R> unlogged(block: () -> R): R {
    unloggedDepth++
    try {
      return block()
    } finally {
      unloggedDepth--
    }
  }

  private fun match(type: Int, number: Double, color: Long): AnimatedRef? {
    // Most stubs run with no read in the log (a screen without animation): no snapshot lookup.
    if (total == 0 || unloggedDepth > 0) return null
    enterPass()
    if (total == 0) return null
    val b = buckets[type]
    var consumed = -1
    var i = b.size - 1
    while (i >= 0) {
      val same = if (type == COLOR_READ) b.colors[i] == color else sameNumber(b.numbers[i], number)
      if (same) {
        if (b.uses[i] == 0) {
          b.uses[i] = 1
          return b.handles[i]!!.ref
        }
        if (consumed < 0) consumed = i
      }
      i--
    }
    if (consumed < 0) return null
    b.uses[consumed]++
    return b.handles[consumed]!!.ref
  }

  /**
   * Whether the current snapshot is a composition pass's: the Recomposer composes in a plain
   * `MutableSnapshot` (`Snapshot.takeMutableSnapshot`), whereas an effect body runs in the global
   * snapshot or in a `TransparentObserverMutableSnapshot` (the apply phase), and a callback in the
   * global one. The Compose classes are internal, so this goes by class name: if a build renames
   * `MutableSnapshot` no read is audited (a silent audit, never a false report).
   */
  private fun inCompositionPass(): Boolean = Snapshot.current::class.simpleName == "MutableSnapshot"

  private fun enterPass() {
    val current = Snapshot.current.snapshotId
    if (current != pass) {
      flush()
      pass = current
    }
  }

  /**
   * Ends the pass: audits its reads, for call sites whose host asked (MS4-21) and only for reads
   * made while the call site's new target was watched (from the target to a frame later;
   * [ReadHandle.watching]), and drops them. Run by the next pass, and a frame after each new
   * target of an audited call site. With [report] false the reads are dropped unreported.
   */
  internal fun flush(report: Boolean = true) {
    if (total == 0) return
    var counts: LinkedHashMap<ReadHandle<*>, IntArray>? = null
    if (report) {
      for (b in buckets) {
        for (i in 0 until b.size) {
          if (!b.audited[i]) continue
          val h = b.handles[i]!!
          val map = counts ?: LinkedHashMap<ReadHandle<*>, IntArray>().also { counts = it }
          val c = map.getOrPut(h) { IntArray(2) }
          c[0]++
          if (b.uses[i] > 0) c[1]++
        }
      }
    }
    for (b in buckets) b.clear()
    total = 0
    counts?.forEach { (h, c) -> if (c[1] < c[0]) h.report(reads = c[0], reached = c[1]) }
  }

  /** Two floats the same value and the same sign of zero (`-0f` is not `0f`). */
  private fun sameNumber(a: Double, b: Double): Boolean = a == b && (a != 0.0 || 1.0 / a == 1.0 / b)
}

/**
 * One `animate*AsState` call site: its current reference, and MS4-21's audit state. Internal (not
 * private) so that AnimatedReferencesTest can drive it without a composition.
 */
internal abstract class ReadHandle<T>(val type: Int) {
  val id: Int = AnimatedReadLog.newId()

  /** The reference a matched read sends: this call site's id, spec and label, as last composed. */
  var ref: AnimatedRef = AnimatedRef(id, null)

  // MS4-20d: what [ref] was built from, so that a recomposition with the same arguments (the common case: a
  // screen recomposes, its `animate*AsState` call gets the same spec, label and target) reuses it and rebuilds
  // neither the spec's JSON nor the AnimatedRef. A spec is compared by `equals` (an inline `tween(300)` is a new
  // instance on each pass); every spec class compares what its wire form carries.
  private var built: AnimatedRef? = null
  private var builtSpec: AnimationSpec<*>? = null
  private var builtThreshold: Float? = null
  private var builtLabel: String? = null
  private var builtInfiniteTo: Any? = null
  private var builtTransition = 0
  private var builtSegment = 0

  /** When the target last changed, on [PerFrameBudget]'s clock, or null: it never has. */
  var movedAt: Long? = null

  /** The target it had before, where it stands until its animation sets off. */
  var cameFrom: T? = null

  /** Whether it is between [cameFrom] and its target: not when it was on another way when the target changed. */
  var direct: Boolean = true

  /** How many times [reference] built a new [AnimatedRef] (tests). */
  internal var builds: Int = 0
    private set

  /**
   * The reference for these arguments: the one built last time when they are the same, else a new one.
   * [spec] is null for the `animate*AsState` function's own default (the host then omits it); [infiniteTo] is
   * the end value of an infinite transition's animation (a Float or a Color), or null.
   */
  fun reference(
    spec: AnimationSpec<*>?,
    visibilityThreshold: Float?,
    label: String?,
    infiniteTo: Any?,
    transition: Int,
    segment: Int,
  ): AnimatedRef {
    val cached = built
    if (cached != null &&
      (spec === builtSpec || (spec != null && spec == builtSpec)) &&
      visibilityThreshold == builtThreshold &&
      label == builtLabel &&
      infiniteTo == builtInfiniteTo &&
      transition == builtTransition &&
      segment == builtSegment
    ) {
      return cached
    }
    builds++
    builtSpec = spec
    builtThreshold = visibilityThreshold
    builtLabel = label
    builtInfiniteTo = infiniteTo
    builtTransition = transition
    builtSegment = segment
    return AnimatedRef(
      id,
      spec?.wire,
      visibilityThreshold,
      label,
      infiniteTo?.let { keyframeValueJson(it) },
      transition,
      segment,
    ).also { built = it }
  }

  /** Whether the host declares `keliver.animationAudit@1`, as last composed. */
  var audit: Boolean = false

  /**
   * Whether the audit watches this call site's reads: from a new target (a new call site starts
   * watched) to a frame later, as MS4-21's check did. Reads at other times (a parent recomposing
   * past a skipped child, an effect or a callback) are dropped unreported.
   */
  var watching: Boolean = true

  /** Whether this call site's unconsumed read was reported; once is enough. */
  var reported: Boolean = false
    private set

  /** What the app reads the value from. */
  var state: LoggedState<T>? = null

  /** What the call is named in a report. */
  abstract val kind: String

  /** Appends a read of [value] to the log, unless the host could not animate to it. */
  abstract fun log(value: T)

  /** MS4-51b: the value a per-frame probe substitutes for this call site's at input [x]. */
  abstract fun probeValue(x: Float): T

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
    if (value.isFinite()) AnimatedReadLog.append(this, value.toDouble(), 0L)
  }
  override fun probeValue(x: Float): Float = x
}

internal class DpReadHandle : ReadHandle<Dp>(DP_READ) {
  override val kind get() = "animateDpAsState"
  override fun log(value: Dp) {
    if (value.value.isFinite()) AnimatedReadLog.append(this, value.value.toDouble(), 0L)
  }
  override fun probeValue(x: Float): Dp = Dp(x)
}

internal class ColorReadHandle : ReadHandle<Color>(COLOR_READ) {
  override val kind get() = "animateColorAsState"
  override fun log(value: Color) {
    if (value != Color.Unspecified) AnimatedReadLog.append(this, 0.0, value.value.toLong())
  }

  // A colour is never a per-frame input (the probe refuses it at discovery, before it substitutes anything).
  override fun probeValue(x: Float): Color = error("Keliver: an animated colour is not a per-frame input")
}

/**
 * The State an animated reference returns: as `rememberUpdatedState`'s, logging each read. While a per-frame probe runs
 * (MS4-51b, [PerFrameProbes]), a read goes to the probe instead and appends nothing to the log (Q3: the fallback and the
 * probes are not reads a stub consumes).
 */
internal class LoggedState<T>(initial: T, val handle: ReadHandle<T>) : State<T> {
  private val inner = mutableStateOf(initial, MovingValue(handle))

  init {
    handle.state = this
  }

  /** The target last set, to tell a new one from a recomposition. */
  private var last: T = initial

  private var fresh = true

  /** True once, at the call site's first composition (MS4-20d's open audit). */
  fun firstComposition(): Boolean = fresh.also { fresh = false }

  /** Sets the target; true when it is a new one. */
  fun set(value: T): Boolean {
    val changed = value != last
    if (changed) {
      // Turned round it is on the same way, and further along another it is on neither.
      handle.direct = handle.hasArrived() || (handle.direct && value == handle.cameFrom)
      handle.movedAt = PerFrameBudget.clock()
      handle.cameFrom = last
    }
    last = value
    inner.value = value
    return changed
  }

  /** The value as it is in this snapshot; nothing is logged. */
  val now: T get() = inner.value

  /** Puts [value] into a trial run's own snapshot ([dev.keliver.compose.perframe.DrawingJob]), where whatever derives from it follows. */
  fun putForTrial(value: T) {
    inner.value = value
  }

  override val value: T
    get() {
      val probe = PerFrameProbes.current
      if (probe != null) return probe.read(handle) { inner.value }
      return inner.value.also { handle.log(it) }
    }
}

private val defaultFloatAnimation: SpringSpec<Float> = spring()
private val dpDefaultSpring: SpringSpec<Dp> = spring(visibilityThreshold = Dp.VisibilityThreshold)

@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun <T> animatedReference(
  state: LoggedState<T>,
  target: T,
  spec: AnimationSpec<*>?,
  visibilityThreshold: Float?,
  label: String?,
  transition: Int = 0,
  segment: Int = 0,
  infiniteTo: Any? = null,
): State<T> {
  val handle = state.handle
  handle.ref = handle.reference(spec, visibilityThreshold, label, infiniteTo, transition, segment)
  // A new target opens the audit's watch window: the reads from here to a frame later.
  if (state.set(target)) handle.watching = true
  // MS4-21's audit runs only for a host that declares it (its debug builds). Without it no report
  // and no extra frame; the log itself runs either way. The set is static for a composition.
  handle.audit = KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current
  if (handle.audit && state.firstComposition()) AnimatedReadLog.callSiteOpened(handle.ref.label)
  if (handle.audit && !handle.reported) {
    // A frame after each new target, end the pass so that its unconsumed reads are reported even
    // if no composition follows (otherwise the next pass ends it), and close the watch window.
    LaunchedEffect(target) {
      withFrameNanos { }
      AnimatedReadLog.flush()
      handle.watching = false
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
): State<Float> = floatReference(targetValue, animationSpec, visibilityThreshold, label, transition = 0)

/** [animateFloatAsState], or with a [transition] id a transition's `animateFloat` (the reference carries `"tr":<id>`). */
@Composable
internal fun floatReference(targetValue: Float, animationSpec: AnimationSpec<Float>, visibilityThreshold: Float, label: String, transition: Int, segment: Int = 0): State<Float> {
  val state = remember { LoggedState(targetValue, FloatReadHandle()) }
  return animatedReference(
    state,
    targetValue,
    if (animationSpec === defaultFloatAnimation) null else animationSpec,
    visibilityThreshold.takeIf { it != 0.01f },
    label.takeIf { it != "FloatAnimation" },
    transition,
    segment,
  )
}

/** As `androidx.compose.animation.core.animateDpAsState`, as an animated reference. */
@Composable
public fun animateDpAsState(
  targetValue: Dp,
  animationSpec: AnimationSpec<Dp> = dpDefaultSpring,
  label: String = "DpAnimation",
): State<Dp> = dpReference(targetValue, animationSpec, label, transition = 0)

/** [animateDpAsState], or with a [transition] id a transition's `animateDp`. */
@Composable
internal fun dpReference(targetValue: Dp, animationSpec: AnimationSpec<Dp>, label: String, transition: Int, segment: Int = 0): State<Dp> {
  val state = remember { LoggedState(targetValue, DpReadHandle()) }
  return animatedReference(
    state,
    targetValue,
    if (animationSpec === dpDefaultSpring) null else animationSpec,
    null,
    label.takeIf { it != "DpAnimation" },
    transition,
    segment,
  )
}

@Deprecated(
  "Keliver: 'finishedListener' runs when the host's animation ends, which is not reported to the guest yet. " +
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
  "Keliver: 'finishedListener' runs when the host's animation ends, which is not reported to the guest yet. " +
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
public fun animatedColorReference(targetValue: Color, animationSpec: AnimationSpec<Color>, isDefault: Boolean, label: String): State<Color> =
  colorReference(targetValue, animationSpec, isDefault, label, transition = 0)

/** [animatedColorReference], or with a [transition] id a transition's `animateColor`. */
@Composable
internal fun colorReference(targetValue: Color, animationSpec: AnimationSpec<Color>, isDefault: Boolean, label: String, transition: Int, segment: Int = 0): State<Color> {
  val state = remember { LoggedState(targetValue, ColorReadHandle()) }
  return animatedReference(
    state,
    targetValue,
    if (isDefault) null else animationSpec,
    null,
    label.takeIf { it != "ColorAnimation" },
    transition,
    segment,
  )
}
