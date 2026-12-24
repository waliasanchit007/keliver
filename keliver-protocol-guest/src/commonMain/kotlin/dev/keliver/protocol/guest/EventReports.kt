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
package dev.keliver.protocol.guest

import dev.keliver.RedwoodCodegenApi
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * Hands [event] to this widget. An event whose tag is negative is a report the host sent as one event
 * (docs/COMPOSE_GENERATOR_DESIGN.md §47): the event of the positive tag, called once per argument, in order, with no guest
 * frame between two calls. Each argument is an Int; a report with any other argument (a newer host's) is told to
 * [mismatchHandler] as an unknown event and left out whole, so half a report is never taken for one.
 *
 * @suppress For generated code use only.
 */
@RedwoodCodegenApi
public fun ProtocolWidget.receiveEvent(event: Event, mismatchHandler: ProtocolMismatchHandler) {
  if (event.tag.value >= 0) {
    sendEvent(event)
    return
  }
  if (event.args.isEmpty() || !event.args.all { it.isInt() }) {
    mismatchHandler.onUnknownEvent(tag, event.tag)
    return
  }
  val called = EventTag(-event.tag.value)
  for (arg in event.args) sendEvent(Event(event.id, called, listOf(arg)))
}

private fun JsonElement.isInt(): Boolean = this is JsonPrimitive && !isString && content.toIntOrNull() != null
