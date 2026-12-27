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
@file:OptIn(KeliverGeneratedApi::class)

package dev.keliver.compose.wire

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** A host decodes values on one thread and draws on another, and both report into the same [SaidOnce]. */
class SaidOnceThreadsTest {
  private val told = ConcurrentLinkedQueue<String>()
  private val errors = ConcurrentLinkedQueue<Throwable>()

  /** Runs [work] on [THREADS] threads that begin together. */
  private fun together(work: (Int) -> Unit) {
    val start = CyclicBarrier(THREADS)
    val threads = List(THREADS) { n ->
      thread {
        try {
          start.await(10, TimeUnit.SECONDS)
          work(n)
        } catch (e: Throwable) {
          errors += e
        }
      }
    }
    for (t in threads) t.join(10_000)
    assertFalse(threads.any { it.isAlive }, "a thread did not end")
    assertEquals(emptyList(), errors.toList())
  }

  @Test fun theSameReportsFromManyThreadsAreEachToldOnce() {
    repeat(ROUNDS) {
      val said = SaidOnce()
      told.clear()
      together {
        for (i in 0 until 200) {
          said.tell(i, told::add) { "report $i" }
          said.about
        }
      }
      assertEquals(List(200) { "report $it" }.sorted(), told.sorted())
      assertEquals<Set<Any>>((0 until 200).toSet(), said.about)
    }
  }

  @Test fun differentReportsFromManyThreadsStayWithinTheBound() {
    repeat(ROUNDS) {
      val said = SaidOnce()
      told.clear()
      together { n -> for (i in 0 until 100) said.tell("$n $i", told::add) { "report $n $i" } }
      assertEquals(SaidOnce.MOST + 1, told.size)
      assertEquals(SaidOnce.MOST + 1, told.toSet().size)
      assertEquals(1, told.count { "the others are not told" in it })
      assertEquals(SaidOnce.MOST, said.about.size)
    }
  }

  @Test fun clearingWhileOthersReportIsSafe() {
    val said = SaidOnce()
    together { n -> for (i in 0 until 2_000) if (n == 0) said.clear() else said.tell(i, told::add) { "report $i" } }
    said.clear()
    assertEquals(emptySet(), said.about)
    told.clear()
    said.tell(1, told::add) { "again" }
    assertEquals(listOf("again"), told.toList())
  }

  /** An app's sink may be slow, or wait for a thread that reports too: nothing is held while it runs. */
  @Test fun aSinkMayWaitForAnotherThreadThatReports() {
    val said = SaidOnce()
    var ended = false
    said.tell("first", { line ->
      told += line
      val other = thread { said.tell("second", told::add) { "second" } }
      other.join(10_000)
      ended = !other.isAlive
    }) { "first" }
    assertEquals(true, ended, "the other thread waits for the sink")
    assertEquals(listOf("first", "second"), told.toList())
  }

  private companion object {
    const val THREADS = 8
    const val ROUNDS = 50
  }
}
