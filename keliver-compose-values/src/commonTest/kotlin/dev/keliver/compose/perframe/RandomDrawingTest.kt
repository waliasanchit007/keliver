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
package dev.keliver.compose.perframe

import dev.keliver.compose.animation.core.AnimationMismatches
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** [RandomDrawing], the same few hundred on every run. RandomDrawingLongTest takes as many as it is asked for. */
class RandomDrawingTest {
  private val clockBefore = PerFrameBudget.clock

  @AfterTest fun restore() {
    PerFrameBudget.clock = clockBefore
    DrawingBudget.perFrame = DrawingBudget.PER_FRAME
    AnimationMismatches.sink = { println("keliver-compose: $it") }
    AnimationMismatches.reset()
  }

  @Test fun everyDrawingIsRightOrRefusedAloud() {
    val (wrong, counts) = RandomDrawing.play(1..300)
    println(counts)
    assertEquals(emptyList(), wrong, counts)
  }
}
