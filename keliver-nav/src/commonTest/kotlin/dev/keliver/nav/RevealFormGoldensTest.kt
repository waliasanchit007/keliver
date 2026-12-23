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

import dev.keliver.compose.formgoldens.FormGoldens
import kotlin.test.Test
import kotlin.test.assertEquals

/** Design §45.3: the reveal's answers and ack against the goldens the generator writes from `forms.goldens.json` (hash in `values.lock.json`). */
class RevealFormGoldensTest {
  @Test fun theAnswersGolden() {
    val answers = listOf(
      RevealAnswer(1, RevealOutcome.Bind("12")),
      RevealAnswer(2, RevealOutcome.Decline(RevealDeclineReason.NoNavigation)),
    )
    assertEquals(FormGoldens.REVEAL_ANSWERS, RevealWireCodec.answers(RevealWire(answers, null)))
  }

  @Test fun theAckGolden() {
    assertEquals(FormGoldens.REVEAL_ACK, RevealWireCodec.ack(RevealWire(emptyList(), RevealAck(4, linkedMapOf("12" to 3, "13" to 2)))))
  }
}
