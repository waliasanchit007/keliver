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
  fun anAnswerOfAKindThisHostDoesNotKnowIsADeclineThatEndsAtOnceNotAGuess() {
    // A newer guest's outcome is never read as a Bind; it is a decline that ends the reveal at once, not an inert shell to REVEAL_LIMIT.
    assertEquals(
      listOf(
        RevealAnswer(1, RevealOutcome.Decline(RevealDecline.Unknown)),
        RevealAnswer(2, RevealOutcome.Decline(RevealDecline.Unknown)),
        RevealAnswer(3, RevealOutcome.Decline(RevealDecline.Unknown)),
      ),
      RevealWireText.answers("""[{"t":1,"o":"somethingNew"},{"t":2,"o":"bind"},{"t":3}]"""),
    )
  }

  @Test
  fun theContainerParsesEachTextOnceInTheSetterNotOnEveryRead() {
    val container = ComposeUiExtraRetained()
    val before = RevealWireText.parses
    container.revealAnswers("""[{"t":1,"o":"bind","k":"5"}]""")
    container.revealAck("""{"t":1,"e":{"5":2}}""")
    assertEquals(before + 2, RevealWireText.parses, "one parse per text set")
    repeat(100) {
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Bind("5"))), container.revealAnswers)
      assertEquals(RevealAck(1, mapOf("5" to 2)), container.revealAck)
    }
    assertEquals(before + 2, RevealWireText.parses, "100 reads of each parsed nothing")
  }

  @Test
  fun unknownKeysAreIgnored() {
    assertEquals(
      listOf(RevealAnswer(1, RevealOutcome.Bind("5"))),
      RevealWireText.answers("""[{"t":1,"o":"bind","k":"5","later":{"x":[1]}}]"""),
    )
    assertEquals(RevealAck(2, mapOf("5" to 3)), RevealWireText.ack("""{"t":2,"e":{"5":3},"later":[1,2]}"""))
  }

  @Test
  fun anObjectOrAnArrayWhereAValueBelongsIsNothingSaidAndNeverThrows() {
    assertEquals(emptyList(), RevealWireText.answers("""[{"t":{}}]"""))
    assertEquals(emptyList(), RevealWireText.answers("""[{"t":[1]}]"""))
    assertEquals(
      listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDecline.Unknown))),
      RevealWireText.answers("""[{"t":1,"o":{"x":1}},{"t":2,"o":"bind"},{"t":{},"o":"noNavigation"}]""").take(1),
    )
    assertEquals(
      listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDecline.Unknown))),
      RevealWireText.answers("""[{"t":1,"o":"bind","k":{"a":1}}]"""),
    )
    assertNull(RevealWireText.ack("""{"t":{}}"""))
    assertNull(RevealWireText.ack("""{"t":[]}"""))
    assertEquals(RevealAck(1, emptyMap()), RevealWireText.ack("""{"t":1,"e":{"a":[],"b":{}}}"""))
    assertEquals(RevealAck(1, emptyMap()), RevealWireText.ack("""{"t":1,"e":[1]}"""))
    assertEquals(RevealAck(1, mapOf("c" to 2)), RevealWireText.ack("""{"t":1,"e":{"a":[],"c":2}}"""))
  }

  @Test
  fun aWrongTypeIsNothingSaid() {
    assertEquals(emptyList(), RevealWireText.answers("""[{"t":"x","o":"noNavigation"}]"""))
    assertEquals(emptyList(), RevealWireText.answers("""[{"t":1.5,"o":"noNavigation"}]"""))
    assertEquals(emptyList(), RevealWireText.answers("""[{"t":null,"o":"noNavigation"}]"""))
    assertEquals(emptyList(), RevealWireText.answers("""[1,"a",null,[]]"""))
    assertNull(RevealWireText.ack("""{"t":"x"}"""))
    assertNull(RevealWireText.ack("""{"t":null}"""))
    assertNull(RevealWireText.ack("5"))
    assertNull(RevealWireText.ack("\"text\""))
  }

  @Test
  fun aTruncatedTextIsNothingSaid() {
    assertEquals(emptyList(), RevealWireText.answers("""[{"t":1,"o":"bind","k":"1""""))
    assertEquals(emptyList(), RevealWireText.answers("""[{"t":1,"""))
    assertNull(RevealWireText.ack("""{"t":1,"e":{"12":"""))
    assertNull(RevealWireText.ack("{"))
  }

  @Test
  fun anEmptyArrayAndANumberTooLargeAreNothingSaid() {
    assertEquals(emptyList(), RevealWireText.answers("[]"))
    assertEquals(emptyList(), RevealWireText.answers("""[{"t":99999999999,"o":"noNavigation"}]"""))
    assertNull(RevealWireText.ack("""{"t":99999999999}"""))
    assertEquals(RevealAck(1, emptyMap()), RevealWireText.ack("""{"t":1,"e":{"a":99999999999}}"""))
  }

  @Test
  fun textThatIsNotTheShapeIsNothingSaid() {
    assertEquals(emptyList(), RevealWireText.answers("not json"))
    assertEquals(emptyList(), RevealWireText.answers("""{"t":1}"""))
    assertNull(RevealWireText.ack("not json"))
    assertNull(RevealWireText.ack("[]"))
  }
}
