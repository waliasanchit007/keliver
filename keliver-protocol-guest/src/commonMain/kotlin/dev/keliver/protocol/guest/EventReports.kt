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
 * (docs/COMPOSE_GENERATOR_DESIGN.md §57): the event of the positive tag, called once per argument, in order, with no guest
 * frame between two calls. Every argument is an Int: words (each below 0), then the handle of the lambda they are for (0 or
 * more), which ends the report. Anything else (a newer host's form, a report without its handle) is told to [mismatchHandler]
 * as an unknown event and left out whole: a word left behind would be read as the next report's.
 *
 * @suppress For generated code use only.
 */
@RedwoodCodegenApi
public fun ProtocolWidget.receiveEvent(event: Event, mismatchHandler: ProtocolMismatchHandler) {
  if (event.tag.value >= 0) {
    sendEvent(event)
    return
  }
  if (!event.args.areAReport()) {
    mismatchHandler.onUnknownEvent(tag, event.tag)
    return
  }
  val called = EventTag(-event.tag.value)
  for (arg in event.args) sendEvent(Event(event.id, called, listOf(arg)))
}

/** Words, then one handle, and nothing else. */
private fun List<JsonElement>.areAReport(): Boolean {
  if (isEmpty()) return false
  for (i in indices) {
    val value = this[i].intOrNull() ?: return false
    if (value >= 0 != (i == lastIndex)) return false
  }
  return true
}

private fun JsonElement.intOrNull(): Int? = if (this is JsonPrimitive && !isString) content.toIntOrNull() else null
