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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable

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
}
