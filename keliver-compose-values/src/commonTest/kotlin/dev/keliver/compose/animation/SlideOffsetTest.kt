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
      // What is left of a size after a part of it: rounded away from zero, where a division rounds to it.
      "it - it / 4" to { it - it / 4 },
      "it / 4 - it" to { it / 4 - it },
      "it - it / 3 + 8" to { it - it / 3 + 8 },
      "it - it * 30 / 100" to { it - it * 30 / 100 },
    )
    for ((name, lambda) in lambdas) {
      val line = travelled(lambda)
      for (size in -6_000..6_000) assertEquals(lambda(size), line.at(size), "{ $name } for $size")
    }
  }

  /** A percentage is multiplied before it is divided, so its product leaves an `Int` long before the lambda leaves the screen. */
  @Test fun everyPercentGivesWhatItsLambdaGivesForEverySize() {
    for (percent in 1..200) {
      for ((name, lambda) in mapOf<String, (Int) -> Int>("it * $percent / 100" to { it * percent / 100 }, "-it * $percent / 100" to { -it * percent / 100 })) {
        val line = travelled(lambda)
        for (size in -4_000..4_000) assertEquals(lambda(size), line.at(size), "{ $name } for $size")
      }
    }
  }

  @Test fun aLargeFactorBeforeTheDivisionGivesWhatItsLambdaGives() {
    val lambdas: Map<String, (Int) -> Int> = mapOf(
      "it * 333 / 1000" to { it * 333 / 1000 },
      "it * 618 / 1000 + 5" to { it * 618 / 1000 + 5 },
      "it * 1234 / 10000" to { it * 1234 / 10_000 },
      "it * 25000 / 100000" to { it * 25_000 / 100_000 },
      "it * 16 * 9 / 160" to { it * 16 * 9 / 160 },
      "(it * 30 / 100f).toInt()" to { (it * 30 / 100f).toInt() },
    )
    for ((name, lambda) in lambdas) {
      val line = travelled(lambda)
      for (size in 0..6_000) assertTrue(abs(lambda(size) - line.at(size)) <= if (name.startsWith("(")) 1 else 0, "{ $name } for $size: ${lambda(size)}, not ${line.at(size)}")
    }
  }

  /** A recomposition makes the transition again: the same lambda is asked only whether it still gives what it gave. */
  @Test fun theSameLambdaIsNotFittedAgainUntilItsAnswersChange() {
    var calls = 0
    var parts = 2
    val lambda: (Int) -> Int = {
      calls++
      it / parts
    }
    val first = slideOffset("x", offset = lambda).toJson().toString()
    assertTrue(calls > 30, "$calls")
    calls = 0
    assertEquals(first, slideOffset("x", offset = lambda).toJson().toString())
    assertTrue(calls <= 8, "asked $calls times")
    // The same instance reads another state now, as a lambda that Compose remembers does.
    parts = 3
    assertEquals(1080 / 3, slideOffset("x", offset = lambda).at(1080))
    // Checked for positive sizes only, it is checked again before a container's slide calls it with negative ones.
    val positive: (Int) -> Int = { if (it < 0) 0 else it }
    slideOffset("x", offset = positive)
    assertFailsWith<IllegalArgumentException> { slideOffset("x", signed = true, offset = positive) }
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

  /** `(it - 75) / 2` is `it / 2 - 37.5`: the constant inside the rounding need not be whole. (A constant from dp is odd on some densities only.) */
  @Test fun aConstantInsideTheRoundingMayBeAFraction() {
    val exact: Map<String, (Int) -> Int> = mapOf(
      "(it - 75) / 2" to { (it - 75) / 2 },
      "(it - 74) / 2" to { (it - 74) / 2 },
      "-(it - 75) / 2" to { -(it - 75) / 2 },
      "(it - 10) / 3" to { (it - 10) / 3 },
      "(it + 10) / 3" to { (it + 10) / 3 },
      "(it + 75) * 30 / 100" to { (it + 75) * 30 / 100 },
      "(it - 131) * 33 / 100" to { (it - 131) * 33 / 100 },
      "(it * 0.5f - 13.125f).toInt()" to { (it * 0.5f - 13.125f).toInt() },
      "(it * 0.5f - 13.125f).roundToInt()" to { (it * 0.5f - 13.125f).roundToInt() },
    )
    for ((name, lambda) in exact) {
      val line = travelled(lambda)
      for (size in -6_000..6_000) assertEquals(lambda(size), line.at(size), "{ $name } for $size")
    }
    // A `Float` factor: 1 px at most, as without a constant.
    val near: Map<String, (Int) -> Int> = mapOf(
      "((it - 75) * 0.3f).toInt()" to { ((it - 75) * 0.3f).toInt() },
      "((it - 75) * 0.3f).roundToInt()" to { ((it - 75) * 0.3f).roundToInt() },
      "-((it - 75) * 0.3f).roundToInt()" to { -((it - 75) * 0.3f).roundToInt() },
      "((it + 75) * 0.618f).toInt()" to { ((it + 75) * 0.618f).toInt() },
    )
    for ((name, lambda) in near) {
      val line = travelled(lambda)
      assertEquals(emptyList(), (-6_000..6_000).filter { abs(lambda(it) - line.at(it)) > 1 }, "{ $name }")
      val off = (-6_000..6_000).count { lambda(it) != line.at(it) }
      assertTrue(off <= 300, "{ $name }: $off sizes of 12001 are 1 px off")
    }
  }

  /** Every whole constant before a division, and every remainder of it. */
  @Test fun everyConstantBeforeADivisionIsTaken() {
    for (constant in -40..40) {
      for (parts in 2..7) {
        val line = travelled { (it + constant) / parts }
        for (size in -500..3_000) assertEquals((size + constant) / parts, line.at(size), "{ (it + $constant) / $parts } for $size")
      }
    }
  }

  @Test fun aFractionIsReadOnlyInsideTheRounding() {
    assertEquals("[0.5,-37.5,8]", slideOffset("x") { (it - 75) / 2 }.toJson().toString())
    assertEquals(142, SlideOffset.fromJson(Json.parseToJsonElement("[0.5,-37.5,8]")).at(360))
    // Added after the rounding, a constant is a number of pixels.
    for (text in listOf("[0.5,-37.5]", "[0.5,-37.5,0]", "[0.5,-37.5,4]", "[0.5,1e12,8]")) {
      assertFailsWith<RuntimeException>(text) { SlideOffset.fromJson(Json.parseToJsonElement(text)) }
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
      // Two parts rounded each for itself: no one constant inside one rounding gives their sum.
      "it / 2 + it / 4" to { it / 2 + it / 4 },
      "it / 2 + it / 2" to { it / 2 + it / 2 },
      "(it - 75) / 2 + it / 3" to { (it - 75) / 2 + it / 3 },
      "50 * it" to { 50 * it },
    )
    for ((name, lambda) in lambdas) {
      val e = assertFailsWith<IllegalArgumentException>("{ $name }") { slideInHorizontally(initialOffsetX = lambda) }
      val message = e.message.orEmpty()
      assertTrue("slideInHorizontally's initialOffsetX is not of the form `k * size + c`" in message, message)
      assertTrue(" for 1080" in message && "{ -it / 2 }" in message, message)
    }
  }

  /** What the error tells an author to write works. */
  @Test fun everyFormTheErrorNamesIsTaken() {
    val message = assertFailsWith<IllegalArgumentException> { slideInHorizontally { it * it } }.message.orEmpty()
    val forms: Map<String, (Int) -> Int> = mapOf(
      "{ it }" to { it },
      "{ -it / 2 }" to { -it / 2 },
      "{ (it - 75) / 2 }" to { (it - 75) / 2 },
      "{ it * 30 / 100 }" to { it * 30 / 100 },
      "{ (it * 0.3f).toInt() }" to { (it * 0.3f).toInt() },
      "{ it - it / 4 }" to { it - it / 4 },
      "{ it + 40 }" to { it + 40 },
      "{ 200 }" to { 200 },
    )
    assertEquals(forms.keys.toList(), Regex("\\{ [^}]+ \\}").findAll(message).map { it.value }.toList(), message)
    for ((name, form) in forms) assertTrue(abs(form(1081) - travelled(form).at(1081)) <= 1, name)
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
