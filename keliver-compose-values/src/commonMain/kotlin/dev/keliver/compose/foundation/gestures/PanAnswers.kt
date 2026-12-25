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
package dev.keliver.compose.foundation.gestures

import androidx.compose.ui.geometry.Offset
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * `Modifier.transformable`'s `canPan: (Offset) -> Boolean` as it travels (docs/COMPOSE_GENERATOR_DESIGN.md §49): the host asks it
 * at a touch and must be answered at once, so the guest answers in advance, for every DIRECTION, and sends the answers as bits:
 * - bits 0 to 7: the eight exact directions (right, down-right, down, …: a finger moved along one axis has an exact 0 in the other);
 * - bits 8 to 23: the sixteen sectors of 22.5° between them, asked at their middle, so a test of a sign or of `abs(x) > abs(y)`
 *   is answered exactly;
 * - bit 24: no movement ([Offset.Zero]).
 *
 * [ALWAYS] is what `transformable` without `canPan` sends, and a lambda that says yes everywhere.
 */
@KeliverGeneratedApi
public object PanAnswers {
  public const val ALWAYS: Int = -1

  /**
   * [canPan]'s answers for a movement of one pixel: "may it move this way at all". [onDistance] is told when the answer for some
   * direction is another one for a longer movement, which the bits cannot say.
   */
  public fun ask(canPan: (Offset) -> Boolean, onDistance: () -> Unit = {}): Int {
    var bits = 0
    var byDistance = false
    directions.forEachIndexed { i, direction ->
      val can = canPan(direction)
      if (can) bits = bits or (1 shl i)
      if (canPan(direction * LONG) != can) byDistance = true
    }
    if (byDistance) onDistance()
    return if (bits == ALL) ALWAYS else bits
  }

  /** The answer in [bits] for the movement [pan]. */
  public fun answer(bits: Int, pan: Offset): Boolean = bits and (1 shl bitOf(pan)) != 0

  private const val EXACT = 8
  private const val SECTORS = 16
  private const val ZERO_BIT = EXACT + SECTORS
  private const val ALL = (1 shl (ZERO_BIT + 1)) - 1
  private const val LONG = 40f

  /** By bit. */
  private val directions: List<Offset> =
    listOf(Offset(1f, 0f), Offset(1f, 1f), Offset(0f, 1f), Offset(-1f, 1f), Offset(-1f, 0f), Offset(-1f, -1f), Offset(0f, -1f), Offset(1f, -1f)) +
      List(SECTORS) { i ->
        val angle = (i + 0.5) * 2 * PI / SECTORS
        Offset(cos(angle).toFloat(), sin(angle).toFloat())
      } +
      Offset.Zero

  private fun bitOf(pan: Offset): Int {
    val x = pan.x
    val y = pan.y
    if (x == 0f && y == 0f) return ZERO_BIT
    if (y == 0f) return if (x > 0f) 0 else 4
    if (x == 0f) return if (y > 0f) 2 else 6
    if (abs(x) == abs(y)) return if (y > 0f) (if (x > 0f) 1 else 3) else (if (x > 0f) 7 else 5)
    val turn = atan2(y.toDouble(), x.toDouble()) / (2 * PI)
    return EXACT + ((if (turn < 0) turn + 1 else turn) * SECTORS).toInt().coerceIn(0, SECTORS - 1)
  }
}
