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

package dev.keliver.compose.perframe

import androidx.compose.runtime.mutableStateOf
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.ColorReadHandle
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RecordedDrawForm
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * docs/MOVING_DRAWINGS.md: the form a drawing's trial runs give draws, at every value, what the block itself draws there. The expected
 * drawing is the block called with that value; the actual one is the host's own code run on the form.
 */
class MovingDrawingTest {
  private val reports = mutableListOf<String>()

  @BeforeTest fun listen() {
    PerFrameBudget.reset()
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    AnimationMismatches.sink = { println("keliver-compose: $it") }
    AnimationMismatches.reset()
  }

  private class Value(label: String) {
    val handle = FloatReadHandle().also { it.ref = AnimatedRef(it.id, null, label = label) }
    var state = LoggedState(0f, handle)
    fun to(target: Float) {
      state = LoggedState(target, handle)
    }
  }

  private fun line(vararg at: Float) = JsonObject(mapOf("c" to JsonPrimitive(818), "a" to JsonObject(at.withIndex().associate { (i, x) -> "p$i" to JsonPrimitive(x) })))

  private var runs = 0

  /** Records [block] at each target of [targets] in turn; the last recording. */
  private fun recorded(moving: MovingDrawing, value: Value, targets: List<Float>, block: (Float) -> List<JsonElement>): JsonArray {
    var last = JsonArray(emptyList())
    for (t in targets) {
      value.to(t)
      runs = 0
      last = moving.record({
        runs++
        JsonArray(block(value.state.value))
      }) { true }
    }
    return last
  }

  private fun split(all: JsonArray): Pair<JsonArray, JsonElement> = JsonArray(all.dropLast(1)) to assertNotNull(RecordedDrawForm.formOf(all), "$reports")

  /** [block] over a value that goes [from] one target [to] another: the form is right at values all along the way. Returns the form. */
  private fun follows(from: Float, to: Float, atMost: Int, block: (Float) -> List<JsonElement>): JsonObject {
    val (still, form) = split(recorded(MovingDrawing("Canvas { … }"), Value("x"), listOf(from, to), block))
    assertEquals(JsonArray(block(to)), still, "at rest the block's own drawing")
    assertTrue(runs <= atMost, "$runs runs of the block (at most $atMost)")
    val compiled = RecordedDrawForm.compile(form, still)
    for (i in 0..200) {
      // A real `Float`, as a host's value is (Kotlin/JS computes in doubles).
      val x = fr(from + (to - from) * i / 200f)
      assertClose(JsonArray(block(x)), compiled.at(floatArrayOf(x, 0f, 0f, 0f)) ?: still, "at $x")
    }
    assertEquals(null, compiled.at(floatArrayOf(to, 0f, 0f, 0f)), "arrived: the still drawing")
    assertEquals(emptyList(), reports)
    return form as JsonObject
  }

  private fun assertClose(expected: JsonArray, actual: JsonArray, where: String) = assertTrue(close(expected, actual), "$where: expected $expected, was $actual")

  private fun refusal(from: Float, to: Float, block: (Float) -> List<JsonElement>): String {
    val all = recorded(MovingDrawing("Canvas { … }"), Value("x"), listOf(from, to), block)
    assertEquals(null, RecordedDrawForm.formOf(all))
    return reports.single()
  }

  @Test fun oneTargetNamesTheAnimationAndRunsTheBlockOnce() {
    val (_, form) = split(recorded(MovingDrawing("Canvas { … }"), Value("x"), listOf(0.5f)) { listOf(line(it)) })
    assertEquals(setOf("v", "in"), (form as JsonObject).keys)
    assertEquals(1, runs)
  }

  @Test fun aDrawingThatReadsNothingMovingIsRunOnceAndHasNoForm() {
    val all = MovingDrawing("Canvas { … }").record({ JsonArray(listOf(line(1f))) }) { true }
    assertEquals(JsonArray(listOf(line(1f))), all)
  }

  @Test fun aSweepIsALine() {
    val form = follows(0f, 1f, atMost = 20) { listOf(line(-90f, 360f * it, 1f - it)) }
    assertTrue("\"q\"" !in form.toString() && "\"x\"" !in form.toString(), "$form")
  }

  @Test fun aConditionCutsWhereTheBlockChanges() {
    val form = follows(0f, 1f, atMost = 120) { p ->
      buildList {
        add(line(0f))
        if (p > 0f) add(line(if (p >= 0.9f) 7f else 3f, 360f * p))
      }
    }
    // 0.9f, or on Kotlin/JS, which compares with the double 0.9, the Float after it.
    assertTrue("\"x\":[0.899999976]" in form.toString() || "\"x\":[0.900000036]" in form.toString(), "$form")
  }

  @Test fun barsThatGrowOneAfterAnother() {
    follows(0f, 1f, atMost = 300) { p -> List(5) { i -> line(100f - (p * 5f - i).coerceIn(0f, 1f) * (40f + i)) } }
  }

  @Test fun aNeedle() {
    val form = follows(0f, 1f, atMost = 60) { p -> ((-135f + 270f * p) * PI.toFloat() / 180f).let { listOf(line(40f + 32f * sin(it), 40f - 32f * cos(it))) } }
    assertTrue("\"s\"" in form.toString() && "\"x\"" !in form.toString(), "one sine each: $form")
  }

  @Test fun powersAndRoots() {
    follows(0f, 1f, atMost = 60) { listOf(line(it * it * 50f, it * it * it * 20f - it)) }
    follows(0.1f, 1f, atMost = 200) { listOf(line(40f * sqrt(it))) }
  }

  @Test fun aNumberThatSwitches() {
    follows(0f, 100f, atMost = 120) { listOf(line(if (it < 33f) 1f else 2f, it)) }
  }

  @Test fun twoValuesInOneNumber() {
    val p = Value("p")
    val q = Value("q")
    val moving = MovingDrawing("Canvas { … }")
    fun block(x: Float, y: Float) = JsonArray(listOf(line(x * y * 80f, 10f + x, 3f * y, x * 5f + y * 2f)))
    var all = JsonArray(emptyList())
    for (t in listOf(0f, 1f)) {
      p.to(t)
      q.to(2f - t)
      all = moving.record({ block(p.state.value, q.state.value) }) { true }
    }
    val (still, form) = split(all)
    val compiled = RecordedDrawForm.compile(form, still)
    for (i in 0..20) {
      for (j in 0..20) {
        val x = i / 20f
        val y = 1f + j / 20f
        assertClose(block(x, y), compiled.at(floatArrayOf(x, 0f, 0f, 0f, y, 0f, 0f, 0f)) ?: still, "at $x, $y")
      }
    }
    assertEquals(emptyList(), reports)
  }

  @Test fun aColourFollowsChannelByChannel() {
    val handle = ColorReadHandle().also { it.ref = AnimatedRef(it.id, null, label = "tint") }
    val moving = MovingDrawing("Canvas { … }")
    fun block(c: Color) = JsonArray(listOf(JsonObject(mapOf("c" to JsonPrimitive(824), "a" to JsonObject(mapOf("color" to ColorCodec.toJson(c)))))))
    var all = JsonArray(emptyList())
    for (c in listOf(Color(0xFFE53935), Color(0x801E88E5))) {
      val state = LoggedState(c, handle)
      all = moving.record({ block(state.value) }) { true }
    }
    val (still, form) = split(all)
    val compiled = RecordedDrawForm.compile(form, still)
    for (argb in listOf(0xFFE53935, 0xC0808080, 0x90102030, 0xFF00FF00)) {
      val at = FloatArray(4) { ((argb shr (24 - 8 * it)) and 0xFF) / 255f }
      assertClose(block(Color(argb)), assertNotNull(compiled.at(at)), "at $argb")
    }
    assertEquals(emptyList(), reports)
  }

  @Test fun theNextTargetInTheSameRangeRunsTheBlockLess() {
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x")
    val block = { p: Float -> listOf(line(360f * p, if (p > 0.5f) 1f else 2f)) }
    recorded(moving, value, listOf(0f, 1f), block)
    val first = runs
    recorded(moving, value, listOf(0.25f), block)
    assertTrue(runs <= 8 && runs < first, "$runs runs, after $first")
  }

  @Test fun aBlockWhoseCaptureChangedIsFittedAgain() {
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x")
    recorded(moving, value, listOf(0f, 1f)) { listOf(line(10f * it)) }
    val (still, form) = split(recorded(moving, value, listOf(0f)) { listOf(line(70f * it)) })
    assertClose(JsonArray(listOf(line(35f))), assertNotNull(RecordedDrawForm.compile(form, still).at(floatArrayOf(0.5f, 0f, 0f, 0f))), "at 0.5")
  }

  @Test fun aCountIsRefused() {
    val said = refusal(0f, 40f) { p -> List(p.toInt()) { line(it.toFloat()) } }
    assertTrue("a count or a text" in said, said)
  }

  @Test fun aTextIsRefused() {
    val said = refusal(0f, 40f) { p -> listOf(JsonObject(mapOf("c" to JsonPrimitive(1), "a" to JsonObject(mapOf("text" to JsonPrimitive("${p.toInt()}%")))))) }
    assertTrue("a count or a text" in said, said)
  }

  @Test fun threeValuesInOneNumberAreRefused() {
    val values = List(3) { Value("v$it") }
    val moving = MovingDrawing("Canvas { … }")
    for (t in listOf(1f, 2f)) {
      values.forEach { it.to(t) }
      moving.record({ JsonArray(listOf(line(values[0].state.value * values[1].state.value * values[2].state.value))) }) { true }
    }
    assertTrue("follows 3 moving values" in reports.single(), "$reports")
  }

  @Test fun aBlockThatThrowsOnTheWayIsRefusedAndDrawn() {
    val said = refusal(0f, 1f) { p ->
      check(p <= 0.4f || p >= 0.6f) { "a gap" }
      listOf(line(p))
    }
    assertTrue("throws on the way (a gap)" in said, said)
  }

  @Test fun aBlockThatWritesStateIsRefused() {
    val seen = mutableStateOf(0f)
    val said = refusal(0f, 1f) { p ->
      seen.value = p
      listOf(line(p))
    }
    assertTrue("writes guest state" in said, said)
  }

  @Test fun aBlockThatChangesByItselfIsRefused() {
    var n = 0f
    val said = refusal(0f, 1f) { p -> listOf(line(p, n++ * 100f)) }
    assertTrue("Canvas { … }" in said && "cannot follow it" in said, said)
  }

  @Test fun afterThreeRefusalsItIsNotTriedAgain() {
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x")
    val block = { p: Float -> List(p.toInt()) { line(it.toFloat()) } }
    recorded(moving, value, listOf(0f, 40f, 20f, 40f), block)
    recorded(moving, value, listOf(20f), block)
    assertEquals(1, runs)
    assertEquals(1, reports.size, "said once")
  }

  /** The guest's work for one open. A number is fitted at its own cost, not at that of the drawing's still commands. */
  @Test fun theCostOfARingAndOfAChart() {
    fun cost(block: (Float) -> List<JsonElement>): Int {
      val moving = MovingDrawing("Canvas { … }")
      recorded(moving, Value("x"), listOf(0f, 1f), block)
      return runs
    }
    val ring = cost { listOf(line(0f, 360f), line(-90f, 360f * it)) }
    val chart = cost { p -> List(30) { i -> line(i * 10f, 100f - p * (20f + i)) } }
    println("Moving drawings: a ring takes $ring runs of its block for a new target, 30 bars that grow together $chart")
    assertTrue(max(ring, chart) <= 20 && abs(ring - chart) <= 2, "$ring and $chart runs")
  }
}
