/*
 * Copyright (C) 2027 Keliver contributors.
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

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/** A moving drawing is checked along the way its colour takes (docs/MOVING_DRAWINGS.md): the guest's reckoning of it is Compose's. */
class MovingDrawingColorTest {
  // Internal to the guest's module.
  private val mixed = Class.forName("dev.keliver.compose.perframe.MovingDrawingKt")
    .getMethod("mixed", DoubleArray::class.java, DoubleArray::class.java, Double::class.java)

  private fun Color.channels() = doubleArrayOf(alpha.toDouble(), red.toDouble(), green.toDouble(), blue.toDouble())

  @Test fun theGuestKnowsTheWayOfAColour() {
    val random = Random(1)
    val named = listOf(Color.Red to Color.Blue, Color.Black to Color.White, Color.Yellow to Color.Transparent, Color.Green to Color.Magenta)
    val pairs = named + List(200) { Color(random.nextInt()) to Color(random.nextInt()) }
    for ((a, b) in pairs) {
      for (i in 0..16) {
        val own = mixed.invoke(null, a.channels(), b.channels(), i / 16.0) as DoubleArray
        val compose = lerp(a, b, i / 16f).channels()
        // Compose keeps half floats on the way; a guest's colour has 8 bits for a channel.
        for (c in 0..3) assertTrue(abs(own[c] - compose[c]) < 1.0 / 255, "$a to $b at $i/16, channel $c: ${own[c]} and ${compose[c]}")
      }
    }
  }
}
