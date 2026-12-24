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
package dev.keliver.treehouse

import dev.keliver.protocol.Event
import dev.keliver.protocol.host.UiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Time here is a counter of milliseconds the test advances: a guest that takes 300 ms per event never reads a clock. */
class SupersedingEventsTest {
  /** A state report of state [state] with value [value]; `ack` is a command's `done`, which is never replaced. */
  private class Report(val state: String, val value: Int, val ack: Boolean = false) : UiEvent {
    override val supersedeKey: Any get() = state
    override fun superseding(older: UiEvent): UiEvent? = if (ack || (older as Report).ack) null else this
    override fun toProtocol(): Event = error("not used")
    override fun toString(): String = if (ack) "done($state,$value)" else "$state=$value"
  }

  private class Click : UiEvent {
    override fun toProtocol(): Event = error("not used")
    override fun toString(): String = "click"
  }

  /** The guest: one queue, each task takes [millisPerEvent] of the virtual time [now]. */
  private class SlowGuest(val millisPerEvent: Int = 300) {
    private val tasks = ArrayDeque<() -> Unit>()
    var now = 0
      private set
    private var busyUntil = 0
    val delivered = mutableListOf<Pair<Int, UiEvent>>()
    val events = SupersedingEvents(post = { tasks.addLast(it) }, send = { delivered += busyUntil to it })

    val queued: Int get() = tasks.size

    /** Advances the virtual clock by [millis], running the tasks that start within it. */
    fun advance(millis: Int) {
      val end = now + millis
      while (tasks.isNotEmpty() && maxOf(busyUntil, now) < end) {
        busyUntil = maxOf(busyUntil, now) + millisPerEvent
        tasks.removeFirst()()
      }
      now = end
    }
  }

  @Test
  fun aSlowGuestGetsTheNewestReportAndNoBacklog() {
    val guest = SlowGuest()
    // 60 frames at 16 ms: a fling. The guest takes 300 ms per event.
    var last = 0
    for (frame in 1..60) {
      guest.events.event(Report("list", frame))
      last = frame
      guest.advance(16)
      assertTrue(guest.queued <= 1, "reports pile up: ${guest.queued}")
    }
    guest.advance(10_000)
    assertEquals("list=$last", guest.delivered.last().second.toString())
    // 960 ms of flinging, 300 ms each: a handful of deliveries, not 60.
    assertTrue(guest.delivered.size <= 5, "delivered ${guest.delivered}")
  }

  @Test
  fun aClickNeverWaitsBehindABacklogAndSeesTheNewestReport() {
    val guest = SlowGuest()
    for (frame in 1..30) {
      guest.events.event(Report("list", frame))
      guest.advance(16)
    }
    val clickedAt = guest.now
    guest.events.event(Click())
    for (frame in 31..60) {
      guest.events.event(Report("list", frame))
      guest.advance(16)
    }
    guest.advance(10_000)
    val names = guest.delivered.map { it.second.toString() }
    val click = names.indexOf("click")
    // The report before the click is the newest one there was when it was clicked, and it is the only one in the way: the
    // one in flight plus that one.
    assertEquals("list=30", names[click - 1])
    assertTrue(guest.delivered[click].first - clickedAt <= 3 * guest.millisPerEvent, "the click waited: ${guest.delivered}")
    assertEquals("list=60", names.last())
  }

  @Test
  fun acknowledgementsAreNeverDropped() {
    val guest = SlowGuest()
    guest.events.event(Report("list", 1))
    guest.events.event(Report("list", 2, ack = true))
    guest.events.event(Report("list", 3))
    guest.events.event(Report("list", 4, ack = true))
    guest.events.event(Report("list", 5))
    guest.events.event(Report("list", 6))
    guest.advance(10_000)
    assertEquals(listOf("list=1", "done(list,2)", "list=3", "done(list,4)", "list=6"), guest.delivered.map { it.second.toString() })
  }

  /** A long scroll reports for a new element per row and nobody clicks: the slots of what was delivered are let go. */
  @Test
  fun deliveredSlotsAreNotKeptForEver() {
    val guest = SlowGuest(millisPerEvent = 1)
    for (row in 1..10_000) {
      guest.events.event(Report("row $row", row))
      guest.advance(2)
      assertTrue(guest.events.kept <= 64, "slots kept: ${guest.events.kept}")
    }
    assertEquals(10_000, guest.delivered.size)
    // The ones still waiting are kept, and still replaced.
    for (row in 1..500) guest.events.event(Report("waiting $row", 1))
    for (row in 1..500) guest.events.event(Report("waiting $row", 2))
    assertEquals(500, guest.queued)
  }

  @Test
  fun eachStateKeepsItsOwnNewest() {
    val guest = SlowGuest()
    for (i in 1..10) {
      guest.events.event(Report("a", i))
      guest.events.event(Report("b", i))
    }
    guest.advance(10_000)
    assertEquals(listOf("a=10", "b=10"), guest.delivered.map { it.second.toString() })
  }
}
