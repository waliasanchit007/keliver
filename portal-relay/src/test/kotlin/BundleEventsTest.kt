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
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Live device updates: the relay's `GET /bundles/events` stream (BundleEvents.kt). */
class BundleEventsTest {
  private var newest: Int? = 3
  private val events = BundleEvents({ newest }, heartbeatSeconds = 3600, maxListeners = 3)

  @AfterTest fun close() = events.close()

  @Test fun aListenerHearsTheNewestBundleAtOnceAndAfterEachPublish() {
    val phone = ByteArrayOutputStream()
    events.subscribe(phone)
    events.drain()
    assertEquals(BundleEvents.PREAMBLE + BundleEvents.event(3), phone.toString(), "a device that connects after a publish still hears of it")
    newest = 4
    events.announce()
    events.drain()
    assertEquals(BundleEvents.PREAMBLE + BundleEvents.event(3) + BundleEvents.event(4), phone.toString())
    assertEquals("event: bundle\ndata: {\"version\":4}\n\n", BundleEvents.event(4))
  }

  @Test fun anEmptyStoreSaysSo() {
    newest = null
    val phone = ByteArrayOutputStream()
    events.subscribe(phone)
    events.drain()
    assertEquals(BundleEvents.PREAMBLE + "event: bundle\ndata: {\"version\":null}\n\n", phone.toString())
    assertTrue(
      BundleEvents.PREAMBLE.startsWith(":") && BundleEvents.PREAMBLE.endsWith("\n\n") && '\n' !in BundleEvents.PREAMBLE.dropLast(2),
      "the preamble is one SSE comment line, which every client ignores",
    )
  }

  @Test fun aListenerThatWentAwayIsDroppedAndItsConnectionClosed() {
    val gone = object : OutputStream() {
      var fail = false
      override fun write(b: Int) {
        if (fail) throw IOException("broken pipe")
      }
    }
    var closed = 0
    val phone = ByteArrayOutputStream()
    events.subscribe(gone) { closed++ }
    events.subscribe(phone)
    events.drain()
    assertEquals(2, events.listening)
    gone.fail = true
    newest = 5
    events.announce()
    events.drain()
    assertEquals(1, events.listening, "the closed connection is no longer counted as a device listening")
    assertEquals(1, closed, "the connection itself is closed (the exchange), not only its stream")
    assertTrue(phone.toString().endsWith(BundleEvents.event(5)))
  }

  @Test fun aPublishNeverWaitsForAPhoneThatStoppedReading() {
    val stalled = CountDownLatch(1)
    val stuck = object : OutputStream() {
      override fun write(b: Int) {
        stalled.await(10, TimeUnit.SECONDS)
      } // a full send buffer
    }
    events.subscribe(stuck)
    val start = System.nanoTime()
    repeat(3) { events.announce() }
    val tookMillis = (System.nanoTime() - start) / 1_000_000
    assertTrue(tookMillis < 1_000, "announce() returned in $tookMillis ms while a listener was stuck")
    stalled.countDown()
  }

  @Test fun aListenerIsCountedBeforeItsStartRunsAndARefusalNeverStarts() {
    val one = BundleEvents({ 1 }, heartbeatSeconds = 3600, maxListeners = 1)
    try {
      var seenWhileStarting = -1
      var secondWhileStarting: Boolean? = null
      var started = 0
      var refused = 0
      assertTrue(
        one.subscribe(
          ByteArrayOutputStream(),
          start = {
            // This is where an HTTP caller sends its 200: the slot is already taken, so a peer
            // that reads the 200 and connects again cannot be admitted into the same slot.
            seenWhileStarting = one.listening
            secondWhileStarting = one.subscribe(ByteArrayOutputStream(), refused = { refused++ }, start = { started++ })
          },
        ),
      )
      assertEquals(1, seenWhileStarting)
      assertEquals(false, secondWhileStarting)
      assertEquals(1, refused)
      assertEquals(0, started, "a refused listener is never started (no 200)")
      assertEquals(1, one.listening)
      // A start that throws (the exchange is gone) is not counted.
      val e2 = BundleEvents({ 1 }, heartbeatSeconds = 3600, maxListeners = 1)
      assertFalse(e2.subscribe(ByteArrayOutputStream(), start = { throw IOException("gone") }))
      assertEquals(0, e2.listening)
      e2.close()
    } finally {
      one.close()
    }
  }

  @Test fun anErrorFromStartFreesTheSlotAndIsRethrown() {
    val e = BundleEvents({ 1 }, heartbeatSeconds = 3600, maxListeners = 1)
    try {
      val thrown = runCatching { e.subscribe(ByteArrayOutputStream(), start = { throw AssertionError("boom") }) }.exceptionOrNull()
      assertTrue(thrown is AssertionError, "an Error is not swallowed: $thrown")
      assertEquals(0, e.listening, "the slot is freed")
      assertTrue(e.hasRoom())
    } finally {
      e.close()
    }
  }

  @Test fun aRefusalRunsOutsideTheLock() {
    val e = BundleEvents({ 1 }, heartbeatSeconds = 3600, maxListeners = 1)
    try {
      e.subscribe(ByteArrayOutputStream())
      var heldWhileRefusing: Boolean? = null
      assertFalse(e.subscribe(ByteArrayOutputStream(), refused = { heldWhileRefusing = Thread.holdsLock(e) }))
      assertEquals(false, heldWhileRefusing, "the refusal's socket I/O must not hold the lock")
    } finally {
      e.close()
    }
  }

  @Test fun moreDevicesThanTheLimitAreRefused() {
    repeat(3) { events.subscribe(ByteArrayOutputStream()) }
    assertFalse(events.hasRoom())
  }

  @Test fun aStreamStartsWithThePreambleEvenWhenAnAnnouncementWasQueuedFirst() {
    val release = CountDownLatch(1)
    val stuck = object : OutputStream() {
      override fun write(b: Int) {
        release.await(10, TimeUnit.SECONDS)
      } // holds the writer thread
    }
    events.subscribe(stuck)
    events.announce() // queued while the writer is held, before the next phone's first write
    val phone = ByteArrayOutputStream()
    events.subscribe(phone)
    release.countDown()
    events.drain()
    val text = phone.toString()
    assertTrue(text.startsWith(BundleEvents.PREAMBLE), "the first bytes are the preamble: ${text.take(40)}")
    assertEquals(2, events.listening)
  }

  @Test fun aConnectionThatFailsAtOnceIsNotCounted() {
    events.subscribe(object : OutputStream() {
      override fun write(b: Int) = throw IOException("reset")
    })
    events.drain()
    assertEquals(0, events.listening)
  }
}
