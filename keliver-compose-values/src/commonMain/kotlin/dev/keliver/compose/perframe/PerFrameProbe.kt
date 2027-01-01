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
@file:OptIn(KeliverGeneratedApi::class, RedwoodCodegenApi::class)

package dev.keliver.compose.perframe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.structuralEqualityPolicy
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.COLOR_READ
import dev.keliver.compose.animation.core.DP_READ
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.hostDensity
import dev.keliver.compose.hostFontScale
import dev.keliver.compose.remote.PerFrameField
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.unit.Density
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameComponent
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameInput
import dev.keliver.compose.wire.PerFrameRemoteInput
import dev.keliver.compose.wire.perFrameFormJson
import kotlin.time.TimeSource
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull

/*
 * MS4-51b (docs/PER_FRAME_LAMBDAS.md §3.1, docs/COMPOSE_GENERATOR_DESIGN.md §37): the guest's side of a per-frame value
 * lambda. A generated stub (`LinearProgressIndicator(progress = { … })`, `Modifier.offset { … }`) calls [perFrameFloat] or
 * [perFrameIntOffset] with the lambda; they PROBE it and return the [PerFrameForm] the stub sends.
 *
 * - **Discovery.** The lambda runs once at rest in probe mode. The read hook (an animated reference's `State` getter,
 *   [ProbeRun.read]) records each animated value it reads and returns its exact target; nothing is appended to the read
 *   log (Q3), so a probe never feeds a stub's match. No input: the form is a constant. Two or more: an error.
 * - **Probes.** With one input, the lambda runs at the ladder's inputs: the hook returns the probe value for that input
 *   only; any other hooked read aborts the probe (a flag as well as a throw, so a `try` around the read cannot hide it),
 *   and a probe that does not read the input is the same error (the two-input hole of the note's review H2).
 * - **Guest state.** All the probes of one call run inside one `Snapshot.observe` block that merges the caller's read
 *   observer: a read of guest snapshot state inside the lambda (`drag.value`) is recorded by the composition the stub runs
 *   in and by the remembered probe ([PerFrameCache], a `derivedStateOf` per lambda instance), so a change to it recomposes
 *   the caller, which probes again in full and sends the new form (rule (2)), and a recomposition that changes nothing
 *   the lambda read costs no probe. A snapshot write inside the lambda is an error. No nested snapshot is taken: one
 *   would advance the composing snapshot's id and end the read log's pass for the stubs after this one.
 * - **Errors**, with the note's messages (§7): in a debug build (its host declares `keliver.animationAudit@1`) they throw
 *   [PerFrameLambdaException] at the composition; in a release build the stub sends the value at rest as a constant form
 *   and reports once through [AnimationMismatches] (the maintainer's ruling, 2026-12-09). The build is the host's, for
 *   every refusal, whatever the lambda reads (a remote field only, a plain `var`, a write: the verify review of #422): a
 *   widget stub passes it ([perFrameDebugHost]); a modifier's refusal waits for the next widget stub
 *   ([settlePerFrameRefusals]). The debug build's sampled check
 *   is not in this slice (§37, what remains). A remote object's field the group lists as per-frame (`perFrameFields`) is
 *   the input ([ProbeRun.readRemote]); any other field is an ordinary observed read (design §37.1).
 */

/** A per-frame lambda the host cannot evaluate each frame; thrown at the composition that sends it. */
public class PerFrameLambdaException(message: String) : IllegalArgumentException(message)

/** Thrown by a hooked read the probe did not choose (caught by the probe; a flag records it too). */
internal object ProbeAbort : RuntimeException("Keliver: a per-frame probe read a second host value")

/** The running probe, or null. One guest thread: a plain global. */
internal object PerFrameProbes {
  var current: ProbeRun? = null

  /** Every run of a lambda since the guest started ([PerFrameProbeStats.totalCalls]). An `Int`: a `Long` is dear on Kotlin/JS. */
  var calls: Int = 0

  /**
   * Whether an unrecognised form throws (a debug build) or draws its value at rest and reports once (a release build, the
   * maintainer's ruling 2026-12-09). Null (the default) follows the host: a host that declares `keliver.animationAudit@1`
   * (MS4-21's debug feature, which hosts declare in their debug builds only) is a debug build, whatever the lambda reads.
   * Tests set it.
   */
  var strictOverride: Boolean? = null

  /**
   * Whether a probe recognises in full even where [FormMemo] knows the lambda (design §37.5): the debug build's sampled check
   * sets it, because it asks whether the remembered form is still the lambda's.
   */
  var bypassMemo: Boolean = false

  /**
   * The debug-build sampled check's rate (design §37.2): a remembered probe is probed again on its 1st reuse and every this-many
   * reuses after, in a host that declares `keliver.animationAudit@1`. 0 turns it off. Tests set it.
   */
  var sampleEvery: Int = 16

  /**
   * Refusals whose build is not known where the probe ran (a `Modifier.offset { … }` is made outside a composable call, so
   * it cannot read the host's features): the next widget stub settles them with its composition's features
   * ([settlePerFrameRefusals], from `rememberModifierEvents`). That stub is the one the modifier is passed to, in the same
   * composition, so the host is the same.
   */
  val pending = ArrayList<String>()

  /**
   * Remembered probes made where the build was not known (a `Modifier.offset { … }`): the same stub settles their sampled-check
   * flag ([settlePerFrameRefusals]), so the debug build's sampled check covers them too (review of #471, item 2).
   */
  val awaitingBuild = ArrayList<(Boolean?) -> Unit>()
}

private const val RELEASE_NOTE = " Drawn at its value at rest in this build; a debug build (its host declares keliver.animationAudit@1) throws."

/** Whether a probe's refusal waits for a widget stub to settle it (see [settlePerFrameRefusals]). */
@KeliverGeneratedApi
public fun perFrameRefusalsPending(): Boolean = PerFrameProbes.pending.isNotEmpty() || PerFrameProbes.awaitingBuild.isNotEmpty()

/**
 * Settles the waiting refusals with the composition's build: a debug host ([debug], it declares
 * `keliver.animationAudit@1`) throws the first as [PerFrameLambdaException]; a release host reports each once (their
 * modifiers already carry the value at rest).
 */
@KeliverGeneratedApi
public fun settlePerFrameRefusals(debug: Boolean) {
  if (PerFrameProbes.awaitingBuild.isNotEmpty()) {
    val waiting = PerFrameProbes.awaitingBuild.toList()
    PerFrameProbes.awaitingBuild.clear()
    waiting.forEach { it(debug) }
  }
  if (PerFrameProbes.pending.isEmpty()) return
  val texts = PerFrameProbes.pending.toList()
  PerFrameProbes.pending.clear()
  if (debug) throw PerFrameLambdaException(texts.first())
  texts.forEach { AnimationMismatches.report(it + RELEASE_NOTE) }
}

/** Whether this composition's host is a debug build (it declares `keliver.animationAudit@1`); the widget stubs pass it. */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
@KeliverGeneratedApi
@Composable
@ReadOnlyComposable
public fun perFrameDebugHost(): Boolean = KeliverHostFeatures.ANIMATION_AUDIT_1 in LocalHostFeatures.current

/**
 * A remote object's per-frame member read inside a probe (design §37.1): an input, as an animated reference's
 * [ReadHandle] is. Equal for the same object and member.
 */
internal class RemoteRead(val obj: RemoteObject, val member: Int, val field: PerFrameField) {
  override fun equals(other: Any?): Boolean = other is RemoteRead && other.obj === obj && other.member == member
  override fun hashCode(): Int = obj.hashCode() * 31 + member

  /** The guest knows a value of it that the host can draw: reported, set, or given to the object's factory. */
  val isKnown: Boolean
    get() {
      val known = (obj.peek(member) as? JsonPrimitive)?.takeIf { !it.isString }?.floatOrNull ?: return false
      // `this.`: a bare `field` in a getter is the property's own backing field.
      return known.isFinite() && known in this.field.domainStart..this.field.domainEnd
    }
}

/**
 * One call's probing state, read by the hooks: the animated reference's `State` getter ([read]) and
 * `RemoteObject.read` of a per-frame member ([readRemote]). An input is a [ReadHandle] or a [RemoteRead].
 */
internal class ProbeRun {
  var discovering = true
  var chosen: Any? = null
  var x = 0f

  /** This input is asked for once (a remembered form's check): keeping its result would cost more than it saves. */
  var askedOnce = false

  /** The caller keeps the result of every input itself ([OnePass]). */
  var keptInOrder = false

  /** The second input of a lambda that reads two host values (design §37.4), with its probe value; null: one input. */
  var chosen2: Any? = null
  var y = 0f
  var readChosen2 = false

  /** The third input of a lambda that reads three host values (design §37.4 (D)), with its probe value. */
  var chosen3: Any? = null
  var z = 0f
  var readChosen3 = false

  /** The hooked reads at discovery, in order, with the value each returned. */
  val discovered = LinkedHashMap<Any, Any?>()

  /** A hooked read of another input during a probe (set even when the abort's throw is caught). */
  var second: Any? = null
  var readChosen = false

  /** The animated inputs and the reference each form carries (a changed spec or label re-probes: design §37.1). */
  val inputRefs = ArrayList<Pair<ReadHandle<*>, AnimatedRef>>()

  /** A refusal left for the next widget stub to settle: such a result is not remembered. */
  var unsettled = false

  /** The place this lambda is sent from, when it may send its value at rest and be probed in a later frame ([PerFrameTurn]). */
  var turn: PerFrameTurn? = null

  /** A run of the block read its layer's size ([perFrameSizeRead]): what was found holds for that size only. */
  var sizeRead = false

  /** The run gave the form at rest only: the lambda waits for its [turn]. */
  var deferred = false

  /** Before the run, what the same lambda's last probe recognised; after it, what this one did (design §37.8). */
  var recognition: Recognition? = null

  /** What the place's lambda is run through, when its caller makes a new one each time. */
  var place: PlaceLambda? = null

  /** Forgets the runs a caller keeps ([perFrameLayer]): guest state may change before the lambda is run again. */
  var forget: (() -> Unit)? = null

  /** The hook: what a read of [handle]'s value returns while this run is active ([rest] reads the real value). */
  fun <T> read(handle: ReadHandle<T>, rest: () -> T): T {
    if (discovering) {
      val v = rest()
      if (handle !in discovered) discovered[handle] = v
      return v
    }
    if (handle === chosen) {
      readChosen = true
      return handle.probeValue(x)
    }
    if (handle === chosen2) {
      readChosen2 = true
      return handle.probeValue(y)
    }
    if (handle === chosen3) {
      readChosen3 = true
      return handle.probeValue(z)
    }
    second = handle
    throw ProbeAbort
  }

  /**
   * The remote hook (design §37.1): at discovery, the newest value known ([rest], which observes nothing; with none, 0
   * clamped into the field's domain, so a `requireOffset()` before the host's first report probes instead of throwing);
   * at a probe, the probe value for the chosen input, an abort for any other.
   */
  fun readRemote(obj: RemoteObject, member: Int, field: PerFrameField, rest: () -> JsonElement?): JsonElement {
    remoteValue(obj, member)?.let { v ->
      // A lambda often reads its input twice.
      if (v != lastValue || lastElement == null) {
        lastValue = v
        lastElement = JsonPrimitive(v)
      }
      return lastElement!!
    }
    val key = RemoteRead(obj, member, field)
    if (discovering) {
      val v = discovered.getOrPut(key) {
        val known = (rest() as? JsonPrimitive)?.takeIf { !it.isString }?.floatOrNull?.takeIf { it.isFinite() } ?: 0f
        fr(known.coerceIn(field.domainStart, field.domainEnd))
      } as Float
      return JsonPrimitive(v)
    }
    second = key
    throw ProbeAbort
  }

  private var lastValue = 0f
  private var lastElement: JsonPrimitive? = null

  /**
   * The probe value of [member] of [obj] when that is what the lambda is run at, without an object made for the question: a lambda of a
   * drag or a pager asks it a few hundred times. Null at discovery and for another host value.
   */
  fun remoteValue(obj: RemoteObject, member: Int): Float? {
    if (discovering) return null
    if (isRead(chosen, obj, member)) {
      readChosen = true
      return x
    }
    if (isRead(chosen2, obj, member)) {
      readChosen2 = true
      return y
    }
    if (isRead(chosen3, obj, member)) {
      readChosen3 = true
      return z
    }
    return null
  }

  private fun isRead(chosen: Any?, obj: RemoteObject, member: Int): Boolean =
    chosen is RemoteRead && chosen.obj === obj && chosen.member == member
}

/** What a stub's message calls the lambda's parameter: `LinearProgressIndicator(progress = { … })`. */
internal class Site(val text: String)

/** The two inputs of a lambda that reads two host values (design §37.4), as a message names them. */
internal class TwoReads(val a: Any, val b: Any)

/** The three inputs of a lambda that reads three host values (design §37.4 (D)), as a message names them. */
internal class ManyReads(val all: List<Any>)

internal fun describe(h: Any): String = when (h) {
  is ManyReads -> "${h.all.size} host values (${h.all.joinToString(", ") { describe(it) }})"
  is TwoReads -> "two host values (${describe(h.a)} and ${describe(h.b)})"
  is ReadHandle<*> -> h.ref.label?.let { "the animated value '$it' (${h.kind})" } ?: "an animated value of ${h.kind}"
  is RemoteRead -> "the host's per-frame field `${h.field.name}`"
  else -> h.toString()
}

private const val FORMS =
  "The host evaluates the value itself (`{ anim }`), a straight line of it (`1f - p`, `lerp(a, b, p)`), clamped (`coerceIn`), " +
    "with `abs`, up to 4 corners, and `roundToInt()` of a straight line."

private fun message(site: Site, input: Any?, e: NotBindable): String {
  val reads = input?.let { " reads ${describe(it)}, but" } ?: ""
  val head = "Keliver: `${site.text}`$reads"
  return when (e.kind) {
    NotBindable.Kind.NOT_LINEAR ->
      "$head its result is not a form the host can evaluate each frame: ${e.detail}. $FORMS For a curve, animate the value with an " +
        "easing spec (`animateFloatAsState(…, tween(easing = …))`); or compute it in composition and pass a plain value, which " +
        "updates once per change, not per frame."
    NotBindable.Kind.JUMP ->
      "$head ${e.detail}: a branch (`if`). The host evaluates continuous forms; use `coerceAtLeast`/`coerceIn`, or branch on " +
        "guest state, which the host follows."
    NotBindable.Kind.TWO_INPUTS ->
      "$head ${e.detail}. A per-frame lambda may follow up to three host values (each setter or value one or two of them, or a sum or a product of all three); give the derived value its own `animate*AsState`, or " +
        "combine the targets in guest state and animate the result."
    NotBindable.Kind.NOT_SEPARABLE ->
      "$head ${e.detail}. With two host values the host evaluates a sum `f(a) + g(b)` or a product `f(a) * g(b)` of one form of each, or a shifted or scaled product `k + m * f(a) * g(b)` " +
        "(with three, a sum or a product of one form of each; with an `IntOffset`, one of the two rounded) " +
        "($FORMS); give the combined value its own `animate*AsState`, or combine the targets in guest state and animate the result."
    NotBindable.Kind.UNOBSERVABLE ->
      "$head ${e.detail}: it reads something the guest cannot observe (a plain `var`, a clock, a random number). Keep it in " +
        "`mutableStateOf`, or pass the value itself."
    NotBindable.Kind.WRITES -> "$head it writes guest state; a per-frame lambda only reads."
    NotBindable.Kind.THROWS -> "$head ${e.detail}. The host evaluates it at any value the animation passes through, so it must not throw."
    NotBindable.Kind.NOT_FINITE -> "$head ${e.detail}. A per-frame value must be finite."
    NotBindable.Kind.COLOUR ->
      "$head it reads ${e.detail}; a per-frame lambda follows a Float or Dp animation. A colour that follows an animation is " +
        "`animateColorAsState`'s: pass it to a colour parameter."
  } + SIDE_EFFECTS
}

/** Every message ends with this: the probe's call count is invisible otherwise. */
private const val SIDE_EFFECTS =
  " (The lambda runs a few hundred times when probed, at its first composition and whenever its caller recomposes: keep " +
    "it free of side effects such as logging or counters.)"

/**
 * The usual range of an animated input (§3.1 step 1): the span of its target and 0..1 (a `Dp`: 0..1000 dp). Its domain is
 * the whole `Float` range, so the ladder runs to ±2^24.
 */
private fun usualRange(h: ReadHandle<*>, target: Float): ProbeRange =
  if (h.type == DP_READ) ProbeRange(minOf(0f, target), maxOf(1000f, target)) else ProbeRange(minOf(0f, target), maxOf(1f, target))

/**
 * A remote per-frame field's range (design §37.1): its metadata's usual range, widened to the value at rest, and its
 * domain, which the ladder never leaves (a `progress` is probed over 0..1 only).
 */
private fun remoteRange(f: PerFrameField, rest: Float): ProbeRange =
  ProbeRange(minOf(f.usualStart, rest), maxOf(f.usualEnd, rest), lo = f.domainStart, hi = f.domainEnd)

internal fun targetOf(v: Any?): Float = when (v) {
  is Float -> v
  is dev.keliver.compose.ui.unit.Dp -> v.value
  else -> error("Keliver: an animated value of an unexpected type: $v")
}

/** The usual range and domain an input is probed over (an animated value's, or a remote per-frame field's). */
internal fun rangeOf(h: Any, target: Float): ProbeRange = KeptRanges.of(
  when (h) {
    is RemoteRead -> remoteRange(h.field, target)
    else -> usualRange(h as ReadHandle<*>, target)
  },
)

/** The last few ranges lambdas were probed over: most of a page's are over the same one, and a range makes its points once. */
private object KeptRanges {
  private val kept = arrayOfNulls<ProbeRange>(16)
  private var next = 0

  fun of(r: ProbeRange): ProbeRange {
    for (k in kept) if (k != null && k.sameAs(r)) return k
    kept[next] = r
    next = (next + 1) % kept.size
    return r
  }
}

/** [h] as the form's animated input (null when it is a remote field); records the reference so a changed spec re-probes. */
private fun animatedInput(h: Any, target: Float, run: ProbeRun): PerFrameInput? {
  if (h !is ReadHandle<*>) return null
  run.inputRefs += h to h.ref
  return PerFrameInput(h.ref, if (h.type == DP_READ) PerFrameForm.INPUT_DP else PerFrameForm.INPUT_FLOAT, fr(target))
}

/** [h] as the form's remote input (null when it is an animated value). */
private fun remoteInput(h: Any): PerFrameRemoteInput? = (h as? RemoteRead)?.let { PerFrameRemoteInput(it.obj.id, it.obj.type, it.member) }

/** Counts of the last probe run, for tests and MS4-20d's cost records. */
@KeliverGeneratedApi
public object PerFrameProbeStats {
  /** The lambda calls the last [perFrameFloat] or [perFrameIntOffset] made (discovery, probes and validation). */
  public var lastCalls: Int = 0
    internal set

  /** Every call since the guest started. */
  public var totalCalls: Long
    get() = PerFrameProbes.calls.toLong()
    internal set(value) {
      PerFrameProbes.calls = value.toInt()
    }

  /** Probe runs since the guest started (one per stub composition that sends a form). */
  public var runs: Int = 0
    internal set

  /** Probes answered by a remembered form that was verified against the lambda, and probes recognised in full (design §37.5). */
  public var memoHits: Int = 0
    internal set
  public var memoMisses: Int = 0
    internal set

  /** Why the last probe that had to recognise in full did not use a remembered form (empty: it did, or none was tried). */
  public var memoLastMiss: String = ""
    internal set

  /** Forgets every remembered form (a test, or the QuickJS harness measuring a first open). */
  public fun memoClear(): Unit = FormMemo.clear()

  /** Turns the remembered forms off or on (on by default). */
  public var memoEnabled: Boolean
    get() = FormMemo.enabled
    set(value) {
      FormMemo.enabled = value
    }

  /**
   * Cost accounting by part of the probe (design §37.5), for the QuickJS profile harness: off by default. [phaseReport] is JSON,
   * `{"<part>":{"calls":n,"lambdaMs":x,"ownMs":y}}`, totals since [phaseReset].
   */
  public var profiling: Boolean
    get() = ProbePhases.on
    set(value) {
      ProbePhases.on = value
    }

  public fun phaseReset(): Unit = ProbePhases.reset()

  public fun phaseReport(): String = ProbePhases.json()
}

/**
 * Probes [lambda] and returns its form. [components] reads output component `k` of a result as a `Float`; [rounded] says
 * the components are `Int`s (a rounded form, step 6).
 */
internal fun <R> probe(
  site: Site,
  lambda: () -> R,
  size: Int,
  components: (R, Int) -> Float,
  rounded: Boolean,
  ctor: String?,
  debug: Boolean?,
  run: ProbeRun = ProbeRun(),
): PerFrameForm {
  var wrote = false
  val previous = PerFrameProbes.current
  val callsBefore = PerFrameProbes.calls
  var input: Any? = null
  var atRest: FloatArray? = null
  val place = run.place
  place?.begins()
  try {
    PerFrameProbes.current = run
    return Snapshot.observe(
      readObserver = if (place == null) null else { state -> if (run.discovering) place.reads(state) },
      writeObserver = { wrote = true },
    ) {
      // Discovery (step 1): one run at rest. A throw here is the lambda's own, as Compose would see it at rest.
      PerFrameProbes.calls++
      val rest = ProbePhases.phase("discovery") { ProbePhases.lambda { lambda() } }
      val fallback = FloatArray(size) { components(rest, it) }
      atRest = fallback
      if (wrote) throw NotBindable("", NotBindable.Kind.WRITES)
      val reads = run.discovered.keys.toList()
      reads.firstOrNull { it is ReadHandle<*> && it.type == COLOR_READ }?.let { throw NotBindable(describe(it), NotBindable.Kind.COLOUR) }
      if (reads.size > 3 || (reads.size == 3 && rounded)) {
        throw NotBindable("it reads ${reads.size} host values (${reads.joinToString(" and ") { describe(it) }})", NotBindable.Kind.TWO_INPUTS)
      }
      fallback.forEachIndexed { k, v -> if (!v.isFinite()) throw NotBindable("its component $k is not finite at rest ($v)", NotBindable.Kind.NOT_FINITE) }
      // A layer block's recording takes the place of these numbers afterwards (its caller knows it).
      place?.atRest(fallback.toList()) { lambda().let { again -> List(size) { components(again, it) } } }
      if (run.turn?.defers(run.discovered) == true) {
        run.deferred = true
        place?.found(run)
        return@observe formAtRest(reads, run, fallback, ctor)
      }
      if (reads.isEmpty()) {
        // A constant (rows 4 and 5): still a re-probe when the guest state it read changes. One repeat for a plain var.
        PerFrameProbes.calls++
        val again = lambda()
        for (k in 0 until size) {
          if (fr(components(again, k)).toRawBits() != fr(fallback[k]).toRawBits()) {
            throw NotBindable("it gave ${fallback[k]} and then ${components(again, k)} with nothing changed", NotBindable.Kind.UNOBSERVABLE)
          }
        }
        place?.found(run)
        return@observe perFrameFormJson(null, List(size) { PerFrameComponent.Constant(fr(fallback[it])) }, ctor, fallback)
      }
      if (reads.size == 1) input = reads[0]
      val targets = reads.map { targetOf(run.discovered.getValue(it)) }
      for (n in reads.indices) if (!targets[n].isFinite()) throw NotBindable("${describe(reads[n])} is not finite (${targets[n]})", NotBindable.Kind.NOT_FINITE)
      // The message names them all.
      if (reads.size == 2) input = TwoReads(reads[0], reads[1])
      if (reads.size == 3) input = ManyReads(reads)
      val probed = ProbedLambda(site, lambda, size, components, rounded, run, reads, targets)
      val recognition = run.recognition?.takeIf { it.stillHolds(reads, probed.ranges) } ?: Recognition(probed, run.turn?.form)
      val out = recognition.found.let { found -> found.components ?: throw checkNotNull(found.refusal) }
      run.recognition = recognition
      if (recognition.readsSize) run.sizeRead = true
      run.turn?.sends(recognition)
      place?.found(run)
      ProbePhases.phase("json") { formOf(reads, targets, run, out, ctor, fallback) }
    }
  } catch (e: NotBindable) {
    val text = message(site, input, e)
    // The build comes from the host's features, not from what the lambda read (review of #422): the stub's [debug], else an
    // audited input (its host declared the feature), else not known here: the next widget stub settles it.
    val audited = (input as? ReadHandle<*>)?.audit == true || run.discovered.keys.any { it is ReadHandle<*> && it.audit }
    when (PerFrameProbes.strictOverride ?: debug ?: if (audited) true else null) {
      true -> throw PerFrameLambdaException(text)
      // A release build (the maintainer's ruling 2026-12-09): the value at rest, constant, and one report. An over-the-air
      // screen must not crash on a form only production reaches (a guest-state branch, an input outside the usual range).
      false -> AnimationMismatches.report(text + RELEASE_NOTE)
      null -> {
        PerFrameProbes.pending += text
        // Not remembered: the stub that settles it may throw (a debug host), and a retried composition must find it again.
        run.unsettled = true
      }
    }
    val fb = FloatArray(size) { k -> atRest?.getOrNull(k)?.takeIf { it.isFinite() }?.let { fr(it) } ?: 0f }
    return perFrameFormJson(null, List(size) { PerFrameComponent.Constant(fb[it]) }, ctor, fb)
  } finally {
    PerFrameProbes.current = previous
    PerFrameProbeStats.lastCalls = PerFrameProbes.calls - callsBefore
    PerFrameProbeStats.runs++
  }
}

/** The form of a lambda that waits for its probe ([PerFrameTurn]): its inputs, and its value at rest as constants. */
private fun formAtRest(reads: List<Any>, run: ProbeRun, fallback: FloatArray, ctor: String?): PerFrameForm =
  formOf(reads, reads.map { targetOf(run.discovered.getValue(it)) }, run, fallback.map { PerFrameComponent.Constant(fr(it)) }, ctor, fallback)

/** The form with the outputs [out] over the inputs [reads], each an animation or a field of a remote object. */
private fun formOf(reads: List<Any>, targets: List<Float>, run: ProbeRun, out: List<PerFrameComponent>, ctor: String?, fallback: FloatArray): PerFrameForm =
  when (reads.size) {
    1 -> when (val remote = remoteInput(reads[0])) {
      null -> perFrameFormJson(animatedInput(reads[0], targets[0], run), out, ctor, fallback)
      else -> perFrameFormJson(remote, out, ctor, fallback)
    }

    2 -> perFrameFormJson(
      first = animatedInput(reads[0], targets[0], run),
      firstRemote = remoteInput(reads[0]),
      second = animatedInput(reads[1], targets[1], run),
      secondRemote = remoteInput(reads[1]),
      components = out,
      ctor = ctor,
      fallback = fallback,
    )

    else -> perFrameFormJson(
      inputs = reads.indices.map { animatedInput(reads[it], targets[it], run) },
      remotes = reads.map { remoteInput(it) },
      components = out,
      ctor = ctor,
      fallback = fallback,
    )
  }

/**
 * MS4-51b: the form of a `() -> Float` per-frame lambda (`LinearProgressIndicator(progress = { … })`). [site] names the
 * parameter in messages; [debug] is whether the host is a debug build ([perFrameDebugHost], which a widget stub passes),
 * or null where that is not known (a refusal then waits for the next widget stub, [settlePerFrameRefusals]).
 */
@KeliverGeneratedApi
public fun perFrameFloat(site: String, lambda: () -> Float, debug: Boolean?): PerFrameForm = perFrameFloat(site, lambda, debug, null)

/** [perFrameFloat] from a place that may send the value at rest first ([rememberPerFrameTurn]). */
@KeliverGeneratedApi
public fun perFrameFloat(site: String, lambda: () -> Float, debug: Boolean?, turn: PerFrameTurn?): PerFrameForm {
  val key = turn?.keyFor(lambda) ?: lambda

  @Suppress("UNCHECKED_CAST")
  val current = { (PlaceLambda.of(key) as () -> Float)() }
  return PerFrameCache.form(key, site, debug, turn) { run -> probe(Site(site), current, 1, { v, _ -> v }, rounded = false, ctor = null, debug = debug, run = run) }
}

/** [perFrameFloat] where the build is not known (null `debug`). */
@KeliverGeneratedApi
public fun perFrameFloat(site: String, lambda: () -> Float): PerFrameForm = perFrameFloat(site, lambda, null)

/**
 * The receiver a guest's `Modifier.offset { … }` lambda runs with (design §37.2): the host's density, read as snapshot state
 * ([hostDensity]), so a lambda that converts `dp` is probed at the host's scale and again when the density changes. The
 * conversion's result is a constant of the form.
 */
private class ProbeDensity(override val density: Float, override val fontScale: Float) : Density

/**
 * MS4-51b: the form of a `Density.() -> IntOffset` per-frame lambda (`Modifier.offset { … }`): each component one rounded
 * line or a constant of the one input. A modifier is made outside a composable call, so [debug] is null there: a refusal
 * waits for the widget stub the modifier is passed to ([settlePerFrameRefusals]).
 */
@KeliverGeneratedApi
public fun perFrameIntOffset(site: String, lambda: Density.() -> IntOffset, debug: Boolean?): PerFrameForm =
  perFrameIntOffset(site, lambda, debug, null)

/** [perFrameIntOffset] from a place that may send the value at rest first ([rememberPerFrameTurn]). */
@KeliverGeneratedApi
public fun perFrameIntOffset(site: String, lambda: Density.() -> IntOffset, debug: Boolean?, turn: PerFrameTurn?): PerFrameForm {
  val key = turn?.keyFor(lambda) ?: lambda

  @Suppress("UNCHECKED_CAST")
  val current = { (PlaceLambda.of(key) as Density.() -> IntOffset)(ProbeDensity(hostDensity, hostFontScale)) }
  return PerFrameCache.form(key, site, debug, turn) { run ->
    probe(Site(site), current, 2, { v, k -> (if (k == 0) v.x else v.y).toFloat() }, rounded = true, ctor = PerFrameForm.CTOR_INT_OFFSET, debug = debug, run = run)
  }
}

/** A probe's result as [PerFrameCache] keeps it: equal for equal forms, so an unchanged re-probe does not recompose. */
internal class Probed(
  val form: PerFrameForm?,
  val inputRefs: List<Pair<ReadHandle<*>, AnimatedRef>>,
  val unsettled: Boolean,
  val extra: Any? = null,
  /** The form at rest: the lambda waits for its probe ([PerFrameTurn]). */
  val deferred: Boolean = false,
  /** A run of the probe read the size it was made for ([ProbeRun.sizeRead]). */
  val readsVariant: Boolean = true,
) {
  override fun equals(other: Any?): Boolean =
    other is Probed && other.form == form && other.extra == extra && other.deferred == deferred && other.readsVariant == readsVariant
  override fun hashCode(): Int = (form?.hashCode() ?: 0) * 31 + (extra?.hashCode() ?: 0)
}

/**
 * What one probe run gives [PerFrameCache]: the form (null for a layer block none of whose setters follows a host value) and
 * [extra], what the caller computed in the same run and wants kept with it (a `graphicsLayer` block's recording at rest;
 * compared with `equals`, so an unchanged re-probe does not recompose).
 */
internal class ProbeOutcome(val form: PerFrameForm?, val extra: Any? = null)

/**
 * MS4-51b slice 2a (design §37.1): probes remembered. Each lambda's probe is a `derivedStateOf`, so it runs again only when
 * a snapshot state it read changed (guest state, an animated target, a discrete host field); a recomposition that changes
 * none of them costs a lookup. Keyed by the lambda instance (Compose's strong skipping keeps an instance while its
 * captures are the same), bounded to the most recent [SIZE]. A reference whose spec or label changed without its target
 * re-probes too; a refusal left for the next stub ([ProbeRun.unsettled]) is never kept.
 */
internal object PerFrameCache {
  const val SIZE: Int = 256

  private class Kept(var recognition: Recognition? = null)

  private class Entry(
    val site: String,
    val debug: Boolean?,
    val variant: Any?,
    val sampled: Boolean,
    val state: State<Probed>,
    /** What the lambda's last probe recognised, for the next one (design §37.8). */
    val kept: Kept,
    /** Whether the last probe read what [variant] says. One that did not holds for every variant. */
    var readsVariant: Boolean,
    val probe: (ProbeRun) -> ProbeOutcome,
  ) {
    var hits = 0

    /** The build for the sampled check: [debug], or what the stub the modifier is passed to settled ([settlePerFrameRefusals]). */
    var sampleDebug: Boolean? = debug

    /** What waits in [PerFrameProbes.awaitingBuild] for this entry's [sampleDebug]. */
    var waiter: ((Boolean?) -> Unit)? = null
  }

  /**
   * MS4-51b slice 2b (design §37.2), the debug-build sampled check: on every [PerFrameProbes.sampleEvery]-th reuse of a
   * remembered probe (the first reuse included) in a host that declares `keliver.animationAudit@1`, the lambda is probed AGAIN
   * and its form compared with the one the host holds. Nothing the lambda read through snapshot state can differ (the
   * remembered probe is recomputed when that changes), so a difference is a read the guest cannot observe that changed after
   * the first probe (the note's rule (3): a plain `var`, a clock, a random value), or a branch between probe values: the
   * host would keep drawing the old form. Reported through [AnimationMismatches], never thrown (it runs in a recomposition
   * that changed nothing), with the guest's value and the host's at rest. Reads are not observed (it must not subscribe the
   * caller to what the lambda reads).
   */
  private fun sample(e: Entry, remembered: Probed) {
    // A graphicsLayer block's check is PerFrameLayerSampler's (it also holds the size the recording was made at).
    if (!e.sampled) return
    val held = remembered.form ?: return
    if (e.sampleDebug == null && e.debug == null && e.waiter == null) awaitBuild(e)
    if (e.sampleDebug != true || PerFrameProbes.sampleEvery <= 0) return
    e.hits++
    if ((e.hits - 1) % PerFrameProbes.sampleEvery != 0) return
    val fresh = try {
      // In full, not from the remembered forms (design §37.5): the check asks whether the form held is still the lambda's.
      PerFrameProbes.bypassMemo = true
      Snapshot.withoutReadObservation { e.probe(ProbeRun()).form }
    } catch (x: PerFrameLambdaException) {
      AnimationMismatches.report(x.message + SAMPLED_NOTE)
      return
    } finally {
      PerFrameProbes.bypassMemo = false
    }
    if (fresh == null || sameForm(fresh, held)) return
    val host = held.fallback()?.joinToString(prefix = "[", postfix = "]")
    val guest = fresh.fallback()?.joinToString(prefix = "[", postfix = "]")
    AnimationMismatches.report(
      "Keliver: `${e.site}` gave a different form when probed again (its value at rest is $guest in the guest, $host in the form the " +
        "host draws), though no guest state it read changed. It reads something the guest cannot observe that changed after it was " +
        "first probed (a plain `var`, a clock, a random number), or branches between the values it was probed at: the host keeps " +
        "drawing the old form. Keep the value in `mutableStateOf`, or pass the value itself." + SAMPLED_NOTE,
    )
  }

  /**
   * Whether two probes of one lambda gave the same form. A remote per-frame input's value at rest is the newest value the
   * host reported (`peek()`), which nothing observes and which changes by design: the fallback `fb` is left out for it
   * (a correct `progress = { state.progress }` must not be reported once the host reports a new value). `in`, `out`
   * and `ctor` still must match.
   */
  internal fun sameForm(fresh: PerFrameForm, remembered: PerFrameForm): Boolean {
    if (fresh == remembered) return true
    val a = fresh.json as? JsonObject ?: return false
    val b = remembered.json as? JsonObject ?: return false
    val remote = listOf("in", "in2", "in3").any { (a[it] as? JsonObject)?.containsKey("remote") == true }
    return remote && a.filterKeys { it != "fb" } == b.filterKeys { it != "fb" }
  }

  private const val SAMPLED_NOTE = " (Found by the debug build's sampled check, which probes a remembered lambda again every few reuses.)"

  /** The probe of a place that waits ([PerFrameTurn.pending]): the same state gives the complete form when its turn comes. */
  private class Waiting(val lambda: Any, val variant: Any?, val readsVariant: Boolean, val state: State<Probed>, val kept: Kept)

  // Insertion order is recency: a hit is removed and put back at the end; the first key is the least recently used.
  private val entries = LinkedHashMap<Any, Entry>()

  /** How many places in the compositions send each lambda now ([PerFrameTurn.keeps]). */
  private val holders = HashMap<Any, Int>()

  /** A place sends [lambda] from now on. */
  fun hold(lambda: Any) {
    holders[lambda] = (holders[lambda] ?: 0) + 1
  }

  /**
   * A place no longer sends [lambda]. The last one takes its entry along: the lambda refers to the screen it is from, and 256 entries
   * are many closed screens (KNOWN_BUGS U96). The bound of [SIZE] is for the screens that stay.
   */
  fun release(lambda: Any) {
    val left = (holders[lambda] ?: 1) - 1
    if (left > 0) {
      holders[lambda] = left
      return
    }
    holders.remove(lambda)
    entries.remove(lambda)?.waiter?.let { PerFrameProbes.awaitingBuild.remove(it) }
  }

  /** Entries kept now (tests). */
  val size: Int get() = entries.size

  fun clear() {
    entries.clear()
    holders.clear()
    FormMemo.clear()
    PerFrameProbes.awaitingBuild.clear()
  }

  /**
   * Queues [entry] for the build its modifier's stub settles ([settlePerFrameRefusals]). Past [SIZE] the oldest waiter is dropped
   * with `null` (it is told it is no longer queued); its entry queues itself again at its next reuse ([sample]), so none is left
   * unsampled for good.
   */
  private fun awaitBuild(entry: Entry) {
    val waiter = { build: Boolean? ->
      entry.waiter = null
      if (build != null) entry.sampleDebug = build
    }
    entry.waiter = waiter
    PerFrameProbes.awaitingBuild += waiter
    if (PerFrameProbes.awaitingBuild.size > SIZE) PerFrameProbes.awaitingBuild.removeAt(0)(null)
  }

  fun form(lambda: Any, site: String, debug: Boolean?, place: PerFrameTurn? = null, probe: (ProbeRun) -> PerFrameForm): PerFrameForm =
    remembered(lambda, site, debug, null, sampled = true, place) { run -> ProbeOutcome(probe(run)) }.form!!

  /**
   * The remembered probe of [lambda] (a value lambda, or a `graphicsLayer {}` block: design §37.4). [variant] is what else the
   * probe may depend on without reading snapshot state (a layer block's size): an entry made for another variant is dropped and
   * probed again as a first probe, unless no run of the probe read it ([ProbeRun.sizeRead]). [sampled] says [sample] covers the entry (a layer block's check is [PerFrameLayerSampler]'s).
   * [place]: the place that sends the lambda; the entry goes when the last one does ([release]). In a release build it may wait: then
   * the result is the form at rest ([Probed.deferred]), kept by the place and not here, where another one would find it. Null: a
   * caller outside a composition, whose entry only [SIZE] ends.
   */
  fun remembered(
    lambda: Any,
    site: String,
    debug: Boolean?,
    variant: Any?,
    sampled: Boolean,
    place: PerFrameTurn? = null,
    probe: (ProbeRun) -> ProbeOutcome,
  ): Probed {
    val turn = place?.takeIf { it.takesTurns }
    // The build an earlier entry of this lambda was settled with: a re-probe of it (its input changed) keeps it.
    var carried: Boolean? = null
    var kept = Kept()
    entries.remove(lambda)?.takeIf { it.site == site && it.debug == debug && (it.variant == variant || !it.readsVariant) && it.sampled == sampled }?.let { e ->
      val p = e.state.value
      e.readsVariant = p.readsVariant
      // Re-probed just now, and this time it read what has changed.
      if (p.readsVariant && e.variant != variant) return@let
      carried = e.sampleDebug
      kept = e.kept
      // Re-probed just now into a refusal for the next stub: returned, no longer kept.
      if (p.unsettled) return p
      val current = p.inputRefs.all { (h, ref) -> h.ref == ref }
      if (current) {
        entries[lambda] = e
        turn?.settle()
        turn?.pending = null
        if (place?.isHere == true) place.keeps(lambda)
        // The place goes back to this lambda: what was left of its check goes on.
        if (turn != null) e.kept.recognition?.let { turn.sends(it) }
        sample(e, p)
        return p
      }
    }
    // The budget's key is the lambda's class: one per lambda literal, so one per call site (not per instance, not per
    // parameter text). Only a RE-probe of a remembered entry counts: a new instance (a list item composing) is a miss.
    // Plus the generator's own site text (one per stub parameter: `LinearProgressIndicator(progress = { … })`,
    // `Modifier.offset { … }`), because Kotlin/JS gives every function one class: without it every stub's lambdas pooled
    // into one budget there (design §37.3). Two literals passed to the SAME stub still pool on Kotlin/JS: the generator
    // cannot see the user's literal, and nothing else tells them apart.
    val site0 = PlaceLambda.of(lambda)::class to site
    val waiting = (turn?.pending as Waiting?)?.takeIf { it.lambda === lambda && (it.variant == variant || !it.readsVariant) }
    var computed = false
    val recognised = waiting?.kept ?: kept
    val state = waiting?.state ?: derivedStateOf(structuralEqualityPolicy()) {
      if (computed) PerFrameBudget.count(site0, site)
      val run = ProbeRun()
      run.turn = turn
      run.recognition = recognised.recognition
      run.place = lambda as? PlaceLambda
      val out = probe(run)
      if (turn != null) recognised.recognition = run.recognition
      // The form at rest is one run of the lambda, not a probe: the probe that follows it is the first.
      if (!run.deferred) {
        computed = true
        turn?.settle()
      }
      Probed(out.form, run.inputRefs.toList(), run.unsettled, out.extra, run.deferred, run.sizeRead)
    }
    val p = state.value
    if (waiting != null && p.readsVariant && waiting.variant != variant) {
      // The run at rest did not read what has changed since, and the probe did.
      turn!!.pending = null
      return remembered(lambda, site, debug, variant, sampled, place, probe)
    }
    if (p.deferred) {
      // The reference may have a new spec with the same target, which no state says: probed now, as a kept entry is.
      if (waiting != null && !p.inputRefs.all { (h, ref) -> h.ref == ref }) {
        turn!!.settle()
        turn.pending = null
        return remembered(lambda, site, debug, variant, sampled, place, probe)
      }
      if (waiting == null) turn!!.pending = Waiting(lambda, variant, p.readsVariant, state, recognised)
      return p
    }
    turn?.pending = null
    // A place that is gone keeps nothing: nobody would forget it.
    if (!p.unsettled && place?.isHere != false) {
      val entry = Entry(site, debug, if (waiting != null) waiting.variant else variant, sampled, state, recognised, p.readsVariant, probe)
      carried?.let { entry.sampleDebug = it }
      entries[lambda] = entry
      place?.keeps(lambda)
      if (debug == null && entry.sampleDebug == null) awaitBuild(entry)
      if (entries.size > SIZE) entries.remove(entries.keys.first())
    }
    return p
  }
}

/**
 * The per-site budget (design §37.1, the note's §9.3): a call site (the lambda's class: one per lambda literal) whose
 * remembered probe runs again more than [PER_SECOND] times within one second reports once while it does, naming its
 * parameter text and the count. A new lambda instance (a list item composing) is a first probe, not a re-probe, and does
 * not count. It keeps probing (sending values instead would change pixels).
 */
internal object PerFrameBudget {
  const val PER_SECOND: Int = 30

  private val origin = TimeSource.Monotonic.markNow()

  /** Milliseconds on the guest's monotonic clock; tests replace it. */
  var clock: () -> Long = { origin.elapsedNow().inWholeMilliseconds }

  private class Window(var start: Long, var count: Int, var reported: Boolean)

  private val sites = HashMap<Any, Window>()

  fun reset() = sites.clear()

  fun count(key: Any, site: String) {
    val now = clock()
    val w = sites.getOrPut(key) { Window(now, 0, false) }
    if (now - w.start >= 1000) {
      // A window that stayed within the budget lets a later excess report again; one that did not keeps its report.
      if (w.count <= PER_SECOND) w.reported = false
      w.start = now
      w.count = 0
    }
    w.count++
    if (w.count > PER_SECOND && !w.reported) {
      w.reported = true
      // Straight to the sink: report() drops a message it already sent, and this one always reads "31 times", so a
      // later excess (a second window, a second `offset {}` literal on the JVM) would be hidden. `reported` is the budget's own filter.
      AnimationMismatches.sink(
        "Keliver: `$site` was probed again ${w.count} times within one second. A per-frame lambda is probed again (a few hundred " +
          "calls) whenever guest state it reads changes, so guest state that changes every frame makes it probe every frame. " +
          "Read a value that changes every frame from the host inside the lambda (an animated value, a host state's " +
          "per-frame field such as `SwipeToDismissBoxState.progress`), and keep guest state for what changes at events.",
      )
    }
  }
}

/** [perFrameIntOffset] where the build is not known (null `debug`): what a generated modifier calls. */
@KeliverGeneratedApi
public fun perFrameIntOffset(site: String, lambda: Density.() -> IntOffset): PerFrameForm = perFrameIntOffset(site, lambda, null)
