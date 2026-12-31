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
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.EventDelivery
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventSink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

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
 * What the app has changed and what the host was sent are two versions, [written] and [drawn]; no clock is read. One thread: the guest's.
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

  /** The newest version the host was certainly sent. */
  private var drawn = 0

  /** The field whose text was handled, or offered, last. */
  private var field: Event? = null
  private var inFieldsHandler = false

  private var delivering: Waiting? = null
  private var draining = false
  private var closed = false
  private var posted = false
  private var awaitingFrame = false

  /** The version that the frame being composed now draws, or null. */
  private var composed: Int? = null

  private val writes = Snapshot.registerGlobalWriteObserver { if (!inFieldsHandler) written++ }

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

  /** Handles what waits, in order, up to a text that must wait on. Called where the app would notice that an event is late. */
  fun drain() {
    if (draining) return
    draining = true
    try {
      while (queue.isNotEmpty()) {
        val next = queue.first()
        if (next.answer == Answer.Text && !closed && next.needs > drawn) return awaitFrame()
        // Taken out first: a handler that throws has had its event.
        queue.removeFirst()
        offer(next)
        when (next.answer) {
          Answer.Text -> {
            queue.addFirst(next)
            return awaitFrame()
          }
          // Its handler may have changed any field's text, and the rest was typed before the host could know.
          Answer.Handled -> if (field !== next.event) queue.forEach { it.needs = written }
          else -> Unit
        }
      }
    } finally {
      draining = false
    }
  }

  /** The changes of a frame are sent. */
  fun frameSent() {
    val version = composed ?: return
    composed = null
    awaitingFrame = false
    drawn = version
    if (queue.isNotEmpty()) post()
  }

  /** The screen ends: every event that waits is handled, as if it had been when it came. */
  fun close() {
    if (closed) return
    closed = true
    writes.dispose()
    drain()
  }

  private fun offer(waiting: Waiting) {
    val outer = EventDelivery.current
    waiting.answer = Answer.Handled
    delivering = waiting
    EventDelivery.current = this
    try {
      widgets.sendEvent(waiting.event)
    } finally {
      EventDelivery.current = outer
      delivering = null
      val aText = inFieldsHandler
      inFieldsHandler = false
      // Any other handler may have started what changes the state a moment later (a flow, a coroutine): it counts as a change.
      if (!aText && waiting.answer == Answer.Handled) written++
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
    if (!closed && waiting.needs > drawn) {
      waiting.answer = Answer.Text
      return true
    }
    inFieldsHandler = true
    return false
  }

  private fun post() {
    if (posted) return
    posted = true
    scope.launch {
      posted = false
      drain()
    }
  }

  /** Asks for a frame that draws [written] as it is now, whether or not anything on the screen reads what was written. */
  private fun awaitFrame() {
    if (awaitingFrame) return
    awaitingFrame = true
    val version = written
    scope.launch {
      // A frame draws a write only once the recomposer has heard of it: a task applies the snapshot, a second resumes the recomposer.
      // The rest is for a handler that hands its text to a flow, whose collector writes the state.
      repeat(TASKS_TO_THE_RECOMPOSER) { yield() }
      frameClock.withFrameNanos { composed = version }
    }
  }

  private fun Event.isOfTheSameKindAs(other: Event) = id == other.id && tag == other.tag

  private companion object {
    const val TASKS_TO_THE_RECOMPOSER = 8
  }
}
