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
@file:OptIn(InternalCallApi::class, KeliverGeneratedApi::class)

package dev.keliver.compose.ui.graphics

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Size
import dev.keliver.calls.compose.ui.graphics.GraphicsLayerScope
import dev.keliver.calls.compose.ui.graphics.RecordingGraphicsLayerScope
import dev.keliver.calls.runtime.CommandStack
import dev.keliver.calls.runtime.InternalCallApi
import dev.keliver.calls.runtime.leaveOutFailedCommands
import dev.keliver.compose.core.compose.ExtraGraphicsLayerImpl
import dev.keliver.compose.internal.BlockRecording
import dev.keliver.compose.internal.ModifierRecordedElement
import dev.keliver.compose.internal.rememberRecordedBlock
import dev.keliver.compose.perframe.LayerSlots
import dev.keliver.compose.perframe.PerFrameLayerSampler
import dev.keliver.compose.perframe.PlaceLambda
import dev.keliver.compose.perframe.perFrameDebugHost
import dev.keliver.compose.perframe.perFrameLayer
import dev.keliver.compose.perframe.perFrameLayerRemembered
import dev.keliver.compose.perframe.perFrameSizeRead
import dev.keliver.compose.perframe.rememberPerFrameTurn
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.draw.hostDrawsRecordings
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameForm
import dev.keliver.compose.wire.PerFrameLayerForm
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/**
 * MS4-22 (G3): Compose's `Modifier.graphicsLayer { … }`, written against the guest's recorded
 * `GraphicsLayerScope`: the setters run in the guest and the host applies them to its real layer.
 * A read of `density` or `fontScale` is an error stub (the host's, until the size report carries them).
 *
 * Unlike `drawBehind`, the first recording is made at once, at the size zero, and applies until the
 * host reports the real size: a layer that starts at `alpha = 0f` must not flash at full opacity for a
 * round trip. A block that uses `size` is recorded again at the real size.
 */
@Composable
public fun Modifier.graphicsLayer(block: GraphicsLayerScope.() -> Unit): Modifier {
  val hosted = hostDrawsRecordings("Modifier.graphicsLayer")
  val debug = perFrameDebugHost()
  // A release build's first frame does not wait for the probe (design §37.6).
  val turn = rememberPerFrameTurn(debug)
  val sampler = remember { PerFrameLayerSampler(LAYER_SITE) }

  // MS4-51b slice 2b (design §37.2): the block runs under the per-frame probe. Its first run is the recording at rest (an
  // animated value reads its target, nothing is logged for the stubs' audit); the runs at the probe values give the form of
  // each setter that follows a host value (alpha, translation, scale, rotation), which the host drives every frame.
  fun probeLayer(
    w: Float,
    h: Float,
    key: Any,
    probe: (((FloatArray) -> Unit) -> PerFrameForm?) = { run -> perFrameLayer(LAYER_SITE, debug, run) },
  ): Pair<RecordingGraphicsLayerScope, PerFrameForm?> {
    var atRest: RecordingGraphicsLayerScope? = null
    var numbers: LayerNumbersScope? = null
    val form = probe { values ->
      val first = atRest
      if (first == null || debug) {
        val scope = RecordingGraphicsLayerScope(CommandStack(Size(w, h)).leaveOutFailedCommands(debug))
        if (first == null) atRest = scope
        ProbingLayerScope(scope, values).run(blockOf(key))
        if (scope.stack.sizeRead) perFrameSizeRead()
      } else {
        // Only the run at rest is sent: a release host's other runs (a few hundred) need the numbers alone (design §37.7).
        val scope = numbers ?: LayerNumbersScope(Size(w, h)).also { numbers = it }
        scope.values = values
        scope.run(blockOf(key))
      }
    }
    return atRest!! to form
  }
  // The probe is remembered per block instance and size, and counted by the per-site budget (design §37.4): a block whose
  // captures did not change is not run again for a recomposition, one whose guest state changed every frame reports.
  // A release build keeps the recording when the caller comes with a new block that gives the same (design §37.8).
  val key = turn?.keyFor(block) ?: block
  val recorded = rememberRecordedBlock(recordAtZero = true) { w, h ->
    val remembered = perFrameLayerRemembered(key, LAYER_SITE, debug, w, h, turn) { probe ->
      val (first, form) = probeLayer(w, h, key, probe)
      if (key is PlaceLambda) key.atRest(AtRest(first.recorded, first.stack.sizeRead)) { recordedAtRest(blockOf(key), w, h) }
      val commands = if (form == null) first.recorded else JsonArray(first.recorded + PerFrameLayerForm.command(form))
      commands.toString()
    }
    sampler.held(remembered.form, w, h)
    // Read at rest or at a probe value only (`translationX = p * size.width`, with p = 0 at rest): the form follows the size as well.
    BlockRecording(remembered.value, remembered.readsSize)
  }
  if (debug) {
    // The debug build's sampled check (design §37.3): the recording is refreshed first, without subscribing this
    // composition to what the block reads (only the stub that sends it does), so the form held is the current one.
    Snapshot.withoutReadObservation { recorded.json }
    sampler.check(debug) { w, h -> probeLayer(w, h, block).second }
  }
  if (!hosted) return this
  return then(ModifierRecordedElement(recorded) { json, handle -> ExtraGraphicsLayerImpl(block = json, onSize = handle) })
}

/**
 * MS4-51c: Compose's `Modifier.graphicsLayer(scaleX = …, alpha = …, shape = …, clip = …)`, the parameter form, written with Compose's own
 * classes. It is the block form with a setter for each value that is not Compose's default (a value at its default is what the layer
 * starts with, so leaving it out changes nothing), and it is recorded again when a value changes, as Compose's applies the new value.
 * `renderEffect` and `outsets` are not in this form (their classes do not cross yet): use the block form for them.
 */
@Composable
public fun Modifier.graphicsLayer(
  scaleX: Float = 1f,
  scaleY: Float = 1f,
  alpha: Float = 1f,
  translationX: Float = 0f,
  translationY: Float = 0f,
  shadowElevation: Float = 0f,
  rotationX: Float = 0f,
  rotationY: Float = 0f,
  rotationZ: Float = 0f,
  cameraDistance: Float = 8f,
  transformOrigin: TransformOrigin = TransformOrigin.Center,
  shape: Shape = RectangleShape,
  clip: Boolean = false,
  ambientShadowColor: Color = Color.Black,
  spotShadowColor: Color = Color.Black,
  compositingStrategy: CompositingStrategy = CompositingStrategy.Auto,
  blendMode: BlendMode = BlendMode.SrcOver,
  colorFilter: ColorFilter? = null,
): Modifier {
  val block = remember(
    scaleX, scaleY, alpha, translationX, translationY, shadowElevation, rotationX, rotationY, rotationZ, cameraDistance,
    transformOrigin, shape, clip, ambientShadowColor, spotShadowColor, compositingStrategy, blendMode, colorFilter,
  ) {
    val set: GraphicsLayerScope.() -> Unit = {
      if (scaleX != 1f) this.scaleX = scaleX
      if (scaleY != 1f) this.scaleY = scaleY
      if (alpha != 1f) this.alpha = alpha
      if (translationX != 0f) this.translationX = translationX
      if (translationY != 0f) this.translationY = translationY
      if (shadowElevation != 0f) this.shadowElevation = shadowElevation
      if (rotationX != 0f) this.rotationX = rotationX
      if (rotationY != 0f) this.rotationY = rotationY
      if (rotationZ != 0f) this.rotationZ = rotationZ
      if (cameraDistance != 8f) this.cameraDistance = cameraDistance
      if (transformOrigin != TransformOrigin.Center) this.transformOrigin = transformOrigin
      if (shape != RectangleShape) this.shape = shape
      if (clip) this.clip = true
      if (ambientShadowColor != Color.Black) this.ambientShadowColor = ambientShadowColor
      if (spotShadowColor != Color.Black) this.spotShadowColor = spotShadowColor
      if (compositingStrategy != CompositingStrategy.Auto) this.compositingStrategy = compositingStrategy
      if (blendMode != BlendMode.SrcOver) this.blendMode = blendMode
      if (colorFilter != null) this.colorFilter = colorFilter
    }
    set
  }
  return graphicsLayer(block)
}

@Suppress("UNCHECKED_CAST")
private fun blockOf(key: Any) = (if (key is PlaceLambda) key.lambda else key) as GraphicsLayerScope.() -> Unit

/** What a block records at rest: the commands, and whether it read `size`. */
private data class AtRest(val commands: List<JsonElement>, val readSize: Boolean)

private fun recordedAtRest(block: GraphicsLayerScope.() -> Unit, w: Float, h: Float): AtRest {
  val scope = RecordingGraphicsLayerScope(CommandStack(Size(w, h)).leaveOutFailedCommands(false))
  scope.block()
  return AtRest(scope.recorded, scope.stack.sizeRead)
}

private const val LAYER_SITE = "Modifier.graphicsLayer { … }"

/**
 * What a release host's probe runs a `graphicsLayer` block against after the run at rest (design §37.7): the layer-phase setters
 * leave their number in [values], and every other setter does nothing, because only the recording at rest is sent. One scope serves
 * every run of a probe. A read gives what the recording gives: [size] is the same, and a setter cannot be read.
 */
@Suppress("OVERRIDE_DEPRECATION")
private class LayerNumbersScope(size: Size) : GraphicsLayerScope {
  var values: FloatArray = FloatArray(0)

  override val size: Size = size
    get() {
      perFrameSizeRead()
      return field
    }

  /** Empty: nothing is recorded here. */
  override val stack: CommandStack = CommandStack(size)

  override var alpha: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.ALPHA] = value
    }
  override var translationX: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.TRANSLATION_X] = value
    }
  override var translationY: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.TRANSLATION_Y] = value
    }
  override var scaleX: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.SCALE_X] = value
    }
  override var scaleY: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.SCALE_Y] = value
    }
  override var rotationX: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.ROTATION_X] = value
    }
  override var rotationY: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.ROTATION_Y] = value
    }
  override var rotationZ: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.ROTATION_Z] = value
    }
  override var shadowElevation: Float
    get() = error("not readable")
    set(_) {}
  override var ambientShadowColor: Color
    get() = error("not readable")
    set(_) {}
  override var spotShadowColor: Color
    get() = error("not readable")
    set(_) {}
  override var cameraDistance: Float
    get() = error("not readable")
    set(_) {}
  override var transformOrigin: dev.keliver.calls.compose.ui.graphics.TransformOrigin
    get() = error("not readable")
    set(_) {}
  override var shape: Shape
    get() = error("not readable")
    set(_) {}
  override var clip: Boolean
    get() = error("not readable")
    set(_) {}
  override var renderEffect: dev.keliver.calls.compose.ui.graphics.RenderEffect?
    get() = error("not readable")
    set(_) {}
  override var blendMode: BlendMode
    get() = error("not readable")
    set(_) {}
  override var colorFilter: ColorFilter?
    get() = error("not readable")
    set(_) {}
  override var compositingStrategy: dev.keliver.calls.compose.ui.graphics.CompositingStrategy
    get() = error("not readable")
    set(_) {}
  override var outsets: dev.keliver.calls.compose.ui.graphics.LayerOutsets
    get() = error("not readable")
    set(_) {}
}

/**
 * The recording scope the probe runs a `graphicsLayer` block against (design §37.2): every call is recorded as usual, and the
 * layer-phase setters (alpha, translation, scale, rotation) also leave their number in [values], where the probe reads it.
 */
private class ProbingLayerScope(
  private val inner: RecordingGraphicsLayerScope,
  private val values: FloatArray,
) : GraphicsLayerScope by inner {
  @Suppress("OVERRIDE_DEPRECATION")
  override var alpha: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.ALPHA] = value
      inner.alpha = value
    }

  @Suppress("OVERRIDE_DEPRECATION")
  override var translationX: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.TRANSLATION_X] = value
      inner.translationX = value
    }

  @Suppress("OVERRIDE_DEPRECATION")
  override var translationY: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.TRANSLATION_Y] = value
      inner.translationY = value
    }

  @Suppress("OVERRIDE_DEPRECATION")
  override var scaleX: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.SCALE_X] = value
      inner.scaleX = value
    }

  @Suppress("OVERRIDE_DEPRECATION")
  override var scaleY: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.SCALE_Y] = value
      inner.scaleY = value
    }

  @Suppress("OVERRIDE_DEPRECATION")
  override var rotationX: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.ROTATION_X] = value
      inner.rotationX = value
    }

  @Suppress("OVERRIDE_DEPRECATION")
  override var rotationY: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.ROTATION_Y] = value
      inner.rotationY = value
    }

  @Suppress("OVERRIDE_DEPRECATION")
  override var rotationZ: Float
    get() = error("not readable")
    set(value) {
      values[LayerSlots.ROTATION_Z] = value
      inner.rotationZ = value
    }
}
