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

import dev.keliver.compose.wire.CompiledRecordedDraw
import dev.keliver.compose.wire.Curve
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.RecordedDrawForm
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/*
 * docs/MOVING_DRAWINGS.md: how the numbers of a recorded drawing follow the values it reads, found by recording it at several of them.
 *
 * - An [Axis] is one number that moves: an animated Float or Dp, a gesture's field, or one channel of an animated colour.
 * - A region is a box of the axes where the drawing's commands are the same but for numbers. A recording whose commands differ cuts the
 *   box in two at the exact value where they change ([DrawingSampler.boundary]), and each half is looked at again.
 * - In a region every number that differs between two recordings is fitted: straight lines first, then a cubic, then a sine, cut at
 *   jumps and corners, and in halves where nothing fits.
 * - The finished form is run by the host's own code at values that were not used for the fit, and compared with the recordings there.
 *
 * Every trial value is a real `Float`: on Kotlin/JS a `Float` is an unrounded double, and a cut is where the host compares one.
 */

/** Why a drawing does not follow what it reads; the end of a sentence that starts with the place and the value. */
internal class Unfollowable(message: String, val throws: Boolean = false) : Exception(message)

/** One moving number: [slot] of the form's inputs, sampled from [low] to [high]; [channel] of a colour, or -1. */
internal class Axis(val input: Int, val channel: Int, val low: Double, val high: Double) {
  val slot: Int get() = input * RecordedDrawForm.SLOTS + max(channel, 0)

  /** The trial value nearest to [x]. A guest's colour keeps 8 bits for a channel. */
  fun near(x: Double): Double = if (channel >= 0) round(x * 255) / 255 else fr(x).toDouble()

  fun between(a: Double, b: Double, fraction: Double): Double = near(a + (b - a) * fraction)

  /** Trial values in order, as integers: neighbours differ by 1. */
  fun key(x: Double): Long = if (channel >= 0) round(x * 255).toLong() else key(x.toFloat())
  fun fromKey(k: Long): Double = if (channel >= 0) k / 255.0 else floatOfKey(k).toDouble()

  /** Where the host changes from the value before [cut] to [cut]: between two 8-bit values the host's own colour has others. */
  fun hostCut(cut: Double): Double = if (channel >= 0) cut - 0.5 / 255 else cut

  /**
   * The first trial value that is not [below], between [from], which is, and [to], which is not. A cut in a program is mostly a short
   * decimal, so those are tried before the halving goes down to neighbouring values.
   */
  fun firstNot(from: Double, to: Double, below: (Double) -> Boolean): Double {
    var low = from
    var high = to
    fun put(x: Double) {
      if (x > low && x < high) if (below(x)) low = x else high = x
    }
    var halvings = 0
    while (key(high) - key(low) > 1) {
      if (channel < 0 && halvings in SHORT_AFTER) {
        val short = near(shortest(low, high))
        put(short)
        put(fromKey(key(short) - 1))
        put(fromKey(key(short) + 1))
        if (key(high) - key(low) <= 1) break
      }
      put(if (halvings++ < BY_VALUE) between(low, high, 0.5) else fromKey((key(low) + key(high)) / 2))
    }
    return high
  }

  private companion object {
    val SHORT_AFTER = setOf(4, 8, 12)
    const val BY_VALUE = 14
  }
}

private fun floatOfKey(k: Long): Float = fromKey(k)

/** A box of the axes' values, and the cuts it was made by. */
internal class Region(val low: DoubleArray, val high: DoubleArray, val from: Array<Double?>, val below: Array<Double?>) {
  fun holds(p: DoubleArray) = p.indices.all { p[it] >= low[it] && p[it] <= high[it] }
}

/** What a [DrawingSampler] found: the form's parts, each with its commands, and the region each was fitted in. */
internal class DrawingParts(val json: List<JsonElement>, val regions: List<Region>)

/** How a drawing's numbers follow its [axes]. [record] is the drawing at a value of each axis; [rest] is where they stand now. */
internal class DrawingSampler(
  private val axes: List<Axis>,
  private val rest: DoubleArray,
  private val still: JsonArray,
  private val record: (DoubleArray) -> JsonArray,
) {
  var runs = 0
    private set

  private val made = HashMap<List<Double>, JsonArray>()

  private fun at(point: DoubleArray): JsonArray = made.getOrPut(point.toList()) {
    if (++runs > MAX_RUNS) throw Unfollowable("it takes more than $MAX_RUNS trial runs to find how its numbers move")
    record(point)
  }

  /** The commands change on [axis] at [cut]: thrown out of a region's fit, which starts again with two regions. */
  private class Changes(val axis: Int, val cut: Double) : Exception()

  /** The parts of the form, checked. Throws [Unfollowable]. */
  fun parts(colors: BooleanArray): DrawingParts {
    val n = axes.size
    val open = ArrayDeque<Region>()
    open += Region(DoubleArray(n) { axes[it].low }, DoubleArray(n) { axes[it].high }, arrayOfNulls(n), arrayOfNulls(n))
    val done = ArrayList<Pair<Region, JsonElement>>()
    while (open.isNotEmpty()) {
      val region = open.removeFirst()
      try {
        done += region to Fit(region).part()
      } catch (c: Changes) {
        if (done.size + open.size + 2 > MAX_PARTS) throw Unfollowable("its commands change at more than ${MAX_PARTS - 1} values (a count or a text made from the value?)")
        val before = axes[c.axis].run { fromKey(key(c.cut) - 1) }
        open += Region(region.low, region.high.with(c.axis, before), region.from, region.below.with(c.axis, c.cut))
        open += Region(region.low.with(c.axis, c.cut), region.high, region.from.with(c.axis, c.cut), region.below)
      }
    }
    val found = DrawingParts(done.map { it.second }, done.map { it.first })
    if (!close(still, record(rest))) throw Unfollowable("it gives another drawing when it runs again with nothing changed (a plain `var`, a clock, a random number?)")
    wrongAt(found, colors, 3)?.let { throw Unfollowable("a number of it follows the value in a way the host cannot repeat (near ${show(it)})") }
    return found
  }

  /**
   * Runs the host's code for [found] at rest and at [points] values of each region that no fit used, and returns the first where it does not
   * draw what the block does. A form of an earlier recording is asked too: what the block captures may have changed since.
   */
  fun wrongAt(found: DrawingParts, colors: BooleanArray, points: Int): DoubleArray? {
    val form = CompiledRecordedDraw(emptyList(), RecordedDrawForm.parts(JsonArray(found.json), colors, still))
    fun right(p: DoubleArray, expected: JsonArray) = form.at(values(p))?.let { close(expected, it) } == true
    if (!right(rest, still)) return rest
    for (r in found.regions) for (k in 0 until points) irregular(r, k).let { if (!right(it, at(it))) return it }
    return null
  }

  private fun irregular(r: Region, k: Int) = DoubleArray(axes.size) { axes[it].between(r.low[it], r.high[it], IRREGULAR[(k + it) % IRREGULAR.size]) }

  private val inputs = (axes.maxOfOrNull { it.input } ?: 0) + 1

  private fun values(p: DoubleArray) = FloatArray(inputs * RecordedDrawForm.SLOTS).also { v -> axes.forEachIndexed { i, a -> v[a.slot] = p[i].toFloat() } }

  private fun show(p: DoubleArray) = p.joinToString { digits(it, 4).toString() }

  /** One region's fit. */
  private inner class Fit(private val region: Region) {
    private val base = DoubleArray(axes.size) { axes[it].between(region.low[it], region.high[it], 0.618) }
    private val template = at(base)
    private val leaves = LinkedHashMap<List<Any>, Leaf>()

    /** The recordings along each axis through the base. Every number is fitted at mostly the same values, and is compared as a whole once. */
    private val along = List(axes.size) { HashMap<Double, JsonArray>() }

    /** The same for two axes at once. */
    private val across = HashMap<List<Double>, JsonArray>()

    private fun along(axis: Int, x: Double): JsonArray =along[axis].getOrPut(x) { look(base.with(axis, x)) }

    /** The recording at [p]; [Changes] when its commands are not the region's. */
    private fun look(p: DoubleArray): JsonArray {
      val tree = at(p)
      if (tree === template || differ(tree)) return tree
      // Which axis does it, and where: the way from the base to [p], one axis at a time.
      var from = base
      for (d in axes.indices) {
        if (p[d] == from[d]) continue
        val next = from.with(d, p[d])
        if (!sameCommands(at(next))) {
          val start = from
          val same = { x: Double -> sameCommands(at(start.with(d, x))) }
          throw Changes(d, if (start[d] < p[d]) axes[d].firstNot(start[d], p[d], same) else axes[d].firstNot(p[d], start[d]) { !same(it) })
        }
        from = next
      }
      throw Unfollowable("its commands change with nothing changed")
    }

    /** Whether [tree] has the region's commands; its moving numbers are added to [leaves]. */
    private fun differ(tree: JsonArray): Boolean {
      val found = ArrayList<Leaf>()
      if (!walk(template, tree, ArrayList(), null, null, found)) return false
      for (l in found) leaves.getOrPut(l.path) { l }
      return true
    }

    private fun sameCommands(tree: JsonArray) = walk(template, tree, ArrayList(), null, null, null)

    fun part(): JsonElement {
      val sweeps = axes.indices.map { d ->
        if (region.low[d] == region.high[d]) emptyList() else TOP.map { along(d, axes[d].between(region.low[d], region.high[d], it)) }
      }
      for (k in 0 until 3) look(irregular(region, k))
      if (leaves.size > MAX_NUMBERS) throw Unfollowable("${leaves.size} of its numbers move (at most $MAX_NUMBERS)")
      // A copy: a look during a fit may find another moving number. One that no value of the sweeps showed is taken as constant.
      val moves = leaves.values.toList().map { leaf ->
        val atBase = leaf.numbers(template)
        val numbers = atBase.indices.map { c ->
          val follows = axes.indices.filter { d -> sweeps[d].any { leaf.numbers(it)[c] != atBase[c] } }
          val all = follows.flatMap { d -> sweeps[d].map { leaf.numbers(it)[c] } } + atBase[c]
          val tolerance = if (leaf.kind == Leaf.COLOR) 1.01 else TOLERANCE * min(1.0, all.max() - all.min()) + 1e-6 * all.maxOf { abs(it) }
          number(follows, tolerance, atBase[c]) { tree -> leaf.numbers(tree)[c] }
        }
        leaf.json(numbers)
      }
      return JsonObject(
        buildMap {
          val whens = axes.indices.filter { region.from[it] != null || region.below[it] != null }.map { d ->
            JsonArray(listOf(slot(d), cut(axes[d], region.from[d]), cut(axes[d], region.below[d])))
          }
          if (whens.isNotEmpty()) put("when", JsonArray(whens))
          put("do", template)
          if (moves.isNotEmpty()) put("out", JsonArray(moves))
        },
      )
    }

    private fun cut(axis: Axis, x: Double?): JsonElement = if (x == null) JsonNull else short(axis.hostCut(x))

    private fun slot(axis: Int): JsonElement = axes[axis].let { a ->
      if (a.channel < 0) JsonPrimitive(a.input) else JsonArray(listOf(JsonPrimitive(a.input), JsonPrimitive(a.channel)))
    }

    private fun number(follows: List<Int>, tolerance: Double, constant: Double, value: (JsonArray) -> Double): JsonElement = when (follows.size) {
      0 -> short(constant)

      1 -> JsonObject(mapOf("i" to slot(follows[0]), "f" to curve(follows[0], tolerance) { value(along(follows[0], it)) }))

      2 -> two(follows[0], follows[1], tolerance, value)
        ?: two(follows[1], follows[0], tolerance, value)
        ?: throw Unfollowable("one of its numbers mixes two moving values in a way that is not a(x) + b(x) * c(y); give the mixed value its own `animate*AsState`")

      else -> throw Unfollowable("one of its numbers follows ${follows.size} moving values at once (two is the most); give a part of it its own `animate*AsState`")
    }

    private fun curve(axis: Int, tolerance: Double, f: (Double) -> Double): JsonElement =
      Pieces(axes[axis], tolerance, f).json(region.low[axis], region.high[axis])

    /** `a(x) + (b(x) - a(x)) * g(y)`: at two values of y the number is a(x) and b(x). Null when it is not of that form. */
    private fun two(i: Int, j: Int, tolerance: Double, value: (JsonArray) -> Double): JsonElement? {
      fun v(x: Double, y: Double) = value(across.getOrPut(listOf(i.toDouble(), x, j.toDouble(), y)) { look(base.with(i, x).with(j, y)) })
      val xs = NODES.map { axes[i].between(region.low[i], region.high[i], it) }
      val ys = NODES.map { axes[j].between(region.low[j], region.high[j], it) }
      // The pair of y values, and the x, where y changes the number most: the smallest share of rounding in g.
      val (y0, y1) = listOf(0 to 4, 0 to 2, 2 to 4, 1 to 3).map { (p, q) -> ys[p] to ys[q] }.maxBy { (p, q) -> xs.maxOf { abs(v(it, q) - v(it, p)) } }
      val pivot = xs.maxBy { abs(v(it, y1) - v(it, y0)) }
      val from = v(pivot, y0)
      val span = v(pivot, y1) - from
      if (abs(span) <= tolerance) return null
      fun g(y: Double) = (v(pivot, y) - from) / span
      for (x in xs) for (y in ys) if (abs(v(x, y0) + (v(x, y1) - v(x, y0)) * g(y) - v(x, y)) > 2 * tolerance) return null
      return JsonObject(
        mapOf(
          "i" to slot(i),
          "j" to slot(j),
          "a" to curve(i, tolerance) { v(it, y0) },
          "b" to curve(i, tolerance) { v(it, y1) },
          "g" to curve(j, tolerance / abs(span), ::g),
        ),
      )
    }
  }

  companion object {
    const val MAX_RUNS = 400
    const val MAX_PARTS = 8

    /** Moving numbers of one part. Each is some 15 arrays and objects of JSON, and a host reads 100,000 in a block. */
    const val MAX_NUMBERS = 1000

    /** A pixel's share a fitted number may be off by, at the checked values. */
    const val TOLERANCE = 5e-4
    private val IRREGULAR = doubleArrayOf(0.137, 0.789, 0.447, 0.911, 0.271)
    private val TOP = listOf(0.0, 0.25, 0.5, 0.75, 1.0, 0.31, 0.83)
    private val NODES = listOf(0.0, 0.25, 0.5, 0.75, 1.0)
  }
}

/** The pieces of one function of one [axis], each within [tolerance] of [f] at the values looked at. */
private class Pieces(private val axis: Axis, private val tolerance: Double, f: (Double) -> Double) {
  private class Piece(val from: Double, val to: Double, val numbers: DoubleArray)

  private val known = HashMap<Double, Double>()
  private val f: (Double) -> Double = { x -> known.getOrPut(x) { f(x) } }
  private val pieces = ArrayList<Piece>()
  private var width = 0.0

  fun json(low: Double, high: Double): JsonElement {
    width = high - low
    fit(low, high, top = true)
    return JsonObject(
      buildMap {
        if (pieces.size > 1) put("x", JsonArray(pieces.drop(1).map { short(axis.hostCut(it.from)) }))
        put("p", JsonArray(pieces.map { json(it.numbers) }))
      },
    )
  }

  private fun json(n: DoubleArray): JsonElement {
    val a = JsonArray(n.map { short(it) })
    return when (n.size) {
      Curve.CUBIC -> JsonObject(mapOf("q" to a))
      Curve.SINE -> JsonObject(mapOf("s" to a))
      else -> a
    }
  }

  private fun fits(numbers: DoubleArray, xs: List<Double>) = numbers.all { it.isFinite() } && xs.all { abs(Curve.value(numbers, it) - f(it)) <= tolerance }

  private fun add(from: Double, to: Double, numbers: DoubleArray) {
    // Halves of one line are one piece again.
    val last = pieces.lastOrNull()
    if (last != null && last.numbers.size <= 2 && numbers.size <= 2 && abs(Curve.value(last.numbers, to) - Curve.value(numbers, to)) <= tolerance / 2 &&
      abs(Curve.value(last.numbers, from) - Curve.value(numbers, from)) <= tolerance / 2
    ) {
      pieces[pieces.lastIndex] = Piece(last.from, to, last.numbers)
      return
    }
    if (pieces.size >= MAX_PIECES) throw Unfollowable("one of its numbers changes too irregularly with the value (more than $MAX_PIECES pieces)")
    pieces += Piece(from, to, numbers)
  }

  private fun fit(a: Double, b: Double, top: Boolean) {
    val ya = f(a)
    if (a == b) return add(a, b, doubleArrayOf(ya))
    val yb = f(b)
    fun x(fraction: Double) = axis.between(a, b, fraction)
    val checks = if (top) CHECKS_TOP.map(::x) else CHECKS.map(::x)
    if ((checks + b).all { f(it) == ya }) return add(a, b, doubleArrayOf(ya))
    val slope = (yb - ya) / (b - a)
    // Through zero but for the rounding of `Float`s: not sent as a dozen digits.
    val start = ya - slope * a
    val line = doubleArrayOf(if (abs(start) <= 2e-7 * max(abs(ya), abs(yb))) 0.0 else start, slope)
    if (fits(line, checks)) return add(a, b, line)
    // Nothing between them, or too steep to see: a jump is found below, anything else is a line.
    val narrow = b - a <= width * NARROWEST || axis.key(b) - axis.key(a) < 8
    if (!narrow) {
      cubic(a, x(0.25), x(0.75), b).let { if (fits(it, checks + x(0.5))) return add(a, b, it) }
      if (axis.channel < 0) {
        sine(a, b)?.let { if (fits(it, SINE_CHECKS.map(::x))) return add(a, b, it) }
      }
    }
    val cut = jump((checks + a + b + x(0.5)).distinct().sorted())
    if (cut != null) {
      fit(a, axis.fromKey(axis.key(cut) - 1), top = false)
      fit(cut, b, top = false)
      return
    }
    if (narrow) return add(a, b, line)
    val at = corner(a, b)?.takeIf { it > a && it < b } ?: x(0.5)
    fit(a, at, top = false)
    fit(at, b, top = false)
  }

  /** Newton's form through four points. */
  private fun cubic(x0: Double, x1: Double, x2: Double, x3: Double): DoubleArray {
    val t = doubleArrayOf(0.0, x1 - x0, x2 - x0, x3 - x0)
    val d = doubleArrayOf(f(x0), f(x1), f(x2), f(x3))
    for (order in 1..3) for (i in 3 downTo order) d[i] = (d[i] - d[i - 1]) / (t[i] - t[i - order])
    val c2 = d[2] - d[3] * (t[1] + t[2])
    return doubleArrayOf(d[0], d[1] - d[2] * t[1] + d[3] * t[1] * t[2], c2, d[3], x0, x3)
  }

  /** `c + a sin + b cos` through five equal steps: neighbouring differences of a sine obey `e(n-1) + e(n+1) = 2 cos(w h) e(n)`. */
  private fun sine(a: Double, b: Double): DoubleArray? {
    val y = DoubleArray(5) { f(axis.between(a, b, it / 4.0)) }
    val e = DoubleArray(4) { y[it + 1] - y[it] }
    val square = e[1] * e[1] + e[2] * e[2]
    if (square == 0.0) return null
    val c = ((e[0] + e[2]) * e[1] + (e[1] + e[3]) * e[2]) / (2 * square)
    if (abs(c) > 0.99999) return null
    val angle = acos(c)
    val cosine = (y[1] + y[3] - 2 * y[2]) / (2 * c - 2)
    return doubleArrayOf(y[2] - cosine, (y[3] - y[1]) / (2 * sin(angle)), cosine, angle / ((b - a) / 4), axis.between(a, b, 0.5))
  }

  /** Where [f] jumps between two of [xs], or null: a step that stays while the distance shrinks. */
  private fun jump(xs: List<Double>): Double? {
    val i = (1 until xs.size).maxByOrNull { abs(f(xs[it]) - f(xs[it - 1])) } ?: return null
    var low = xs[i - 1]
    var high = xs[i]
    val whole = abs(f(high) - f(low))
    if (whole <= 4 * tolerance) return null
    fun halve() {
      val m = axis.between(low, high, 0.5)
      if (m <= low || m >= high) return
      if (abs(f(m) - f(low)) > abs(f(high) - f(m))) high = m else low = m
    }
    repeat(3) { halve() }
    if (abs(f(high) - f(low)) < 0.6 * whole) return null
    repeat(3) { halve() }
    if (abs(f(high) - f(low)) < 0.5 * whole) return null
    val (below, above) = f(low) to f(high)
    val cut = axis.firstNot(low, high) { abs(f(it) - below) <= abs(f(it) - above) }
    return cut.takeIf { abs(f(cut) - f(axis.fromKey(axis.key(cut) - 1))) > 0.5 * abs(above - below) }
  }

  /** Where the straight lines at the two ends meet: the corner of a `coerceIn`, a `min`, an `abs`. */
  private fun corner(a: Double, b: Double): Double? {
    val a1 = axis.between(a, b, 1 / 64.0)
    val b1 = axis.between(a, b, 63 / 64.0)
    if (a1 <= a || b1 >= b) return null
    val left = (f(a1) - f(a)) / (a1 - a)
    val right = (f(b) - f(b1)) / (b - b1)
    if (left == right) return null
    val x = (f(b) - right * b - f(a) + left * a) / (left - right)
    return x.takeIf { it > a + (b - a) / 64 && it < b - (b - a) / 64 }?.let(axis::near)
  }

  companion object {
    const val MAX_PIECES = 64
    const val NARROWEST = 1.0 / 4096
    private val CHECKS = listOf(0.5, 0.31)
    private val CHECKS_TOP = listOf(0.25, 0.5, 0.75, 0.31, 0.83)
    private val SINE_CHECKS = listOf(0.31, 0.83, 0.0, 1.0)
  }
}

/** A number, a colour or a corner's two radii in a recording, at [path]. */
internal class Leaf(val path: List<Any>, val kind: Int) {
  /** Its numbers in [tree]: one; a colour's four channels, 0 to 255; a corner's two radii. */
  fun numbers(tree: JsonArray): DoubleArray {
    var e: JsonElement = tree
    for (step in path) e = if (step is Int) (e as JsonArray)[step] else (e as JsonObject).getValue(step as String)
    return numbers(e as JsonPrimitive, kind)
  }

  fun json(numbers: List<JsonElement>): JsonElement = JsonObject(
    mapOf(
      "at" to pathJson(),
      when (kind) {
        COLOR -> "argb" to JsonArray(numbers)
        CORNER -> "xy" to JsonArray(numbers)
        else -> "n" to numbers.single()
      },
    ),
  )

  fun pathJson(): JsonArray = JsonArray(path.map { if (it is Int) JsonPrimitive(it) else JsonPrimitive(it as String) })

  companion object {
    const val NUMBER = 0
    const val COLOR = 1
    const val CORNER = 2

    fun numbers(p: JsonPrimitive, kind: Int): DoubleArray = when (kind) {
      COLOR -> p.longOrNull!!.toInt().let { c -> DoubleArray(4) { ((c ushr (24 - 8 * it)) and 0xFF).toDouble() } }
      CORNER -> p.longOrNull!!.let { doubleArrayOf(Float.fromBits((it ushr 32).toInt()).toDouble(), Float.fromBits(it.toInt()).toDouble()) }
      else -> doubleArrayOf(p.doubleOrNull!!)
    }
  }
}

/** The lock tag of `CornerRadius(packedValue)`: the one packed value whose parts are numbers of a drawing. */
private const val CORNER_RADIUS_TAG = "323"

/**
 * Whether [a] and [b] are the same commands but for numbers; those are added to [found]. [name] is the argument [a] belongs to and
 * [tag] the call it is an argument of.
 */
internal fun walk(a: JsonElement, b: JsonElement, path: ArrayList<Any>, name: String?, tag: String?, found: MutableList<Leaf>?): Boolean {
  if (a === b) return true
  when (a) {
    is JsonObject -> {
      if (b !is JsonObject || a.size != b.size) return false
      // A command is `{"c":tag,"a":{…}}`, a value inside one `{"call":tag,"args":{…}}`: another tag is another drawing, not a number.
      val call = tagOf(a)
      if (call != tagOf(b)) return false
      for ((k, v) in a) {
        val w = b[k] ?: return false
        path += k
        val same = walk(v, w, path, k, call ?: tag, found)
        path.removeAt(path.lastIndex)
        if (!same) return false
      }
      return true
    }
    is JsonArray -> {
      if (b !is JsonArray || a.size != b.size) return false
      for (i in a.indices) {
        path += i
        val same = walk(a[i], b[i], path, elementName(name, i), tag, found)
        path.removeAt(path.lastIndex)
        if (!same) return false
      }
      return true
    }
    is JsonPrimitive -> {
      if (b !is JsonPrimitive || a.isString != b.isString) return false
      if (a.content == b.content) return true
      if (a.isString || a.doubleOrNull == null || b.doubleOrNull == null) return false
      val kind = kindOf(name, tag) ?: return false
      found?.add(Leaf(path.toList(), kind))
      return true
    }
  }
}

private fun tagOf(o: JsonObject): String? = ((o["c"] ?: o["call"]) as? JsonPrimitive)?.content

/** A gradient's `colorStops` are pairs of a stop and a colour. */
private fun elementName(name: String?, index: Int): String? = when (name) {
  "colorStops" -> "colorStop"
  "colorStop" -> if (index == 1) "color" else "stop"
  else -> name
}

private fun kindOf(name: String?, tag: String?): Int? = when {
  name == "packedValue" -> if (tag == CORNER_RADIUS_TAG) Leaf.CORNER else null
  name == "color" || name == "colors" || name == "background" || name?.endsWith("Color") == true -> Leaf.COLOR
  else -> Leaf.NUMBER
}

/** Whether [b], from the form, draws what [a] does, to the tolerances of the fit. */
internal fun close(a: JsonArray, b: JsonArray): Boolean {
  val found = ArrayList<Leaf>()
  if (!walk(a, b, ArrayList(), null, null, found)) return false
  return found.all { l ->
    val x = l.numbers(a)
    val y = l.numbers(b)
    x.indices.all { abs(x[it] - y[it]) <= if (l.kind == Leaf.COLOR) 2.0 else 4 * DrawingSampler.TOLERANCE * min(1.0, max(abs(x[it]), 0.1)) + 4e-6 * abs(x[it]) }
  }
}

private fun DoubleArray.with(i: Int, x: Double): DoubleArray = copyOf().also { it[i] = x }

private fun Array<Double?>.with(i: Int, x: Double): Array<Double?> = copyOf().also { it[i] = x }

/** [x] with [n] digits: 9 give a `Float` back exactly. */
internal fun digits(x: Double, n: Int): Double {
  if (x == 0.0 || !x.isFinite()) return x
  val places = n - 1 - floor(log10(abs(x))).toInt()
  if (places !in -300..300) return x
  val p = 10.0.pow(abs(places))
  return if (places >= 0) round(x * p) / p else round(x / p) * p
}

private fun short(x: Double): JsonPrimitive {
  val d = digits(x, 9)
  return if (d == floor(d) && abs(d) < 1e9) JsonPrimitive(d.toInt()) else JsonPrimitive(d)
}

/** The number with the fewest decimals from [low] to [high]. */
private fun shortest(low: Double, high: Double): Double {
  for (places in -6..8) {
    val p = 10.0.pow(-places)
    val x = ceil(low / p - 1e-9) * p
    if (x <= high) return digits(x, 9)
  }
  return (low + high) / 2
}
