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

package dev.keliver.compose.core.composeui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.gestures.AnchoredDraggableDefaults
import androidx.compose.foundation.gestures.AnchoredDraggableState
import androidx.compose.foundation.gestures.DraggableAnchors
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.anchoredDraggable
import androidx.compose.foundation.gestures.animateTo
import androidx.compose.foundation.gestures.animateToWithDecay
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.gestures.snapTo
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.animation.core.decode
import dev.keliver.compose.core.modifier.ExtraAnchoredDraggable
import dev.keliver.compose.core.modifier.ExtraDraggable
import dev.keliver.compose.core.modifier.ExtraNestedScroll
import dev.keliver.compose.core.modifier.ExtraScrollable
import dev.keliver.compose.core.modifier.ExtraTransformable
import dev.keliver.compose.foundation.gestures.PanAnswers
import dev.keliver.compose.foundation.text.input.AnchoredDraggableMembers
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.wire.WireDepth
import dev.keliver.widget.EventReportMerge
import dev.keliver.widget.compose.LocalRootObjects
import dev.keliver.widget.compose.RootObjects
import kotlin.math.abs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.float
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * MS4-47 (docs/COMPOSE_GENERATOR_DESIGN.md §41): the host's half of `Modifier.draggable`. Compose's own `draggable` runs the
 * gesture; its deltas, its start and its stop are sent to the guest as payload words and then the handle (the
 * [ExtraDraggable] wire's `onEvent`), one event (§57): word 0 the kind (0 delta, 1 started, 2 stopped), then each float as two
 * 16-bit words (exact), so the guest's callback sees the very sequence of deltas Compose gave the host. A guest that is behind
 * gets the deltas that wait together, and go the same way, as their sum ([DragDeltas]).
 * The host consumes nothing and moves nothing itself: a visual that follows the drag is the guest's state, one guest frame later.
 * [interaction]: the host's source for a guest `interactionSource` that is read (design §46b), here and in the two below.
 */
@Composable
internal fun Modifier.applyExtraDraggable(p: ExtraDraggable, owner: GeneratedWidget?, interaction: MutableInteractionSource?): Modifier {
  // Read when a report is sent, not when the node was built: a new handle must not rebuild the gesture node.
  val handle by rememberUpdatedState(p.onEvent)
  val sink by rememberUpdatedState(owner)
  val send: (Int, FloatArray) -> Unit = { kind, values ->
    val receive = sink?.modifierEventSink
    if (receive != null && handle >= 0) {
      val words = IntArray(1 + 2 * values.size)
      words[0] = kind
      for ((i, v) in values.withIndex()) words.putExact(1 + 2 * i, v)
      // A start or a stop is never replaced, and like a click it closes what waits: no older report is changed behind it.
      receive.report(words, handle, if (kind == DRAG_DELTA) DragDeltas else null)
    }
  }
  val state = rememberDraggableState { delta -> send(DRAG_DELTA, floatArrayOf(delta)) }
  val orientation = if (p.orientation == 1) Orientation.Horizontal else Orientation.Vertical
  val onStarted by rememberUpdatedState(p.onStarted)
  val onStopped by rememberUpdatedState(p.onStopped)
  val started: suspend kotlinx.coroutines.CoroutineScope.(androidx.compose.ui.geometry.Offset) -> Unit =
    androidx.compose.runtime.remember { { position -> if (onStarted) send(DRAG_STARTED, floatArrayOf(position.x, position.y)) } }
  val stopped: suspend kotlinx.coroutines.CoroutineScope.(Float) -> Unit =
    androidx.compose.runtime.remember { { velocity -> if (onStopped) send(DRAG_STOPPED, floatArrayOf(velocity)) } }
  return draggable(
    state = state,
    orientation = orientation,
    enabled = p.enabled,
    interactionSource = interaction,
    startDragImmediately = p.startDragImmediately,
    onDragStarted = started,
    onDragStopped = stopped,
    reverseDirection = p.reverseDirection,
  )
}

/**
 * The connections the host made for guest code to name (Material's scroll behaviours: `scrollBehavior.nestedScrollConnection`),
 * by the key the guest's [dev.keliver.compose.ui.input.nestedscroll.HostNestedScrollConnection] carries. A renderer that makes
 * one registers it here while it is composed; `Modifier.nestedScroll` resolves the key and applies the real connection.
 */
internal class HostNestedScrollRegistry {
  // Snapshot state (review of #429, Low 4): `resolve` is a read, so a composable that resolved a key before the renderer that
  // makes the connection had registered it (a parent's `Modifier.nestedScroll(sb.nestedScrollConnection)` composes before the
  // `topBar` slot's bar) is recomposed when the registration lands.
  private val connections = mutableStateMapOf<String, NestedScrollConnection>()

  // Every live registration of a key, in order (review of #433, M2: two bars that share one behaviour register the same id; the last
  // wins, and when it leaves the other is still there). The map above holds the newest.
  private val stacks = HashMap<String, MutableList<NestedScrollConnection>>()

  fun register(key: String, connection: NestedScrollConnection) {
    stacks.getOrPut(key) { mutableListOf() }.add(connection)
    connections[key] = connection
  }

  fun unregister(key: String, connection: NestedScrollConnection) {
    val stack = stacks[key] ?: return
    stack.removeAll { it === connection }
    if (stack.isEmpty()) {
      stacks.remove(key)
      connections.remove(key)
    } else {
      connections[key] = stack.last()
    }
  }

  fun resolve(key: String): NestedScrollConnection? = connections[key]
}

/** A registry a caller provides itself (tests); otherwise the root's ([currentNestedScrollRegistry]). */
internal val LocalHostNestedScrolls = compositionLocalOf<HostNestedScrollRegistry?> { null }

private object NestedScrollRegistryKey

/**
 * The registry of the root being rendered: one per root, kept in the root's [RootObjects] (provided by whoever renders the root:
 * `ComposeWidgetChildren.Render` in production, `ScopedChildren.Render` for a core-only root), so the modifier of a widget, its
 * slots and its lazy items all see the same one, and two roots never share connections. Null outside a root.
 */
@Composable
internal fun currentNestedScrollRegistry(): HostNestedScrollRegistry? =
  LocalHostNestedScrolls.current ?: LocalRootObjects.current?.getOrPut(NestedScrollRegistryKey) { HostNestedScrollRegistry() }

/** `Modifier.nestedScroll(connection)` with the host's own connection; a key nothing registered is reported once and left out. */
@Composable
internal fun Modifier.applyExtraNestedScroll(p: ExtraNestedScroll, owner: GeneratedWidget?): Modifier {
  val registry = currentNestedScrollRegistry()
  val connection = registry?.resolve(p.connection)
  if (connection == null) {
    // The renderer that makes the connection may not have composed yet (a bar in a later slot): it registers, the registry's
    // state changes and this recomposes with the connection. Only a key still missing after a frame is reported.
    LaunchedEffect(p.connection, registry) {
      withFrameNanos { }
      if (registry?.resolve(p.connection) == null) {
        reportMismatchOnce("nestedScroll: the host has no connection named '${dev.keliver.compose.wire.wireName(p.connection)}'; the modifier is left out")
      }
    }
    return this
  }
  return nestedScroll(connection)
}

/**
 * MS4-47 slice 2 (§41): the host's half of `Modifier.transformable`. Compose's own `transformable` runs the gesture; each
 * zoom, pan and rotation change reaches the guest as payload words (kind 0, then four floats of two 16-bit words each: exact) and
 * the handle; whether a transformation is in progress (kind 1, one word) is sent when it changes. Compose asks `canPan` at a
 * touch: the guest sent its answers in advance (§49), and they are read when asked, so new ones do not end a gesture.
 * Changes a slow guest has not taken yet become one ([Transforms], §57).
 */
@Composable
internal fun Modifier.applyExtraTransformable(p: ExtraTransformable, owner: GeneratedWidget?): Modifier {
  val handle by rememberUpdatedState(p.onEvent)
  val sink by rememberUpdatedState(owner)
  val send: (IntArray, EventReportMerge?) -> Unit = { words, merge ->
    val receive = sink?.modifierEventSink
    if (receive != null && handle >= 0) receive.report(words, handle, merge)
  }
  val state = rememberTransformableState { zoom, pan, rotation -> send(transformWords(zoom, pan.x, pan.y, rotation), Transforms) }
  LaunchedEffect(state) {
    snapshotFlow { state.isTransformInProgress }.collect { send(intArrayOf(TRANSFORM_PROGRESS, if (it) 1 else 0), null) }
  }
  val answers by rememberUpdatedState(p.canPan)
  val canPan = remember<(Offset) -> Boolean> { { pan -> PanAnswers.answer(answers, pan) } }
  return transformable(state = state, canPan = canPan, lockRotationOnZoomPan = p.lockRotationOnZoomPan, enabled = p.enabled)
}

/**
 * MS4-47 slice 3 (§41.2): the host's half of `Modifier.anchoredDraggable`. The real state is an `AnchoredDraggableState<Int>` over the
 * guest's value ids, made from the wire's `init`; its anchors follow the wire's (Compose's own `updateAnchors`), the guest's
 * `animateTo` and `snapTo` run on it as remote commands, and Compose's own `anchoredDraggable` runs the gesture and the settle. What
 * the guest mirrors (value ids, offset, velocity, whether an animation runs) is sent as one event after each frame it changes in, its
 * last word the number of the guest's anchors this state has applied (the echo that lets the guest clear an explicit target).
 */
@Composable
internal fun Modifier.applyExtraAnchoredDraggable(e: ExtraAnchoredDraggable, owner: GeneratedWidget?, interaction: MutableInteractionSource?): Modifier {
  val wire = e.state
  val initial = initInt(wire.init["initial"], 0)
  val handle by rememberUpdatedState(e.onEvent)
  val sink by rememberUpdatedState(owner)
  // One real state for every widget that takes the guest's (§32.1); each reports to its own guest widget, one runs the commands.
  val state = hostedRemoteState(wire, AnchoredDraggableRemote, anchoredAcknowledge({ handle }, { sink })) {
    remember { AnchoredDraggableState(initialValue = initial) }
  }
  val anchorsJson = wire.init["anchors"]
  val anchors = remember(anchorsJson) { hostAnchors(anchorsJson) }
  val target = initInt(wire.init["target"], -1)
  val generation = initInt(wire.init["gen"], 0)
  // The number of the guest's anchors this state has applied; sent with every report, so the guest clears an explicit target only
  // once the host has really seen it (a report that predates the new anchors does not count).
  val applied = remember(wire.id) { mutableIntStateOf(0) }
  SideEffect {
    if (anchors.size > 0) {
      if (target >= 0) state.updateAnchors(anchors, target) else state.updateAnchors(anchors)
      applied.intValue = generation
    }
  }
  // U64 (17): the offset and the velocity are reported only once the guest has read them (its read signal puts them in the wire's
  // `observed`). A guest that does not mark itself (`ReadGatedReports`, from before this) is reported both on every change.
  val observed by rememberUpdatedState(wire.observed)
  LaunchedEffect(state) {
    snapshotFlow {
      val gated = AnchoredDraggableMembers.ReadGatedReports in observed
      val offsetOn = !gated || AnchoredDraggableMembers.Offset in observed
      val velocityOn = !gated || AnchoredDraggableMembers.LastVelocity in observed
      val offset = state.offset.toRawBits()
      AnchoredSnapshot(
        state.currentValue,
        state.settledValue,
        state.targetValue,
        if (offsetOn) offset else 0,
        if (velocityOn) state.lastVelocity.toRawBits() else 0,
        state.isAnimationRunning,
        applied.intValue,
        anchored = !Float.fromBits(offset).isNaN(),
        flags = (if (offsetOn) 1 else 0) or (if (velocityOn) 2 else 0),
      )
    }.collect { s ->
      val receive = sink?.modifierEventSink
      // Nothing to say before the anchors are set (the guest has no offset either).
      if (receive != null && handle >= 0 && s.anchored) {
        val words = IntArray(ANCHORED_WORDS)
        words[ANCHORED_KIND] = 1
        words[1] = s.current
        words[ANCHORED_SETTLED] = s.settled
        words[3] = s.target
        words[4] = (s.offset ushr 16) and 0xFFFF
        words[5] = s.offset and 0xFFFF
        words[6] = (s.velocity ushr 16) and 0xFFFF
        words[7] = s.velocity and 0xFFFF
        words[8] = if (s.animating) 1 else 0
        words[9] = s.appliedAnchors
        words[ANCHORED_FLAGS] = s.flags
        receive.report(words, handle, AnchoredSnapshots)
      }
    }
  }
  val orientation = if (e.orientation == 1) Orientation.Horizontal else Orientation.Vertical
  // The guest's `AnchoredDraggableDefaults.flingBehavior` (§41.4): Compose's own over the guest's thresholds, which it answered in
  // advance (`pt`: the distance between neighbouring anchors and 0, each with its threshold).
  val fling = remember(e.fling, state) { hostFling(e.fling) }?.let { f -> AnchoredDraggableDefaults.flingBehavior(state, f.positionalThreshold, f.spec) }
  return if (e.reverseDirection < 0) {
    anchoredDraggable(state = state, orientation = orientation, enabled = e.enabled, interactionSource = interaction, flingBehavior = fling)
  } else {
    anchoredDraggable(state = state, reverseDirection = e.reverseDirection == 1, orientation = orientation, enabled = e.enabled, interactionSource = interaction, flingBehavior = fling)
  }
}

internal class HostFling(val positionalThreshold: (Float) -> Float, val spec: AnimationSpec<Float>)

/** The wire's `fling` as the host's thresholds; null for "" (the default fling). A distance the table lacks gets Compose's default, half of it. */
internal fun hostFling(json: String): HostFling? {
  if (json.isEmpty()) return null
  // Runs in composition: a `fling` text this host cannot read is reported once and the default fling is used, never thrown.
  return try {
    val o = WireDepth.parse(json).jsonObject
    val table = ArrayList<Pair<Float, Float>>()
    for (pair in o["pt"]?.jsonArray.orEmpty()) {
      val p = pair.jsonArray
      table += p[0].jsonPrimitive.float to p[1].jsonPrimitive.float
    }
    // decode() first: a spec that cannot be read gives the default fling, not the tween toAnimationSpec falls back to.
    val spec = o["spec"]?.let { AnimationSpecWire(it).also { w -> w.decode() }.toAnimationSpec<Float>() } ?: AnchoredDraggableDefaults.SnapAnimationSpec
    HostFling({ distance -> flingThreshold(table, distance) }, spec)
  } catch (e: Exception) {
    reportMismatchOnce("a draggable's fling that this host cannot read (${e::class.simpleName}); the default fling instead")
    null
  }
}

/**
 * The guest's answer for [distance]: the NEAREST entry of [table] within [FLING_DISTANCE_TOLERANCE] (relative), else Compose's default,
 * half of it. Not an exact match: Kotlin/JS does not round `Float` arithmetic to 32 bits, so the guest's distance between two computed
 * anchors can differ from the host's by an ulp or a few (U67-adjacent, #497).
 */
internal fun flingThreshold(table: List<Pair<Float, Float>>, distance: Float): Float {
  var best: Pair<Float, Float>? = null
  var bestGap = Float.MAX_VALUE
  for (entry in table) {
    val gap = abs(entry.first - distance)
    if (gap < bestGap) {
      best = entry
      bestGap = gap
    }
  }
  val limit = FLING_DISTANCE_TOLERANCE * maxOf(1f, abs(distance))
  return if (best != null && bestGap <= limit) best.second else distance / 2f
}

/** 1e-4 of the distance (at least 1e-4 px): about 800 float ulps, far below any two anchors' real spacing (whole pixels). */
internal const val FLING_DISTANCE_TOLERANCE = 1e-4f

private data class AnchoredSnapshot(
  val current: Int,
  val settled: Int,
  val target: Int,
  val offset: Int,
  val velocity: Int,
  val animating: Boolean,
  val appliedAnchors: Int,
  /** Whether the host's anchors are set (its real offset is not NaN): the report waits for them. */
  val anchored: Boolean,
  /** Bit 0: the offset is in the report; bit 1: the velocity is (U64 (17)). */
  val flags: Int,
)

/**
 * A whole number of the state's `init`, or [default] for one that is absent. These are read in composition, where a throw ends the
 * app: a value that is not a whole number (only a faulty guest sends one) is [default] too, reported once.
 */
internal fun initInt(json: JsonElement?, default: Int): Int {
  if (json == null || json is JsonNull) return default
  return (json as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
    ?: default.also { reportMismatchOnce("a draggable state's number this host cannot read; its default instead") }
}

/**
 * The wire's `[[id, position], …]` as the host's anchors over the guest's value ids. An entry that is not a whole id and a finite
 * position (only a faulty guest sends one) is left out, reported once: this runs in composition, where a throw ends the app.
 */
internal fun hostAnchors(json: JsonElement?): DraggableAnchors<Int> {
  val pairs = ArrayList<Pair<Int, Float>>()
  var unread = false
  for (entry in (json as? JsonArray).orEmpty()) {
    val pair = entry as? JsonArray
    val id = (pair?.getOrNull(0) as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
    val position = (pair?.getOrNull(1) as? JsonPrimitive)?.takeIf { !it.isString }?.floatOrNull
    if (id != null && position != null && position.isFinite()) pairs += id to position else unread = true
  }
  if (unread) reportMismatchOnce("a draggable anchor this host cannot read; it is left out")
  return DraggableAnchors {
    for ((id, position) in pairs) id at position
  }
}

private object AnchoredDraggableRemote : RemoteDispatcher<AnchoredDraggableState<Int>> {
  override fun read(state: AnchoredDraggableState<Int>, member: Int): JsonElement? = null

  // §41.4: the offset is a per-frame input. `RemoteHost` registers the state under the wire's id in the root's registry (the
  // class tag is the wire's, 1005), and a per-frame form reads it in the phase that uses it.
  override val hasPerFrameMembers: Boolean get() = true

  override fun readFloat(state: AnchoredDraggableState<Int>, member: Int): Float =
    if (member == AnchoredDraggableMembers.Offset) state.offset else Float.NaN

  override suspend fun invoke(state: AnchoredDraggableState<Int>, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? = when (member) {
    AnchoredDraggableMembers.AnimateTo -> {
      val spec = args["spec"]?.let { AnimationSpecWire(it).toAnimationSpec<Float>() }
      val target = args.getValue("target").jsonPrimitive.int
      if (spec != null) state.animateTo(target, spec) else state.animateTo(target)
      JsonNull
    }
    AnchoredDraggableMembers.SnapTo -> {
      state.snapTo(args.getValue("target").jsonPrimitive.int)
      JsonNull
    }
    AnchoredDraggableMembers.AnimateToWithDecay -> {
      val spec = args["spec"]?.let { AnimationSpecWire(it).toAnimationSpec<Float>() } ?: AnchoredDraggableDefaults.SnapAnimationSpec
      val consumed = state.animateToWithDecay(args.getValue("target").jsonPrimitive.int, args.getValue("velocity").jsonPrimitive.float, spec)
      JsonPrimitive(consumed)
    }
    else -> null
  }
}

/** Command acknowledgements as the focus objects send them, behind the kind word 0 (the event also carries state snapshots). */
private fun anchoredAcknowledge(handle: () -> Int, owner: () -> GeneratedWidget?): (RemoteReport) -> Unit = { report ->
  val sink = owner()?.modifierEventSink
  if (sink != null && handle() >= 0) acknowledgements(report, 0)?.let { sink.report(it, handle()) }
}

/** `Modifier.scrollable(ScrollState, …)` (MS4-47 slice 3, §41.2): Compose's own over the real state the wire makes, as `verticalScroll`'s. */
@Composable
internal fun Modifier.applyExtraScrollable(e: ExtraScrollable, owner: GeneratedWidget?, interaction: MutableInteractionSource?): Modifier {
  val state = e.state.toCompose()
  val orientation = if (e.orientation == 1) Orientation.Horizontal else Orientation.Vertical
  return scrollable(state = state, orientation = orientation, enabled = e.enabled, reverseDirection = e.reverseDirection, interactionSource = interaction)
}
