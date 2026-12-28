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
package dev.keliver.treehouse.composeui

import androidx.activity.BackEventCompat
import androidx.activity.OnBackPressedDispatcher
import dev.keliver.ui.BackGestureEvent
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A guest changes its back callbacks on its own thread ([guest]), and androidx's dispatcher, which is for the main thread, is changed
 * there only. The dispatcher here is androidx's own; it tells [activity] of each change of "a callback is enabled", on the thread
 * that made it, and another thread than the main one fails the test. The main thread is this test's: what is posted to it waits for [main].
 */
class BackThreadTest {
  private val log = mutableListOf<String>()
  private val mainThread = Thread.currentThread()
  private val posted = ConcurrentLinkedQueue<Runnable>()
  private val strangers = ConcurrentLinkedQueue<String>()
  private val changes = MainThreadChanges(isMainThread = { Thread.currentThread() === mainThread }, post = { posted += it })
  private val activity = OnBackPressedDispatcher(
    fallbackOnBackPressed = { log += "activity" },
    onHasEnabledCallbacksChanged = { if (Thread.currentThread() !== mainThread) strangers += "enabled: $it" },
  )
  private val gate = BackGate(activity.asKeliver(changes) { 1f }, open = true)

  @AfterTest fun noOtherThreadTouchedTheDispatcher() {
    assertEquals(emptyList(), strangers.toList())
  }

  private inner class Guest(private val name: String, enabled: Boolean = true) : OnBackPressedCallback(enabled) {
    override fun handleOnBackPressed() {
      log += "$name pressed"
    }

    override fun handleOnBackStarted(event: BackGestureEvent) {
      log += "$name started"
    }

    override fun handleOnBackProgressed(event: BackGestureEvent) {
      log += "$name moved"
    }

    override fun handleOnBackCancelled() {
      log += "$name cancelled"
    }
  }

  /** [block] on the guest's thread, to its end: it never waits for the main thread, which waits here. */
  private fun <T> guest(block: () -> T): T {
    var result: Result<T>? = null
    thread { result = runCatching(block) }.join(10_000)
    return checkNotNull(result) { "the guest's thread waits for the main thread" }.getOrThrow()
  }

  /** The main thread gets to what was posted to it. */
  private fun main() {
    while (true) (posted.poll() ?: return).run()
  }

  private fun event() = BackEventCompat(0f, 40f, 0f, BackEventCompat.EDGE_LEFT)

  private fun gesture() {
    activity.dispatchOnBackStarted(event())
    activity.dispatchOnBackProgressed(event())
  }

  @Test fun everyChangeReachesTheDispatcherOnTheMainThreadInOrder() {
    val callback = Guest("guest", enabled = false)
    val registration = guest { gate.addCallback(callback) }
    guest { callback.isEnabled = true }
    assertFalse(activity.hasEnabledCallbacks(), "changed before the main thread came to it")
    main()
    assertTrue(activity.hasEnabledCallbacks())
    guest { callback.isEnabled = false }
    main()
    assertFalse(activity.hasEnabledCallbacks())
    guest { callback.isEnabled = true }
    guest { registration.cancel() }
    main()
    assertFalse(activity.hasEnabledCallbacks())
    activity.onBackPressed()
    assertEquals(listOf("activity"), log)
  }

  /** Without the gate too: a callback that is enabled as it is registered. */
  @Test fun anEnabledCallbackIsAddedOnTheMainThread() {
    val platform = activity.asKeliver(changes) { 1f }
    guest { platform.addCallback(Guest("guest")) }
    assertFalse(activity.hasEnabledCallbacks())
    main()
    activity.onBackPressed()
    assertEquals(listOf("guest pressed"), log)
  }

  @Test fun aCallbackRemovedBeforeTheMainThreadAddedItNeverGetsThere() {
    guest { gate.addCallback(Guest("guest")).cancel() }
    main()
    assertFalse(activity.hasEnabledCallbacks())
    activity.onBackPressed()
    assertEquals(listOf("activity"), log)
  }

  /** A closed screen takes no back, though the main thread has yet to hear that it closed. */
  @Test fun aPressAfterTheGuestTookItsCallbackBackGoesToTheActivity() {
    val registration = guest { gate.addCallback(Guest("guest")) }
    main()
    guest { registration.cancel() }
    activity.onBackPressed()
    assertEquals(listOf("activity"), log)
  }

  @Test fun aPressAfterTheGuestDisabledItsCallbackGoesToTheScreenBelow() {
    guest { gate.addCallback(Guest("below")) }
    val top = Guest("top")
    guest { gate.addCallback(top) }
    main()
    guest { top.isEnabled = false }
    activity.onBackPressed()
    activity.onBackPressed()
    assertEquals(listOf("below pressed", "below pressed"), log)
  }

  /** A screen that opened has the back, though the main thread has yet to hear of it. */
  @Test fun aPressAfterANewScreenRegisteredGoesToTheNewScreen() {
    guest { gate.addCallback(Guest("below")) }
    main()
    guest { gate.addCallback(Guest("top")) }
    activity.onBackPressed()
    assertEquals(listOf("top pressed"), log)
  }

  @Test fun aPressAfterAScreenAboveEnabledItsCallbackGoesThere() {
    guest { gate.addCallback(Guest("below")) }
    val top = Guest("top", enabled = false)
    guest { gate.addCallback(top) }
    main()
    guest { top.isEnabled = true }
    activity.onBackPressed()
    assertEquals(listOf("top pressed"), log)
  }

  /** The gesture went to the screen below. It is not told of it, and the back is the new screen's. */
  @Test fun aGestureThatStartsBeforeTheMainThreadHeardOfANewScreenEndsInTheNewScreen() {
    guest { gate.addCallback(Guest("below")) }
    main()
    guest { gate.addCallback(Guest("top")) }
    gesture()
    activity.onBackPressed()
    assertEquals(listOf("top pressed"), log)
    log.clear()
    gesture()
    activity.onBackPressed()
    assertEquals(listOf("top started", "top moved", "top pressed"), log)
  }

  /** As before: a gesture belongs to the screen it began in, whatever opens during it. */
  @Test fun aGestureStaysWithTheScreenItBeganIn() {
    guest { gate.addCallback(Guest("below")) }
    main()
    gesture()
    guest { gate.addCallback(Guest("top")) }
    activity.onBackPressed()
    assertEquals(listOf("below started", "below moved", "below pressed"), log)
  }

  @Test fun aScreenThatClosesDuringItsGestureLeavesTheBackToTheOneBelow() {
    guest { gate.addCallback(Guest("below")) }
    val registration = guest { gate.addCallback(Guest("top")) }
    main()
    gesture()
    guest { registration.cancel() }
    activity.onBackPressed()
    assertEquals(listOf("top started", "top moved", "top cancelled", "below pressed"), log)
  }

  /** The gate closes and opens on the main thread, with the guest's changes still on their way there. */
  @Test fun theGateTakesTheChangesThatWaitAlong() {
    val callback = Guest("guest", enabled = false)
    guest { gate.addCallback(callback) }
    guest { callback.isEnabled = true }
    gate.open = false
    activity.onBackPressed()
    gate.open = true
    activity.onBackPressed()
    main()
    activity.onBackPressed()
    assertEquals(listOf("activity", "guest pressed", "guest pressed"), log)
  }

  @Test fun aMoveToAnotherDispatcherTakesTheChangesThatWaitAlong() {
    val other = OnBackPressedDispatcher { log += "other activity" }
    guest { gate.addCallback(Guest("guest")) }
    gate.moveTo(other.asKeliver(changes) { 1f })
    main()
    assertFalse(activity.hasEnabledCallbacks())
    activity.onBackPressed()
    other.onBackPressed()
    assertEquals(listOf("activity", "guest pressed"), log)
  }

  /** Guest and main thread at once: nothing is lost, no thread waits for the other, and the end is what the guest asked for last. */
  @Test fun manyChangesFromBothThreadsEndAsTheGuestAskedLast() {
    val callbacks = List(20) { Guest("guest $it", enabled = false) }
    var registrations = emptyList<Cancellable>()
    val guest = thread {
      registrations = callbacks.map { gate.addCallback(it) }
      repeat(500) { round -> callbacks.forEach { it.isEnabled = round % 2 == 0 } }
      callbacks.last().isEnabled = true
      registrations.dropLast(1).forEach { it.cancel() }
    }
    while (guest.isAlive) {
      gate.open = !gate.open
      main()
    }
    gate.open = true
    main()
    activity.onBackPressed()
    assertEquals(listOf("guest 19 pressed"), log)
    registrations.last().cancel()
    assertFalse(activity.hasEnabledCallbacks())
  }
}
