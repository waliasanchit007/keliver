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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SnapshotMutationPolicy
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotMutableState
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
}

/**
 * The policy of a state whose value the host moves, which says which value that is ([read], a [ReadHandle] or a [RemoteRead]). So whoever
 * observes the reads of a block knows the moving values behind a derived value too, whether it is computed then or was before: Compose
 * names a derived value's dependencies to the observer either way.
 */
internal class MovingValue<T>(val read: Any) : SnapshotMutationPolicy<T> {
  override fun equivalent(a: T, b: T): Boolean = a == b
}

/** The value the host moves that [state] holds, or null. */
internal fun movingRead(state: Any): Any? = ((state as? SnapshotMutableState<*>)?.policy as? MovingValue<*>)?.read

internal fun isDerived(state: Any): Boolean = state is State<*> && state !is MutableState<*>

/**
 * One call's probing state, read by the hooks: the animated reference's `State` getter ([read]) and
 * `RemoteObject.read` of a per-frame member ([readRemote]). An input is a [ReadHandle] or a [RemoteRead].
 */
internal class ProbeRun {
  var discovering = true

  /** A remote object's fields are ordinary observed reads in this run (a drawing recorded at rest: [MovingDrawing.still]). */
  var remoteLive = false

  /**
   * What each known input's read returns in a trial run of a drawing ([MovingDrawing]), or null: not one. A read of an input that is
   * not in it is a discovery ([discovered]), so the caller sees the new input and starts again with it.
   */
  var values: Map<Any, Any?>? = null

  var chosen: Any? = null
  var x = 0f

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

  /**
   * A gesture's field that a `derivedStateOf` reads, in a drawing's run ([observed]), or null. What Compose has computed from a field the
   * guest is not told of would be kept for ever, so the field is read as anywhere else, and the drawing says that it cannot follow it.
   */
  var behind: RemoteRead? = null
    private set

  /** Since [begin]: whether a derived value was read, and which animated values, by way of one or not. */
  private var derived = false
  private val seen = LinkedHashSet<ReadHandle<*>>()

  /** A drawing's run begins. */
  fun begin() {
    derived = false
    seen.clear()
  }

  /** A drawing's run has read [state]: the read observer of its snapshot. */
  fun observed(state: Any) {
    if (isDerived(state)) {
      derived = true
      return
    }
    when (val read = movingRead(state)) {
      is ReadHandle<*> -> if (values?.containsKey(read) != true) seen += read

      // Perhaps read by the derived value, perhaps beside it: no observer can tell.
      is RemoteRead -> if (derived && !remoteLive && behind == null) behind = read
    }
  }

  /** After a drawing's run, outside its snapshot: the values that only a derived one has read are [discovered] too. */
  fun end() {
    for (handle in seen) {
      if (handle in discovered) continue
      val state = handle.state ?: continue
      discovered[handle] = state.now
      readers[handle] = { state.now }
    }
  }

  /** How to read each of [discovered] again, for a drawing that reads one only on the way. */
  val readers = HashMap<Any, () -> Any?>()

  /** A hooked read of another input during a probe (set even when the abort's throw is caught). */
  var second: Any? = null
  var readChosen = false

  /** The animated inputs and the reference each form carries (a changed spec or label re-probes: design §37.1). */
  val inputRefs = ArrayList<Pair<ReadHandle<*>, AnimatedRef>>()

  /** A refusal left for the next widget stub to settle: such a result is not remembered. */
  var unsettled = false

  /** The place this lambda is sent from, when it may send its value at rest and be probed in a later frame ([PerFrameTurn]). */
  var turn: PerFrameTurn? = null

  /** The run gave the form at rest only: the lambda waits for its [turn]. */
  var deferred = false

  /** The hook: what a read of [handle]'s value returns while this run is active ([rest] reads the real value). */
  fun <T> read(handle: ReadHandle<T>, rest: () -> T): T {
    if (discovering) {
      // A trial run's snapshot has the run's value: read as a state, so that whatever derives from it knows.
      val v = rest()
      if (values?.containsKey(handle) == true) return v
      if (handle !in discovered) {
        discovered[handle] = v
        readers[handle] = rest
      }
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
    val key = RemoteRead(obj, member, field)
    if (discovering) {
      values?.let { if (key in it) return JsonPrimitive(it[key] as Float) }
      val v = discovered.getOrPut(key) {
        val read = {
          val known = (rest() as? JsonPrimitive)?.takeIf { !it.isString }?.floatOrNull?.takeIf { it.isFinite() } ?: 0f
          fr(known.coerceIn(field.domainStart, field.domainEnd))
        }
        readers[key] = read
        read()
      } as Float
      return JsonPrimitive(v)
    }
    if (key == chosen) {
      readChosen = true
      return JsonPrimitive(x)
    }
    if (key == chosen2) {
      readChosen2 = true
      return JsonPrimitive(y)
    }
    if (key == chosen3) {
      readChosen3 = true
      return JsonPrimitive(z)
    }
    second = key
    throw ProbeAbort
  }
}

/** What a stub's message calls the lambda's parameter: `LinearProgressIndicator(progress = { … })`. */
internal class Site(val text: String)

/** The two inputs of a lambda that reads two host values (design §37.4), as a message names them. */
internal class TwoReads(val a: Any, val b: Any)

/** The three inputs of a lambda that reads three host values (design §37.4 (D)), as a message names them. */
internal class ManyReads(val all: List<Any>)

private fun describe(h: Any): String = when (h) {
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
private fun rangeOf(h: Any, target: Float): ProbeRange = when (h) {
  is RemoteRead -> remoteRange(h.field, target)
  else -> usualRange(h as ReadHandle<*>, target)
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
  public var totalCalls: Long = 0
    internal set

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
  var calls = 0
  var input: Any? = null
  var atRest: FloatArray? = null
  // The lambda's results are kept across the components of this probe when it reads two or three host values and there are several
  // components (design §37.5; for one input a lookup costs as much as the call it saves).
  var results: ProbeResults? = null
  try {
    PerFrameProbes.current = run
    return Snapshot.observe(writeObserver = { wrote = true }) {
      // Discovery (step 1): one run at rest. A throw here is the lambda's own, as Compose would see it at rest.
      calls++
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
      if (run.turn?.defers(run.discovered) == true) {
        run.deferred = true
        return@observe formAtRest(reads, run, fallback, ctor)
      }
      if (reads.size == 2) {
        // Two host values (design §37.4): a sum or a product of one form of each.
        val (h1, h2) = reads
        val t1 = targetOf(run.discovered.getValue(h1))
        val t2 = targetOf(run.discovered.getValue(h2))
        if (!t1.isFinite()) throw NotBindable("${describe(h1)} is not finite ($t1)", NotBindable.Kind.NOT_FINITE)
        if (!t2.isFinite()) throw NotBindable("${describe(h2)} is not finite ($t2)", NotBindable.Kind.NOT_FINITE)
        run.discovering = false
        if (size > 1) results = ProbeResults()
        run.chosen = h1
        run.chosen2 = h2
        @Suppress("UNCHECKED_CAST")
        fun res2(x: Float, y: Float, fresh: Boolean): R {
          if (!fresh) results?.next(x, y, 0f)?.let { return it as R }
          calls++
          run.x = x
          run.y = y
          run.readChosen = false
          run.readChosen2 = false
          run.second = null
          val result = try {
            ProbePhases.lambda { lambda() }
          } catch (e: ProbeAbort) {
            null
          } catch (e: NotBindable) {
            throw e
          } catch (e: Exception) {
            if (run.second == null) throw NotBindable("it throws at inputs ($x, $y) (${e.message ?: e::class.simpleName})", NotBindable.Kind.THROWS)
            null
          }
          run.second?.let {
            throw NotBindable(
              "it reads three host values (${describe(h1)}, ${describe(h2)} and ${describe(it)}), the third only at some inputs",
              NotBindable.Kind.TWO_INPUTS,
            )
          }
          if (!run.readChosen || !run.readChosen2) {
            throw NotBindable(
              "it reads ${describe(h1)} and ${describe(h2)} at rest but not both at inputs ($x, $y), so it follows another value there",
              NotBindable.Kind.TWO_INPUTS,
            )
          }
          if (wrote) throw NotBindable("", NotBindable.Kind.WRITES)
          if (!fresh) results?.store(result as Any)
          return result as R
        }

        fun at2(x: Float, y: Float, k: Int): Float = components(res2(x, y, false), k)
        val r1 = rangeOf(h1, t1)
        val r2 = rangeOf(h2, t2)
        input = TwoReads(h1, h2) // the message names both
        val out = FormMemo.recognise(
          site.text,
          rounded,
          size,
          listOf(r1, r2),
          value = { p, fresh -> res2(fr(p[0]), fr(p[1]), fresh).let { r -> FloatArray(size) { components(r, it) } } },
          host = { c, p -> c.eval2(p[0], p[1]) },
        ) {
          List(size) { k ->
            results?.startPass()
            recogniseTwo({ x, y -> at2(fr(x), fr(y), k) }, r1, r2, t1, t2, rounded).component
          }
        }
        return@observe ProbePhases.phase("json") {
          perFrameFormJson(
            first = animatedInput(h1, t1, run),
            firstRemote = remoteInput(h1),
            second = animatedInput(h2, t2, run),
            secondRemote = remoteInput(h2),
            components = out,
            ctor = ctor,
            fallback = fallback,
          )
        }
      }
      if (reads.size == 3) {
        // Three host values (design §37.4 (D)): each component follows one, two, or all three (a sum or a product).
        val ts = reads.map { targetOf(run.discovered.getValue(it)) }
        for (n in 0..2) if (!ts[n].isFinite()) throw NotBindable("${describe(reads[n])} is not finite (${ts[n]})", NotBindable.Kind.NOT_FINITE)
        run.discovering = false
        if (size > 1) results = ProbeResults()
        run.chosen = reads[0]
        run.chosen2 = reads[1]
        run.chosen3 = reads[2]
        @Suppress("UNCHECKED_CAST")
        fun res3(x: Float, y: Float, z: Float, fresh: Boolean): R {
          if (!fresh) results?.next(x, y, z)?.let { return it as R }
          calls++
          run.x = x
          run.y = y
          run.z = z
          run.readChosen = false
          run.readChosen2 = false
          run.readChosen3 = false
          run.second = null
          val result = try {
            ProbePhases.lambda { lambda() }
          } catch (e: ProbeAbort) {
            null
          } catch (e: NotBindable) {
            throw e
          } catch (e: Exception) {
            if (run.second == null) throw NotBindable("it throws at inputs ($x, $y, $z) (${e.message ?: e::class.simpleName})", NotBindable.Kind.THROWS)
            null
          }
          run.second?.let {
            throw NotBindable(
              "it reads four host values (${reads.joinToString(", ") { h -> describe(h) }} and ${describe(it)}), the fourth only at some inputs",
              NotBindable.Kind.TWO_INPUTS,
            )
          }
          if (!run.readChosen || !run.readChosen2 || !run.readChosen3) {
            throw NotBindable(
              "it reads ${reads.joinToString(", ") { describe(it) }} at rest but not all of them at inputs ($x, $y, $z), so it follows another value there",
              NotBindable.Kind.TWO_INPUTS,
            )
          }
          if (wrote) throw NotBindable("", NotBindable.Kind.WRITES)
          if (!fresh) results?.store(result as Any)
          return result as R
        }

        fun at3(x: Float, y: Float, z: Float, k: Int): Float = components(res3(x, y, z, false), k)
        val ranges = reads.indices.map { rangeOf(reads[it], ts[it]) }
        input = ManyReads(reads)
        val out = FormMemo.recognise(
          site.text,
          rounded,
          size,
          ranges,
          value = { p, fresh -> res3(fr(p[0]), fr(p[1]), fr(p[2]), fresh).let { r -> FloatArray(size) { components(r, it) } } },
          host = { c, p -> c.eval3(p[0], p[1], p[2]) },
        ) {
          List(size) { k ->
            results?.startPass()
            recogniseThree({ x, y, z -> at3(fr(x), fr(y), fr(z), k) }, ranges, ts).component
          }
        }
        return@observe ProbePhases.phase("json") {
          perFrameFormJson(
            inputs = reads.indices.map { animatedInput(reads[it], ts[it], run) },
            remotes = reads.map { remoteInput(it) },
            components = out,
            ctor = ctor,
            fallback = fallback,
          )
        }
      }
      val h = reads.singleOrNull()
      if (h == null) {
        // A constant (rows 4 and 5): still a re-probe when the guest state it read changes. One repeat for a plain var.
        calls++
        val again = lambda()
        for (k in 0 until size) {
          if (fr(components(again, k)).toRawBits() != fr(fallback[k]).toRawBits()) {
            throw NotBindable("it gave ${fallback[k]} and then ${components(again, k)} with nothing changed", NotBindable.Kind.UNOBSERVABLE)
          }
        }
        return@observe perFrameFormJson(null, List(size) { PerFrameComponent.Constant(fr(fallback[it])) }, ctor, fallback)
      }
      input = h
      val target = targetOf(run.discovered[h])
      if (!target.isFinite()) throw NotBindable("${describe(h)} is not finite ($target)", NotBindable.Kind.NOT_FINITE)
      run.discovering = false
      run.chosen = h
      fun res1(x: Float): R {
        calls++
        run.x = x
        run.readChosen = false
        run.second = null
        val result = try {
          ProbePhases.lambda { lambda() }
        } catch (e: ProbeAbort) {
          null
        } catch (e: NotBindable) {
          throw e
        } catch (e: Exception) {
          if (run.second == null) throw NotBindable("it throws at input $x (${e.message ?: e::class.simpleName})", NotBindable.Kind.THROWS)
          null
        }
        run.second?.let {
          throw NotBindable(
            "it reads two host values (${describe(h)} and ${describe(it)}), the second only at some inputs (at ${describe(h)} = $x)",
            NotBindable.Kind.TWO_INPUTS,
          )
        }
        if (!run.readChosen) {
          throw NotBindable("it reads ${describe(h)} at rest but not at input $x, so it follows another value there", NotBindable.Kind.TWO_INPUTS)
        }
        if (wrote) throw NotBindable("", NotBindable.Kind.WRITES)
        @Suppress("UNCHECKED_CAST")
        return result as R
      }

      fun at(x: Float, k: Int): Float = components(res1(x), k)
      val range = rangeOf(h, target)
      val out = FormMemo.recognise(
        site.text,
        rounded,
        size,
        listOf(range),
        value = { p, _ -> res1(fr(p[0])).let { r -> FloatArray(size) { components(r, it) } } },
        host = { c, p -> c.eval(p[0]) },
      ) {
        List(size) { k ->
          val f: (Float) -> Float = { x -> at(fr(x), k) }
          (if (rounded) recogniseRounded(f, range) else recogniseFloat(f, range, closer = true)).component
        }
      }
      ProbePhases.phase("json") {
        when (h) {
          is RemoteRead -> perFrameFormJson(PerFrameRemoteInput(h.obj.id, h.obj.type, h.member), out, ctor, fallback)
          else -> perFrameFormJson(animatedInput(h, target, run), out, ctor, fallback)
        }
      }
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
    PerFrameProbeStats.lastCalls = calls
    PerFrameProbeStats.totalCalls += calls
    PerFrameProbeStats.runs++
  }
}

/** The form of a lambda that waits for its probe ([PerFrameTurn]): its animated inputs, and its value at rest as constants. */
private fun formAtRest(reads: List<Any>, run: ProbeRun, fallback: FloatArray, ctor: String?): PerFrameForm {
  val inputs = reads.map { animatedInput(it, targetOf(run.discovered.getValue(it)), run) }
  val out = fallback.map { PerFrameComponent.Constant(fr(it)) }
  return when (inputs.size) {
    1 -> perFrameFormJson(inputs[0], out, ctor, fallback)
    2 -> perFrameFormJson(inputs[0], null, inputs[1], null, out, ctor, fallback)
    else -> perFrameFormJson(inputs, inputs.map { null }, out, ctor, fallback)
  }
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
public fun perFrameFloat(site: String, lambda: () -> Float, debug: Boolean?, turn: PerFrameTurn?): PerFrameForm =
  PerFrameCache.form(lambda, site, debug, turn) { run -> probe(Site(site), lambda, 1, { v, _ -> v }, rounded = false, ctor = null, debug = debug, run = run) }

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
public fun perFrameIntOffset(site: String, lambda: Density.() -> IntOffset, debug: Boolean?, turn: PerFrameTurn?): PerFrameForm =
  PerFrameCache.form(lambda, site, debug, turn) { run ->
    probe(Site(site), { ProbeDensity(hostDensity, hostFontScale).lambda() }, 2, { v, k -> (if (k == 0) v.x else v.y).toFloat() }, rounded = true, ctor = PerFrameForm.CTOR_INT_OFFSET, debug = debug, run = run)
  }

/** A probe's result as [PerFrameCache] keeps it: equal for equal forms, so an unchanged re-probe does not recompose. */
internal class Probed(
  val form: PerFrameForm?,
  val inputRefs: List<Pair<ReadHandle<*>, AnimatedRef>>,
  val unsettled: Boolean,
  val extra: Any? = null,
  /** The form at rest: the lambda waits for its probe ([PerFrameTurn]). */
  val deferred: Boolean = false,
) {
  override fun equals(other: Any?): Boolean =
    other is Probed && other.form == form && other.extra == extra && other.deferred == deferred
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

  private class Entry(
    val site: String,
    val debug: Boolean?,
    val variant: Any?,
    val sampled: Boolean,
    val state: State<Probed>,
    val probe: (ProbeRun) -> ProbeOutcome,
  ) {
    var hits = 0

    /** The build for the sampled check: [debug], or what the stub the modifier is passed to settled ([settlePerFrameRefusals]). */
    var sampleDebug: Boolean? = debug

    /** Whether this entry waits in [PerFrameProbes.awaitingBuild] for [sampleDebug]. */
    var queued = false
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
    if (e.sampleDebug == null && e.debug == null && !e.queued) awaitBuild(e)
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
  private class Waiting(val lambda: Any, val variant: Any?, val state: State<Probed>)

  // Insertion order is recency: a hit is removed and put back at the end; the first key is the least recently used.
  private val entries = LinkedHashMap<Any, Entry>()

  /** Entries kept now (tests). */
  val size: Int get() = entries.size

  fun clear() {
    entries.clear()
    FormMemo.clear()
    PerFrameProbes.awaitingBuild.clear()
  }

  /**
   * Queues [entry] for the build its modifier's stub settles ([settlePerFrameRefusals]). Past [SIZE] the oldest waiter is dropped
   * with `null` (it is told it is no longer queued); its entry queues itself again at its next reuse ([sample]), so none is left
   * unsampled for good.
   */
  private fun awaitBuild(entry: Entry) {
    entry.queued = true
    PerFrameProbes.awaitingBuild += { build ->
      entry.queued = false
      if (build != null) entry.sampleDebug = build
    }
    if (PerFrameProbes.awaitingBuild.size > SIZE) PerFrameProbes.awaitingBuild.removeAt(0)(null)
  }

  fun form(lambda: Any, site: String, debug: Boolean?, turn: PerFrameTurn? = null, probe: (ProbeRun) -> PerFrameForm): PerFrameForm =
    remembered(lambda, site, debug, null, sampled = true, turn) { run -> ProbeOutcome(probe(run)) }.form!!

  /**
   * The remembered probe of [lambda] (a value lambda, or a `graphicsLayer {}` block: design §37.4). [variant] is what else the
   * probe depends on without reading snapshot state (a layer block's size): an entry made for another variant is dropped and
   * probed again as a first probe. [sampled] says [sample] covers the entry (a layer block's check is [PerFrameLayerSampler]'s).
   * [turn], in a release build: the place that sends the lambda. While it waits the result is the form at rest ([Probed.deferred]),
   * kept by the turn and not here, where another place would find it.
   */
  fun remembered(
    lambda: Any,
    site: String,
    debug: Boolean?,
    variant: Any?,
    sampled: Boolean,
    turn: PerFrameTurn? = null,
    probe: (ProbeRun) -> ProbeOutcome,
  ): Probed {
    // The build an earlier entry of this lambda was settled with: a re-probe of it (its input changed) keeps it.
    var carried: Boolean? = null
    entries.remove(lambda)?.takeIf { it.site == site && it.debug == debug && it.variant == variant && it.sampled == sampled }?.let { e ->
      carried = e.sampleDebug
      val p = e.state.value
      // Re-probed just now into a refusal for the next stub: returned, no longer kept.
      if (p.unsettled) return p
      val current = p.inputRefs.all { (h, ref) -> h.ref == ref }
      if (current) {
        entries[lambda] = e
        turn?.settle()
        turn?.pending = null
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
    val site0 = lambda::class to site
    val waiting = (turn?.pending as Waiting?)?.takeIf { it.lambda === lambda && it.variant == variant }
    var computed = false
    val state = waiting?.state ?: derivedStateOf(structuralEqualityPolicy()) {
      if (computed) PerFrameBudget.count(site0, site)
      val run = ProbeRun()
      run.turn = turn
      val out = probe(run)
      // The form at rest is one run of the lambda, not a probe: the probe that follows it is the first.
      if (!run.deferred) {
        computed = true
        turn?.settle()
      }
      Probed(out.form, run.inputRefs.toList(), run.unsettled, out.extra, run.deferred)
    }
    val p = state.value
    if (p.deferred) {
      // The reference may have a new spec with the same target, which no state says: probed now, as a kept entry is.
      if (waiting != null && !p.inputRefs.all { (h, ref) -> h.ref == ref }) {
        turn!!.settle()
        turn.pending = null
        return remembered(lambda, site, debug, variant, sampled, turn, probe)
      }
      if (waiting == null) turn!!.pending = Waiting(lambda, variant, state)
      return p
    }
    turn?.pending = null
    if (!p.unsettled) {
      val entry = Entry(site, debug, variant, sampled, state, probe)
      carried?.let { entry.sampleDebug = it }
      entries[lambda] = entry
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
