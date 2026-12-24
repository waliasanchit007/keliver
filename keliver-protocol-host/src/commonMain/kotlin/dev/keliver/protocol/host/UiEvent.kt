/*
 * Copyright (C) 2024 Square, Inc.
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
package dev.keliver.protocol.host

import dev.keliver.RedwoodCodegenApi
import dev.keliver.SupersedableEventArg
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventSink
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json

/**
 * A version of [Event] whose arguments have not yet been serialized to JSON and is thus
 * cheap to create on the UI thread.
 */
public interface UiEvent {
  /** Serialize this UI event into its protocol representation. */
  public fun toProtocol(): Event

  /**
   * A newer event replaces an undelivered one of an equal key (the widget, its event, the kind of report or the modifier's
   * handle): null for an event that is always delivered (a click). See [dev.keliver.SupersedableEventArg] and
   * [dev.keliver.widget.EventReport].
   */
  public val supersedeKey: Any? get() = null

  /** This event merged with [older], which has the same [supersedeKey], or null if both must be delivered. */
  public fun superseding(older: UiEvent): UiEvent? = null
}

/** A version of [EventSink] which consumes [UiEvent]s. */
public fun interface UiEventSink {
  public fun sendEvent(uiEvent: UiEvent)
}

/** @suppress For generated code use only. */
@RedwoodCodegenApi
public class GeneratedUiEvent(
  internal val id: Id,
  internal val tag: EventTag,
  private val json: Json?,
  internal val args: Array<Any?>?,
  private val serializationStrategies: Array<out SerializationStrategy<Any?>>?,
  /** The schema's `@Report`: what the host widget says about its own state (a lazy list's viewport), so a newer one replaces it. */
  private val report: Boolean = false,
) : UiEvent {
  private val supersedable: SupersedableEventArg? get() = args?.singleOrNull() as? SupersedableEventArg

  override val supersedeKey: Any?
    get() {
      val arg = supersedable
      return when {
        arg != null -> Triple(id, tag, arg.supersedeKind)
        // Plain values of the host widget's own state: the newest says it all.
        report -> id to tag
        else -> null
      }
    }

  override fun superseding(older: UiEvent): UiEvent? {
    val arg = supersedable ?: return if (report) this else null
    val olderArg = (older as? GeneratedUiEvent)?.args?.singleOrNull() ?: return null
    val merged = arg.superseding(olderArg) ?: return null
    return GeneratedUiEvent(id, tag, json, arrayOf(merged), serializationStrategies, report)
  }

  override fun toProtocol(): Event {
    return Event(
      id = id,
      tag = tag,
      args = if (args == null) {
        emptyList()
      } else {
        val json = json!!
        val serializationStrategies = serializationStrategies!!
        List(args.size) { i ->
          json.encodeToJsonElement(serializationStrategies[i], args[i])
        }
      },
    )
  }
}
