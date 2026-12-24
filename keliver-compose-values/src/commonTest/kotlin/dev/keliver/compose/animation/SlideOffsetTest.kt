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

package dev.keliver.compose.animation

import dev.keliver.compose.ui.unit.IntOffset
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json

/** A slide's offset lambda as the line `k * size + c` that travels (design §48): the line gives what the lambda gives, or the lambda is refused. */
class SlideOffsetTest {
  /** Through the text, as the host reads it. */
  private fun travelled(offset: (Int) -> Int): SlideOffset =
    SlideOffset.fromJson(Json.parseToJsonElement(slideOffset("the lambda", signed = true, offset).toJson().toString()))

  @Test fun aLineGivesWhatItsLambdaGivesForEverySize() {
    val lambdas: Map<String, (Int) -> Int> = mapOf(
      "it" to { it },
      "-it" to { -it },
      "it / 2" to { it / 2 },
      "-it / 2" to { -it / 2 },
      "it / 3" to { it / 3 },
      "it * 2 / 3" to { it * 2 / 3 },
      "it * 7 / 9 - 13" to { it * 7 / 9 - 13 },
      "2 * it" to { 2 * it },
      "it + 40" to { it + 40 },
      "-it / 10 - 20" to { -it / 10 - 20 },
      "200" to { 200 },
      "0" to { 0 },
    )
    for ((name, lambda) in lambdas) {
      val line = travelled(lambda)
      for (size in -6_000..6_000) assertEquals(lambda(size), line.at(size), "{ $name } for $size")
    }
  }

  /** A `Float` factor: exact where `Float` is one (the JVM, native); on JS its last bit differs, which moves a slide's end by 1 px at most. */
  @Test fun aLineOfAFloatFactorGivesWhatItsLambdaGives() {
    val lambdas: Map<String, (Int) -> Int> = mapOf(
      "(it * 0.3f).toInt()" to { (it * 0.3f).toInt() },
      "(it * 0.29f).toInt() + 7" to { (it * 0.29f).toInt() + 7 },
      "(it * 0.618f).roundToInt()" to { (it * 0.618f).roundToInt() },
      "-(it * 0.25f).roundToInt()" to { -(it * 0.25f).roundToInt() },
      "(it * 0.1f + 20).toInt()" to { (it * 0.1f + 20).toInt() },
      "(it * 0.57).toInt()" to { (it * 0.57).toInt() },
      "(it * 1.2345f).toInt()" to { (it * 1.2345f).toInt() },
    )
    for ((name, lambda) in lambdas) {
      val line = travelled(lambda)
      val wrong = (0..6_000).filter { abs(lambda(it) - line.at(it)) > 1 }
      assertEquals(emptyList(), wrong, "{ $name }")
      val off = (0..6_000).count { lambda(it) != line.at(it) }
      assertTrue(off <= 60, "{ $name }: $off sizes of 6000 are 1 px off")
    }
  }

  @Test fun theWireIsAFactorAndAConstantAndAModeOnlyWhenItIsNotIntegerArithmetic() {
    assertEquals("[-0.5,0]", slideOffset("x") { -it / 2 }.toJson().toString())
    assertEquals("[1,40]", slideOffset("x") { it + 40 }.toJson().toString())
    assertEquals("[0,200]", slideOffset("x") { 200 }.toJson().toString())
  }

  /** Never a wrong slide: what is not a line is an error that names the lambda, what it gave, and what to write. */
  @Test fun aLambdaThatIsNotALineIsRefusedWithTheReason() {
    val lambdas: Map<String, (Int) -> Int> = mapOf(
      "minOf(it, 300)" to { minOf(it, 300) },
      "it.coerceAtLeast(700)" to { it.coerceAtLeast(700) },
      "if (it > 1000) it else 0" to { if (it > 1000) it else 0 },
      "it * it / 1000" to { it * it / 1000 },
      "it / 3 * 3" to { it / 3 * 3 },
      "it / 2 * 2" to { it / 2 * 2 },
      "it % 7" to { it % 7 },
      "50 * it" to { 50 * it },
    )
    for ((name, lambda) in lambdas) {
      val e = assertFailsWith<IllegalArgumentException>("{ $name }") { slideInHorizontally(initialOffsetX = lambda) }
      val message = e.message.orEmpty()
      assertTrue("slideInHorizontally's initialOffsetX is not of the form `k * size + c`" in message, message)
      assertTrue(" for 1080" in message && "{ -it / 2 }" in message, message)
    }
  }

  @Test fun aLambdaThatThrowsIsRefusedWithItsReason() {
    val e = assertFailsWith<IllegalArgumentException> { slideOutHorizontally { check(it > 5) { "too small" }.let { 1 } } }
    assertTrue("throws for a size of 1 px" in e.message.orEmpty() && "too small" in e.message.orEmpty(), e.message)
  }

  @Test fun anAxisThatDependsOnTheOtherIsRefused() {
    val e = assertFailsWith<IllegalArgumentException> { slideIn { IntOffset(it.height, 0) } }
    assertTrue("slideIn's initialOffset's x (as a line of the width)" in e.message.orEmpty(), e.message)
  }

  @Test fun aLineThisHostDoesNotKnowIsNotRead() {
    for (text in listOf("[0.5]", "[0.5,0,3]", "[0.5,0,99]", "[0.5,0,0,1]", "[1e9,0]", "\"half\"", "{\"k\":1}", "[null,0]")) {
      assertFailsWith<RuntimeException>(text) { SlideOffset.fromJson(Json.parseToJsonElement(text)) }
    }
  }

  /** The default offsets of the vertical slides are sent as they were in version 1. */
  @Test fun theDefaultVerticalSlidesAreUnchangedOnTheWire() {
    assertEquals(listOf("slideInVertically", "slideOutVertically"), (slideInVertically().parts + slideOutVertically().parts).map { it.toString().substringAfter("{\"").substringBefore('"') })
  }
}
