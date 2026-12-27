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
@file:OptIn(dev.keliver.compose.wire.KeliverGeneratedApi::class, dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import dev.keliver.compose.animation.core.AnimationSpecWire
import dev.keliver.compose.core.modifier.ExtraScrollStateReport
import dev.keliver.compose.foundation.ScrollStateMembers
import dev.keliver.compose.foundation.ScrollStateWords
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.remote.ScrollByMembers
import dev.keliver.compose.wire.WireDepth
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

// §45.9: a guest `ScrollState` is one real `ScrollState` on the host, however many places take it (as in Compose), and each of those
// places carries the report element; the first of them reports the fields and runs the commands.

/** One real state per guest state id, kept while a place that took it is composed. */
internal class SharedScrollState(val state: ScrollState) {
  var holds = 0

  /** As [SharedRemoteState.outcomes]. */
  val outcomes = HashMap<Int, RemoteReport>()
}

/** One place's report element; [leaving] as of a [RemotePlace]. */
internal class ScrollReporter {
  var leaving: Boolean by mutableStateOf(false)
}

private class ScrollHold(
  private val registry: HostRemoteObjects,
  private val id: Int,
  val shared: SharedScrollState,
) : RememberObserver {
  override fun onRemembered() {
    shared.holds++
    // The state moved in one frame (an `if`/`else` swap): the old place was forgotten first and dropped the entry.
    registry.scrollStates[id] = shared
  }

  override fun onForgotten() {
    shared.holds--
    if (shared.holds <= 0 && registry.scrollStates[id] === shared) registry.scrollStates.remove(id)
  }

  override fun onAbandoned() {
    if (shared.holds <= 0 && registry.scrollStates[id] === shared) registry.scrollStates.remove(id)
  }
}

/** The one real state of guest state [id]: [own] is this place's state, used when it is the first to take it. */
@Composable
internal fun sharedScrollState(id: Int, own: ScrollState): ScrollState {
  val registry = currentHostRemoteObjects()
  val hold = remember(registry, id) { ScrollHold(registry, id, registry.scrollStates.getOrPut(id) { SharedScrollState(own) }) }
  return hold.shared.state
}

internal object ScrollStateRemote : RemoteDispatcher<ScrollState> {
  override fun read(state: ScrollState, member: Int): JsonElement? = when (member) {
    ScrollStateMembers.VALUE -> JsonPrimitive(state.value.coerceAtMost(ScrollStateMembers.UNBOUNDED))
    ScrollStateMembers.FLAGS -> JsonPrimitive(
      (if (state.canScrollBackward) ScrollStateMembers.CAN_SCROLL_BACKWARD else 0) or
        (if (state.canScrollForward) ScrollStateMembers.CAN_SCROLL_FORWARD else 0) or
        (if (state.isScrollInProgress) ScrollStateMembers.IN_PROGRESS else 0) or
        (if (state.lastScrolledForward) ScrollStateMembers.LAST_SCROLLED_FORWARD else 0) or
        (if (state.lastScrolledBackward) ScrollStateMembers.LAST_SCROLLED_BACKWARD else 0),
    )
    ScrollStateMembers.MAX_VALUE -> JsonPrimitive(state.maxValue.coerceAtMost(ScrollStateMembers.UNBOUNDED))
    ScrollStateMembers.VIEWPORT_SIZE -> JsonPrimitive(state.viewportSize)
    else -> null
  }

  override suspend fun invoke(state: ScrollState, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement? {
    val value = args["value"]?.jsonPrimitive
    return when (member) {
      ScrollStateMembers.SCROLL_TO -> value?.intOrNull?.let { JsonPrimitive(state.scrollTo(it)) }
      ScrollStateMembers.ANIMATE_SCROLL_TO -> value?.intOrNull?.let {
        val spec = args["spec"]?.let { s -> AnimationSpecWire(s).toAnimationSpec<Float>() }
        if (spec != null) state.animateScrollTo(it, spec) else state.animateScrollTo(it)
        JsonNull
      }
      else -> null
    }
  }
}

/** What a report element last sent of each field, so an unchanged field is not sent again (a new handle or sink starts afresh). */
internal class SentScrollFields {
  val values = HashMap<Int, Int>()
  var handle = -1
  var sink: ((Int) -> Unit)? = null
}

/**
 * The report as the guest's events ([ScrollStateWords], §57): the fields that changed as one event, whose newer values replace the
 * undelivered ones ([ScrollStateFields]); then what the commands consumed and their acknowledgements, always delivered.
 */
internal fun scrollStateReportWords(report: RemoteReport, handle: Int, sent: SentScrollFields, sink: (Int) -> Unit) {
  if (handle < 0) return
  if (handle != sent.handle || sink !== sent.sink) {
    sent.values.clear()
    sent.handle = handle
    sent.sink = sink
  }
  val fields = ArrayList<Int>()
  for ((tag, v) in report.fields + report.settled) {
    val value = (v as? JsonPrimitive)?.intOrNull ?: continue
    if (sent.values.put(tag, value) != value) fields += ScrollStateWords.field(tag, value)
  }
  if (fields.isNotEmpty()) sink.report(fields.toIntArray(), handle, ScrollStateFields)
  val consumed = report.done.values.mapNotNull { v ->
    (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.floatOrNull?.let(ScrollStateWords::consumed)
  }
  if (consumed.isNotEmpty()) sink.report(consumed.toIntArray(), handle)
  acknowledgements(report, 0)?.let { sink.report(it, handle) }
}

/** The guest's scroll state as it was sent, or null (reported once) for a text that is not one: the content scrolls, and reports nothing. */
internal fun readScrollState(text: String): RemoteObjectWire? = try {
  Json.decodeFromJsonElement(RemoteObjectWire.serializer(), WireDepth.parse(text))
} catch (e: IllegalArgumentException) {
  reportMismatchOnce("a scroll state that this host cannot read (${e::class.simpleName}); it reports nothing to the guest")
  null
}

@Composable
internal fun Modifier.applyExtraScrollStateReport(e: ExtraScrollStateReport, owner: GeneratedWidget?): Modifier {
  // A replayed frame has no remote object (never stored): nothing to report to, and no command to run.
  if (e.state.isEmpty()) return this
  val id = e.stateId.toIntOrNull() ?: return this
  val wire = remember(e.state) { readScrollState(e.state) } ?: return this
  val registry = currentHostRemoteObjects()
  val token = remember { ScrollReporter() }
  token.leaving = LocalContentLeaving.current
  val reporters = remember(registry, id) { registry.scrollReporters.getOrPut(id) { mutableStateListOf() } }
  DisposableEffect(reporters, token) {
    reporters += token
    // As for the shared state: the last reporter of the old place may just have removed this list.
    registry.scrollReporters[id] = reporters
    onDispose {
      reporters -= token
      if (reporters.isEmpty() && registry.scrollReporters[id] === reporters) registry.scrollReporters.remove(id)
    }
  }
  val shared = registry.scrollStates[id]
  if (shared != null && (reporters.firstOrNull { !it.leaving } ?: reporters.firstOrNull()) === token) {
    // Another guest state in this place is another real state: its values are read, and sent, from the start.
    key(id) {
      val sent = remember { SentScrollFields() }
      val report: (RemoteReport) -> Unit = { r -> owner?.modifierEventSink?.let { scrollStateReportWords(r, e.onReport, sent, it) } }
      RemoteHostReporting(wire, shared.state, ScrollStateRemote, reportStart = true, report = report, outcomes = shared.outcomes)
    }
  }
  return this
}

/** `scrollBy`, `animateScrollBy` (§45.9) on any real state that scrolls, and the pixels it consumed. */
internal suspend fun scrollByCommand(state: Any?, member: Int, args: JsonObject): JsonElement? {
  val scrollable = state as? androidx.compose.foundation.gestures.ScrollableState ?: return null
  val value = args["value"]?.jsonPrimitive?.floatOrNull ?: return null
  return when (member) {
    ScrollByMembers.SCROLL_BY -> JsonPrimitive(scrollable.scrollBy(value))
    ScrollByMembers.ANIMATE_SCROLL_BY -> {
      val spec = args["spec"]?.let { AnimationSpecWire(it).toAnimationSpec<Float>() }
      JsonPrimitive(if (spec != null) scrollable.animateScrollBy(value, spec) else scrollable.animateScrollBy(value))
    }
    else -> null
  }
}
