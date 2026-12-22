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
@file:OptIn(ExperimentalKeliverNavKindApi::class)

package dev.keliver.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * NF5 B4a: the text of the container's `revealAnswers` and `revealAck`, in the shapes `core-extras.lock.json` locks. The
 * literals below are the host's too (`RevealWireTextTest` in keliver-compose-core-composeui reads these same strings), so a
 * change on one side fails on the other.
 */
class RevealWireCodecTest {
  private val none = RevealWire(emptyList(), null)

  @Test
  fun aGuestWithNothingToSaySendsEmptyTextForBoth() {
    assertEquals("", RevealWireCodec.answers(none))
    assertEquals("", RevealWireCodec.ack(none))
    val text = RevealWireCodec.text(none)
    assertEquals("", text.answers)
    assertEquals("", text.ack)
  }

  @Test
  fun everyAnswerKindIsWrittenAsTheLockedShapeSays() {
    val wire = RevealWire(
      listOf(
        RevealAnswer(1, RevealOutcome.Bind("12")),
        RevealAnswer(2, RevealOutcome.Decline(RevealDeclineReason.NoNavigation)),
        RevealAnswer(3, RevealOutcome.Decline(RevealDeclineReason.OtherKind)),
        RevealAnswer(4, RevealOutcome.Decline(RevealDeclineReason.Cancelled)),
      ),
      null,
    )
    assertEquals(
      """[{"t":1,"o":"bind","k":"12"},{"t":2,"o":"noNavigation"},{"t":3,"o":"otherKind"},{"t":4,"o":"cancelled"}]""",
      RevealWireCodec.answers(wire),
    )
  }

  @Test
  fun theAckListsEachEntrysEAck() {
    assertEquals("""{"t":4,"e":{"12":3,"13":2}}""", RevealWireCodec.ack(RevealWire(emptyList(), RevealAck(4, linkedMapOf("12" to 3, "13" to 2)))))
    assertEquals("""{"t":5,"e":{}}""", RevealWireCodec.ack(RevealWire(emptyList(), RevealAck(5, emptyMap()))))
  }

  @Test
  fun anEntryKeyIsEscapedSoTheTextStaysJson() {
    val key = "a\"b\\c\n"
    assertEquals("""[{"t":1,"o":"bind","k":"a\"b\\c\u000a"}]""", RevealWireCodec.answers(RevealWire(listOf(RevealAnswer(1, RevealOutcome.Bind(key))), null)))
  }

  @Test
  fun theWireValueIsComparedByItsTextSoAnUnchangedWireIsNotResent() {
    val a = RevealWireCodec.text(RevealWire(listOf(RevealAnswer(1, RevealOutcome.Bind("2"))), null))
    val b = RevealWireCodec.text(RevealWire(listOf(RevealAnswer(1, RevealOutcome.Bind("2"))), null))
    assertEquals(a, b)
    assertEquals(a.hashCode(), b.hashCode())
    assertNotEquals(a, RevealWireCodec.text(RevealWire(listOf(RevealAnswer(2, RevealOutcome.Bind("2"))), null)))
  }
}
