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
package dev.keliver.compose.core.composeui

import kotlin.test.Test
import kotlin.test.assertEquals

/** Design §46: the state goes to the guest only when it changed, one report at a time, for the bits the guest reads. */
class InteractionReporterTest {
  private val sent = mutableListOf<Int>()
  private val sink: (Int) -> Unit = { sent += it }
  private val reporter = InteractionReporter()

  /** The report as the guest reads it: the word, then the handle. */
  private fun report(bits: Int, handle: Int = 7) = listOf(-1 - bits, handle)

  @Test fun nothingIsSentUntilTheStateChanges() {
    reporter.bind(sink, handle = 7, mask = 1, ack = 0)
    reporter.state(0)
    assertEquals(emptyList(), sent)
    reporter.state(1)
    assertEquals(report(1), sent)
    reporter.state(1)
    assertEquals(report(1), sent)
  }

  @Test fun aGuestThatIsBehindGetsOnlyTheLatestState() {
    reporter.bind(sink, handle = 7, mask = 15, ack = 0)
    reporter.state(1)
    // No acknowledgement: the changes in between are not queued.
    reporter.state(0)
    reporter.state(2)
    reporter.state(9)
    assertEquals(report(1), sent)
    sent.clear()
    reporter.bind(sink, handle = 7, mask = 15, ack = 1)
    assertEquals(report(9), sent)
  }

  @Test fun aChangeThatIsOverBeforeTheAcknowledgementIsDropped() {
    reporter.bind(sink, handle = 7, mask = 1, ack = 0)
    reporter.state(1)
    sent.clear()
    reporter.state(0)
    reporter.state(1)
    reporter.bind(sink, handle = 7, mask = 1, ack = 1)
    assertEquals(emptyList(), sent)
  }

  @Test fun onlyTheBitsTheGuestReadsAreSent() {
    reporter.bind(sink, handle = 7, mask = 1, ack = 0)
    reporter.state(4) // hovered, not read
    assertEquals(emptyList(), sent)
    reporter.state(5)
    assertEquals(report(1), sent)
    sent.clear()
    // The guest starts reading hover: told the state as it is now.
    reporter.bind(sink, handle = 7, mask = 5, ack = 1)
    assertEquals(report(5), sent)
  }

  /** A row that comes back to the screen has a new reporter, and the guest may still hold what the last one said. */
  @Test fun aFirstBindToAGuestThatWasToldSomethingTellsTheStateAsItIs() {
    reporter.bind(sink, handle = 7, mask = 1, ack = 3)
    assertEquals(report(0), sent)
    sent.clear()
    // Acknowledged: nothing more until the state changes.
    reporter.bind(sink, handle = 7, mask = 1, ack = 4)
    assertEquals(emptyList(), sent)
  }

  /** The guest took a report this reporter did not send (the last of a row that left): it is told the state again. */
  @Test fun anAcknowledgementOfAnothersReportTellsAPressedStateAgainOnce() {
    reporter.bind(sink, handle = 7, mask = 3, ack = 0)
    reporter.state(1)
    reporter.bind(sink, handle = 7, mask = 3, ack = 1)
    assertEquals(report(1), sent)
    sent.clear()
    reporter.bind(sink, handle = 7, mask = 3, ack = 2)
    assertEquals(report(1), sent)
    sent.clear()
    reporter.bind(sink, handle = 7, mask = 3, ack = 3)
    assertEquals(emptyList(), sent)
    // Once per state: two reporters of one element (a title drawn twice) never answer each other for ever.
    reporter.bind(sink, handle = 7, mask = 3, ack = 4)
    assertEquals(emptyList(), sent)
  }

  @Test fun anElementThatLeavesIsNoLongerPressedAcknowledgedOrNot() {
    reporter.bind(sink, handle = 7, mask = 1, ack = 0)
    reporter.state(1)
    sent.clear()
    reporter.leave()
    assertEquals(report(0), sent)
    sent.clear()
    reporter.state(1)
    assertEquals(emptyList(), sent)
    // Nothing to take back: nothing is sent.
    val quiet = InteractionReporter()
    quiet.bind(sink, handle = 7, mask = 1, ack = 0)
    quiet.leave()
    assertEquals(emptyList(), sent)
  }

  @Test fun aNewHandleIsToldTheStateAgain() {
    reporter.bind(sink, handle = 7, mask = 1, ack = 0)
    reporter.state(1)
    reporter.state(0)
    sent.clear()
    reporter.bind(sink, handle = 9, mask = 1, ack = 0)
    assertEquals(report(0, handle = 9), sent)
  }
}
