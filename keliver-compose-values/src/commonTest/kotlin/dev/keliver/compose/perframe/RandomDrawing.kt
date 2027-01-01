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

import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import dev.keliver.compose.animation.core.AnimatedRef
import dev.keliver.compose.animation.core.AnimationMismatches
import dev.keliver.compose.animation.core.AnimationSpec
import dev.keliver.compose.animation.core.ColorReadHandle
import dev.keliver.compose.animation.core.FloatReadHandle
import dev.keliver.compose.animation.core.LoggedState
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.animation.core.spring
import dev.keliver.compose.animation.core.tween
import dev.keliver.compose.animation.core.wire
import dev.keliver.compose.remote.PerFrameField
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.graphics.ColorCodec
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RecordedDrawForm
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Random drawing blocks over random animations: what the host draws from the recording is compared, at many places on the way, with the
 * block drawn there directly. Each is right within the tolerance, or refused aloud; anything else is a wrong picture without a word.
 */
internal class RandomDrawing(private val seed: Int) {
  private val random = Random(seed)

  /** The values where the block runs: the animations' own states, or a place on the way. */
  private interface Place {
    fun number(i: Int): Float
    fun color(i: Int): Color
    fun derived(k: Int): Boolean
  }

  private class Node<T>(val text: String, val of: (Place) -> T)

  /** An animation to targets, one that never ends, or a gesture's field. */
  private enum class Kind { TARGETS, ENDLESS, GESTURE }

  private class Input(val kind: Kind, val isColor: Boolean, val unit: Float, val spec: AnimationSpec<Float>?, val overshoots: Boolean) {
    val handle: ReadHandle<*> = if (isColor) ColorReadHandle() else FloatReadHandle()
    var state: LoggedState<*>? = null
    val gesture = RemoteObject(RemoteObject.nextId(), 9, name = "SwipeToDismissBoxState").apply {
      perFrame(1, PerFrameField("SwipeToDismissBoxState.progress", 0f, 1f, 0f, 1f))
    }

    /** Where it stands on the host, and where it goes: a number, or a colour's channels. */
    var from = floatArrayOf()
    var to = floatArrayOf()
    val targets = ArrayList<FloatArray>()

    /** What the guest reads at rest. */
    val rest: FloatArray get() = if (kind == Kind.TARGETS) to else from
    val live: Float get() = if (kind == Kind.GESTURE) gesture.read(1)?.jsonPrimitive?.floatOrNull ?: 0f else state!!.value as Float
  }

  private fun <T> List<T>.one(): T = this[random.nextInt(size)]
  private fun chance(percent: Int) = random.nextInt(100) < percent

  private val inputs = List(1 + random.nextInt(4)) {
    val spec = random.nextInt(4)
    val kind = if (chance(15)) listOf(Kind.ENDLESS, Kind.GESTURE).one() else Kind.TARGETS
    Input(
      kind,
      isColor = kind == Kind.TARGETS && chance(20),
      unit = if (kind == Kind.GESTURE || chance(80)) 1f else 100f,
      spec = when (spec) {
        0 -> null
        1 -> if (chance(50)) spring(dampingRatio = 0.5f) else spring(stiffness = 200f)
        else -> tween(150 + 50 * random.nextInt(8))
      },
      overshoots = kind == Kind.TARGETS && spec < 2,
    ).also {
      if (kind == Kind.TARGETS) {
        it.handle.ref = AnimatedRef(it.handle.id, it.spec?.wire)
      } else {
        it.from = floatArrayOf(if (kind == Kind.GESTURE) 0f else NUMBERS.one() * it.unit)
        it.to = floatArrayOf(if (kind == Kind.GESTURE) 1f else NUMBERS.one() * it.unit)
        it.targets += listOf(it.from, it.to)
        it.handle.ref = AnimatedRef(it.handle.id, tween<Float>(300).wire, infiniteTo = JsonPrimitive(it.to[0]))
        it.state = LoggedState(it.from[0], it.handle as FloatReadHandle)
      }
    }
  }
  private val goes = inputs.indices.filter { inputs[it].kind == Kind.TARGETS }

  private fun target(input: Input): FloatArray = if (input.isColor) channels(COLORS.one()) else floatArrayOf(NUMBERS.one() * input.unit)

  /** What each goes to in turn; made first, because the conditions are about them. */
  private val steps: List<Map<Int, FloatArray>> = List(2 + random.nextInt(3)) { step ->
    // Mostly one at a time: more are refused.
    val several = if (chance(25)) goes.filter { chance(60) } else emptyList()
    val moving = if (step == 0 || goes.isEmpty()) goes else several.ifEmpty { listOf(goes.one()) }
    moving.associateWith { target(inputs[it]) }
  }.also { all -> for (s in all) for ((i, t) in s) inputs[i].targets += t }

  private val numbers = inputs.indices.filter { !inputs[it].isColor }
  private val colors = inputs.indices.filter { inputs[it].isColor }
  private val conditions = ArrayList<Node<Boolean>>()

  private fun atom(): Node<Boolean> {
    if (colors.isNotEmpty() && (numbers.isEmpty() || chance(25))) {
      val i = colors.one()
      val t = color(inputs[i].targets.one())
      if (chance(50)) {
        val (name, of) = CHANNELS.one()
        val edge = fr(of(t) + listOf(-0.2f, -0.05f, 0.05f, 0.2f).one())
        return if (chance(50)) Node("c$i.$name > $edge") { of(it.color(i)) > edge } else Node("c$i.$name < $edge") { of(it.color(i)) < edge }
      }
      return Node("c$i == ${t.argb.toUInt().toString(16)}") { it.color(i) == t }
    }
    val i = numbers.one()
    val unit = inputs[i].unit
    val t = inputs[i].targets.one()[0]
    val side = if (chance(50)) 1 else -1
    val edge = when (random.nextInt(4)) {
      0 -> t
      1 -> fr(t + side * listOf(0.01f, 0.03f, 0.1f).one() * unit)
      2 -> fr(round(random.nextFloat() * 100f) / 100f * unit)
      else -> fr(t + side * 0.5f * unit)
    }
    return when (random.nextInt(if (edge == t) 7 else 5)) {
      0 -> Node("v$i > $edge") { it.number(i) > edge }
      1 -> Node("v$i >= $edge") { it.number(i) >= edge }
      2 -> Node("v$i < $edge") { it.number(i) < edge }
      3 -> Node("v$i <= $edge") { it.number(i) <= edge }
      4 -> {
        val end = fr(edge + listOf(0.12f, 0.3f).one() * unit)
        Node("v$i in $edge..$end") { p -> p.number(i).let { it >= edge && it <= end } }
      }
      5 -> Node("v$i == $edge") { it.number(i) == edge }
      else -> Node("v$i != $edge") { it.number(i) != edge }
    }
  }

  /** Every condition, and those that are to be the other way round ([why]). */
  private val asked = ArrayList<Node<Boolean>>()
  private var turned = emptySet<Int>()

  private fun condition(): Node<Boolean> {
    val c = conditionOnly()
    val k = asked.size
    asked += c
    return Node(c.text) { p -> c.of(p) != (k in turned) }
  }

  private fun conditionOnly(): Node<Boolean> {
    val parts = List(if (chance(60)) 1 else 2 + random.nextInt(2)) { atom() }
    val all = chance(70)
    val c = if (parts.size == 1) {
      parts[0]
    } else if (all) {
      Node(parts.joinToString(" && ", "(", ")") { it.text }) { p -> parts.all { it.of(p) } }
    } else {
      Node(parts.joinToString(" || ", "(", ")") { it.text }) { p -> parts.any { it.of(p) } }
    }
    if (!chance(25)) return c
    val k = conditions.size
    conditions += c
    return Node("derived(${c.text})") { it.derived(k) }
  }

  private fun number(deep: Boolean): Node<Float> {
    if (numbers.isEmpty() || chance(10)) return random.nextInt(50).toFloat().let { c -> Node("$c") { c } }
    val i = numbers.one()
    val u = inputs[i].unit
    val a = (1 + random.nextInt(360)) / u
    return when (random.nextInt(if (deep) 12 else 5)) {
      0, 1, 2 -> Node("$a * v$i") { it.number(i) * a }
      3 -> (random.nextInt(5) / 5f * u).let { c -> Node("$a * (v$i - $c).coerceIn(0, $u / 2)") { p -> a * (p.number(i) - c).coerceIn(0f, u / 2) } }
      4 -> Node("50 * (v$i / $u)^2") { p -> (p.number(i) / u).let { it * it * 50f } }
      5 -> Node("40 * sin(3 * v$i / $u)") { p -> 40f * sin(3f * p.number(i) / u) }
      6 -> numbers.one().let { j -> Node("$a * v$i * v$j / ${inputs[j].unit}") { p -> a * p.number(i) * p.number(j) / inputs[j].unit } }
      7 -> Node("30 * abs(v$i / $u - 0.4)") { p -> 30f * abs(p.number(i) / u - 0.4f) }
      8 -> (2 + random.nextInt(5)).let { n -> Node("(v$i * $n / $u).toInt() * 10") { p -> (p.number(i) * n / u).toInt() * 10f } }
      9 -> (2 + random.nextInt(3)).let { n -> Node("v$i * 360 * $n / $u % 360") { p -> p.number(i) * 360 * n / u % 360f } }
      10 -> listOf(6f, 13f, 20f, 50f, 100f, 101f).one().let { w -> Node("20 * sin($w * v$i / $u)") { p -> 20f * sin(w * p.number(i) / u) } }
      else -> {
        val c = condition()
        val x = number(false)
        val y = number(false)
        Node("(if (${c.text}) ${x.text} else ${y.text})") { if (c.of(it)) x.of(it) else y.of(it) }
      }
    }
  }

  private fun line(vararg at: Float): JsonElement {
    val arguments = at.withIndex().associate { (i, x) -> "p$i" to JsonPrimitive(x) }
    return JsonObject(mapOf("c" to JsonPrimitive(818), "a" to JsonObject(arguments)))
  }

  private fun fill(c: Color): JsonElement = JsonObject(mapOf("c" to JsonPrimitive(824), "a" to JsonObject(mapOf("color" to ColorCodec.toJson(c)))))

  private fun lines(): Node<List<JsonElement>> {
    val n = List(1 + random.nextInt(3)) { number(true) }
    return Node(n.joinToString(", ", "line(", ")") { it.text }) { p -> listOf(line(*FloatArray(n.size) { n[it].of(p) })) }
  }

  private fun command(): Node<List<JsonElement>> = when (random.nextInt(8)) {
    0, 1, 2 -> lines()
    3 -> condition().let { c -> Node("tint(${c.text})") { listOf(fill(if (c.of(it)) Color(0xFF00FF00) else Color(0xFF0000FF))) } }
    4, 5 -> {
      val c = condition()
      val x = lines()
      val y = if (chance(50)) lines() else Node("nothing") { emptyList() }
      Node("if (${c.text}) ${x.text} else ${y.text}") { if (c.of(it)) x.of(it) else y.of(it) }
    }
    6 -> if (colors.isEmpty()) lines() else colors.one().let { i -> Node("fill(c$i)") { listOf(fill(it.color(i))) } }
    else -> if (numbers.isEmpty()) lines() else loop(numbers.one())
  }

  private fun loop(i: Int): Node<List<JsonElement>> {
    val n = 1 + random.nextInt(4)
    val u = inputs[i].unit
    return if (chance(50)) {
      Node("repeat((v$i * $n / $u).toInt()) line(it)") { p -> List((p.number(i) * n / u).toInt().coerceAtLeast(0)) { line(it.toFloat()) } }
    } else {
      Node("repeat($n) line(30 * (v$i * $n / $u - it).coerceIn(0, 1))") { p -> List(n) { k -> line(30f * (p.number(i) * n / u - k).coerceIn(0f, 1f)) } }
    }
  }

  private val commands = List(1 + random.nextInt(4)) { command() }

  private fun draw(at: Place): JsonArray = JsonArray(commands.flatMap { it.of(at) })

  private val live: Place = object : Place {
    override fun number(i: Int) = inputs[i].live
    override fun color(i: Int) = inputs[i].state!!.value as Color
    override fun derived(k: Int) = derived[k].value
  }
  private val derived: List<State<Boolean>> = conditions.map { c -> derivedStateOf { c.of(live) } }

  private inner class Stood(val at: List<FloatArray>) : Place {
    override fun number(i: Int) = at[i][0]
    override fun color(i: Int) = color(at[i])
    override fun derived(k: Int) = conditions[k].of(this)
  }

  /** How many recordings moved, and how many were refused aloud. */
  var followed = 0
    private set
  var refused = 0
    private set

  /** Places where the picture was wrong without a word: at most one way of one recording. */
  var wrong: String? = null
    private set

  /** What was missed there. */
  var kind: String? = null
    private set

  private val reports = ArrayList<String>()
  private var now = 0L
  private val moving = MovingDrawing("Canvas { … }")

  /** What the last recording told the host of: it animates those, and a value it is told of later stands at its target first. */
  private var told = emptySet<Int>()

  /** It jumps, aloud, and has not moved since: that is not said again. */
  private var said = false
  private var shown: JsonArray? = null

  fun play(): RandomDrawing {
    PerFrameBudget.clock = { now }
    DrawingBudget.perFrame = listOf(1_000_000_000, 1_000_000_000, DrawingBudget.PER_FRAME, 200).one()
    AnimationMismatches.sink = { reports += it }
    val sameBlock = chance(70)
    for ((n, step) in steps.withIndex()) {
      if (n > 0) pass(random.nextInt(3))
      for ((i, t) in step) inputs[i].go(t)
      if (chance(50)) derived.forEach { it.value }
      reports.clear()
      AnimationMismatches.reset()
      record(if (sameBlock) "same" else n, n)
      for ((k, d) in derived.withIndex()) {
        if (wrong == null && d.value != conditions[k].of(Stood(inputs.map { it.rest }))) wrong = "step $n: the app's own derived value $k is a trial run's"
      }
      if (wrong != null) break
    }
    return this
  }

  /** Time until the next targets: the animations are on their way, have just arrived, or stand still for long. */
  private fun pass(what: Int) {
    val u = if (what == 0) random.nextFloat() else 1f
    now += if (what == 0) 20 else if (what == 1) 1_500 else 60_000
    for (i in goes) inputs[i].let { it.from = between(it, u, 1f) }
  }

  @Suppress("UNCHECKED_CAST")
  private fun Input.go(target: FloatArray) {
    to = target
    val value: Any = if (isColor) color(target) else target[0]
    val s = state as LoggedState<Any>?
    if (s != null) {
      s.set(value)
    } else {
      from = target
      state = LoggedState(value, handle as ReadHandle<Any>)
    }
  }

  /** Records for step [n], and looks at every recording that is shown until no more frames are asked for. */
  private fun record(key: Any, n: Int) {
    val run = object : DrawingRun {
      override fun still() = draw(live)
      override fun trial() = still()
      override val debug get() = true
    }
    val before = shown
    var asked = false
    fun next() {
      val all = moving.record(key, run) { asked = true }
      if (all === shown) return
      // A page's first frame does not wait for how an endless animation is followed: that comes next.
      val first = shown == null && asked
      shown = all
      for (i in goes) inputs[i].let { if (it.handle.hasArrived()) it.from = it.to }
      look(all, n, first)
    }
    next()
    val first = shown
    var frames = 0
    while (asked && wrong == null) {
      check(frames++ < 2000) { "it never ends" }
      time += 16_000_000
      now += 16
      val recordings = moving.askedAgain
      asked = moving.frame(time)
      if (moving.askedAgain != recordings) next()
      if (shown === before && frames > 10 && wrong == null) wrong = "step $n: the drawing stays as it was"
    }
    if (shown === before && wrong == null) wrong = "step $n: the drawing stays as it was for ever"
    if (before == null && shown === first && wrong == null) look(shown!!, n, first = false)
  }

  /** Where [i] is after the share [u] of its way; at the end, [past] is how far it goes past it. */
  private fun between(i: Input, u: Float, past: Float): FloatArray = when {
    u >= 1f && (past == 1f || i.isColor || i.from.contentEquals(i.to)) -> i.to
    i.isColor -> mixed(i.from.doubles(), i.to.doubles(), u.toDouble()).let { c -> FloatArray(4) { (c[it] * 255).roundToInt() / 255f } }
    else -> floatArrayOf(fr(i.from[0] + (i.to[0] - i.from[0]) * if (u >= 1f) past else u))
  }

  private fun look(all: JsonArray, step: Int, first: Boolean) {
    val form = RecordedDrawForm.formOf(all) as JsonObject?
    val still = if (form == null) all else JsonArray(all.dropLast(1))
    val compiled = form?.takeIf { "parts" in it }?.let { RecordedDrawForm.compile(it, still) }
    // The form names only the values the drawing reads, in its own order.
    val order = (form?.get("in") as JsonArray?).orEmpty().map { e ->
      val id = ID.find(e.toString())!!.groupValues[1]
      inputs.indexOfFirst { if (it.kind == Kind.GESTURE) "\"$id\"" in "$e" && it.gesture.id == id else "remote" !in "$e" && it.handle.id.toString() == id }
    }
    if (compiled != null) {
      followed++
      said = false
    }
    if (reports.any { "cannot follow it" in it || "was not known within" in it }) {
      refused++
      said = true
    }
    val late = order.filter { it in goes && it !in told && !inputs[it].from.contentEquals(inputs[it].to) }
    told = order.toSet()
    if (late.isNotEmpty() && !said && reports.none { "at its target at once" in it }) {
      wrong = "step $step of ${steps.size}: the host is told of $late when they move already, without a word"
      return
    }
    // The host has it at its target at once.
    for (i in late) inputs[i].let { it.from = it.to }
    if (first) return

    fun compare(way: String, place: List<FloatArray>): Boolean {
      fun formAt(place: List<FloatArray>): JsonArray {
        val slots = FloatArray(order.size * RecordedDrawForm.SLOTS)
        order.forEachIndexed { k, i -> place[i].copyInto(slots, k * RecordedDrawForm.SLOTS) }
        return compiled?.at(slots) ?: still
      }
      val actual = formAt(place)
      val expected = draw(Stood(place))
      if (close(expected, actual)) return true
      // A cut is found to a sixteen-thousandth of the range: the drawing is the one on its other side.
      for (i in numbers) {
        for (d in listOf(-6.2e-5f, -1e-6f, 1e-6f, 6.2e-5f)) {
          val near = draw(Stood(place.toMutableList().also { it[i] = floatArrayOf(fr(it[i][0] + d * inputs[i].unit)) }))
          if (close(near, actual, 0.1) && !close(near, expected, 0.1)) return true
        }
      }
      if (compiled != null || !said) {
        kind = why(place, actual, moving.fit?.model?.axes.orEmpty().filter { it.channel < 0 }.filter { it.input in order.indices }.associateBy { order[it.input] }, ::formAt)
        wrong = "$kind: $way, step $step of ${steps.size}, at ${place.map { it.toList() }} (from ${inputs.map { it.from.toList() }} to ${inputs.map { it.to.toList() }})" +
          "${if (compiled == null) ", where it jumps" else ""}:\n    expected $expected\n    was      $actual\n    form     $form"
      }
      return false
    }
    val speed = inputs.map { 1f + random.nextInt(4) }
    val turn = inputs.indices.shuffled(random)
    for (k in 0..WAY) {
      val u = k / WAY.toFloat()
      if (!compare("together", inputs.map { between(it, u, 1f) })) return
      if (!compare("each at its speed", inputs.mapIndexed { i, x -> between(x, (u * 4f / speed[i]).coerceAtMost(1f), 1f) })) return
      if (!compare("each on its curve", inputs.mapIndexed { i, x -> between(x, u.pow(speed[i] / 2), 1f) })) return
      if (!compare("one after another", inputs.mapIndexed { i, x -> between(x, (u * inputs.size - turn.indexOf(i)).coerceIn(0f, 1f), 1f) })) return
    }
    for (past in listOf(1.01f, 1.03f)) if (!compare("past the targets", inputs.map { between(it, 1f, if (it.overshoots) past else 1f) })) return
    repeat(WAY) { if (!compare("anywhere", inputs.map { between(it, random.nextFloat(), 1f) })) return }
  }

  /**
   * What was missed at [place], if it is one condition that was: one that holds there in less than a sixteenth of what was sampled of a
   * value ([NARROW], the limit docs/MOVING_DRAWINGS.md names), one on several values ([JOINT]), or another.
   */
  private fun why(place: List<FloatArray>, actual: JsonArray, axes: Map<Int, Axis>, formAt: (List<FloatArray>) -> JsonArray): String {
    val at = Stood(place)
    fun only(some: Set<Int>): Boolean {
      turned = some
      return close(draw(at), actual).also { turned = emptySet() }
    }
    fun narrow(c: Node<Boolean>) = axes.any { (i, axis) ->
      val step = (axis.high - axis.low) / 1600
      val holds = c.of(at)
      // The range ends there too: nothing is looked at beyond it.
      fun reach(sign: Int) = (1..100).firstOrNull { k ->
        fun differs(x: Float) = c.of(Stood(place.toMutableList().also { it[i] = floatArrayOf(x) })) != holds
        val x = place[i][0] + sign * k * step
        // One that is `v == target` too.
        x < axis.low || x > axis.high || differs(fr(x.toFloat())) || inputs[i].targets.any { abs(it[0] - x) <= step && (it[0] - place[i][0]) * sign > 0 && differs(it[0]) }
      }
      reach(-1)?.let { a -> reach(1)?.let { a + it <= 101 } } == true
    }
    val narrow = asked.indices.filter { narrow(asked[it]) }
    if (narrow.any { only(setOf(it)) } || (narrow.isNotEmpty() && only(narrow.toSet()))) return NARROW
    // A clamp beside a cut (`if (v < 1) v.coerceIn(0, 50) else 0`): no condition is narrow, and what the number does between them is.
    val spike = axes.any { (i, axis) ->
      val step = (axis.high - axis.low) / 1600
      fun right(sign: Int) = (1..100).firstOrNull { k ->
        val x = place[i][0] + sign * k * step
        val there = place.toMutableList().also { it[i] = floatArrayOf(fr(x.toFloat())) }
        x < axis.low || x > axis.high || close(draw(Stood(there)), formAt(there))
      }
      right(-1)?.let { a -> right(1)?.let { a + it <= 101 } } == true
    }
    if (spike) return SPIKE
    val joint = asked.indices.filter { k -> Regex("[vc]\\d").findAll(asked[k].text).map { it.value }.toSet().size > 1 }
    return if (joint.any { only(setOf(it)) }) JOINT else if (asked.indices.any { only(setOf(it)) }) "one condition" else OTHER
  }

  /**
   * [by]: a number is fitted to 0.01 and may be off by twice that at a run, so a jump of up to 0.04 between two runs can look like a part
   * of a steep curve. Anything larger is a fault.
   */
  private fun close(expected: JsonArray, actual: JsonArray, by: Double = 0.04): Boolean {
    val leaves = ArrayList<Leaf>()
    val a = FlatRecording().also { it.json(expected, leaves) }
    val b = FlatRecording().also { it.json(actual) }
    if (!a.sameShape(b)) return false
    return leaves.all { l -> (0 until l.parts).all { abs(l.number(a, it) - l.number(b, it)) <= if (l.kind == Leaf.COLOR) 3.0 else by + 4e-6 * abs(l.number(a, it)) } }
  }

  override fun toString() = "drawing $seed: ${commands.joinToString("; ") { it.text }}"

  companion object {
    private const val WAY = 60
    const val NARROW = "narrow"
    const val SPIKE = "spike"
    const val JOINT = "joint"
    const val OTHER = "other"

    /** One clock for all of them: the budget knows a new frame by its time. */
    private var time = 1_000_000_000_000L
    private val ID = Regex("\"(?:id|obj)\":\"?(\\w+)")
    private val NUMBERS = listOf(0f, 1f, 0f, 1f, 0.5f, 0.37f, 0.25f, 0.9f)
    private val CHANNELS = listOf<Pair<String, (Color) -> Float>>("alpha" to { it.alpha }, "red" to { it.red }, "green" to { it.green }, "blue" to { it.blue })
    private val COLORS = listOf(0xFF2E7D32, 0xFFC62828, 0xFF1E88E5, 0x80FFFFFF).map { it.toInt() }
    private fun channels(argb: Int) = FloatArray(4) { ((argb ushr (24 - 8 * it)) and 0xFF) / 255f }
    private fun FloatArray.doubles() = DoubleArray(size) { this[it].toDouble() }
    private fun color(channels: FloatArray) = Color(channels.fold(0) { argb, c -> (argb shl 8) or (c * 255).roundToInt() })

    /**
     * What is wrong without a word among the drawings of [seeds], and a line of how many were followed and refused. Conditions narrower than
     * a sixteenth of the range are the limit docs/MOVING_DRAWINGS.md names: counted, and not wrong.
     */
    fun play(seeds: IntRange): Pair<List<String>, String> {
      var followed = 0
      var refused = 0
      val wrong = ArrayList<String>()
      val kinds = HashMap<String?, Int>()
      for (seed in seeds) {
        val d = RandomDrawing(seed)
        try {
          d.play()
        } catch (e: Throwable) {
          throw IllegalStateException("$d: $e", e)
        }
        followed += d.followed
        refused += d.refused
        d.wrong?.let {
          // Within the limit too, but it could be a cut in the wrong place: to be looked at.
          if (d.kind == SPIKE) println("$d\n  $it")
          if (d.kind != NARROW && d.kind != SPIKE) wrong += "$d\n  $it"
          kinds[d.kind] = (kinds[d.kind] ?: 0) + 1
        }
      }
      val narrow = kinds.remove(NARROW) ?: 0
      val spikes = kinds.remove(SPIKE) ?: 0
      return wrong to "Random drawings: ${seeds.count()}, recordings that move $followed, refused aloud $refused, wrong without a word ${wrong.size} $kinds; " +
        "and $narrow conditions and $spikes spikes narrower than the documented sixteenth were missed"
    }
  }
}
