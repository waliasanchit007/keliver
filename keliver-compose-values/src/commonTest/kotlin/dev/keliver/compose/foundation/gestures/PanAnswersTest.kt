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

package dev.keliver.compose.foundation.gestures

import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

/** `canPan`'s answers, asked in advance (design §49): the host's answer for a movement is the lambda's own. */
class PanAnswersTest {
  /** Movements along the axes and the diagonals, and between them, from a fraction of a pixel to a fast finger's frame. */
  private val pans = buildList {
    for (x in -24..24) for (y in -24..24) for (scale in listOf(0.13f, 1f, 7.5f)) add(Offset(x * scale, y * scale))
  }

  @Test fun theAnswerForAMovementIsTheLambdasOwn() {
    val lambdas: Map<String, (Offset) -> Boolean> = mapOf(
      "true" to { true },
      "false" to { false },
      "it.x > 0f" to { it.x > 0f },
      "it.x < 0f" to { it.x < 0f },
      "it.y >= 0f" to { it.y >= 0f },
      "it.x != 0f" to { it.x != 0f },
      "abs(it.x) > abs(it.y)" to { abs(it.x) > abs(it.y) },
      "abs(it.y) >= abs(it.x)" to { abs(it.y) >= abs(it.x) },
      "it.x > 0f && it.y < 0f" to { it.x > 0f && it.y < 0f },
    )
    for ((name, lambda) in lambdas) {
      var byDistance = false
      val bits = PanAnswers.ask(lambda) { byDistance = true }
      for (pan in pans) assertEquals(lambda(pan), PanAnswers.answer(bits, pan), "{ $name } for $pan")
      assertEquals(false, byDistance, "{ $name } does not depend on the distance")
    }
  }

  @Test fun alwaysIsOneValue() {
    assertEquals(PanAnswers.ALWAYS, PanAnswers.ask({ true }))
    assertEquals(0, PanAnswers.ask({ false }))
    for (pan in pans) assertEquals(true, PanAnswers.answer(PanAnswers.ALWAYS, pan))
  }

  /** `abs(offset.x + it.x) <= limit` at the limit: the answer is whether it may move that way at all, and the difference is told. */
  @Test fun aLambdaThatDependsOnTheDistanceAnswersForOnePixelAndSaysSo() {
    var told = 0
    val atTheEdge = 100f
    val bits = PanAnswers.ask({ abs(atTheEdge + it.x) <= 100f }) { told++ }
    assertEquals(false, PanAnswers.answer(bits, Offset(12f, 0f)))
    assertEquals(true, PanAnswers.answer(bits, Offset(-12f, 0f)))
    assertEquals(0, told, "at the edge every distance has the same answer")
    PanAnswers.ask({ it.getDistance() > 20f }) { told++ }
    assertEquals(1, told)
  }
}
