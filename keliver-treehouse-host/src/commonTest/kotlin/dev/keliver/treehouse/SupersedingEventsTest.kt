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

import dev.keliver.RedwoodCodegenApi
import dev.keliver.SupersedableEventArg
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.host.GeneratedUiEvent
import dev.keliver.protocol.host.UiEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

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

  /** The guest: one queue; an event takes [millisPerEvent] of the virtual time [now], a task whose event was superseded takes none. */
  private class SlowGuest(val millisPerEvent: Int = 300) {
    private val tasks = ArrayDeque<() -> Unit>()
    var now = 0
      private set
    private var busyUntil = 0

    /** Each event with the time the guest began it. */
    val delivered = mutableListOf<Pair<Int, UiEvent>>()
    val events = SupersedingEvents(
      post = { tasks.addLast(it) },
      send = {
        val start = maxOf(busyUntil, now)
        delivered += start to it
        busyUntil = start + millisPerEvent
      },
    )

    /** The guest's own work (a frame of an animation of its own), [millis] long, behind what waits already. */
    fun work(millis: Int) {
      tasks.addLast { busyUntil = maxOf(busyUntil, now) + millis }
    }

    /** Advances the virtual clock by [millis], running the tasks that start within it. */
    fun advance(millis: Int) {
      val end = now + millis
      while (tasks.isNotEmpty() && maxOf(busyUntil, now) < end) tasks.removeFirst()()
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

  /** A Compose modifier's one-event field report: an Int with bit 15 set on the `modifierEvent` tag (1000). */
  @OptIn(RedwoodCodegenApi::class)
  private fun field(event: Int): UiEvent =
    GeneratedUiEvent(Id(7), EventTag(1000), Json, arrayOf<Any?>(event), arrayOf(Int.serializer() as SerializationStrategy<Any?>))

  private fun UiEvent.value(): String = toProtocol().args.single().toString()

  @Test
  fun aOneEventFieldReportIsReplacedByANewerOneOfItsFieldAndAClickWaitsBehindIt() {
    val guest = SlowGuest()
    val value = 0x8000 // field 0 of slot 0; the value is in the low bits
    val flags = 0x8000 or (1 shl 25) // another field of the same element
    for (v in 1..30) guest.events.event(field(value or v))
    guest.events.event(field(flags or 1))
    for (v in 31..40) guest.events.event(field(value or v))
    guest.events.event(Click())
    guest.events.event(field(value or 41))
    guest.advance(10_000)
    assertEquals(
      listOf("${flags or 1}", "${value or 40}", "click", "${value or 41}"),
      guest.delivered.map { (_, e) -> if (e is Click) "click" else e.value() },
    )
    // A handle (bit 15 clear) and an Int of another tag are delivered every time.
    val plain = SlowGuest()
    repeat(3) { plain.events.event(field(5)) }
    plain.advance(10_000)
    assertEquals(3, plain.delivered.size)
  }

  /** A lazy list's viewport event as the generated host sends it: three Ints, the schema's `@Report`. */
  @OptIn(RedwoodCodegenApi::class)
  private fun viewport(first: Int): UiEvent {
    val int = Int.serializer() as SerializationStrategy<Any?>
    return GeneratedUiEvent(Id(7), EventTag(13), Json, arrayOf<Any?>(first, first + 8, 0), arrayOf(int, int, int), report = true)
  }

  @OptIn(RedwoodCodegenApi::class)
  private fun name(event: UiEvent): String = if (event is GeneratedUiEvent) "viewport=${event.toProtocol().args.first()}" else event.toString()

  @Test
  fun aClickOnASlowDragWaitsBehindOneReportOfEachKindAndReadsWhatWasTrueWhenItWasMade() {
    val guest = SlowGuest()

    // A slow drag: each frame moves the offset (a field report) and every fourth one the window (a viewport event).
    fun drag(frames: IntRange) {
      for (frame in frames) {
        if (frame % 4 == 0) guest.events.event(viewport(frame))
        guest.events.event(Report("list", frame))
        guest.advance(16)
      }
    }
    drag(1..60)
    val clickedAt = guest.now
    guest.events.event(Click())
    drag(61..120)
    guest.advance(60_000)
    val names = guest.delivered.map { name(it.second) }
    val click = names.indexOf("click")
    // What was said before the click is delivered before it, the newest of each; what came after it, after it.
    assertEquals(listOf("viewport=60", "list=60"), names.subList(0, click).takeLast(2))
    assertTrue(guest.delivered[click].first - clickedAt <= 3 * guest.millisPerEvent, "the click waited: ${guest.delivered[click].first - clickedAt} ms")
    assertEquals(listOf("viewport=120", "list=120"), names.takeLast(2))
    assertTrue(names.size < 20, "a backlog: $names")
    // Neither kind goes back in time, nor does one overtake the other: a dropped report is one that a later one said again.
    val times = names.filter { it != "click" }.map { it.substringAfter('=').toInt() }
    assertEquals(times.sorted(), times)
  }

  /** An argument with two kinds (a list's per-frame fields and its settled values). */
  private data class Kinded(val kind: String, val value: Int) : SupersedableEventArg {
    override val supersedeKind: Any get() = kind
    override fun superseding(older: Any): Any = this
  }

  @OptIn(RedwoodCodegenApi::class)
  private fun kinded(kind: String, value: Int): UiEvent = GeneratedUiEvent(Id(7), EventTag(14), null, arrayOf(Kinded(kind, value)), null)

  @Test
  fun aReportNeverReplacesOneOfAnotherKindOfTheSameEvent() {
    val delivered = mutableListOf<UiEvent>()
    val tasks = mutableListOf<() -> Unit>()
    val events = SupersedingEvents(post = { tasks += it }, send = { delivered += it })
    val sent = listOf(kinded("settled", 1), kinded("fields", 2), viewport(3), kinded("fields", 4), kinded("settled", 5))
    for (e in sent) events.event(e)
    for (t in tasks) t()
    // In the order the newest of each was sent: the viewport event is not overtaken by a value older than it.
    assertEquals(sent.takeLast(3).map { it.supersedeKey }, delivered.map { it.supersedeKey })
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

  /** A guest whose own animation takes 120 ms a frame, one posted every 96 ms: its queue is never empty. */
  private fun animatingGuest(events: SlowGuest.(frame: Int) -> Unit): SlowGuest {
    val guest = SlowGuest(millisPerEvent = 1)
    for (frame in 0 until 60) {
      if (frame % 6 == 0) guest.work(120)
      guest.events(frame)
      guest.advance(16)
    }
    return guest
  }

  @Test
  fun aReplacedReportKeepsItsPlaceSoASlowGuestAnimationCannotStarveIt() {
    val guest = animatingGuest { events.event(Report("list", it)) }
    val during = guest.delivered.map { it.second.toString() }
    // One after each of the guest's frames, and each the newest there was when the guest took it.
    assertTrue(during.size >= 6, "while it scrolled the guest got $during")
    for ((at, event) in guest.delivered) assertTrue(at / 16 - (event as Report).value <= 1, "$event at $at ms is old")
  }

  @Test
  fun twoKindsThatReplaceEachOtherInTurnAreNotStarvedEither() {
    val guest = animatingGuest {
      events.event(Report("viewport", it))
      events.event(Report("list", it))
    }
    val during = guest.delivered.map { it.second.toString() }
    assertTrue(during.count { it.startsWith("list") } >= 6 && during.count { it.startsWith("viewport") } >= 6, "while it scrolled the guest got $during")
    val times = guest.delivered.map { (it.second as Report).value }
    assertEquals(times.sorted(), times, "in the order they were sent")
  }

  @Test
  fun theTasksPostedAreAsManyAsTheEventsDelivered() {
    val delivered = mutableListOf<String>()
    val tasks = mutableListOf<() -> Unit>()
    val events = SupersedingEvents(post = { tasks += it }, send = { delivered += it.toString() })
    for (i in 1..5) events.event(Report("list", i))
    events.event(Click())
    for (i in 6..9) events.event(Report("list", i))
    // A batch (a reveal and its click) leaves in a task of its own: what comes after it replaces nothing before it.
    events.seal()
    tasks += { delivered += "batch" }
    for (i in 10..12) events.event(Report("list", i))
    assertEquals(5, tasks.size)
    for (t in tasks) t()
    assertEquals(listOf("list=5", "click", "list=9", "batch", "list=12"), delivered)
  }
}
