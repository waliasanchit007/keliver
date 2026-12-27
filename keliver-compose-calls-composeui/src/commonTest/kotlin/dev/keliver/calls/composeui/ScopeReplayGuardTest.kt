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
package dev.keliver.calls.composeui

import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Review of #576 (items 3 and 4): a failed command is remembered by identity, and a cancellation is not swallowed. */
class ScopeReplayGuardTest {
  private val reports = mutableListOf<String>()
  private val sinkBefore = ScopeReplayMismatches.sink

  @BeforeTest fun start() {
    ScopeReplayMismatches.reset()
    ScopeReplayMismatches.sink = { reports += it }
  }

  @AfterTest fun end() {
    ScopeReplayMismatches.sink = sinkBefore
    ScopeReplayMismatches.reset()
  }

  private fun command(tag: Int) = buildJsonObject { put("c", tag) }

  @Test fun aCommandThatFailedIsNotTriedAgainWhileItIsTheSameObject() {
    val bad = command(7)
    var tries = 0
    repeat(5) {
      ScopeReplayMismatches.guarded("DrawScope", bad) {
        tries++
        decoding { error("cannot decode") }
      }
    }
    assertEquals(1, tries, "the same failed command is decoded once, not on every frame")
    assertEquals(1, reports.size, "and reported once")
    // The same text as another object (a block recorded again) is tried afresh.
    ScopeReplayMismatches.guarded("DrawScope", command(7)) {
      tries++
      decoding { error("cannot decode") }
    }
    assertEquals(2, tries)
    // A command that did not fail is always run.
    var ran = 0
    val good = command(8)
    repeat(3) { ScopeReplayMismatches.guarded("DrawScope", good) { ran++ } }
    assertEquals(3, ran)
  }

  @Test fun onlyTheLastFewFailuresAreRemembered() {
    val first = command(1)
    ScopeReplayMismatches.guarded("DrawScope", first) { decoding { error("x") } }
    repeat(ScopeReplayMismatches.REMEMBERED) { ScopeReplayMismatches.guarded("DrawScope", command(100 + it)) { decoding { error("x") } } }
    var tries = 0
    ScopeReplayMismatches.guarded("DrawScope", first) { tries++ }
    assertEquals(1, tries, "the oldest failure fell out of the bounded memory")
  }

  @Test fun aFailureOfTheDrawingItselfIsTriedAgainAndReportedOnce() {
    val command = command(5)
    var tries = 0
    repeat(3) {
      ScopeReplayMismatches.guarded("DrawScope", command) {
        tries++
        error("too large for this frame")
      }
    }
    assertEquals(3, tries)
    assertEquals(1, reports.size)
  }

  /** A report can reach the log of a release app: neither the error's message, which can quote the text, nor a tag that is no number. */
  @Test fun aReportQuotesNothingOfTheCommand() {
    val drawn = buildJsonObject { put("c", 7) }
    ScopeReplayMismatches.guarded("DrawScope", drawn) { decoding { error("cannot read 'drawn text'") } }
    val odd = buildJsonObject { put("c", "drawn text") }
    ScopeReplayMismatches.guarded("DrawScope", odd) { decoding { error("cannot read") } }
    assertEquals(2, reports.size, "$reports")
    assertEquals(true, "command 7 " in reports[0] && "IllegalStateException" in reports[0], reports[0])
    assertEquals(true, reports.none { "drawn text" in it }, "$reports")
  }

  @Test fun aCancellationIsRethrownNotSwallowed() {
    assertFailsWith<CancellationException> {
      ScopeReplayMismatches.guarded("DrawScope", command(9)) { throw CancellationException("cancelled") }
    }
    assertEquals(emptyList(), reports, "a cancellation is not a command this host cannot decode")
  }
}
