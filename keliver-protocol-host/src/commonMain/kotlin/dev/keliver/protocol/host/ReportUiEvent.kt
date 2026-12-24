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
@file:OptIn(RedwoodCodegenApi::class)

package dev.keliver.protocol.host

import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.widget.EventReport
import dev.keliver.widget.EventReportMerge
import kotlinx.serialization.json.JsonPrimitive

/**
 * A report of several words as one event (docs/COMPOSE_GENERATOR_DESIGN.md §47). [args] are the Ints its widget's callback
 * was called with, in order: each word `w` as `-1 - w`, then the element's handle. On the wire the tag is the event's tag
 * NEGATED, which no schema can have, and means "the event, once per argument": a guest from before it reports an unknown event
 * tag and goes on without the report.
 */
internal class ReportUiEvent(
  private val id: Id,
  private val tag: EventTag,
  private val args: IntArray,
  private val merge: EventReportMerge?,
) : UiEvent {
  override fun toProtocol(): Event = Event(id, EventTag(-tag.value), args.map { JsonPrimitive(it) })

  /** The element's handle names it, its generation included: a report of another element there never replaces this one. */
  override val supersedeKey: Any? get() = if (merge == null) null else Triple(id, tag, args.last())

  override fun superseding(older: UiEvent): UiEvent? {
    if (merge == null || older !is ReportUiEvent) return null
    val merged = merge.merge(older.words(), words()) ?: return null
    val args = IntArray(merged.size + 1) { i -> if (i < merged.size) -1 - merged[i] else args.last() }
    return ReportUiEvent(id, tag, args, merge)
  }

  private fun words() = IntArray(args.size - 1) { -1 - args[it] }
}

/** Sends the calls of one [EventReport] as one event ([ReportUiEvent]), and every other event as it is. */
internal class ReportingUiEventSink(private val delegate: UiEventSink) : UiEventSink {
  override fun sendEvent(uiEvent: UiEvent) {
    if (uiEvent is GeneratedUiEvent && EventReport.take(this, uiEvent, ::sendReport)) return
    delegate.sendEvent(uiEvent)
  }

  private fun sendReport(events: List<Any>, merge: EventReportMerge?) {
    val calls = events.map { it as GeneratedUiEvent }
    val first = calls.first()
    val args = calls.mapNotNull { if (it.id == first.id && it.tag == first.tag) it.args?.singleOrNull() as? Int else null }
    if (args.size == calls.size && args.size > 1) {
      delegate.sendEvent(ReportUiEvent(first.id, first.tag, args.toIntArray(), merge))
    } else {
      // Not one Int event called several times: nothing to join.
      for (call in calls) delegate.sendEvent(call)
    }
  }
}
