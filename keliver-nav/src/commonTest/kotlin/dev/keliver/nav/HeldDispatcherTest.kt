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
package dev.keliver.nav

import dev.keliver.nav.entry.HeldDispatcher
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/** T1: the per-composition queue of held effects, and R-release's arming (docs/nf5-b2/DESIGN.md 4.2). */
class HeldDispatcherTest {
  /** The guest's thread, as a queue the test drains. */
  private class Queue : CoroutineDispatcher() {
    val tasks = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      tasks.addLast(block)
    }

    fun drain() {
      while (tasks.isNotEmpty()) tasks.removeFirst().run()
    }
  }

  private val ran = mutableListOf<String>()

  private fun HeldDispatcher.post(name: String) = dispatch(EmptyCoroutineContext, Runnable { ran += name })

  @Test
  fun aNewDispatcherHoldsEveryTask() {
    val queue = Queue()
    val held = HeldDispatcher(queue)
    held.post("a")
    held.post("b")
    queue.drain()
    assertEquals(emptyList(), ran)
    assertEquals(2, held.heldTasks)
    assertTrue(held.held)
  }

  @Test
  fun releaseHandsTheTasksOnInOrderAndLaterOnesStraightThrough() {
    val queue = Queue()
    val held = HeldDispatcher(queue)
    held.post("a")
    held.post("b")
    held.release()
    held.post("c")
    queue.drain()
    assertEquals(listOf("a", "b", "c"), ran)
    assertFalse(held.held)
    assertEquals(0, held.heldTasks)
  }

  @Test
  fun anArmedReleaseWaitsForTheCompositionsAppliedRecomposition() {
    val queue = Queue()
    val held = HeldDispatcher(queue)
    held.post("a")
    held.arm() // the bind's snapshot write
    queue.drain()
    assertEquals(emptyList(), ran, "armed is not released: the click's task starts nothing")
    held.releaseIfArmed() // the SideEffect after the recomposition applied
    queue.drain()
    assertEquals(listOf("a"), ran)
    assertFalse(held.armed)
  }

  @Test
  fun releaseIfArmedWithoutAnArmDoesNothing() {
    val queue = Queue()
    val held = HeldDispatcher(queue)
    held.post("a")
    held.releaseIfArmed()
    queue.drain()
    assertEquals(emptyList(), ran)
  }

  @Test
  fun holdAgainHoldsAndDisarms() {
    val queue = Queue()
    val held = HeldDispatcher(queue)
    held.release()
    held.arm()
    held.hold() // the park, in the pop's task
    held.post("a")
    held.releaseIfArmed()
    queue.drain()
    assertEquals(emptyList(), ran)
    assertTrue(held.held)
  }

  @Test
  fun anUnconfinedDelegateRunsReleasedTasksWhereTheyAre() {
    // `Dispatchers.Unconfined` throws if asked to dispatch; it must be asked whether dispatch is needed.
    val unconfined = object : CoroutineDispatcher() {
      override fun isDispatchNeeded(context: CoroutineContext): Boolean = false

      override fun dispatch(context: CoroutineContext, block: Runnable) = throw UnsupportedOperationException("dispatch")
    }
    val held = HeldDispatcher(unconfined)
    assertTrue(held.isDispatchNeeded(EmptyCoroutineContext), "held: queued")
    held.post("a")
    held.release()
    assertEquals(listOf("a"), ran)
    assertFalse(held.isDispatchNeeded(EmptyCoroutineContext), "released: the delegate runs it inline")
  }

  @Test
  fun everyDispatcherHasItsOwnQueue() {
    val queue = Queue()
    val one = HeldDispatcher(queue)
    val two = HeldDispatcher(queue)
    one.post("one")
    two.post("two")
    one.release()
    queue.drain()
    assertEquals(listOf("one"), ran)
    two.release()
    queue.drain()
    assertEquals(listOf("one", "two"), ran)
  }

  /** A delegate with a Delay on VIRTUAL time: what a test scheduler is (a timer is a task at a time). */
  @OptIn(InternalCoroutinesApi::class)
  private class Clock :
    CoroutineDispatcher(),
    Delay {
    val tasks = ArrayDeque<Runnable>()
    private val timers = mutableListOf<Pair<Long, Runnable>>()
    var now = 0L
    val pendingTimers: Int get() = timers.size

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      tasks.addLast(block)
    }

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
      // What kotlinx's own dispatchers do: resume UNdispatched. HeldDispatcher must not forward to this.
      val handle = invokeOnTimeout(timeMillis, Runnable { with(continuation) { resumeUndispatched(Unit) } }, continuation.context)
      continuation.invokeOnCancellation { handle.dispose() }
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
      val entry = now + timeMillis to block
      timers += entry
      return DisposableHandle { timers.remove(entry) }
    }

    fun advance(millis: Long) {
      now += millis
      val due = timers.filter { it.first <= now }
      timers.removeAll(due)
      due.forEach { it.second.run() }
      drain()
    }

    fun drain() {
      while (tasks.isNotEmpty()) tasks.removeFirst().run()
    }
  }

  @Test
  fun aDelayInAHeldEffectDoesNotRunBeforeTheBind() {
    val clock = Clock()
    val held = HeldDispatcher(clock)
    val scope = CoroutineScope(held + Job())
    scope.launch {
      ran += "start"
      delay(300)
      ran += "after"
    }
    clock.drain()
    clock.advance(1000)
    assertEquals(emptyList(), ran, "held: not even the start, and no timer yet")
    assertEquals(0, clock.pendingTimers)
    held.release()
    clock.drain()
    assertEquals(listOf("start"), ran)
    assertEquals(1, clock.pendingTimers)
    clock.advance(299)
    assertEquals(listOf("start"), ran, "virtual time: 299 ms is not 300")
    clock.advance(1)
    assertEquals(listOf("start", "after"), ran)
  }

  @Test
  fun aDelayThatEndsWhileHeldResumesThroughTheHold() {
    val clock = Clock()
    val held = HeldDispatcher(clock)
    val scope = CoroutineScope(held + Job())
    held.release()
    scope.launch {
      delay(300)
      ran += "after"
    }
    clock.drain()
    assertEquals(1, clock.pendingTimers)
    held.hold() // the park
    clock.advance(500)
    assertEquals(emptyList(), ran, "the timer fired, and the resumption waits for the release (not resumeUndispatched)")
    assertEquals(1, held.heldTasks)
    held.release()
    clock.drain()
    assertEquals(listOf("after"), ran)
  }

  @Test
  fun aParkThatCancelsTheEffectClearsItsTimer() {
    val clock = Clock()
    val held = HeldDispatcher(clock)
    val job = Job()
    val scope = CoroutineScope(held + job)
    held.release()
    scope.launch { delay(300) }
    clock.drain()
    assertEquals(1, clock.pendingTimers)
    job.cancel()
    clock.drain()
    assertEquals(0, clock.pendingTimers, "the cancellation at the park disposed the timer")
  }

  @Test
  fun withoutADelayInTheDelegateTheDefaultDelayIsUsed() = runTest {
    val held = HeldDispatcher(Dispatchers.Unconfined)
    val done = CompletableDeferred<Unit>()
    held.release()
    CoroutineScope(held + Job()).launch {
      delay(20)
      done.complete(Unit)
    }
    withContext(Dispatchers.Default) { withTimeout(10_000) { done.await() } }
  }
}
