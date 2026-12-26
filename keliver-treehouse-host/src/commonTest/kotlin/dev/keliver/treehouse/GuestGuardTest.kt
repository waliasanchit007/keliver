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

import app.cash.zipline.QuickJsException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable

/** The arithmetic of [GuestGuard], with a clock of its own. The real engine is in GuestLimitsAppTest. */
class GuestGuardTest {
  private val time = TestTimeSource()
  private val turns = GuestTurns()
  private val told = mutableListOf<Throwable>()

  private fun guard(turnMillis: Long = 1_000, memoryBytes: Long = 256L * 1024 * 1024) =
    GuestGuard(GuestLimits(turnMillis, memoryBytes), turns, time)

  private fun GuestGuard.started() = apply { start { failure -> failureToTell(failure)?.let { told += it } } }

  /** A turn of [millis] of guest code, with a poll each millisecond. True if it was ended. */
  private fun GuestGuard.turnOf(millis: Int): Boolean {
    var ended = false
    turns.run(
      Runnable {
        ended = poll()
        repeat(millis) {
          time += 1.milliseconds
          ended = poll()
        }
      },
    )
    return ended
  }

  @Test
  fun theLimitIsForOneTurnAndNotForManyTogether() {
    val guard = guard().started()
    repeat(10) { assertFalse(guard.turnOf(999)) }
    assertEquals(emptyList(), told)
    assertTrue(guard.turnOf(1_000))
  }

  @Test
  fun aGuestThatWasEndedStaysEndedAndIsToldOnce() {
    val guard = guard().started()
    assertTrue(guard.turnOf(1_000))
    assertTrue(guard.turnOf(0))
    assertEquals(listOf("the screen's code did not answer for 1 s, and was ended"), told.map { it.message })
    assertNull(guard.failureToTell(IllegalStateException("Zipline closed")))
  }

  @Test
  fun aLongPauseCountsForATenthOfTheLimit() {
    val guard = guard()
    turns.run(
      Runnable {
        assertFalse(guard.poll())
        repeat(9) {
          time += 60_000.milliseconds
          assertFalse(guard.poll())
        }
        repeat(99) {
          time += 1.milliseconds
          assertFalse(guard.poll())
        }
        time += 1.milliseconds
        assertTrue(guard.poll())
      },
    )
  }

  @Test
  fun theEnginesExceptionIsKeptAsTheCause() {
    val guard = guard()
    turns.run(
      Runnable {
        guard.poll()
        repeat(1_000) {
          time += 1.milliseconds
          guard.poll()
        }
        val interrupted = IllegalStateException("interrupted")
        val failure = guard.failureToTell(interrupted)
        assertIs<GuestLimitException>(failure)
        assertSame(interrupted, failure.cause)
      },
    )
  }

  @Test
  fun whatFailedBeforeTheSessionStartedIsThrownThen() {
    val guard = guard()
    val failure = IllegalStateException("a timer")
    guard.scopeFailed(failure)
    guard.scopeFailed(IllegalStateException("a consequence"))
    assertSame(failure, assertFailsWith<IllegalStateException> { guard.started() })
    assertSame(failure, guard.failureToTell(failure))
    assertNull(guard.failureToTell(IllegalStateException("Zipline closed")))
  }

  @Test
  fun failuresThatEndNothingAreAllTold() {
    val guard = guard().started()
    val first = IllegalStateException("one")
    val second = IllegalStateException("two")
    assertSame(first, guard.failureToTell(first))
    assertSame(second, guard.failureToTell(second))
  }

  @Test
  fun outOfMemoryNamesTheLimitWhenThereIsOne() {
    val exception = Exception("outer", Exception("InternalError: out of memory"))
    assertContains(guard().failureToTell(exception)?.message.orEmpty(), "needed more memory than its limit of 256 MiB")
    assertSame(exception, guard(memoryBytes = 0).failureToTell(exception))
    // An app's own words are not the engine's.
    val own = Exception("the printer is out of memory")
    assertSame(own, guard().failureToTell(own))
  }

  /** A guest's `throw Error()` has no message either, so none says nothing about the memory. */
  @Test
  fun anErrorWithoutAMessageIsToldAsThat() {
    val exception = QuickJsException("")
    val failure = guard().failureToTell(exception)
    assertEquals("the screen's code failed, and the engine gave no message for it", failure?.message)
    assertSame(exception, failure?.cause)
  }

  /** The host templates' reportReason (BundleIndex.kt) finds its two reasons by these words: change both. */
  @Test
  fun theHostsKnowTheLimitsByTheseWords() {
    val late = guard().started()
    late.turnOf(1_000)
    assertTrue(told.single().message!!.startsWith("the screen's code did not answer for "))
    val memory = listOf(
      guard().failureToTell(QuickJsException("out of memory"))?.message.orEmpty(),
      lostGuard().failureToTell(NullPointerException())?.message.orEmpty(),
      AbandonedEngines.REFUSAL,
    )
    for (message in memory) {
      assertTrue(message.startsWith("the screen's code "), message)
      assertContains(message, "more memory than its limit")
    }
  }

  private val abandoned = AbandonedEngines()

  private fun lostGuard() = GuestGuard(GuestLimits(), turns, exceptionsSkipFrames = true, abandoned = abandoned)

  @Test
  fun anEngineThatAnExceptionLeftUncleanIsNotUsedAgain() {
    val lost = Exception("outer", NullPointerException())
    val guard = lostGuard()
    val scope = Job()
    guard.scope = scope
    val failure = guard.failureToTell(lost)
    assertContains(failure?.message.orEmpty(), "as when it needs more memory than its limit of 256 MiB")
    assertSame(lost, failure?.cause)
    assertTrue(guard.engineIsLost)
    assertTrue(abandoned.any)
    assertTrue(scope.isCancelled)
    assertNull(guard.failureToTell(IllegalStateException("Zipline closed")))
  }

  /** The loader's own failures, and those of the app's bindServices, look the same and say nothing about the engine. */
  @Test
  fun aFailedLoadLosesTheEngineOnlyWhileTheGuestsCodeRuns() {
    val exception = NullPointerException()
    val before = lostGuard()
    assertSame(exception, before.loadFailureToTell(exception))
    assertFalse(before.engineIsLost)
    assertFalse(abandoned.any)

    val during = lostGuard()
    during.guestCodeLoads = true
    assertContains(during.loadFailureToTell(exception)?.message.orEmpty(), "as when it needs more memory")
    assertTrue(during.engineIsLost)
    assertTrue(abandoned.any)
  }

  @Test
  fun aFailureThatWasCaughtIsToldOnlyIfTheEngineIsLostByIt() {
    val guard = lostGuard().started()
    guard.failureCaught(IllegalStateException("an old guest cannot say"))
    assertEquals(emptyList(), told)
    assertFalse(guard.engineIsLost)
    repeat(2) { guard.failureCaught(NullPointerException()) }
    assertTrue(guard.engineIsLost)
    assertContains(told.single().message.orEmpty(), "as when it needs more memory")
  }

  @Test
  fun aNullPointerExceptionIsAnOrdinaryFailureWhereTheEngineCleansUp() {
    val exception = NullPointerException()
    val guard = GuestGuard(GuestLimits(), turns, exceptionsSkipFrames = false, abandoned = abandoned)
    assertSame(exception, guard.failureToTell(exception))
    assertFalse(guard.engineIsLost)
    assertFalse(abandoned.any)
  }

  @Test
  fun aNegativeLimitIsRefused() {
    assertContains(assertFailsWith<IllegalArgumentException> { GuestLimits(turnMillis = -1) }.message.orEmpty(), "0 for no limit")
    assertContains(assertFailsWith<IllegalArgumentException> { GuestLimits(memoryBytes = -1) }.message.orEmpty(), "0 for no limit")
  }
}
