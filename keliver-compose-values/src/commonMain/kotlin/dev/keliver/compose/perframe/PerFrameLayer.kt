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
public fun perFrameLayer(site: String, debug: Boolean?, run: (FloatArray) -> Unit): PerFrameForm? {
  val names = PerFrameLayerForm.SETTERS.keys.toList()
  val rest = PerFrameLayerForm.SETTERS.values.toFloatArray()
  val probeRun = ProbeRun()
  // One block run gives every setter at once; the probe asks per component, so the runs are kept by input.
  val memo = HashMap<Int, FloatArray>()
  val lambda: () -> FloatArray = {
    val key = probeRun.x.toRawBits()
    val hit = if (probeRun.discovering) null else memo[key]
    if (hit != null) {
      // A value already computed for this input (by another component's probe): the read was made then.
      probeRun.readChosen = true
      hit
    } else {
      val values = rest.copyOf()
      run(values)
      if (!probeRun.discovering) memo[key] = values
      values
    }
  }
  val form = probe(Site(site), lambda, names.size, { v, k -> v[k] }, rounded = false, ctor = PerFrameLayerForm.ctor(names), debug = debug, run = probeRun)
  return PerFrameLayerForm.narrow(form, names)
}
