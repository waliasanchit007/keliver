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
import kotlin.test.assertNull

/** NF5 B4a: the host reads the two JSON properties as `core-extras.lock.json` locks their shapes. */
class RevealWireTextTest {
  @Test
  fun noTextIsNothingSaid() {
    assertEquals(emptyList(), RevealWireText.answers(""))
    assertNull(RevealWireText.ack(""))
  }

  @Test
  fun everyAnswerKindIsRead() {
    val text = """[{"t":1,"o":"bind","k":"12"},{"t":2,"o":"noNavigation"},{"t":3,"o":"otherKind"},{"t":4,"o":"cancelled"}]"""
    assertEquals(
      listOf(
        RevealAnswer(1, RevealOutcome.Bind("12")),
        RevealAnswer(2, RevealOutcome.Decline(RevealDecline.NoNavigation)),
        RevealAnswer(3, RevealOutcome.Decline(RevealDecline.OtherKind)),
        RevealAnswer(4, RevealOutcome.Decline(RevealDecline.Cancelled)),
      ),
      RevealWireText.answers(text),
    )
  }

  @Test
  fun theAckCarriesAnEAckPerEntry() {
    assertEquals(RevealAck(4, mapOf("12" to 3, "13" to 2)), RevealWireText.ack("""{"t":4,"e":{"12":3,"13":2}}"""))
    assertEquals(RevealAck(5, emptyMap()), RevealWireText.ack("""{"t":5,"e":{}}"""))
  }

  @Test
  fun anAnswerOfAKindThisHostDoesNotKnowIsDroppedNotGuessed() {
    // A newer guest's outcome is never read as a Bind or as a decline this host knows: the token then times out (I12).
    assertEquals(emptyList(), RevealWireText.answers("""[{"t":1,"o":"somethingNew"},{"t":2,"o":"bind"}]"""))
  }

  @Test
  fun textThatIsNotTheShapeIsNothingSaid() {
    assertEquals(emptyList(), RevealWireText.answers("not json"))
    assertEquals(emptyList(), RevealWireText.answers("""{"t":1}"""))
    assertNull(RevealWireText.ack("not json"))
    assertNull(RevealWireText.ack("[]"))
  }
}
