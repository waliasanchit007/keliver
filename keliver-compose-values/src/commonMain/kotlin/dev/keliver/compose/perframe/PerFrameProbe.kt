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

package dev.keliver.compose.perframe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.COLOR_READ
import dev.keliver.compose.animation.core.DP_READ
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.ui.unit.Density
import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameComponent
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameInput
import dev.keliver.compose.wire.perFrameFormJson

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
 *   in, so a change to it recomposes the caller, which probes again in full and sends the new form (rule (2); there is no
 *   weaker path for a re-probe, step 8). A snapshot write inside the lambda is an error. No nested snapshot is taken: one
 *   would advance the composing snapshot's id and end the read log's pass for the stubs after this one.
 * - **Errors**, with the note's messages (§7): in a debug build (its host declares `keliver.animationAudit@1`) they throw
 *   [PerFrameLambdaException] at the composition; in a release build the stub sends the value at rest as a constant form
 *   and reports once through [AnimationMismatches] (the maintainer's ruling, 2026-12-09). The build is the host's, for
 *   every refusal, whatever the lambda reads (a remote field only, a plain `var`, a write: the verify review of #422): a
 *   widget stub passes it ([perFrameDebugHost]); a modifier's refusal waits for the next widget stub
 *   ([settlePerFrameRefusals]). The debug build's sampled check
 *   is not in this slice (§37, what remains). A read of a remote object's field is refused (its own message).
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
   * Refusals whose build is not known where the probe ran (a `Modifier.offset { … }` is made outside a composable call, so
   * it cannot read the host's features): the next widget stub settles them with its composition's features
   * ([settlePerFrameRefusals], from `rememberModifierEvents`). That stub is the one the modifier is passed to, in the same
   * composition, so the host is the same.
   */
  val pending = ArrayList<String>()
}

private const val RELEASE_NOTE = " Drawn at its value at rest in this build; a debug build (its host declares keliver.animationAudit@1) throws."

/** Whether a probe's refusal waits for a widget stub to settle it (see [settlePerFrameRefusals]). */
@KeliverGeneratedApi
public fun perFrameRefusalsPending(): Boolean = PerFrameProbes.pending.isNotEmpty()

/**
 * Settles the waiting refusals with the composition's build: a debug host ([debug], it declares
 * `keliver.animationAudit@1`) throws the first as [PerFrameLambdaException]; a release host reports each once (their
 * modifiers already carry the value at rest).
 */
@KeliverGeneratedApi
public fun settlePerFrameRefusals(debug: Boolean) {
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

/** One call's probing state, read by the hook in the animated reference's `State` getter. */
internal class ProbeRun {
  var discovering = true
  var chosen: ReadHandle<*>? = null
  var x = 0f

  /** The hooked reads at discovery, in order, with the value each returned. */
  val discovered = LinkedHashMap<ReadHandle<*>, Any?>()

  /** A hooked read of another input during a probe (set even when the abort's throw is caught). */
  var second: ReadHandle<*>? = null
  var readChosen = false

  /** The class of a remote object whose field the lambda read (RemoteObject.read sets it), or null. */
  var remoteRead: String? = null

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
    second = handle
    throw ProbeAbort
  }
}

/** What a stub's message calls the lambda's parameter: `LinearProgressIndicator(progress = { … })`. */
private class Site(val text: String)

private fun describe(h: ReadHandle<*>): String = h.ref.label?.let { "the animated value '$it' (${h.kind})" } ?: "an animated value of ${h.kind}"

private const val FORMS =
  "The host evaluates the value itself (`{ anim }`), a straight line of it (`1f - p`, `lerp(a, b, p)`), clamped (`coerceIn`), " +
    "with `abs`, up to 4 corners, and `roundToInt()` of a straight line."

private fun message(site: Site, input: ReadHandle<*>?, e: NotBindable): String {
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
      "$head ${e.detail}. A per-frame lambda may follow one host value; give the derived value its own `animate*AsState`, or " +
        "combine the targets in guest state and animate the result."
    NotBindable.Kind.UNOBSERVABLE ->
      "$head ${e.detail}: it reads something the guest cannot observe (a plain `var`, a clock, a random number). Keep it in " +
        "`mutableStateOf`, or pass the value itself."
    NotBindable.Kind.WRITES -> "$head it writes guest state; a per-frame lambda only reads."
    NotBindable.Kind.THROWS -> "$head ${e.detail}. The host evaluates it at any value the animation passes through, so it must not throw."
    NotBindable.Kind.NOT_FINITE -> "$head ${e.detail}. A per-frame value must be finite."
    NotBindable.Kind.COLOUR ->
      "$head it reads ${e.detail}; a per-frame lambda follows a Float or Dp animation. A colour that follows an animation is " +
        "`animateColorAsState`'s: pass it to a colour parameter."
    NotBindable.Kind.REMOTE ->
      "$head it reads a field of `${e.detail}`, which the host reports at most once a frame: a per-frame lambda that follows " +
        "it would lag the gesture and probe again at every report. Remote-object fields as per-frame inputs are not in this " +
        "version; use the host's own widget for a visual that tracks the gesture (the default indicator or background)."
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
}

/**
 * Probes [lambda] and returns its form. [components] reads output component `k` of a result as a `Float`; [rounded] says
 * the components are `Int`s (a rounded form, step 6).
 */
private fun <R> probe(site: Site, lambda: () -> R, size: Int, components: (R, Int) -> Float, rounded: Boolean, ctor: String?, debug: Boolean?): PerFrameForm {
  val run = ProbeRun()
  var wrote = false
  val previous = PerFrameProbes.current
  var calls = 0
  var input: ReadHandle<*>? = null
  var atRest: FloatArray? = null
  try {
    PerFrameProbes.current = run
    return Snapshot.observe(writeObserver = { wrote = true }) {
      // Discovery (step 1): one run at rest. A throw here is the lambda's own, as Compose would see it at rest.
      calls++
      val rest = lambda()
      val fallback = FloatArray(size) { components(rest, it) }
      atRest = fallback
      if (wrote) throw NotBindable("", NotBindable.Kind.WRITES)
      run.remoteRead?.let { throw NotBindable(it, NotBindable.Kind.REMOTE) }
      val reads = run.discovered.keys.toList()
      reads.firstOrNull { it.type == COLOR_READ }?.let { throw NotBindable(describe(it), NotBindable.Kind.COLOUR) }
      if (reads.size > 1) {
        throw NotBindable("it reads two host values (${reads.joinToString(" and ") { describe(it) }})", NotBindable.Kind.TWO_INPUTS)
      }
      fallback.forEachIndexed { k, v -> if (!v.isFinite()) throw NotBindable("its component $k is not finite at rest ($v)", NotBindable.Kind.NOT_FINITE) }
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
      val target = when (val v = run.discovered[h]) {
        is Float -> v
        is dev.keliver.compose.ui.unit.Dp -> v.value
        else -> error("Keliver: an animated value of an unexpected type: $v")
      }
      if (!target.isFinite()) throw NotBindable("the animated value is not finite ($target)", NotBindable.Kind.NOT_FINITE)
      run.discovering = false
      run.chosen = h
      fun at(x: Float, k: Int): Float {
        calls++
        run.x = x
        run.readChosen = false
        run.second = null
        val result = try {
          lambda()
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
        run.remoteRead?.let { throw NotBindable(it, NotBindable.Kind.REMOTE) }
        @Suppress("UNCHECKED_CAST")
        return components(result as R, k)
      }
      val range = usualRange(h, target)
      val out = List(size) { k ->
        val f: (Float) -> Float = { x -> at(fr(x), k) }
        (if (rounded) recogniseRounded(f, range) else recogniseFloat(f, range)).component
      }
      perFrameFormJson(PerFrameInput(h.ref, if (h.type == DP_READ) PerFrameForm.INPUT_DP else PerFrameForm.INPUT_FLOAT, fr(target)), out, ctor, fallback)
    }
  } catch (e: NotBindable) {
    val text = message(site, input, e)
    // The build comes from the host's features, not from what the lambda read (review of #422): the stub's [debug], else an
    // audited input (its host declared the feature), else not known here: the next widget stub settles it.
    val audited = input?.audit == true || run.discovered.keys.any { it.audit }
    when (PerFrameProbes.strictOverride ?: debug ?: if (audited) true else null) {
      true -> throw PerFrameLambdaException(text)
      // A release build (the maintainer's ruling 2026-12-09): the value at rest, constant, and one report. An over-the-air
      // screen must not crash on a form only production reaches (a guest-state branch, an input outside the usual range).
      false -> AnimationMismatches.report(text + RELEASE_NOTE)
      null -> PerFrameProbes.pending += text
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

/**
 * MS4-51b: the form of a `() -> Float` per-frame lambda (`LinearProgressIndicator(progress = { … })`). [site] names the
 * parameter in messages; [debug] is whether the host is a debug build ([perFrameDebugHost], which a widget stub passes),
 * or null where that is not known (a refusal then waits for the next widget stub, [settlePerFrameRefusals]).
 */
@KeliverGeneratedApi
public fun perFrameFloat(site: String, lambda: () -> Float, debug: Boolean?): PerFrameForm =
  probe(Site(site), lambda, 1, { v, _ -> v }, rounded = false, ctor = null, debug = debug)

/** [perFrameFloat] where the build is not known (null `debug`). */
@KeliverGeneratedApi
public fun perFrameFloat(site: String, lambda: () -> Float): PerFrameForm = perFrameFloat(site, lambda, null)

/** The receiver a guest's `Modifier.offset { … }` lambda runs with ([Density]'s members are not in this slice). */
private object ProbeDensity : Density

/**
 * MS4-51b: the form of a `Density.() -> IntOffset` per-frame lambda (`Modifier.offset { … }`): each component one rounded
 * line or a constant of the one input. A modifier is made outside a composable call, so [debug] is null there: a refusal
 * waits for the widget stub the modifier is passed to ([settlePerFrameRefusals]).
 */
@KeliverGeneratedApi
public fun perFrameIntOffset(site: String, lambda: Density.() -> IntOffset, debug: Boolean?): PerFrameForm =
  probe(Site(site), { ProbeDensity.lambda() }, 2, { v, k -> (if (k == 0) v.x else v.y).toFloat() }, rounded = true, ctor = PerFrameForm.CTOR_INT_OFFSET, debug = debug)

/** [perFrameIntOffset] where the build is not known (null `debug`): what a generated modifier calls. */
@KeliverGeneratedApi
public fun perFrameIntOffset(site: String, lambda: Density.() -> IntOffset): PerFrameForm = perFrameIntOffset(site, lambda, null)
