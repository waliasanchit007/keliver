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

import dev.keliver.compose.wire.Curve
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RecordedDrawForm
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * docs/MOVING_DRAWINGS.md: how the numbers of a recorded drawing follow the values it reads, found by recording it at several of them.
 *
 * - An [Axis] is one number that moves: an animated Float or Dp, a gesture's field, or one channel of an animated colour.
 * - The drawing runs at [POINTS] values spread evenly over each axis; with several axes one run moves all of them, each in its own order,
 *   so the number of runs does not grow with the axes. Every number is fitted from these same runs.
 * - Where the commands themselves differ between two values, the place is searched, and each side becomes a part of its own.
 * - A number is a constant or a straight line, or else pieces: lines, cubics and sines, that meet where neighbours cross (one run says
 *   whether they do) or jump where the value is searched. More runs are made only where a number needs them.
 *
 * Every trial value is a real `Float`: on Kotlin/JS a `Float` is an unrounded double, and a cut is where the host compares one.
 */

/** Values of one axis at which a drawing runs: neighbours are 1/16 of the range apart, the smallest band of a condition surely seen. */
internal const val POINTS = 17

/** A pixel's share a fitted number may be off by, for each pixel it moves, up to [TOLERATED] of them. */
internal const val TOLERANCE = 5e-4
internal const val TOLERATED = 20.0

/** What a colour's channel may be off by, of 255: its values are whole numbers. */
private const val COLOR_TOLERANCE = 1.01

/**
 * Why a drawing does not follow what it reads; the end of a sentence that starts with the place and the value. [passing]: because of
 * where a value stands now, so the next recording may do better. [wider]: perhaps only outside the targets the values have had. [thrown]:
 * the drawing itself throws there.
 */
internal class Unfollowable(message: String, val passing: Boolean = false, val wider: Boolean = !passing, val thrown: Boolean = false) : Exception(message)

/** The flat recording at rest is not the drawing's own: this drawing's trial runs are recorded as JSON instead. */
internal class NotFlat : Exception()

/** One moving number: [slot] of the form's inputs, sampled from [low] to [high], at [grid] or evenly; [channel] of a colour, or -1. */
internal class Axis(val input: Int, val channel: Int, val low: Double, val high: Double, private val grid: DoubleArray? = null) {
  val slot: Int get() = input * RecordedDrawForm.SLOTS + max(channel, 0)

  /** The trial value nearest to [x]. A guest's colour keeps 8 bits for a channel. */
  fun near(x: Double): Double = if (channel >= 0) round(x * 255) / 255 else fr(x).toDouble()

  fun between(a: Double, b: Double, fraction: Double): Double = near(a + (b - a) * fraction)

  /** Value [i] of [POINTS]. */
  fun point(i: Int): Double = if (grid != null) {
    grid[i]
  } else if (i == POINTS - 1) {
    high
  } else {
    between(low, high, i / (POINTS - 1.0))
  }

  /** Trial values in order, as integers: neighbours differ by 1. */
  private fun key(x: Double): Long = if (channel >= 0) round(x * 255).toLong() else key(x.toFloat())
  private fun fromKey(k: Long): Double = if (channel >= 0) k / 255.0 else floatOfKey(k).toDouble()
  fun before(x: Double): Double = fromKey(key(x) - 1)
  fun after(x: Double): Double = fromKey(key(x) + 1)

  /** Whether [b] comes so soon after [a] that a change between them is not searched further. */
  fun narrow(a: Double, b: Double): Boolean = b - a <= (high - low) * NARROW || key(b) - key(a) <= 1

  fun middle(a: Double, b: Double): Double = between(a, b, 0.5).let { if (it > a && it < b) it else fromKey((key(a) + key(b)) / 2) }

  /** Where the host changes from the value before [cut] to [cut]: between two 8-bit values the host's own colour has others. */
  fun hostCut(cut: Double): Double = if (channel >= 0) cut - 0.5 / 255 else cut
}

private const val NARROW = 1.0 / 16384

private fun floatOfKey(k: Long): Float = fromKey(k)

/** How one number follows the axes. */
internal sealed class Follows {
  abstract fun at(p: DoubleArray): Double
  abstract fun json(axes: List<Axis>): JsonElement

  class Constant(private val value: Double) : Follows() {
    override fun at(p: DoubleArray) = value
    override fun json(axes: List<Axis>): JsonElement = short(value)
  }

  class One(val axis: Int, val f: List<Piece>) : Follows() {
    override fun at(p: DoubleArray) = f.at(p[axis])
    override fun json(axes: List<Axis>): JsonElement = JsonObject(mapOf("i" to slot(axes[axis]), "f" to f.json(axes[axis])))
  }

  /** `a(x) + (b(x) - a(x)) * g(y)`. */
  class Two(val i: Int, val j: Int, val a: List<Piece>, val b: List<Piece>, val g: List<Piece>) : Follows() {
    override fun at(p: DoubleArray): Double = a.at(p[i]).let { it + (b.at(p[i]) - it) * g.at(p[j]) }
    override fun json(axes: List<Axis>): JsonElement =
      JsonObject(mapOf("i" to slot(axes[i]), "j" to slot(axes[j]), "a" to a.json(axes[i]), "b" to b.json(axes[i]), "g" to g.json(axes[j])))
  }
}

/** A function's piece from [from] on; [numbers] as [Curve.value] takes them. */
internal class Piece(val from: Double, val numbers: DoubleArray)

private fun List<Piece>.at(x: Double): Double {
  var n = lastIndex
  while (n > 0 && x < this[n].from) n--
  return Curve.value(this[n].numbers, x)
}

private fun List<Piece>.json(axis: Axis): JsonElement = curve(this, axis)

private fun curve(pieces: List<Piece>, axis: Axis): JsonElement = JsonObject(
  buildMap {
    if (pieces.size > 1) put("x", JsonArray(pieces.drop(1).map { short(axis.hostCut(it.from)) }))
    put(
      "p",
      JsonArray(
        pieces.map { p ->
          val a = JsonArray(p.numbers.map(::short))
          when (p.numbers.size) {
            Curve.CUBIC -> JsonObject(mapOf("q" to a))
            Curve.SINE -> JsonObject(mapOf("s" to a))
            else -> a
          }
        },
      ),
    )
  },
)

private fun slot(a: Axis): JsonElement =
  if (a.channel < 0) JsonPrimitive(a.input) else JsonArray(listOf(JsonPrimitive(a.input), JsonPrimitive(a.channel)))

/** A number, colour or corner that moves, and how; each number may be off by its [tolerances]. */
internal class Moves(val leaf: Leaf, val numbers: List<Follows>, val tolerances: DoubleArray)

/** The drawing where each axis is in [from] (inclusive) to [below]: [commands] with [moves]. Its other numbers are those of [first]. */
internal class ModelPart(
  private val axes: List<Axis>,
  val from: List<Double?>,
  val below: List<Double?>,
  private val first: FlatRecording,
  val moves: List<Moves>,
  private val commands: JsonArray,
) {
  private val moved = BooleanArray(first.size).also { m -> for (x in moves) for (i in 0 until if (x.leaf.kind == Leaf.CORNER) 2 else 1) m[x.leaf.at + i] = true }

  fun holds(p: DoubleArray): Boolean = p.indices.all { i -> (from[i] ?: p[i]) <= p[i] && (below[i]?.let { p[i] < it } ?: true) }

  /** Whether [r] has these commands, and the same numbers but for those that move. */
  fun like(r: FlatRecording): Boolean = first.sameShape(r) && moved.indices.none { !moved[it] && r.numbers[it] != first.numbers[it] }

  /** Whether this is what the drawing is at [p]. */
  fun right(p: DoubleArray, r: FlatRecording): Boolean = like(r) && follow(p, r)

  /** [right] for the drawing [still] as it is sent, whose numbers have a few digits where a trial run's have more. */
  fun isStill(p: DoubleArray, still: JsonArray): Boolean {
    val r = FlatRecording().also { it.json(still) }
    val own = FlatRecording().also { it.json(commands) }
    return own.sameShape(r) && moved.indices.none { !moved[it] && r.numbers[it] != own.numbers[it] } && follow(p, r)
  }

  private fun follow(p: DoubleArray, r: FlatRecording): Boolean {
    for (m in moves) for (n in m.numbers.indices) if (!(abs(m.numbers[n].at(p) - m.leaf.number(r, n)) <= 2 * m.tolerances[n])) return false
    return true
  }

  private val json by lazy(LazyThreadSafetyMode.NONE) {
    buildMap {
      val whens = axes.indices.filter { from[it] != null || below[it] != null }.map { d ->
        JsonArray(listOf(slot(axes[d]), cut(axes[d], from[d]), cut(axes[d], below[d])))
      }
      if (whens.isNotEmpty()) put("when", JsonArray(whens))
      put("do", commands)
      if (moves.isNotEmpty()) put("out", JsonArray(moves.map { m -> m.leaf.json(m.numbers.map { it.json(axes) }) }))
    }
  }

  private fun cut(axis: Axis, x: Double?): JsonElement = if (x == null) JsonNull else short(axis.hostCut(x))

  /** [drawn]: this is the part that is drawn at rest ([DrawingModel.drawn]), whose commands are the still drawing's. */
  fun json(drawn: Boolean): JsonElement = JsonObject(if (drawn) json - "do" else json)
}

/** What a [DrawingSampler] found. [inside]: over the targets only, because it is not found where a spring overshoots them. */
internal class DrawingModel(val axes: List<Axis>, val parts: List<ModelPart>, val inside: Boolean) {
  /**
   * The part the drawing [still] at [rest] is of, or null: it is drawn like this there alone (`if (p == 1f && q == 1f)`), and every part
   * brings its own commands.
   */
  fun drawn(rest: DoubleArray, still: FlatRecording): ModelPart? = parts.firstOrNull { it.holds(rest) }?.takeIf { it.like(still) }

  /** The form's parts for a drawing that is [drawn] at rest, or null: nothing moves. */
  fun json(drawn: ModelPart?): List<JsonElement>? =
    if (parts.size == 1 && parts[0] === drawn && drawn.moves.isEmpty()) null else parts.map { it.json(it === drawn) }

  /** The values of axis [d] at which something changes. */
  fun cuts(d: Int): List<Double> {
    val all = HashSet<Double>()
    fun add(f: List<Piece>) = f.drop(1).forEach { all += it.from }
    for (p in parts) {
      p.from[d]?.let(all::add)
      for (m in p.moves) {
        for (n in m.numbers) {
          if (n is Follows.One && n.axis == d) add(n.f)
          if (n is Follows.Two && n.i == d) listOf(n.a, n.b).forEach(::add)
          if (n is Follows.Two && n.j == d) add(n.g)
        }
      }
    }
    return all.sorted()
  }
}

/**
 * How a drawing's numbers follow its [axes]. [run] is the drawing at a value of each axis, and [json] its commands; [rest] is where they
 * stand now, and [still] the drawing there.
 */
internal class DrawingSampler(
  private val axes: List<Axis>,
  private val rest: DoubleArray,
  /** Where they set off from, or [rest]. */
  private val start: DoubleArray,
  /** Whether they come to a stop at [rest], as an animation does at its target. */
  private val arrives: Boolean,
  /** A colour's way from [start] to [rest]: what two of its channels decide together shows on it. Empty for a number. */
  private val way: List<DoubleArray>,
  private val still: JsonArray,
  private val run: (DoubleArray) -> FlatRecording,
  private val json: (DoubleArray) -> JsonArray,
  /** Is told of the work done, and says whether the frame's share of it is used up; then [pause] waits for the next frame. */
  private val spent: (Int) -> Boolean,
  private val pause: suspend () -> Unit,
) {
  private var over = false

  private fun charge(units: Int) {
    over = spent(units)
  }

  private suspend inline fun breathe() {
    if (over) {
      over = false
      pause()
    }
  }

  private class Sample(val at: DoubleArray, val r: FlatRecording)

  /** The runs along one axis, the others standing at [origin], in order. */
  private class Line(val axis: Int, val origin: DoubleArray) {
    val xs = ArrayList<Double>()
    val all = ArrayList<FlatRecording>()
  }

  /** A run showed what those before it did not: the fit starts again, with all of them. */
  private class Again : Exception()

  private class Box(val low: DoubleArray, val high: DoubleArray, val from: List<Double?>, val below: List<Double?>) {
    fun holds(p: DoubleArray) = p.indices.all { p[it] >= low[it] && p[it] <= high[it] }
    val base = DoubleArray(low.size)
  }

  private val n = axes.size
  private val made = HashMap<Any, FlatRecording>()

  /** One recording of each shape met. */
  private val shapes = ArrayList<FlatRecording>()
  private val lines = HashMap<List<Double>, Line>()
  private val main = List(n) { d -> line(d, DoubleArray(n) { axes[it].between(axes[it].low, axes[it].high, 0.618) }) }

  private fun line(d: Int, origin: DoubleArray): Line = lines.getOrPut(origin.toMutableList().also { it[d] = -1.0 - d }) { Line(d, origin) }

  suspend fun at(p: DoubleArray): FlatRecording = take(p).also { breathe() }

  private suspend fun spend(units: Int) {
    charge(units)
    breathe()
  }

  /** [at] without the wait: a loop over it calls [breathe] itself. Many small `suspend` calls would cost more than the runs. */
  private fun take(p: DoubleArray): FlatRecording {
    val key: Any = if (n == 1) p[0] else p.toList()
    made[key]?.let { return it }
    val r = run(p)
    made[key] = r
    r.shapeId = shapes.indexOfFirst { it.sameShape(r) }
    if (r.shapeId < 0) {
      r.shapeId = shapes.size
      shapes += r
    }
    charge(RUN + AXIS * (n - 1) + r.size + 4 * r.shape.size)
    return r
  }

  private suspend fun Line.at(x: Double): FlatRecording = take(x).also { breathe() }

  private fun Line.take(x: Double): FlatRecording {
    var i = xs.size
    while (i > 0 && xs[i - 1] > x) i--
    if (i > 0 && xs[i - 1] == x) return all[i - 1]
    val r = take(origin.copyOf().also { it[axis] = x })
    xs.add(i, x)
    all.add(i, r)
    return r
  }

  /** One run of all axes: [i] goes through their points, each axis in another order. */
  private fun joint(i: Int): DoubleArray = DoubleArray(n) { d -> axes[d].point(((d % (POINTS - 1) + 1) * i + d / (POINTS - 1) * 5) % POINTS) }

  private fun irregular(low: DoubleArray, high: DoubleArray, k: Int) = DoubleArray(n) { axes[it].between(low[it], high[it], IRREGULAR[(k + it) % IRREGULAR.size]) }

  private val low = DoubleArray(n) { axes[it].low }
  private val high = DoubleArray(n) { axes[it].high }

  /**
   * Whether [model], fitted to an earlier recording, is what the drawing does now: at rest, at every value a first look would run it, and on
   * both sides of each cut. [sure]: nothing it depends on has changed, and a few values say that this is so.
   */
  suspend fun holds(model: DrawingModel, sure: Boolean): Boolean {
    if (!right(model, rest)) return false
    for (k in 0 until 2) if (!right(model, irregular(low, high, k))) return false
    if (!right(model, start)) return false
    for (p in way) if (!right(model, p)) return false
    if (sure) return true
    for (d in axes.indices) {
      for (c in model.cuts(d).take(MOST_CUTS)) {
        for (x in listOf(axes[d].before(c), c)) if (!right(model, main[d].origin.copyOf().also { it[d] = x })) return false
      }
    }
    for (i in 0 until POINTS) if (!right(model, joint(i))) return false
    return true
  }

  /** Throws [Unfollowable], and [NotFlat]. */
  suspend fun fit(inside: Boolean): DrawingModel {
    // At rest it is the drawing itself, twice.
    val leaves = ArrayList<Leaf>()
    val own = FlatRecording().also { it.json(still, leaves) }
    if (!same(own, at(rest))) throw NotFlat()
    repeat(RESTARTS) {
      try {
        val model = DrawingModel(axes, boxes().map { part(it, leaves) }, inside)
        if (!right(model, rest)) {
          // The host draws the still drawing where every animation has arrived. A gesture never does: there the form itself must be right.
          if (!arrives) throw Unfollowable("it draws something else just where its values stand now", passing = true)
          beside(model)
        }
        if (!right(model, start)) throw Unfollowable("it draws something else just where its value sets off from")
        for (p in way) if (!right(model, p)) throw Unfollowable("what it draws depends on two channels of a colour together", wider = false)
        return model
      } catch (e: Again) {
        // With the runs made so far.
      }
    }
    throw Unfollowable("its commands change with the value in too many places")
  }

  /** Whether [model] says what the drawing is at [p]. */
  suspend fun right(model: DrawingModel, p: DoubleArray): Boolean = at(p).let { r -> model.parts.firstOrNull { it.holds(p) }?.right(p, r) == true }

  /**
   * At rest the drawing is another than [model] says. Alone there (`if (c == Done)`) that is right, but not if it is the corner of where it
   * is so (`if (c.red > 0.9f && c.green > 0.9f)`): then it is so beside it too.
   */
  private suspend fun beside(model: DrawingModel) {
    for (after in listOf(false, true)) {
      val p = DoubleArray(n) { d -> (if (after) axes[d].after(rest[d]) else axes[d].before(rest[d])).coerceIn(low[d], high[d]) }
      if (!p.contentEquals(rest) && !right(model, p)) {
        throw Unfollowable("what it draws where it comes to rest depends on two channels of a colour together", wider = false)
      }
    }
  }

  private fun same(a: FlatRecording, b: FlatRecording): Boolean =
    a.size == b.size && (0 until a.size).all { abs(a.numbers[it] - b.numbers[it]) <= 1e-6 * abs(a.numbers[it]) }

  /** The parts of the axes' box in which the drawing has one shape each. */
  private suspend fun boxes(): List<Box> {
    val all = ArrayList<Sample>()
    if (n == 1) {
      for (i in 0 until POINTS) {
        main[0].take(axes[0].point(i))
        breathe()
      }
      for (k in 0 until 2) main[0].at(irregular(low, high, k)[0])
      // It has run there already. What is drawn only at a target (`if (p == 1f)`) lies between two of the other values.
      for (x in listOf(rest[0], start[0])) if (x >= low[0] && x <= high[0]) main[0].at(x)
    } else {
      for (p in List(POINTS, ::joint)) {
        all += Sample(p, take(p))
        breathe()
      }
      if (all.any { it.r.shapeId != all[0].r.shapeId }) for (l in main) sweep(l, low[l.axis], high[l.axis])
    }
    var boxes = listOf(Box(low, high, List(n) { null }, List(n) { null }))
    for (l in main) {
      val cuts = cuts(l)
      if (cuts.isEmpty()) continue
      if (boxes.size * (cuts.size + 1) > MAX_PARTS) tooMany()
      boxes = boxes.flatMap { b ->
        (0..cuts.size).map { k ->
          val from = cuts.getOrNull(k - 1)
          val below = cuts.getOrNull(k)
          Box(
            if (from == null) b.low else b.low.with(l.axis, from),
            if (below == null) b.high else b.high.with(l.axis, l.xs.last { it < below }),
            b.from.toMutableList().also { it[l.axis] = from },
            b.below.toMutableList().also { it[l.axis] = below },
          )
        }
      }
    }
    return boxes
  }

  private fun tooMany(): Nothing = throw Unfollowable("its commands change at more than ${MAX_PARTS - 1} values (a count or a text made from the value?)")

  private suspend fun sweep(l: Line, from: Double, to: Double) {
    if (from >= to) return
    l.at(from)
    l.at(to)
    // Where it stands now takes the place of the nearest value, but not of a quarter of the way, which a sine is looked for at.
    val now = rest[l.axis]
    val instead = if (now > from && now < to) (2 until POINTS step 4).minBy { abs(axes[l.axis].point(it) - now) } else -1
    var inside = 0
    for (k in 0 until POINTS step 2) {
      val x = if (k == instead) now else axes[l.axis].point(k)
      if (x > from && x < to) {
        l.at(x)
        inside++
      }
    }
    if (start[l.axis] > from && start[l.axis] < to) l.at(start[l.axis])
    if (inside < SWEPT) for (k in 1..SWEPT) l.at(axes[l.axis].between(from, to, k / (SWEPT + 1.0)))
  }

  /** The values from which on [l] has other commands. */
  private suspend fun cuts(l: Line): List<Double> {
    if ((1 until l.xs.size).count { l.all[it].shapeId != l.all[it - 1].shapeId } >= MAX_PARTS) tooMany()
    val cuts = ArrayList<Double>()
    var i = 1
    while (i < l.xs.size) {
      val before = l.all[i - 1]
      if (before.shapeId == l.all[i].shapeId) {
        i++
      } else if (axes[l.axis].narrow(l.xs[i - 1], l.xs[i])) {
        cuts += l.xs[i++]
        if (cuts.size >= MAX_PARTS) tooMany()
      } else {
        firstNot(l, l.xs[i - 1], l.xs[i]) { _, r -> r.shapeId == before.shapeId }
      }
    }
    return cuts
  }

  /**
   * The first value from [a], which is [below], to [b], which is not, that is not. A cut in a program is mostly a short decimal, and the
   * comparison is on either side of it, so those are tried before halving. Null: [below] could not say.
   */
  private suspend fun firstNot(l: Line, a: Double, b: Double, below: (Double, FlatRecording) -> Boolean?): Double? {
    val axis = axes[l.axis]
    var from = a
    var to = b
    var known = true
    suspend fun put(x: Double) {
      if (!known || x <= from || x >= to) return
      when (below(x, l.at(x))) {
        true -> from = x
        false -> to = x
        null -> known = false
      }
    }
    if (isRound(b) || stands(l, b)) put(axis.before(b))
    if (isRound(a) || stands(l, a)) put(axis.after(a))
    var turn = 0
    while (known && !axis.narrow(from, to)) {
      if (axis.channel < 0 && turn++ % 4 == 0) {
        val x = axis.near(shortest(from, to))
        put(x)
        put(if (to == x) axis.before(x) else axis.after(x))
      } else {
        put(axis.middle(from, to))
      }
    }
    return if (known) to else null
  }

  private suspend fun part(b: Box, ofStill: List<Leaf>): ModelPart {
    for (d in 0 until n) b.base[d] = axes[d].between(b.low[d], b.high[d], 0.618)
    val whole = b.from.all { it == null } && b.below.all { it == null }
    val samples = ArrayList<Sample>()
    suspend fun add(p: DoubleArray) {
      samples += Sample(p, at(p))
    }
    if (n == 1) {
      val l = main[0]
      fun inside() = l.xs.count { it >= b.low[0] && it <= b.high[0] }
      for (f in ENOUGH) if (b.low[0] < b.high[0] && inside() < ENOUGH.size) l.at(axes[0].between(b.low[0], b.high[0], f))
      for (i in l.xs.indices) if (l.xs[i] >= b.low[0] && l.xs[i] <= b.high[0]) samples += Sample(doubleArrayOf(l.xs[i]), l.all[i])
    } else {
      for (i in 0 until POINTS) joint(i).let { if (b.holds(it)) add(it) }
      if (!whole) for (i in 0 until POINTS step 2) add(DoubleArray(n) { d -> axes[d].between(b.low[d], b.high[d], ((d % 16 + 1) * i % POINTS) / 16.0) })
      for (k in 0 until 3) add(irregular(b.low, b.high, k))
    }
    val first = samples[0]
    if (samples.any { it.r.shapeId != first.r.shapeId }) {
      if (n == 1) throw Again()
      throw Unfollowable("which commands it has depends on two channels of a colour together", wider = false)
    }
    val moved = BooleanArray(first.r.size) { i -> samples.any { it.r.numbers[i] != first.r.numbers[i] } }
    // It holds where the drawing rests, and the drawing there is one of it: not one that is drawn there alone.
    val resting = at(rest)
    val drawn = b.from.indices.all { d -> (b.from[d] ?: rest[d]) <= rest[d] && (b.below[d]?.let { rest[d] < it } ?: true) } &&
      resting.shapeId == first.r.shapeId && moved.indices.none { !moved[it] && resting.numbers[it] != first.r.numbers[it] }
    val leaves = if (drawn) ofStill else ArrayList()
    val commands = if (drawn) still else json(first.at)
    if (!drawn) {
      spend(TREE * first.r.size)
      if (!same(FlatRecording().also { it.json(commands, leaves as MutableList<Leaf>) }, first.r)) throw NotFlat()
    }
    spend(samples.size * first.r.size / 4)
    val moving = leaves.filter { l -> moved[l.at] || (l.kind == Leaf.CORNER && moved[l.at + 1]) }
    if (moving.size > MAX_NUMBERS) throw Unfollowable("${moving.size} of its numbers move (at most $MAX_NUMBERS)")
    val runs = made.size
    val orders = List(n) { d -> if (n == 1) samples.indices.toList() else samples.indices.sortedBy { samples[it].at[d] } }
    val moves = moving.map { leaf ->
      val tolerances = DoubleArray(leaf.parts)
      val numbers = List(leaf.parts) { c ->
        val v = DoubleArray(samples.size) { leaf.number(samples[it].r, c) }
        val spread = v.max() - v.min()
        tolerances[c] = if (leaf.kind == Leaf.COLOR) COLOR_TOLERANCE else TOLERANCE * min(TOLERATED, spread) + 1e-6 * v.maxOf { abs(it) }
        spend(v.size)
        if (spread == 0.0) Follows.Constant(v[0]) else number(b, samples, orders, v, tolerances[c], leaf.kind == Leaf.COLOR) { leaf.number(it, c) }
      }
      Moves(leaf, numbers, tolerances)
    }
    val part = ModelPart(axes, b.from, b.below, first.r, moves, commands)
    // The runs a fit asked for may show another number that moves.
    if (made.size > runs && n == 1) {
      val l = main[0]
      for (i in l.xs.indices) if (l.xs[i] >= b.low[0] && l.xs[i] <= b.high[0] && !part.right(doubleArrayOf(l.xs[i]), l.all[i])) throw Again()
    }
    return part
  }

  private suspend fun number(b: Box, samples: List<Sample>, orders: List<List<Int>>, v: DoubleArray, tolerance: Double, color: Boolean, value: (FlatRecording) -> Double): Follows {
    for (d in 0 until n) straight(orders[d], samples, d, v, tolerance)?.let { return Follows.One(d, listOf(Piece(b.low[d], it))) }
    if (n == 1) return Follows.One(0, pieces(main[0], b.low[0], b.high[0], tolerance, !color, value))
    if (n <= MOST_PAIRED) {
      for (i in 0 until n) {
        for (j in i + 1 until n) {
          spend(PAIR)
          twoLines(b, i, j, samples, v)?.takeIf { fits(it, samples, v, tolerance) }?.let { return it }
        }
      }
    }
    val along = (0 until n).map { d -> line(d, b.base).also { sweep(it, b.low[d], b.high[d]) } }
    val follows = (0 until n).filter { d -> along[d].all.isNotEmpty() && along[d].all.maxOf(value) - along[d].all.minOf(value) > tolerance / 2 }
    if (follows.size > 2) throw Unfollowable("one of its numbers mixes ${follows.size} channels of a colour (two is the most)", wider = false)
    val found = when (follows.size) {
      1 -> Follows.One(follows[0], pieces(along[follows[0]], b.low[follows[0]], b.high[follows[0]], tolerance, !color, value))
      2 -> product(b, along[follows[0]], along[follows[1]], tolerance, !color, value)?.takeIf { fits(it, samples, v, tolerance) }
        ?: product(b, along[follows[1]], along[follows[0]], tolerance, !color, value)
      else -> null
    }
    return found?.takeIf { fits(it, samples, v, tolerance) }
      ?: throw Unfollowable("one of its numbers mixes two channels of a colour in a way that is not a(x) + b(x) * c(y)", wider = false)
  }

  private fun fits(f: Follows, samples: List<Sample>, v: DoubleArray, tolerance: Double) = v.indices.all { abs(f.at(samples[it].at) - v[it]) <= 2 * tolerance }

  /** [v] as a straight line of axis [d] alone. */
  private fun straight(order: List<Int>, samples: List<Sample>, d: Int, v: DoubleArray, tolerance: Double): DoubleArray? {
    val x0 = samples[order.first()].at[d]
    val x1 = samples[order.last()].at[d]
    if (x0 == x1) return null
    val line = line(x0, v[order.first()], x1, v[order.last()])
    // Not `line[1]`: a line between two equal values has none, which Kotlin/JS reads as a number that is within any tolerance.
    for (i in order) if (!(abs(Curve.value(line, samples[i].at[d]) - v[i]) <= tolerance)) return null
    return line
  }

  /** The nearest `c0 + c1 x + c2 y + c3 x y`, by least squares. */
  private fun twoLines(b: Box, i: Int, j: Int, samples: List<Sample>, v: DoubleArray): Follows? {
    if (b.low[i] == b.high[i] || b.low[j] == b.high[j]) return null
    val m = Array(4) { DoubleArray(5) }
    val t = DoubleArray(4)
    t[0] = 1.0
    for (s in samples.indices) {
      t[1] = 2 * (samples[s].at[i] - b.low[i]) / (b.high[i] - b.low[i]) - 1
      t[2] = 2 * (samples[s].at[j] - b.low[j]) / (b.high[j] - b.low[j]) - 1
      t[3] = t[1] * t[2]
      for (r in 0..3) {
        for (c in 0..3) m[r][c] += t[r] * t[c]
        m[r][4] += t[r] * v[s]
      }
    }
    for (c in 0..3) {
      val pivot = (c..3).maxBy { abs(m[it][c]) }
      if (abs(m[pivot][c]) < 1e-9) return null
      m[c] = m[pivot].also { m[pivot] = m[c] }
      for (r in 0..3) if (r != c) (m[r][c] / m[c][c]).let { f -> for (k in c..4) m[r][k] -= f * m[c][k] }
    }
    val c = DoubleArray(4) { m[it][4] / m[it][it] }
    fun along(y: Double) = listOf(Piece(b.low[i], line(b.low[i], c[0] - c[1] + y * (c[2] - c[3]), b.high[i], c[0] + c[1] + y * (c[2] + c[3]))))
    return Follows.Two(i, j, along(-1.0), along(1.0), listOf(Piece(b.low[j], line(b.low[j], 0.0, b.high[j], 1.0))))
  }

  /** `a(x) + (b(x) - a(x)) * g(y)`: at two values of y the number is a(x) and b(x). */
  private suspend fun product(b: Box, x: Line, y: Line, tolerance: Double, smooth: Boolean, value: (FlatRecording) -> Double): Follows? {
    val start = value(y.at(b.base[y.axis]))
    val far = y.xs.indices.maxBy { abs(value(y.all[it]) - start) }
    val span = value(y.all[far]) - start
    if (abs(span) <= tolerance) return null
    val a = pieces(x, b.low[x.axis], b.high[x.axis], tolerance / 2, smooth, value)
    val other = line(x.axis, b.base.with(y.axis, y.xs[far]))
    for (f in ENOUGH) other.at(axes[x.axis].between(b.low[x.axis], b.high[x.axis], f))
    val to = pieces(other, b.low[x.axis], b.high[x.axis], tolerance / 2, smooth, value)
    return Follows.Two(x.axis, y.axis, a, to, pieces(y, b.low[y.axis], b.high[y.axis], tolerance / 2 / abs(span), smooth) { (value(it) - start) / span })
  }

  // One function of one value.

  /** Samples [first] to [last] of a line, and the function through them. */
  private class Stretch(val first: Int, val last: Int, val numbers: DoubleArray)

  private suspend fun pieces(l: Line, from: Double, to: Double, tolerance: Double, smooth: Boolean, value: (FlatRecording) -> Double): List<Piece> {
    val axis = axes[l.axis]
    val shape = l.all[l.xs.indexOfFirst { it >= from }]
    while (true) {
      val inside = l.xs.indices.filter { l.xs[it] >= from && l.xs[it] <= to }
      if (inside.any { l.all[it].shapeId != shape.shapeId }) throw Again()
      val apart = apart(l, inside, tolerance, value)
      val xs = DoubleArray(apart.size) { l.xs[apart[it]] }
      val ys = DoubleArray(apart.size) { value(l.all[apart[it]]) }
      spend(2 * xs.size)
      val found = ArrayList<Stretch>()
      var i = 0
      while (i < xs.size) {
        found += longest(l, xs, ys, i, tolerance, smooth)
        i = found.last().last + 1
      }
      if (found.size > MAX_PIECES) throw Unfollowable("one of its numbers changes too irregularly with the value (more than $MAX_PIECES pieces)")
      val more = ArrayList<Double>()
      fun look(s: Stretch) {
        for (k in max(1, s.first)..min(xs.lastIndex, s.last + 1)) {
          if (axis.narrow(xs[k - 1], xs[k])) continue
          // Beside where it stands now: another number there alone has its two sides at once.
          val beside = if (stands(l, xs[k])) {
            axis.before(xs[k])
          } else if (stands(l, xs[k - 1])) {
            axis.after(xs[k - 1])
          } else {
            null
          }
          more += beside?.takeIf { it !in l.xs } ?: axis.middle(xs[k - 1], xs[k])
        }
      }
      val before = l.xs.size
      fun thin(s: Stretch) = spread(xs, s.first, s.last, 8) < 3
      // Several short ones next to each other are a curve that needs a closer look, and not lines that meet.
      for ((k, s) in found.withIndex()) {
        if (s.first == s.last || (thin(s) && (k > 0 && thin(found[k - 1]) || k < found.lastIndex && thin(found[k + 1])))) look(s)
      }
      if (more.isEmpty()) {
        val result = ArrayList<Piece>()
        for (k in found.indices) {
          val cut = if (k == 0) from else meet(l, xs, found[k - 1], found[k], tolerance, value) ?: break
          result += Piece(cut, found[k].numbers)
        }
        if (result.size == found.size) {
          // Two values are a line whatever is between them. A run that said where two functions meet may be the third.
          var right = true
          for ((k, s) in found.withIndex()) {
            if (!thin(s)) continue
            val x = unknown(l, result, k, to, tolerance, value) ?: continue
            right = false
            if (!x.isNaN()) more += x
          }
          if (right) return result
        }
      }
      for (x in more) l.at(x)
      if (l.xs.size == before) throw Unfollowable("one of its numbers changes too irregularly with the value")
    }
  }

  /**
   * Null if enough runs, with those made since the fit, say that piece [n] of [pieces] is right from where it begins to where it ends.
   * Else where to look next, or NaN: one of them says already that it is not.
   */
  private fun unknown(l: Line, pieces: List<Piece>, n: Int, to: Double, tolerance: Double, value: (FlatRecording) -> Double): Double? {
    val axis = axes[l.axis]
    val from = pieces[n].from
    val below = pieces.getOrNull(n + 1)?.from
    val inside = l.xs.indices.filter { l.xs[it] >= from && if (below == null) l.xs[it] <= to else l.xs[it] < below }
    if (inside.any { abs(Curve.value(pieces[n].numbers, l.xs[it]) - value(l.all[it])) > 2 * tolerance }) return Double.NaN
    val xs = DoubleArray(inside.size) { l.xs[inside[it]] }
    if (xs.isNotEmpty() && spread(xs, 0, xs.lastIndex, 8) >= 3) return null
    val ends = (listOf(from) + xs.toList() + listOf(below ?: to)).zipWithNext().maxBy { (a, b) -> b - a }
    return if (axis.narrow(ends.first, ends.second)) null else axis.middle(ends.first, ends.second)
  }

  /**
   * Of the samples [inside] those that say something of their own. Three next to each other, where the value stands and on both sides of it,
   * lie on every line through one of them: they would vouch for whatever is between it and the next sample.
   */
  private fun apart(l: Line, inside: List<Int>, tolerance: Double, value: (FlatRecording) -> Double): List<Int> {
    val numbers = inside.map { value(l.all[it]) }
    val same = tolerance + 4 * NARROW * (numbers.max() - numbers.min())
    val kept = ArrayList<Int>()
    for (k in inside.indices) {
      val before = kept.lastOrNull()
      if (before == null || !axes[l.axis].narrow(l.xs[inside[before]], l.xs[inside[k]]) || abs(numbers[k] - numbers[before]) > same) {
        kept += k
      } else if (stands(l, l.xs[inside[k]])) {
        kept[kept.lastIndex] = k
      }
    }
    return kept.map { inside[it] }
  }

  /**
   * How many of the samples [first] to [last] are at least one of [parts] of their stretch apart. Samples next to each other lie on any
   * function through one of them, and say nothing of what is between the others.
   */
  private fun spread(xs: DoubleArray, first: Int, last: Int, parts: Int): Int {
    val least = (xs[last] - xs[first]) / parts
    var count = 1
    var x = xs[first]
    for (i in first + 1..last) {
      if (xs[i] - x < least) continue
      count++
      x = xs[i]
    }
    return count
  }

  private fun stands(l: Line, x: Double) = x == rest[l.axis] || x == start[l.axis]

  /** The longest function from sample [i] on. */
  private suspend fun longest(l: Line, xs: DoubleArray, ys: DoubleArray, i: Int, tolerance: Double, smooth: Boolean): Stretch {
    if (i == xs.lastIndex) return Stretch(i, i, doubleArrayOf(ys[i]))
    var least = Double.NEGATIVE_INFINITY
    var most = Double.POSITIVE_INFINITY
    var j = i
    for (k in i + 1..xs.lastIndex) {
      val dx = xs[k] - xs[i]
      val slope = (ys[k] - ys[i]) / dx
      if (slope < least || slope > most) break
      least = max(least, slope - tolerance / dx)
      most = min(most, slope + tolerance / dx)
      j = k
    }
    // Next to each other and apart: a jump, not a line of two values.
    if (j == i + 1 && abs(ys[j] - ys[i]) > tolerance && axes[l.axis].narrow(xs[i], xs[j])) return Stretch(i, i, doubleArrayOf(ys[i]))
    val line = Stretch(i, j, line(xs[i], ys[i], xs[j], ys[j]))
    if (j == xs.lastIndex || !smooth) return line
    fun right(numbers: DoubleArray, end: Int) = numbers.all { it.isFinite() } && (i..end).all { abs(Curve.value(numbers, xs[it]) - ys[it]) <= tolerance }
    var end = xs.lastIndex
    var waves = 2
    while (end - i >= CURVED && end > j) {
      spend(end - i)
      val apart = spread(xs, i, end, 12) > CURVED
      val third = (end - i) / 3
      if (apart) cubic(xs, ys, i, i + third, end - third, end).let { if (right(it, end)) return Stretch(i, end, it) }
      if (apart && waves-- > 0) {
        val y = DoubleArray(5) { value5(l, xs, ys, xs[i], xs[end], it) ?: Double.NaN }
        sine(y, xs[i], xs[end], axes[l.axis])?.let { if (right(it, end)) return Stretch(i, end, it) }
      }
      end = i + (end - i) * 2 / 3
    }
    return line
  }

  /** The value a quarter [k] of the way: only where it is a sample already, so that looking for a sine costs no run. */
  private fun value5(l: Line, xs: DoubleArray, ys: DoubleArray, a: Double, b: Double, k: Int): Double? {
    val x = axes[l.axis].between(a, b, k / 4.0)
    return xs.indexOfFirst { it == x }.takeIf { it >= 0 }?.let { ys[it] }
  }

  /**
   * From where on [after] holds and no longer [before]. Where the two cross they are the same, so a run there says nothing: on both sides of
   * it, where they have parted, a run says which of them it is. Null: neither, and a run there is made.
   */
  private suspend fun meet(l: Line, xs: DoubleArray, before: Stretch, after: Stretch, tolerance: Double, value: (FlatRecording) -> Double): Double? {
    val axis = axes[l.axis]
    val a = xs[before.last]
    val b = xs[after.first]
    if (axis.narrow(a, b)) return b
    val p = before.numbers
    val q = after.numbers
    val same = PARTED * tolerance
    fun apart(x: Double) = Curve.value(p, x) - Curve.value(q, x)
    fun isBefore(x: Double, r: FlatRecording): Boolean? {
      val v = value(r)
      val toP = abs(v - Curve.value(p, x))
      val toQ = abs(v - Curve.value(q, x))
      return if (min(toP, toQ) > max(2 * tolerance, abs(apart(x)) / 8)) null else toP <= toQ
    }

    // The last sample of the one may be one of the other as well, which then begins before it.
    var from = if (abs(apart(a)) <= same && before.last > before.first) xs[before.last - 1] else a
    var to = b
    val cross = if (abs(apart(a)) <= same) {
      a
    } else if (abs(apart(b)) <= same) {
      b
    } else if (apart(a) * apart(b) < 0) {
      var low = a
      var high = b
      repeat(40) { ((low + high) / 2).let { if (apart(it) * apart(a) > 0) low = it else high = it } }
      high
    } else {
      return firstNot(l, from, to, ::isBefore)
    }
    for (side in listOf(-1, 1)) {
      var step = (axis.high - axis.low) / 4
      while (!axis.narrow(0.0, step) && abs(apart(cross + side * step)) > same) step /= 2
      // On a grid: numbers that change at the same value are then looked at in the same places.
      val x = axis.near(round((cross + side * 0.75 * step) / (step / 2)) * (step / 2))
      if (x <= from || x >= to || axis.narrow(from, x) || axis.narrow(x, to)) continue
      val isP = isBefore(x, l.at(x)) ?: return null
      if (isP) from = x else to = x
      if (isP != (side < 0)) return firstNot(l, from, to, ::isBefore)
    }
    val x = axis.near(cross)
    return if (x <= from) axis.after(from) else min(x, to)
  }

  /** Newton's form through four samples. */
  private fun cubic(xs: DoubleArray, ys: DoubleArray, i0: Int, i1: Int, i2: Int, i3: Int): DoubleArray {
    val x0 = xs[i0]
    val t = doubleArrayOf(0.0, xs[i1] - x0, xs[i2] - x0, xs[i3] - x0)
    val d = doubleArrayOf(ys[i0], ys[i1], ys[i2], ys[i3])
    for (order in 1..3) for (i in 3 downTo order) d[i] = (d[i] - d[i - 1]) / (t[i] - t[i - order])
    return doubleArrayOf(d[0], d[1] - d[2] * t[1] + d[3] * t[1] * t[2], d[2] - d[3] * (t[1] + t[2]), d[3], x0, xs[i3])
  }

  /** `c + a sin + b cos` through five equal steps: neighbouring differences of a sine obey `e(n-1) + e(n+1) = 2 cos(w h) e(n)`. */
  private fun sine(y: DoubleArray, a: Double, b: Double, axis: Axis): DoubleArray? {
    if (y.any { it.isNaN() }) return null
    val e = DoubleArray(4) { y[it + 1] - y[it] }
    val square = e[1] * e[1] + e[2] * e[2]
    if (square == 0.0) return null
    val c = ((e[0] + e[2]) * e[1] + (e[1] + e[3]) * e[2]) / (2 * square)
    if (abs(c) > 0.99999) return null
    val angle = acos(c)
    val cosine = (y[1] + y[3] - 2 * y[2]) / (2 * c - 2)
    return doubleArrayOf(y[2] - cosine, (y[3] - y[1]) / (2 * sin(angle)), cosine, angle / ((b - a) / 4), axis.between(a, b, 0.5))
  }

  /** The line through two points; one through zero but for the rounding of `Float`s goes through zero. */
  private fun line(x0: Double, y0: Double, x1: Double, y1: Double): DoubleArray {
    if (y0 == y1) return doubleArrayOf(y0)
    val slope = (y1 - y0) / (x1 - x0)
    val start = y0 - slope * x0
    return doubleArrayOf(if (abs(start) <= 2e-7 * max(abs(y0), abs(y1))) 0.0 else start, slope)
  }

  companion object {
    const val MAX_PARTS = 8

    /** Moving numbers of one part. Each is some 15 arrays and objects of JSON, and a host reads 100,000 in a block. */
    const val MAX_NUMBERS = 1000
    const val MAX_PIECES = 64
    private const val RESTARTS = 5
    private const val MOST_CUTS = 16

    /** Two functions of one number are told apart where they differ by so many tolerances. Nearer than that, nobody sees which it is. */
    private const val PARTED = 3

    /** Pairs of more axes are only looked for among those a number is seen to follow. */
    private const val MOST_PAIRED = 6

    /** The fewest values inside a part along one of several axes, where a number needs a look at each alone. */
    private const val SWEPT = 5

    /** A cubic goes through four samples; two more say whether it is one. */
    private const val CURVED = 5

    // What [spend] is told, in numbers looked at.
    private const val RUN = 10
    private const val AXIS = 12
    private const val TREE = 8
    private const val PAIR = 60
    private val IRREGULAR = doubleArrayOf(0.137, 0.789, 0.447, 0.911, 0.271)
    private val ENOUGH = doubleArrayOf(0.0, 1.0, 0.5, 0.25, 0.75, 0.137)
  }
}

private fun DoubleArray.with(i: Int, x: Double): DoubleArray = copyOf().also { it[i] = x }

private fun isRound(x: Double) = abs(x * 100 - round(x * 100)) < 1e-9

/** [x] with [n] digits: 9 give a `Float` back exactly. */
internal fun digits(x: Double, n: Int): Double {
  if (x == 0.0 || !x.isFinite()) return x
  val places = n - 1 - floor(log10(abs(x))).toInt()
  if (places !in -300..300) return x
  val p = 10.0.pow(abs(places))
  return if (places >= 0) round(x * p) / p else round(x / p) * p
}

private fun short(x: Double): JsonPrimitive {
  if (x == floor(x) && abs(x) < 1e9) return JsonPrimitive(x.toInt())
  val d = digits(x, 9)
  return if (d == floor(d) && abs(d) < 1e9) JsonPrimitive(d.toInt()) else JsonPrimitive(d)
}

/** The number with the fewest decimals between [low] and [high]. */
private fun shortest(low: Double, high: Double): Double {
  for (places in -6..8) {
    val p = 10.0.pow(-places)
    val x = digits((floor(low / p + 1e-9) + 1) * p, 9)
    if (x > low && x < high) return x
  }
  return (low + high) / 2
}
