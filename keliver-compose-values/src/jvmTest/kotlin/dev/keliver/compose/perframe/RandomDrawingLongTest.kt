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
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** [RandomDrawing] with the seeds named in this module's `build/random-drawings.txt` (`1..5000`; run with `--rerun`); nothing without it. */
class RandomDrawingLongTest {
  private val clockBefore = PerFrameBudget.clock

  @AfterTest fun restore() {
    PerFrameBudget.clock = clockBefore
    DrawingBudget.perFrame = DrawingBudget.PER_FRAME
    AnimationMismatches.sink = { println("keliver-compose: $it") }
    AnimationMismatches.reset()
  }

  @Test fun asManyAsAskedFor() {
    val seeds = File("build/random-drawings.txt").takeIf { it.exists() }?.readText() ?: return
    val (first, last) = seeds.trim().split("..").map { it.toInt() }
    val (wrong, counts) = RandomDrawing.play(first..last)
    println(counts)
    println(wrong.joinToString("\n"))
    assertEquals(0, wrong.size, counts)
  }
}
