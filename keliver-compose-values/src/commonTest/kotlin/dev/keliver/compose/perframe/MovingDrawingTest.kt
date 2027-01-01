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

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.AnimationSpec
import dev.keliver.compose.animation.core.ColorReadHandle
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.animation.core.RepeatMode
import dev.keliver.compose.animation.core.keyframes
import dev.keliver.compose.animation.core.repeatable
import dev.keliver.compose.animation.core.spring
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.remote.PerFrameField
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RecordedDrawForm
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * docs/MOVING_DRAWINGS.md: the form a drawing's trial runs give draws, at every value, what the block itself draws there. The expected
 * drawing is the block called with that value; the actual one is the host's own code run on the form.
 */
class MovingDrawingTest {
  private val reports = mutableListOf<String>()
  private val clockBefore = PerFrameBudget.clock
  private var now = 0L

  @BeforeTest fun listen() {
    PerFrameBudget.reset()
    PerFrameBudget.clock = { now }
    DrawingBudget.perFrame = DrawingBudget.PER_FRAME
    AnimationMismatches.reset()
    AnimationMismatches.sink = { reports += it }
  }

  @AfterTest fun restore() {
    PerFrameBudget.clock = clockBefore
    AnimationMismatches.sink = { println("keliver-compose: $it") }
    AnimationMismatches.reset()
  }

  /** An animated value: `animateFloatAsState(target, spec)`. */
  private class Value(label: String, spec: AnimationSpec<Float>? = null) {
    val handle = FloatReadHandle().also { it.ref = AnimatedRef(it.id, spec?.wire, label = label) }
    val state = LoggedState(0f, handle)
    private var had = false

    /** The first call is the target it is composed with. */
    fun to(target: Float) {
      state.set(target)
      if (!had) handle.movedAt = null
      had = true
    }

    fun spec(spec: AnimationSpec<Float>) {
      handle.ref = AnimatedRef(handle.id, spec.wire, label = handle.ref.label)
    }
  }

  private fun line(vararg at: Float) = JsonObject(mapOf("c" to JsonPrimitive(818), "a" to JsonObject(at.withIndex().associate { (i, x) -> "p$i" to JsonPrimitive(x) })))

  private var runs = 0

  private fun run(block: () -> List<JsonElement>) = object : DrawingRun {
    override fun still(): JsonArray {
      runs++
      return JsonArray(block())
    }
    override fun trial() = still()
  }

  /** One recording of [block], and the frames it asks for. [key]: the block and what it captured. */
  private fun record(moving: MovingDrawing, key: Any = Any(), block: () -> List<JsonElement>): JsonArray {
    val run = run(block)
    var asked = false
    var last = moving.record(key, run) { asked = true }
    var frames = 0
    while (asked) {
      check(frames++ < 200) { "it never ends" }
      time += 16_000_000
      val before = moving.askedAgain
      asked = moving.frame(time)
      if (moving.askedAgain != before) last = moving.record(key, run) { asked = true }
    }
    framesOfLast = frames
    return last
  }

  private var framesOfLast = 0

  /** Records [block] at each target of [targets] in turn; the last recording. */
  private fun recorded(moving: MovingDrawing, value: Value, targets: List<Float>, key: Any = Any(), block: (Float) -> List<JsonElement>): JsonArray {
    var last = JsonArray(emptyList())
    for (t in targets) {
      value.to(t)
      runs = 0
      last = record(moving, key) { block(value.state.value) }
    }
    return last
  }

  private fun split(all: JsonArray): Pair<JsonArray, JsonElement> = JsonArray(all.dropLast(1)) to assertNotNull(RecordedDrawForm.formOf(all), "$reports")

  /** The recording [all] is right wherever its value stands [from] one value [to] another. Returns the form. */
  private fun right(all: JsonArray, from: Float, to: Float, block: (Float) -> List<JsonElement>): JsonObject {
    val (still, form) = split(all)
    assertTrue("parts" in (form as JsonObject), "it jumps: the form was not there in $framesOfLast frames")
    val compiled = RecordedDrawForm.compile(form, still)
    for (i in 0..200) {
      // A real `Float`, as a host's value is (Kotlin/JS computes in doubles).
      val x = fr(from + (to - from) * i / 200f)
      // Where it stands at a target, the block has read the target itself, which Kotlin/JS does not round.
      val read = if (x == fr(to)) {
        to
      } else if (x == fr(from)) {
        from
      } else {
        x
      }
      assertClose(JsonArray(block(read)), compiled.at(floatArrayOf(x, 0f, 0f, 0f)) ?: still, "at $x")
    }
    return form
  }

  /** [block] over a value that goes [from] one target [to] another: the form is right at values all along the way. Returns the form. */
  private fun follows(from: Float, to: Float, atMost: Int, block: (Float) -> List<JsonElement>): JsonObject {
    val all = recorded(MovingDrawing("Canvas { … }"), Value("x"), listOf(from, to), block = block)
    val (still, form) = split(all)
    assertEquals(JsonArray(block(to)), still, "at rest the block's own drawing")
    assertTrue(runs <= atMost, "$runs runs of the block (at most $atMost)")
    right(all, from, to, block)
    assertEquals(null, RecordedDrawForm.compile(form, still).at(floatArrayOf(to, 0f, 0f, 0f)), "arrived: the still drawing")
    assertEquals(emptyList(), reports)
    return form as JsonObject
  }

  private fun assertClose(expected: JsonArray, actual: JsonArray, where: String) = assertTrue(close(expected, actual), "$where: expected $expected, was $actual")

  /** The same commands, and numbers a seventieth of a pixel apart at most: a hundredth where it was sampled (a colour's channels: 2 of 255). */
  private fun close(expected: JsonArray, actual: JsonArray): Boolean {
    val leaves = ArrayList<Leaf>()
    val a = FlatRecording().also { it.json(expected, leaves) }
    val b = FlatRecording().also { it.json(actual) }
    if (!a.sameShape(b)) return false
    return leaves.all { l ->
      (0 until l.parts).all { abs(l.number(a, it) - l.number(b, it)) <= if (l.kind == Leaf.COLOR) 2.0 else 0.014 + 4e-6 * abs(l.number(a, it)) }
    }
  }

  private fun refusal(from: Float, to: Float, block: (Float) -> List<JsonElement>): String {
    val all = recorded(MovingDrawing("Canvas { … }"), Value("x"), listOf(from, to), block = block)
    assertEquals(null, RecordedDrawForm.formOf(all))
    return reports.single()
  }

  @Test fun oneTargetNamesTheAnimationAndRunsTheBlockOnce() {
    val (_, form) = split(recorded(MovingDrawing("Canvas { … }"), Value("x"), listOf(0.5f)) { listOf(line(it)) })
    assertEquals(setOf("v", "in"), (form as JsonObject).keys)
    assertEquals(1, runs)
  }

  @Test fun aDrawingThatStopsReadingItsValueHasNoForm() {
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x")
    assertNotNull(RecordedDrawForm.formOf(recorded(moving, value, listOf(0f, 1f)) { listOf(line(it)) }), "it has one while it reads a value that moves")
    runs = 0
    assertEquals(JsonArray(listOf(line(1f))), record(moving) { listOf(line(1f)) }, "and none once it stops")
    assertEquals(1, runs)
    assertNotNull(RecordedDrawForm.formOf(recorded(moving, value, listOf(0f)) { listOf(line(it)) }), "and one again")
  }

  @Test fun aSweepIsALine() {
    val form = follows(0f, 1f, atMost = 23) { listOf(line(-90f, 360f * it, 1f - it)) }
    assertTrue("\"q\"" !in form.toString() && "\"x\"" !in form.toString(), "$form")
  }

  @Test fun aConditionCutsWhereTheBlockChanges() {
    val form = follows(0f, 1f, atMost = 60) { p ->
      buildList {
        add(line(0f))
        if (p > 0f) add(line(if (p >= 0.9f) 7f else 3f, 360f * p))
      }
    }
    // 0.9f, or on Kotlin/JS, which compares with the double 0.9, the Float after it.
    assertTrue("\"x\":[0.899999976]" in form.toString() || "\"x\":[0.900000036]" in form.toString(), "$form")
  }

  @Test fun barsThatGrowOneAfterAnother() {
    // These runs are recorded as JSON, which costs more of the budget than a real drawing's: this is about what is found.
    DrawingBudget.perFrame = 2 * DrawingBudget.PER_FRAME
    follows(0f, 1f, atMost = 60) { p -> List(5) { i -> line(100f - (p * 5f - i).coerceIn(0f, 1f) * (40f + i)) } }
  }

  @Test fun aNeedle() {
    val form = follows(0f, 1f, atMost = 30) { p -> ((-135f + 270f * p) * PI.toFloat() / 180f).let { listOf(line(40f + 32f * sin(it), 40f - 32f * cos(it))) } }
    assertTrue("\"s\"" in form.toString() && "\"x\"" !in form.toString(), "one sine each: $form")
  }

  /** There and back within one animation: it starts and ends with the same number, and is no constant. */
  @Test fun aNumberThatComesBack() {
    follows(-1f, 1f, atMost = 40) { listOf(line(50f - abs(it) * 40f, 4f * it * (1f - it * it))) }
  }

  @Test fun powersAndRoots() {
    follows(0f, 1f, atMost = 30) { listOf(line(it * it * 50f, it * it * it * 20f - it)) }
    follows(0.1f, 1f, atMost = 112) { listOf(line(40f * sqrt(it.coerceAtLeast(0f)))) }
  }

  @Test fun aNumberThatSwitches() {
    follows(0f, 100f, atMost = 60) { listOf(line(if (it < 33f) 1f else 2f, it)) }
  }

  /** One after the other, each with the other where it stands. */
  @Test fun twoValuesInOneNumber() {
    val p = Value("p")
    val q = Value("q")
    val moving = MovingDrawing("Canvas { … }")
    fun block(x: Float, y: Float) = listOf(line(x * y * 80f, 10f + x, 3f * y, x * 5f + y * 2f))
    fun to(x: Float, y: Float): JsonArray {
      now += 5_000
      p.to(x)
      q.to(y)
      return record(moving, "same") { block(p.state.value, q.state.value) }
    }
    to(0f, 2f)
    for (round in 0..1) {
      val across = to(1f, 2f)
      for (i in 0..20) rightAt(across, block(i / 20f, 2f), i / 20f, 2f)
      val down = to(1f, 1f)
      for (i in 0..20) rightAt(down, block(1f, 1f + i / 20f), 1f, 1f + i / 20f)
      to(0f, 1f)
      to(0f, 2f)
    }
    assertEquals(emptyList(), reports)
  }

  /** What both decide together may lie between any number of runs: it says so, shows the targets, and follows again once they are there. */
  @Test fun severalValuesOnTheirWayAtOnceAreRefusedAloudAndFollowedAgainAfterwards() {
    val p = Value("p")
    val q = Value("q")
    val moving = MovingDrawing("Canvas { … }")
    fun block(x: Float, y: Float) = listOf(line(40f * x, 20f * y)) + if (x > 0.8f && y < 0.2f) listOf(line(7f, 8f)) else emptyList()
    fun to(x: Float, y: Float): JsonArray {
      p.to(x)
      q.to(y)
      return record(moving, "same") { block(p.state.value, q.state.value) }
    }
    to(0f, 0f)
    val both = to(1f, 1f)
    assertEquals(JsonArray(block(1f, 1f)), split(both).first)
    assertTrue("parts" !in (split(both).second as JsonObject), "at the targets at once")
    assertTrue("2 of its values are on their way at once" in reports.single(), "$reports")
    // One of them turns round before the other is there: the drawing shows the targets already, and stays there.
    now += 100
    assertTrue("parts" !in (split(to(1f, 0f)).second as JsonObject), "still at the targets")
    now += 5_000
    val one = to(0f, 0f)
    for (i in 0..40) rightAt(one, block(i / 40f, 0f), i / 40f, 0f)
    assertEquals(1, reports.size, "$reports")
  }

  private fun fill(c: Color) = listOf(JsonObject(mapOf("c" to JsonPrimitive(824), "a" to JsonObject(mapOf("color" to ColorCodec.toJson(c))))))

  @Test fun aColourFollowsChannelByChannel() {
    val handle = ColorReadHandle().also { it.ref = AnimatedRef(it.id, null, label = "tint") }
    val moving = MovingDrawing("Canvas { … }")
    val state = LoggedState(Color(0xFFE53935), handle)
    record(moving) { fill(state.value) }
    state.set(Color(0x801E88E5))
    val (still, form) = split(record(moving) { fill(state.value) })
    val compiled = RecordedDrawForm.compile(form, still)
    for (argb in listOf(0xFFE53935, 0xC0808080, 0x90102030, 0xFF00FF00)) {
      val at = FloatArray(4) { ((argb shr (24 - 8 * it)) and 0xFF) / 255f }
      assertClose(JsonArray(fill(Color(argb))), assertNotNull(compiled.at(at)), "at $argb")
    }
    assertEquals(emptyList(), reports)
  }

  // What a recording costs, and when.

  @Test fun theNextTargetInTheSameRangeRunsTheBlockLess() {
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x")
    val block = { p: Float -> listOf(line(360f * p, if (p > 0.5f) 1f else 2f)) }
    recorded(moving, value, listOf(0f, 1f), key = "same", block = block)
    val first = runs
    recorded(moving, value, listOf(0.25f), key = "same", block = block)
    assertTrue(runs <= 6 && runs < first, "$runs runs, after $first")
  }

  /** Progress that comes in steps: each step is a new target, and each used to be a new range and so a new fit. */
  @Test fun aValueThatGrowsStepByStepIsNotFittedAtEachStep() {
    for (unit in listOf(1f, 300f)) {
      val moving = MovingDrawing("Canvas { … }")
      val value = Value("x")
      var fits = 0
      for (step in 0..10) {
        recorded(moving, value, listOf(unit * step / 10f), key = "same") { listOf(line(360f * it)) }
        if (runs > 6) fits++
      }
      assertTrue(fits <= if (unit == 1f) 1 else 5, "$fits fits in ten steps to $unit")
    }
    assertEquals(emptyList(), reports)
  }

  /** What another capture changes after the animation has arrived is a still drawing's change. */
  @Test fun nothingIsSampledWhenNothingMoves() {
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x", tween(300))
    recorded(moving, value, listOf(0f, 1f)) { listOf(line(it)) }
    now += 60_000
    for (width in 1..5) {
      runs = 0
      val (still, form) = split(record(moving) { listOf(line(value.state.value * width)) })
      assertEquals(1, runs, "runs of the block for a capture that changed at rest")
      assertEquals(JsonArray(listOf(line(1f * width))), still)
      assertTrue("parts" !in (form as JsonObject))
    }
    // It moves again: sampled with the last capture.
    right(recorded(moving, value, listOf(0f)) { listOf(line(it * 5)) }, 1f, 0f) { listOf(line(it * 5)) }
  }

  private fun chart(p: Float) = List(12) { i -> line(100f - (p * 5f - i / 3).coerceIn(0f, 1f) * (40f + i)) }

  /** The most a page of drawings costs one frame, and what is on screen meanwhile. */
  @Test fun severalDrawingsShareOneFramesBudgetAndKeepTheirRecordingMeanwhile() {
    class Drawing(val key: Any) {
      val value = Value("x$key")
      val moving = MovingDrawing("Canvas { … }")
      var asked = false
      val block: DrawingRun = this@MovingDrawingTest.run { chart(value.state.value) }
      fun record() = moving.record(key, block) { asked = true }
    }
    val page = List(10) { Drawing(it) }
    page.forEach { it.value.to(0f) }
    val before = page.map { it.record() }
    assertEquals(10, runs, "a page's first recordings sample nothing")
    page.forEach { it.value.to(1f) }
    val trials = mutableListOf<Int>()
    runs = 0
    time += 16_000_000
    DrawingBudget.begin(time)
    page.forEachIndexed { i, d -> assertSame(before[i], d.record(), "the recording before stays on screen") }
    trials += runs - page.size
    /** Until nothing is asked for: in which frame each drawing showed something new, and whether it moves there. */
    fun play(from: Float, to: Float): Map<Drawing, Pair<Int, Boolean>> {
      val shown = HashMap<Drawing, Pair<Int, Boolean>>()
      var frame = 0
      while (page.any { it.asked }) {
        check(frame++ < 400) { "it never ends" }
        time += 16_000_000
        runs = 0
        var recorded = 0
        for (d in page) {
          if (!d.asked) continue
          val asks = d.moving.askedAgain
          d.asked = d.moving.frame(time)
          if (d.moving.askedAgain == asks) continue
          recorded++
          val all = d.record()
          check(d !in shown) { "it shows something new twice" }
          val moves = "parts" in (split(all).second as JsonObject)
          shown[d] = frame to moves
          if (moves) right(all, from, to, ::chart) else assertEquals(JsonArray(chart(to)), split(all).first)
        }
        trials += runs - recorded
      }
      return shown
    }
    val first = play(0f, 1f)
    println("Moving drawings: ten charts of 12 bars, trial runs in each frame: $trials")
    assertTrue(trials.size > 5 && trials.max() <= DrawingBudget.PER_FRAME / 60, "trial runs in each frame: $trials")
    assertTrue(first.size == page.size && first.values.all { it.first <= 10 }, "the old charts stay ten frames at most: ${first.values}")
    now += 5_000
    page.forEach { it.value.to(0f) }
    time += 16_000_000
    DrawingBudget.begin(time)
    val last = page.associateWith { it.record() }
    val atOnce = last.filter { (_, all) -> all.last().toString().let { "\"to\":0}" in it || "\"to\":0.0}" in it } }
    atOnce.values.forEach { right(it, 1f, 0f, ::chart) }
    val second = atOnce.keys.associateWith { 0 to true } + play(1f, 0f)
    println("Moving drawings: ten charts of 12 bars, the next target: ${atOnce.size} move at once, ${second.values.count { it.second }} in all, the others jump")
    // To check and to send one takes more than a frame's budget, so not all ten are known in ten frames.
    assertEquals(emptyList(), (page - second.keys).map { last[it].toString() }, "these show nothing new")
    assertTrue(second.values.all { it.first <= 10 }, "${second.values}")
    assertTrue(second.values.count { it.second } >= 3, "the next time some of them move: ${second.values}")
    assertEquals(emptyList(), reports)
  }

  /** One count for a recording, whatever makes its search begin again. */
  @Test fun theTrialRunsOfOneRecordingAreCounted() {
    // Never a line, a cubic or a sine for long.
    val said = refusal(0f, 1f) { p -> listOf(line(40f * abs(sin(200f * p * p)))) }
    assertTrue(runs <= MAX_RUNS + 4, "$runs runs")
    assertTrue("cannot follow it" in said, said)
  }

  /** A block that reads one more value each time it is looked at begins again for each. */
  @Test fun aSearchThatBeginsAgainDoesNotCountFromZero() {
    val values = List(12) { Value("v$it") }
    values.forEach { it.to(0f) }
    val moving = MovingDrawing("Canvas { … }")
    fun block(): List<JsonElement> {
      val p = values[0].state.value
      return listOf(line(p), line((1..11).count { p * 12f > it && values[it].state.value >= 0f }.toFloat()))
    }
    record(moving, "same") { block() }
    values[0].to(1f)
    runs = 0
    record(moving, "same") { block() }
    assertTrue(runs <= MAX_RUNS + 4, "$runs runs")
  }

  // What used to be wrong without a word.

  /** There a tween, back a spring that swings past: the fit made for the way there says nothing about the swing. */
  @Test fun aSpringBackThatOvershootsAClampIsSampledThere() {
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x", tween(300))
    val block = { p: Float -> listOf(line(100f * p.coerceAtMost(1.2f), 50f * p.coerceAtLeast(-0.2f))) }
    recorded(moving, value, listOf(0f, 1f, 0f), key = "same", block = block)
    value.spec(spring(dampingRatio = 0.2f))
    right(recorded(moving, value, listOf(1f), key = "same", block = block), -0.5f, 1.5f, block)
    assertEquals(emptyList(), reports)
  }

  /** The new capture changes one bar only, and only while that bar grows. */
  @Test fun aCaptureThatChangesOnePieceIsSeen() {
    // The old fit is checked and a new one made, which takes thirteen frames of the shipped budget: this is about what is found.
    DrawingBudget.perFrame = 4 * DrawingBudget.PER_FRAME
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x")
    fun bars(third: Float) = { p: Float -> List(5) { i -> line((p * 5f - i).coerceIn(0f, 1f).let { if (i == 2) it * (1f - it) * third else it * 40f }) } }
    recorded(moving, value, listOf(0f, 1f), block = bars(10f))
    right(recorded(moving, value, listOf(0f), block = bars(90f)), 0f, 1f, bars(90f))
    assertEquals(emptyList(), reports)
  }

  @Test fun aBlockWhoseCaptureChangedIsFittedAgain() {
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x")
    recorded(moving, value, listOf(0f, 1f)) { listOf(line(10f * it)) }
    right(recorded(moving, value, listOf(0f)) { listOf(line(70f * it)) }, 1f, 0f) { listOf(line(70f * it)) }
    // A cut that moves by less than the samples are apart.
    recorded(moving, value, listOf(1f)) { listOf(line(if (it < 0.51f) 1f else 2f)) }
    right(recorded(moving, value, listOf(0f)) { listOf(line(if (it < 0.55f) 1f else 2f)) }, 1f, 0f) { listOf(line(if (it < 0.55f) 1f else 2f)) }
  }

  /** Wherever it lies, a band as wide as a sixteenth of the range is seen (docs/MOVING_DRAWINGS.md, "Limits"). */
  @Test fun aNarrowBandIsSeen() {
    follows(0f, 1f, atMost = 80) { p ->
      buildList {
        add(line(p))
        if (p > .85f && p < .98f) add(line(9f, 9f))
      }
    }
    for (n in 0..29) {
      val from = n / 32f
      // A hair wider than a sixteenth of what is sampled (the range and a spring's twentieth on either side).
      follows(0f, 1f, atMost = 96) { p -> listOf(line(p, if (p >= from && p < from + 0.069f) 5f else 1f)) }
    }
  }

  private fun swipe(): RemoteObject = RemoteObject(RemoteObject.nextId(), 9, name = "SwipeToDismissBoxState").apply {
    perFrame(1, PerFrameField("SwipeToDismissBoxState.progress", 0f, 1f, 0f, 1f))
    perFrame(9, PerFrameField("SwipeToDismissBoxState.requireOffset()", -16777216f, 16777216f, -1000f, 1000f))
  }

  private fun RemoteObject.field(member: Int) = read(member)?.jsonPrimitive?.floatOrNull ?: 0f

  @Test fun anOffsetIsRightFurtherThanAScreenIsLong() {
    val s = swipe()
    val block = { x: Float -> listOf(line(x.coerceIn(-1080f, 2400f) / 10f, if (x > 1500f) 1f else 2f)) }
    val form = right(record(MovingDrawing("Canvas { … }")) { block(s.field(9)) }, -4096f, 4096f, block)
    assertTrue("\"remote\"" in form.toString(), "$form")
    assertEquals(emptyList(), reports)
  }

  @Test fun aGesturesProgressStaysInsideItsDomain() {
    val s = swipe()
    val block = { x: Float ->
      check(x in 0f..1f) { "outside: $x" }
      listOf(line(80f * x))
    }
    right(record(MovingDrawing("Canvas { … }")) { block(s.field(1)) }, 0f, 1f, block)
    assertEquals(emptyList(), reports)
  }

  /** The value goes where no target is. */
  @Test fun aKeyframeOutsideTheTargetsIsSampled() {
    val there = keyframes {
      durationMillis = 300
      3f at 150
    }
    for (spec in listOf<AnimationSpec<Float>>(there, repeatable(2, there, RepeatMode.Reverse))) {
      val block = { p: Float -> listOf(line(20f * p.coerceAtMost(2f))) }
      right(recorded(MovingDrawing("Canvas { … }"), Value("x", spec), listOf(0f, 1f), block = block), 0f, 3f, block)
    }
    assertEquals(emptyList(), reports)
  }

  // True only where the value stands at the end: a spring passes it between two of the values looked at.

  /** What the host draws while the value goes [from] one target [to] another, and at rest. [spec] null: a default spring. */
  private fun onlyAtTheTarget(from: Float, to: Float, spec: AnimationSpec<Float>?, block: (Float) -> List<JsonElement>) {
    val all = recorded(MovingDrawing("Canvas { … }"), Value("x", spec), listOf(from, to), block = block)
    val (still, _) = split(all)
    assertEquals(JsonArray(block(to)), still, "at rest the block's own drawing")
    right(all, from, to, block)
    // A default spring may go past the target.
    if (spec == null) right(all, to, to + (to - from) * 0.05f, block)
    assertEquals(emptyList(), reports)
  }

  private val bothWays = listOf(0f to 1f, 1f to 0f, 0f to 0.37f, 3f to 1f)

  private fun tint(there: Boolean) = fill(Color(if (there) 0xFF00FF00 else 0xFF0000FF)).single()

  @Test fun aColourOnlyAtTheTargetIsNotDrawnOnTheWay() {
    for (spec in listOf<AnimationSpec<Float>?>(null, tween(300))) {
      for ((from, to) in bothWays) {
        onlyAtTheTarget(from, to, spec) { p -> listOf(line(0f), tint(p == to)) }
        onlyAtTheTarget(from, to, spec) { p -> listOf(line(30f * p), tint(p == to)) }
      }
    }
  }

  @Test fun aNumberOfCommandsOnlyAtTheTargetIsNotDrawnOnTheWay() {
    for (spec in listOf<AnimationSpec<Float>?>(null, tween(300))) {
      for ((from, to) in bothWays) {
        onlyAtTheTarget(from, to, spec) { p -> if (p == to) emptyList() else listOf(line(360f * p)) }
        onlyAtTheTarget(from, to, spec) { p -> if (p == to) listOf(line(1f), line(2f, 3f), line(4f)) else listOf(line(360f * p, 5f), line(6f)) }
      }
    }
  }

  /** One value has long arrived where its condition holds; the other moves on. */
  @Test fun aConditionOnAValueThatHasArrivedHoldsWhileAnotherMoves() {
    for (more in listOf(false, true)) {
      val p = Value("p")
      val q = Value("q")
      val moving = MovingDrawing("Canvas { … }")
      fun block(x: Float, y: Float) = buildList {
        add(line(50f * y))
        add(tint(!more && x == 1f))
        if (more && x == 1f) add(line(7f, 8f))
      }
      var all = JsonArray(emptyList())
      for ((x, y) in listOf(0f to 0f, 1f to 0f, 1f to 1f)) {
        p.to(x)
        q.to(y)
        all = record(moving, "same") { block(p.state.value, q.state.value) }
        now += 5_000
      }
      for (j in 0..20) rightAt(all, block(1f, j / 20f), 1f, j / 20f)
      assertEquals(emptyList(), reports)
    }
  }

  /** Only where both stand at their targets: no run shows it but the one at rest. */
  @Test fun aConditionOnBothTargetsIsNotDrawnOnTheWay() {
    for (moves in listOf(false, true)) {
      val p = Value("p")
      val q = Value("q")
      val moving = MovingDrawing("Canvas { … }")
      fun block(x: Float, y: Float) = listOf(line(if (moves) x + y else 0f), tint(x == 1f && y == 1f))
      var all = JsonArray(emptyList())
      for ((x, y) in listOf(0f to 0f, 1f to 0f, 1f to 1f)) {
        p.to(x)
        q.to(y)
        all = record(moving) { block(p.state.value, q.state.value) }
        now += 5_000
      }
      assertEquals(JsonArray(block(1f, 1f)), split(all).first)
      for (y in listOf(0f, 0.1f, 0.7f, 0.98f, 1f)) rightAt(all, block(1f, y), 1f, y)
      assertEquals(emptyList(), reports)
    }
  }

  /** The recording [all] is right with its values [at] these places, where the block draws [expected]. */
  private fun rightAt(all: JsonArray, expected: List<JsonElement>, vararg at: Float) {
    val (still, form) = split(all)
    val slots = FloatArray(at.size * RecordedDrawForm.SLOTS)
    for (i in at.indices) slots[i * RecordedDrawForm.SLOTS] = at[i]
    assertClose(JsonArray(expected), (if ("parts" in (form as JsonObject)) RecordedDrawForm.compile(form, still).at(slots) else null) ?: still, "at ${at.toList()}")
  }

  /** Two values have arrived where something is drawn for both; the third moves on. */
  @Test fun aConditionOnTwoArrivedValuesHoldsWhileAThirdMoves() {
    val (p, q, r) = List(3) { Value("v$it") }
    val moving = MovingDrawing("Canvas { … }")
    fun block(x: Float, y: Float, z: Float) = listOf(line(x, 50f * y, 9f * z)) + if (x == 1f && y == 1f) listOf(line(7f, 8f)) else emptyList()
    var all = JsonArray(emptyList())
    for ((x, y, z) in listOf(Triple(0f, 0f, 0f), Triple(1f, 0f, 0f), Triple(1f, 1f, 0f), Triple(1f, 1f, 1f))) {
      p.to(x)
      q.to(y)
      r.to(z)
      all = record(moving, "same") { block(p.state.value, q.state.value, r.state.value) }
      now += 5_000
    }
    for (i in 0..20) rightAt(all, block(1f, 1f, i / 20f), 1f, 1f, i / 20f)
    assertEquals(emptyList(), reports)
  }

  /** A colour is several numbers, and all of them have arrived. */
  @Test fun aConditionOnAnArrivedColourHoldsWhileAnotherValueMoves() {
    val green = Color(0xFF2E7D32)
    val handle = ColorReadHandle().also { it.ref = AnimatedRef(it.id, null, label = "accent") }
    val accent = LoggedState(Color(0xFFC62828), handle)
    val p = Value("p")
    val moving = MovingDrawing("Canvas { … }")
    fun block(c: Color, x: Float) = fill(c) + line(360f * x) + if (c == green) listOf(line(7f, 8f)) else emptyList()
    fun all() = record(moving, "same") { block(accent.value, p.state.value) }
    p.to(0f)
    all()
    accent.set(green)
    all()
    now += 5_000
    p.to(1f)
    val (still, form) = split(all())
    val compiled = RecordedDrawForm.compile(form, still)
    val argb = FloatArray(4) { ((0xFF2E7D32 shr (24 - 8 * it)) and 0xFF) / 255f }
    for (i in 0..20) assertClose(JsonArray(block(green, i / 20f)), compiled.at(argb + floatArrayOf(i / 20f, 0f, 0f, 0f)) ?: still, "at ${i / 20f}")
    assertEquals(emptyList(), reports)
  }

  /** A tween ends where its range does, and a condition has made parts of the range. */
  @Test fun aTargetAtTheEndOfAPartIsLookedAt() {
    for ((from, to) in bothWays) {
      onlyAtTheTarget(from, to, tween(300)) { x -> listOf(line(x), tint(x == to)) + if (x > (from + to) / 2) listOf(line(7f, 8f)) else emptyList() }
    }
  }

  /** What is drawn only where the animation sets off: a spring that turned round passes it again. */
  @Test fun aConditionAtTheTargetBeforeIsSeen() {
    for (spec in listOf<AnimationSpec<Float>?>(null, tween(300))) {
      for ((from, to) in bothWays) onlyAtTheTarget(from, to, spec) { x -> listOf(line(30f * x), tint(x != from)) }
    }
  }

  // Two lines of one number that cross where one takes over from the other, and springs that swing past.

  /** It goes on on the line that is the other one's, and the samples on both sides lie on the lines still. */
  @Test fun aJumpWhereTwoLinesCrossIsFound() {
    for (at in listOf(0.31f, 0.5f, 0.62f)) {
      follows(0f, 1f, atMost = 96) { x -> listOf(line(if (x < at) 40f * x else 80f * (x - at) + 40f * at, if (x < at - 0.08f) 30f * x else 30f * (2 * at - x))) }
    }
  }

  /** The number is a straight line but for a short stretch outside the targets, where samples lie close together. */
  @Test fun aClampOutsideTheTargetsIsNotMadeACurve() {
    for (damping in listOf(0.2f, 0.5f)) {
      val block = { v: Float -> listOf(line(30f * (v * 4f / 100f).coerceIn(0f, 1f))) }
      val value = Value("x", spring(dampingRatio = damping))
      right(recorded(MovingDrawing("Canvas { … }"), value, listOf(100f, 0f), block = block), 100f, -40f, block)
    }
    assertEquals(emptyList(), reports)
  }

  // Colours.

  private class Tint(start: Color) {
    val handle = ColorReadHandle().also { it.ref = AnimatedRef(it.id, null, label = "tint") }
    val state = LoggedState(start, handle)
  }

  private val red = Color(0xFFE53935)
  private val blue = Color(0xFF1E88E5)
  private val green = Color(0xFF43A047)

  private fun argb(c: Color) = DoubleArray(4) { ((c.argb ushr (24 - 8 * it)) and 0xFF) / 255.0 }

  /** [all] is right where the host's colour goes, from [a] to [b] and a little past. */
  private fun rightOnTheWay(all: JsonArray, a: Color, b: Color, block: (Color) -> List<JsonElement>) {
    val (still, form) = split(all)
    val compiled = if ("parts" in (form as JsonObject)) RecordedDrawForm.compile(form, still) else null
    for (i in 1..102) {
      val at = mixed(argb(a), argb(b), i / 100.0)
      val near = Color(at.fold(0) { bits, c -> (bits shl 8) or round(c * 255).toInt() })
      assertClose(JsonArray(block(near)), compiled?.at(FloatArray(4) { at[it].toFloat() }) ?: still, "at ${i}%")
    }
  }

  /** Two channels decide together: it is drawn on the way from one to the other, or refused, and no picture is wrong without a word. */
  @Test fun aConditionOnTwoChannelsIsRightOrRefusedAloud() {
    val blocks = listOf<(Color) -> List<JsonElement>>(
      { c -> fill(c) + if (c.red > 0.5f && c.blue > 0.5f) listOf(line(7f, 8f)) else emptyList() },
      { c -> fill(c) + if (c.red < 0.2f && c.blue > 0.85f) listOf(line(7f, 8f)) else emptyList() },
      { c -> fill(c) + tint(c == blue) },
      { c -> fill(c) + tint(c != red) },
    )
    for ((n, block) in blocks.withIndex()) {
      var followed = 0
      AnimationMismatches.reset()
      reports.clear()
      val tint = Tint(red)
      val moving = MovingDrawing("Canvas { … }")
      fun to(c: Color): JsonArray {
        now += 5_000
        tint.state.set(c)
        return record(moving, "same") { block(tint.state.value) }
      }
      to(red)
      // Back the way it came, and there again, too.
      for ((a, b) in listOf(red to blue, blue to red, red to blue)) {
        val said = reports.size
        val all = to(b)
        if (RecordedDrawForm.formOf(all)?.let { "parts" in it as JsonObject } == true) {
          followed++
          // One it begins to follow again on its way is at its target there, which it says.
          if (reports.size == said) rightOnTheWay(all, a, b, block)
        } else {
          assertTrue(reports.any { "cannot follow it" in it }, "$n: it jumps to $b without a word")
        }
      }
      println("Moving drawings: condition $n on a colour is followed on $followed of 3 ways")
    }
  }

  /** From the middle of its way the host mixes to a third colour, over colours no run has seen. */
  @Test fun aThirdColourBeforeItHasArrivedIsRefusedAloud() {
    val tint = Tint(red)
    val moving = MovingDrawing("Canvas { … }")
    fun to(c: Color): JsonArray {
      tint.state.set(c)
      return record(moving, "same") { fill(tint.state.value) }
    }
    to(red)
    now += 5_000
    assertTrue("parts" in (split(to(blue)).second as JsonObject))
    now += 100
    // Turned round it goes back the same way.
    val back = to(red)
    assertTrue("parts" in (split(back).second as JsonObject))
    assertEquals(emptyList(), reports)
    now += 100
    val (still, form) = split(to(green))
    assertEquals(JsonArray(fill(green)), still)
    assertTrue("parts" !in (form as JsonObject))
    assertTrue("goes to a third colour before it has arrived" in reports.single(), "$reports")
    now += 5_000
    rightOnTheWay(to(blue), green, blue, ::fill)
    assertEquals(1, reports.size, "$reports")
  }

  // Values the app derives from a moving one.

  @Test fun aDerivedConditionIsFollowed() {
    for (drawsValue in listOf(true, false)) {
      val p = Value("p")
      val done = derivedStateOf { p.state.value > 0.9f }
      val moving = MovingDrawing("Canvas { … }")
      fun block(x: Float, tick: Boolean) = listOf(line(if (drawsValue) 360f * x else 5f)) + if (tick) listOf(line(7f, 8f)) else emptyList()
      var all = JsonArray(emptyList())
      for (t in listOf(0f, 1f)) {
        p.to(t)
        // The screen shows it too, and has read it first.
        assertEquals(t > 0.9f, done.value)
        all = record(moving, "same") { block(if (drawsValue) p.state.value else 0f, done.value) }
      }
      right(all, 0f, 1f) { x -> block(x, x > 0.9f) }
      assertEquals(emptyList(), reports)
    }
  }

  /** What the rest of the app reads is never what a trial run made of it. */
  @Test fun aDerivedValueFirstReadInATrialRunIsTheAppsOwn() {
    val p = Value("p")
    val percent = derivedStateOf { p.state.value * 100f }
    val moving = MovingDrawing("Canvas { … }")
    for (t in listOf(0f, 1f)) {
      p.to(t)
      record(moving, "same") { p.state.value.let { if (it > 0.1f && it < 1f) listOf(line(percent.value)) else listOf(line(5f)) } }
    }
    assertEquals(100f, percent.value, "what the screen shows")
    p.to(0.25f)
    assertEquals(25f, percent.value, "and it changes")
  }

  // How long the old drawing stays.

  private var asked = false

  /** Frames until the recording that shows the present target. */
  private fun framesUntil(moving: MovingDrawing, run: DrawingRun, old: JsonArray): Pair<Int, JsonArray> {
    var last = moving.record("same", run) { asked = true }
    var frames = 0
    while (last === old) {
      check(asked && frames++ < 100) { "it stays as it was" }
      time += 16_000_000
      val before = moving.askedAgain
      asked = moving.frame(time)
      if (moving.askedAgain != before) last = moving.record("same", run) { asked = true }
    }
    return frames to last
  }

  /** So slow a search that it would take a hundred frames: the target after ten, and the way there from the next target on. */
  @Test fun theOldDrawingStaysTenFramesAtMost() {
    DrawingBudget.perFrame = 60
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x")
    val run = run { chart(value.state.value) }
    value.to(0f)
    val old = moving.record("same", run) { asked = true }
    value.to(1f)
    val (frames, there) = framesUntil(moving, run, old)
    assertEquals(10, frames)
    assertEquals(JsonArray(chart(1f)), split(there).first, "the target at rest")
    assertTrue("parts" !in (split(there).second as JsonObject), "and nothing that moves")
    var more = 0
    val recordings = moving.askedAgain
    while (asked) {
      check(more++ < 400) { "it never ends" }
      time += 16_000_000
      asked = moving.frame(time)
    }
    assertEquals(recordings, moving.askedAgain, "what is found then does not take the drawing back on its way")
    val again = moving.record("same", run) { asked = true }
    assertTrue("parts" !in (split(again).second as JsonObject), "nor does another recording at this target")
    // The host is still on its way there: it would draw the way back from where it is, and the drawing shows the target already.
    value.to(0.5f)
    val between = moving.record("same", run) { asked = true }
    assertEquals(JsonArray(chart(0.5f)), split(between).first)
    assertTrue("parts" !in (split(between).second as JsonObject), "it jumped there and would go back on the way")
    now += 5_000
    value.to(0f)
    val (next, back) = framesUntil(moving, run, between)
    assertTrue(next <= 10, "$next frames")
    assertTrue("parts" in (split(back).second as JsonObject), "after $next frames")
    right(back, 1f, 0f, ::chart)
    assertEquals(emptyList(), reports)
  }

  /** Each time it is known too late, at ten new targets in a row: the drawing jumps, but no state changes on every frame. */
  @Test fun tenLateTargetsAreNotStateThatChangesOnEveryFrame() {
    DrawingBudget.perFrame = 60
    val moving = MovingDrawing("Canvas { … }")
    val value = Value("x")
    value.to(0f)
    var width = 1f
    val run = run { chart(value.state.value) + line(width * value.state.value) }
    var shown = moving.record(width, run) { asked = true }
    for (k in 1..12) {
      now += 5_000
      width++
      value.to((k % 2).toFloat())
      var frames = 0
      val old = shown
      var last = moving.record(width, run) { asked = true }
      while (last === old) {
        check(frames++ < 100) { "it stays as it was" }
        time += 16_000_000
        val before = moving.askedAgain
        moving.frame(time)
        if (moving.askedAgain != before) last = moving.record(width, run) { asked = true }
      }
      shown = last
    }
    assertEquals(emptyList(), reports)
  }

  /** State that changes on every frame: it stops for a moment, and each time it tries again only after a pause twice as long. */
  @Test fun aDrawingThatIsNeverFoundInTimeStopsLessAndLessOften() {
    DrawingBudget.perFrame = 60
    val turning = AnimatedRef(1, null, infiniteTo = JsonPrimitive(1f), label = "turn")
    val value = Value("x").also { it.handle.ref = turning }
    value.to(0f)
    val moving = MovingDrawing("Canvas { … }")
    val starts = mutableListOf<Long>()
    var before: JsonArray? = null
    var stopped = false
    for (frame in 0 until 2000) {
      now = frame * 16L
      time += 16_000_000
      moving.frame(time)
      val all = moving.record(Any(), run { chart(value.state.value) + line(frame.toFloat()) }) { }
      if (all === before && !stopped) starts += now
      stopped = all === before
      before = all
    }
    val pauses = starts.zipWithNext { a, b -> b - a }
    assertTrue(pauses.size >= 3, "it stopped at $starts")
    for ((a, b) in pauses.zipWithNext()) assertTrue(b > a * 3 / 2, "the pauses do not grow: $pauses")
  }

  /** Eight parts, each with its own many commands: more than a host reads. It says so, instead of a form that the host leaves out. */
  @Test fun aFormThatAHostWouldNotReadIsRefusedHere() {
    val grid = List(6500) { line(it.toFloat()) }
    val said = refusal(0f, 1f) { p -> List((1..7).count { p > it / 10f }) { line(1f) } + line(p) + grid }
    assertTrue("more than a host reads" in said, said)
  }

  // Refusals.

  @Test fun aCountIsRefused() {
    val said = refusal(0f, 40f) { p -> List(p.toInt().coerceAtLeast(0)) { line(it.toFloat()) } }
    assertTrue("a count or a text" in said, said)
    assertTrue(runs <= 45, "$runs runs to say so")
  }

  @Test fun aTextIsRefused() {
    val said = refusal(0f, 40f) { p -> listOf(JsonObject(mapOf("c" to JsonPrimitive(1), "a" to JsonObject(mapOf("text" to JsonPrimitive("${p.toInt()}%")))))) }
    assertTrue("a count or a text" in said, said)
  }

  /** A finger and an endless animation never come to rest: nothing to wait for, and the drawing is a plain one. */
  @Test fun twoValuesThatNeverComeToRestAreRefused() {
    val s = swipe()
    val turning = Value("turn").also { it.handle.ref = AnimatedRef(it.handle.id, null, infiniteTo = JsonPrimitive(1f), label = "turn") }
    turning.to(0f)
    val all = record(MovingDrawing("Canvas { … }")) { listOf(line(turning.state.value, s.field(1))) }
    assertEquals(null, RecordedDrawForm.formOf(all))
    assertTrue(reports.count { "2 of its values are on their way at once" in it } == 1, "$reports")
  }

  /** The animation is over after a while, and the drawing goes back to following the finger by itself. */
  @Test fun aGestureIsFollowedAgainWhenAnAnimationHasArrived() {
    val s = swipe()
    val p = Value("p")
    val moving = MovingDrawing("Canvas { … }")
    val block = { x: Float, y: Float -> listOf(line(20f * x, 80f * y)) }
    val run = run { block(p.state.value, s.field(1)) }
    var last = JsonArray(emptyList())
    fun frame() {
      time += 16_000_000
      now += 16
      val before = moving.askedAgain
      moving.frame(time)
      if (moving.askedAgain != before) last = moving.record("same", run) { }
    }
    p.to(0f)
    last = moving.record("same", run) { }
    repeat(20) { frame() }
    for (i in 0..10) rightAt(last, block(0f, i / 10f), 0f, i / 10f)
    p.to(1f)
    last = moving.record("same", run) { }
    assertTrue("parts" !in (split(last).second as JsonObject))
    assertTrue("2 of its values are on their way at once" in reports.single(), "$reports")
    repeat(200) { frame() }
    for (i in 0..10) rightAt(last, block(1f, i / 10f), 1f, i / 10f)
    assertEquals(1, reports.size, "$reports")
  }

  /** The host starts a value at the first target it is told. */
  @Test fun aValueFirstReadOnItsWayIsReported() {
    val p = Value("p")
    val moving = MovingDrawing("Canvas { … }")
    var shown = false
    fun record() = record(moving, shown) { listOf(line(if (shown) p.state.value else 0f)) }
    p.to(0f)
    record()
    p.to(1f)
    shown = true
    record()
    assertTrue("begins to read the animated value 'p'" in reports.single() && "while it is on its way" in reports.single(), "$reports")
  }

  /** A gesture's field behind a `derivedStateOf`: the trial runs cannot put a value there. */
  @Test fun aFieldBehindADerivedValueIsRefusedAloud() {
    val s = swipe()
    val far = derivedStateOf { s.field(1) > 0.5f }
    val all = record(MovingDrawing("Canvas { … }")) { listOf(line(if (far.value) 1f else 2f)) }
    assertEquals(null, RecordedDrawForm.formOf(all))
    assertTrue(reports.count { "`derivedStateOf`" in it && "cannot follow it" in it } == 1, "$reports")
  }

  /** What was not known in time jumps, and a debug build says so, once. */
  @Test fun aLateJumpIsReportedOnceInADebugBuild() {
    for (debugBuild in listOf(true, false)) {
      AnimationMismatches.reset()
      reports.clear()
      DrawingBudget.perFrame = 60
      val moving = MovingDrawing("Canvas { … }")
      val value = Value("x")
      val run = object : DrawingRun {
        override fun still() = JsonArray(chart(value.state.value))
        override fun trial() = still()
        override val debug get() = debugBuild
      }
      value.to(0f)
      var shown = moving.record("first", run) { asked = true }
      for (k in 1..3) {
        now += 5_000
        value.to((k % 2).toFloat())
        // Another capture each time: what was found for the last one is not known to hold.
        val old = shown
        shown = moving.record(k, run) { asked = true }
        var frames = 0
        while (shown === old) {
          check(frames++ < 100) { "it stays as it was" }
          time += 16_000_000
          val before = moving.askedAgain
          moving.frame(time)
          if (moving.askedAgain != before) shown = moving.record(k, run) { asked = true }
        }
        assertTrue("parts" !in (split(shown).second as JsonObject), "it is too slow to be found")
      }
      if (debugBuild) assertTrue("was not known within 10 guest frames, so it jumped" in reports.single(), "$reports") else assertEquals(emptyList(), reports)
    }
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
    val block = { p: Float -> List(p.toInt().coerceAtLeast(0)) { line(it.toFloat()) } }
    recorded(moving, value, listOf(0f, 40f, 20f, 40f), block = block)
    recorded(moving, value, listOf(20f), block = block)
    assertEquals(1, runs)
    assertEquals(1, reports.size, "said once")
  }

  /** `Color.Unspecified` before a theme or a picture has given the colour: it can follow every colour after it. */
  @Test fun aCauseThatPassesIsTriedAgain() {
    val handle = ColorReadHandle().also { it.ref = AnimatedRef(it.id, null, label = "tint") }
    val moving = MovingDrawing("Canvas { … }")
    val state = LoggedState(Color.Unspecified, handle)
    repeat(5) { record(moving) { fill(state.value) } }
    assertTrue("Color.Unspecified" in reports.single(), "$reports")
    state.set(Color(0xFFE53935))
    record(moving) { fill(state.value) }
    now += 5_000
    state.set(Color(0xFF1E88E5))
    val (_, form) = split(record(moving) { fill(state.value) })
    assertTrue("parts" in (form as JsonObject), "$form")
  }

  /** The guest's work for one open. A number is fitted at its own cost, not at that of the drawing's still commands. */
  @Test fun theCostOfARingAndOfAChart() {
    fun cost(name: String, from: Float = 0f, block: (Float) -> List<JsonElement>): Int {
      // All in one frame, to see what it takes of the budget.
      DrawingBudget.perFrame = 1_000_000
      recorded(MovingDrawing("Canvas { … }"), Value("x"), listOf(from, 1f), block = block)
      println("Moving drawings: $name takes $runs runs of its block for a new target, and ${(1_000_000 - DrawingBudget.left) / 900.0} frames' budgets")
      DrawingBudget.perFrame = DrawingBudget.PER_FRAME
      return runs
    }
    val ring = cost("a ring") { listOf(line(0f, 360f), line(-90f, 360f * it)) }
    val chart = cost("30 bars that grow together") { p -> List(30) { i -> line(i * 10f, 100f - p * (20f + i)) } }
    cost("5 bars that grow one after another") { p -> List(5) { i -> line(100f - (p * 5f - i).coerceIn(0f, 1f) * (40f + i)) } }
    cost("12 bars in 4 groups, one after another", block = ::chart)
    cost("a root", from = 0.1f) { listOf(line(40f * sqrt(it.coerceAtLeast(0f)))) }
    cost("a square", from = -1f) { listOf(line(40f * it * it)) }
    cost("a needle") { p -> ((-135f + 270f * p) * PI.toFloat() / 180f).let { listOf(line(40f + 32f * sin(it), 40f - 32f * cos(it))) } }
    // Each recording of the block itself counts too: one when the target changes, and one when the fit is there.
    assertTrue(max(ring, chart) <= 23 && abs(ring - chart) <= 2, "$ring and $chart runs")
  }

  private companion object {
    /** One clock for all tests: the budget knows a new frame by its time. */
    var time = 0L
  }
}
