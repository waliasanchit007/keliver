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

package dev.keliver.treehouse

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.State
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.EventDelivery
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * The host's events on their way to the widgets (docs/COMPOSE_GENERATOR_DESIGN.md §57.1). An event is handled when it arrives, with two
 * exceptions, which the widget's own code names through [EventDelivery]:
 *
 * - **A control's whole value** (a slider's) waits in a task posted behind the calls that already wait for this thread. A newer value
 *   of the same control, with nothing in between, takes its place. So a slow handler gets the newest value and no backlog.
 * - **A field's whole text** waits while the app's state holds a change the host has not been sent. The text was typed on what the
 *   host had, so handling it now would write over that change, and nobody would ever know. Once the change is sent, the host
 *   puts the user's typing and the change together (§45.2). Texts are never merged: the fields count them.
 *
 * Order never changes: whatever comes after an event that waits is handled after it, or, for a waiting value, right after it.
 *
 * What the app has changed and what the host was sent are versions, no clock is read: [written] is the app's state now, [heard] what
 * the recomposer knows of it, [drawn] what the host was sent. Any frame sends what was heard before it. One thread: the guest's.
 */
internal class EventQueue(
  private val scope: CoroutineScope,
  private val frameClock: MonotonicFrameClock,
  private val widgets: EventSink,
) : EventSink,
  EventDelivery {
  private class Waiting(
    var event: Event,
    /** For a text: the version the host must have been sent before it is handled. */
    var needs: Int,
  ) {
    var answer = Answer.Handled

    /** For a text: its own handler left a change that the texts behind it must wait for. */
    var changedMore = false

    /** The host's own report, not a touch. */
    var report = false
  }

  private enum class Answer {
    Handled,

    /** A value that a newer one may replace. */
    Newest,

    /** A value for which a newer one waits already. */
    Superseded,

    /** A text that waits for [Waiting.needs]. */
    Text,
  }

  private val queue = ArrayDeque<Waiting>()

  /** The version of the app's state: raised by each write that is not a field's answer to its own text, and by each other event handled. */
  private var written = 0

  /** The newest version the recomposer has certainly heard of: the next frame draws it. */
  private var heard = 0

  /** The newest version the host was certainly sent. */
  private var drawn = 0

  /** What the frame being composed now draws. */
  private var composed = 0

  /** The field whose text was handled, or offered, last. */
  private var field: Event? = null
  private var inFieldsHandler = false

  /** The states the field's handler that runs now has written. */
  private val answers = ArrayList<Any>(1)

  private var delivering: Waiting? = null
  private var draining = false

  /** Nothing waits any more: the screen ends, or something that must see every event comes ([flush]). */
  private var nothingWaits = false
  private var closed = false
  private var posted = false
  private var hearing = false
  private var frameAsked = false

  private val writes = Snapshot.registerGlobalWriteObserver { state ->
    if (inFieldsHandler) {
      answers += state
    } else {
      written++
      // On a screen where nobody has typed, no text asks what was drawn, and an animation may write in every frame.
      if (field != null) hear()
    }
  }

  override fun sendEvent(event: Event) {
    if (closed) return widgets.sendEvent(event)
    val last = queue.lastOrNull()
    if (last != null && last.answer == Answer.Newest && last.event.isOfTheSameKindAs(event)) {
      last.event = event
      return
    }
    drain()
    val waiting = Waiting(event, written)
    if (queue.isEmpty()) {
      offer(waiting)
      if (waiting.answer == Answer.Handled) return
    }
    queue.addLast(waiting)
    when (waiting.answer) {
      Answer.Newest -> post()
      Answer.Text -> awaitFrame()
      // It queues behind a text, unasked.
      else -> Unit
    }
  }

  /** Handles what waits, in order, up to a text that must wait on. */
  private fun drain() {
    if (draining) return
    draining = true
    try {
      while (queue.isNotEmpty()) {
        val next = queue.first()
        if (next.answer == Answer.Text && !nothingWaits && next.needs > drawn) return awaitFrame()
        // Taken out first: a handler that throws has had its event.
        queue.removeFirst()
        offer(next)
        when (next.answer) {
          Answer.Text -> {
            queue.addFirst(next)
            return awaitFrame()
          }
          // Its handler may have changed any field's text, and the rest was typed before the host could know.
          Answer.Handled -> if (field !== next.event || next.changedMore) queue.forEach { it.needs = written }
          else -> Unit
        }
      }
    } finally {
      draining = false
    }
  }

  /**
   * Handles everything that waits, texts too: before a back press and before the screen's state is saved. Both came after those
   * events and must see what they did. A change of the app's own that a text then writes over is lost, as in 0.5.0.
   */
  fun flush() {
    val before = nothingWaits
    nothingWaits = true
    try {
      drain()
    } finally {
      nothingWaits = before
    }
  }

  /** A frame is about to be composed. */
  fun beforeFrame() {
    // A slider's value that waits is drawn by this frame, as it would be had it been handled when it came.
    drain()
    composed = heard
  }

  /** The changes of a frame are sent. */
  fun frameSent() {
    drawn = composed
    if (queue.isNotEmpty()) post()
  }

  /** The screen ends: every event that waits is handled, as if it had been when it came. */
  fun close() {
    if (closed) return
    closed = true
    writes.dispose()
    flush()
  }

  private fun offer(waiting: Waiting) {
    val outer = EventDelivery.current
    waiting.answer = Answer.Handled
    waiting.report = false
    delivering = waiting
    EventDelivery.current = this
    try {
      widgets.sendEvent(waiting.event)
    } finally {
      EventDelivery.current = outer
      delivering = null
      if (!waiting.report) EventDelivery.touches++
      val aText = inFieldsHandler
      inFieldsHandler = false
      if (aText) {
        waiting.changedMore = waiting.event.hasText() && answers.any { it is State<*> && it.value == "" }
        answers.clear()
      }
      // Any other handler may have started what changes the state a moment later (a flow, a coroutine): it counts as a change.
      // So does a field's that emptied a text when its own was not empty: a chat field that sends on Enter.
      if (waiting.answer == Answer.Handled && (!aText || waiting.changedMore)) {
        written++
        hear()
      }
    }
  }

  override fun newestIsEnough(): Boolean {
    val waiting = delivering ?: return false
    waiting.answer = when {
      !draining -> Answer.Newest
      queue.firstOrNull()?.event?.isOfTheSameKindAs(waiting.event) == true -> Answer.Superseded
      else -> Answer.Handled
    }
    return waiting.answer != Answer.Handled
  }

  override fun textIsAhead(): Boolean {
    val waiting = delivering ?: return false
    if (field?.isOfTheSameKindAs(waiting.event) == false) {
      // Another field's handler wrote since the last frame, perhaps this one's text (it splits a pasted code over its boxes).
      written++
      waiting.needs = written
    }
    field = waiting.event
    if (!nothingWaits && waiting.needs > drawn) {
      waiting.answer = Answer.Text
      return true
    }
    inFieldsHandler = true
    return false
  }

  override fun isAReport() {
    delivering?.report = true
  }

  private fun post() {
    if (posted) return
    posted = true
    scope.launch {
      posted = false
      drain()
    }
  }

  /**
   * Raises [heard] to [written]. A frame draws a write only once the recomposer has heard of it: a task applies the snapshot, a second
   * resumes the recomposer. The rest is for a handler that hands its text to a flow, whose collector writes the state.
   */
  private fun hear() {
    if (hearing || closed) return
    hearing = true
    scope.launch {
      while (heard < written) {
        val version = written
        repeat(TASKS_TO_THE_RECOMPOSER) { yield() }
        heard = version
        awaitFrame()
      }
      hearing = false
    }
  }

  /** Asks for a frame that draws what the first text waits for, if one waits, whether or not the screen reads what was written. */
  private fun awaitFrame() {
    val text = queue.firstOrNull()?.takeIf { it.answer == Answer.Text } ?: return
    if (text.needs > heard) return hear()
    if (frameAsked) return
    frameAsked = true
    scope.launch {
      frameClock.withFrameNanos { frameAsked = false }
    }
  }

  private fun Event.isOfTheSameKindAs(other: Event) = id == other.id && tag == other.tag

  /** A field sends its text, or a list that starts with it (a text with its selection). */
  private fun Event.hasText(): Boolean {
    val value = args.firstOrNull()
    val text = (if (value is JsonArray) value.firstOrNull() else value) as? JsonPrimitive
    return !text?.content.isNullOrEmpty()
  }

  private companion object {
    const val TASKS_TO_THE_RECOMPOSER = 8
  }
}
