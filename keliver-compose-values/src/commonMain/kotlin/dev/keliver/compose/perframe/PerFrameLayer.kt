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

import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameLayerForm

/*
 * MS4-51b slice 2b (docs/COMPOSE_GENERATOR_DESIGN.md §37.2): `Modifier.graphicsLayer { alpha = anim.value }`, by
 * perturbation. G3 runs the block in the guest against a recording scope; this runs the same block under the probe, at the
 * input's probe values, with a scope that also keeps the NUMBER each layer-phase setter got (alpha, translation, scale,
 * rotation). Each setter is one output component of one form; the components that follow the input cross as a `Layer:` form
 * (PerFrameLayerForm), and the host sets them on its real layer each frame, in the layer phase. A setter the block sets to a
 * constant, and every other setter (shape, clip, shadow, …), stays in the recorded commands.
 */

/** The index of each layer setter in the value array [perFrameLayer] gives the block (the order of `PerFrameLayerForm.SETTERS`). */
@KeliverGeneratedApi
public object LayerSlots {
  public const val ALPHA: Int = 0
  public const val TRANSLATION_X: Int = 1
  public const val TRANSLATION_Y: Int = 2
  public const val SCALE_X: Int = 3
  public const val SCALE_Y: Int = 4
  public const val ROTATION_X: Int = 5
  public const val ROTATION_Y: Int = 6
  public const val ROTATION_Z: Int = 7
}

/**
 * Probes a `graphicsLayer` block. [run] executes the block against a scope that writes each setter's value into the array it
 * is given (pre-filled with the layer's values at rest: alpha 1, scales 1, the rest 0). It is called at least twice (at rest,
 * then at the probe values), so it must make a new recording scope each time; the first call is the recording at rest, which
 * the caller keeps. Returns the layer form, or null when no setter follows a host value (nothing is sent beyond the recording).
 * [debug] is whether the host is a debug build ([perFrameDebugHost]): a refusal throws there, and in a release build is
 * reported once and leaves the recording at rest.
 */
@KeliverGeneratedApi
public fun perFrameLayer(site: String, debug: Boolean?, run: (FloatArray) -> Unit): PerFrameForm? = perFrameLayer(site, debug, ProbeRun(), run)

/** A layer block's recording and its form, as [perFrameLayerRemembered] keeps them. */
@KeliverGeneratedApi
public class RememberedLayer<T>(public val form: PerFrameForm?, public val value: T) {
  /** Whether a run of the block read its layer's size, at rest or at any probe value: the layer holds for that size only. */
  public var readsSize: Boolean = true
    internal set
}

/** A `graphicsLayer` block's scope says that the block read the layer's size. */
@KeliverGeneratedApi
public fun perFrameSizeRead() {
  PerFrameProbes.current?.sizeRead = true
}

/**
 * MS4-51b remainder (design §37.4): [perFrameLayer] in [PerFrameCache], keyed by the block instance (Compose's strong skipping
 * keeps an instance while its captures are the same) and the size it is recorded at, and counted by [PerFrameBudget] under
 * [site] as a lambda's probe is. [record] is what the caller does in one probing run: it calls the function it is given (the
 * layer probe, which runs the block at rest and at the probe values) and builds its value from the first run (a
 * `graphicsLayer` block's recording at rest); both are kept together. The probe is recomputed only when a snapshot state the
 * block read changed (guest state, an animated target), when the block's animated reference changed its spec or label, or
 * when the block is a new instance or is recorded at another size (a first probe: not counted). A re-probe more than
 * [PerFrameBudget.PER_SECOND] times a second reports once, as a lambda's does.
 */
@KeliverGeneratedApi
public fun <T : Any> perFrameLayerRemembered(
  block: Any,
  site: String,
  debug: Boolean?,
  widthPx: Float,
  heightPx: Float,
  record: (probe: ((FloatArray) -> Unit) -> PerFrameForm?) -> T,
): RememberedLayer<T> = perFrameLayerRemembered(block, site, debug, widthPx, heightPx, null) { probe ->
  record { run ->
    probe { values ->
      // A caller of 0.5.0 does not say whether the block read the size.
      perFrameSizeRead()
      run(values)
    }
  }
}

/**
 * [perFrameLayerRemembered] from a place that may send the layer at rest first ([rememberPerFrameTurn]). The caller's scope says with
 * [perFrameSizeRead] when the block reads the size: a block that never does is not probed again at another one (design §37.8).
 */
@KeliverGeneratedApi
public fun <T : Any> perFrameLayerRemembered(
  block: Any,
  site: String,
  debug: Boolean?,
  widthPx: Float,
  heightPx: Float,
  turn: PerFrameTurn?,
  record: (probe: ((FloatArray) -> Unit) -> PerFrameForm?) -> T,
): RememberedLayer<T> {
  val p = PerFrameCache.remembered(block, site, debug, variant = widthPx.toRawBits() to heightPx.toRawBits(), sampled = false, turn) { run ->
    var form: PerFrameForm? = null
    val value = record { r -> perFrameLayer(site, debug, run, r).also { form = it } }
    ProbeOutcome(form, value)
  }
  @Suppress("UNCHECKED_CAST")
  return RememberedLayer(p.form, p.extra as T).also { it.readsSize = p.readsVariant }
}

internal fun perFrameLayer(site: String, debug: Boolean?, probeRun: ProbeRun, run: (FloatArray) -> Unit): PerFrameForm? {
  val names = PerFrameLayerForm.SETTERS.keys.toList()
  val rest = PerFrameLayerForm.SETTERS.values.toFloatArray()
  // One block run gives every setter at once; the probe asks per component, so the runs are kept by input.
  val memo = PointMemo<FloatArray>()
  probeRun.forget = memo::clear
  // The array of the runs that are asked for once: their values are read before the next run (design §37.7).
  val once = FloatArray(rest.size)
  val lambda: () -> FloatArray = {
    // The input triple (the second and third are 0 for a block of fewer host values).
    val kept = !probeRun.discovering && !probeRun.askedOnce && !probeRun.keptInOrder
    val hit = if (kept) memo[probeRun.x, probeRun.y, probeRun.z] else null
    if (hit != null) {
      // A value already computed for these inputs (by another component's probe): the reads were made then.
      probeRun.readChosen = true
      probeRun.readChosen2 = true
      probeRun.readChosen3 = true
      hit
    } else {
      val values = if (probeRun.askedOnce) once else FloatArray(rest.size)
      for (k in rest.indices) values[k] = rest[k]
      ProbePhases.count("#blockRuns")
      run(values)
      if (kept) memo[probeRun.x, probeRun.y, probeRun.z] = values
      values
    }
  }
  val form = probe(Site(site), lambda, names.size, { v, k -> v[k] }, rounded = false, ctor = PerFrameLayerForm.ctor(names), debug = debug, run = probeRun)
  return if (probeRun.deferred) PerFrameLayerForm.atRest(form, names) else PerFrameLayerForm.narrow(form, names)
}

/**
 * The debug-build sampled check for a `graphicsLayer {}` block (design §37.2, §37.3): as [PerFrameCache]'s check for a lambda,
 * on every [PerFrameProbes.sampleEvery]-th composition of the call site (the first included) in a debug host the block is
 * probed AGAIN, at the size its recording was made at, and its layer form is compared with the one the host holds
 * ([held]). A difference is something the guest cannot observe that changed since the first probe (a plain `var`, a clock,
 * a random number) or a branch between the probe values: reported through [AnimationMismatches], never thrown. The caller
 * makes one per call site (`remember`), reads the block's recording first (so [held] is current) and runs [check] in the
 * same composition.
 */
@KeliverGeneratedApi
public class PerFrameLayerSampler(private val site: String) {
  private var hits = 0
  private var has = false
  private var held: PerFrameForm? = null
  private var width = 0f
  private var height = 0f

  /** The layer form the recording at ([widthPx], [heightPx]) sent (null: no setter follows a host value). */
  public fun held(form: PerFrameForm?, widthPx: Float, heightPx: Float) {
    held = form
    width = widthPx
    height = heightPx
    has = true
  }

  /** On a sampled composition of a debug host ([debug] true), probes again with [again] and reports a form that differs. */
  public fun check(debug: Boolean?, again: (widthPx: Float, heightPx: Float) -> PerFrameForm?) {
    if (debug != true || !has || PerFrameProbes.sampleEvery <= 0) return
    hits++
    if ((hits - 1) % PerFrameProbes.sampleEvery != 0) return
    val fresh = try {
      // In full, not from the remembered forms (design §37.5).
      PerFrameProbes.bypassMemo = true
      Snapshot.withoutReadObservation { again(width, height) }
    } catch (x: PerFrameLambdaException) {
      AnimationMismatches.report(x.message + NOTE)
      return
    } finally {
      PerFrameProbes.bypassMemo = false
    }
    val remembered = held
    val same = if (fresh == null || remembered == null) fresh == remembered else PerFrameCache.sameForm(fresh, remembered)
    if (same) return
    val host = remembered?.fallback()?.joinToString(prefix = "[", postfix = "]") ?: "no setter follows a host value"
    val guest = fresh?.fallback()?.joinToString(prefix = "[", postfix = "]") ?: "no setter follows a host value"
    AnimationMismatches.report(
      "Keliver: `$site` gave a different layer form when probed again (its setters at rest are $guest in the guest, $host in the " +
        "form the host draws), though no guest state it read changed. It reads something the guest cannot observe that changed after " +
        "it was first probed (a plain `var`, a clock, a random number), or branches between the values it was probed at: the host keeps " +
        "drawing the old form. Keep the value in `mutableStateOf`, or pass the value itself." + NOTE,
    )
  }
}

private const val NOTE = " (Found by the debug build's sampled check, which probes a graphicsLayer block again every few compositions.)"
