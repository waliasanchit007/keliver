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
import dev.keliver.compose.ui.unit.IntSize
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * The offset lambda of a slide (`slideInHorizontally { -it / 2 }`) as it travels (docs/COMPOSE_GENERATOR_DESIGN.md §48). The size it
 * takes is measured on the host, so the guest calls it with sizes of its own, finds the line `k * size + c` through the answers, and
 * sends the line; the host evaluates it with [at], the very function the guest checked the lambda against.
 *
 * Wire: `[k, c]`, or `[k, c, mode]`. `c` is a whole number, but inside a rounding (`{ (it - 75) / 2 }`: `[0.5, -37.5, 8]`).
 */
@KeliverGeneratedApi
public class SlideOffset internal constructor(
  private val k: Double,
  private val c: Double,
  /**
   * How the lambda makes an `Int` of its product: an arithmetic ([EXACT], [FLOAT], [DOUBLE]), plus [NEAREST] (`roundToInt()`, not
   * `toInt()`), with it [NEGATED] (`-(it * 0.3f).roundToInt()`: a half rounds away from zero, not up), and [ROUND_SUM] (the constant
   * is added before the rounding); or [AWAY] alone (`it - it / 4`: what is left is rounded away from zero, as the part was to it).
   */
  private val mode: Int,
) {
  /** The offset for [size], which is negative for a container's slide to the right or down. */
  public fun at(size: Int): Int {
    val rounded = when (mode and ARITHMETIC) {
      // Not through a Double: `Float.toInt()` of the `Float` product is what the lambda does.
      FLOAT -> (size * k.toFloat() + inside.toFloat()).let {
        if (mode and NEAREST == 0) {
          it.toInt()
        } else if (mode and NEGATED == 0) {
          it.roundToInt()
        } else {
          -(-it).roundToInt()
        }
      }

      DOUBLE -> whole(size * k + inside)

      // Integer arithmetic (`it / 3`): k is a double near the fraction, so a product within its error of a whole number is that number.
      else -> {
        val x = size * k + inside
        if (abs(x - round(x)) <= noise(x)) round(x).toInt() else whole(x)
      }
    }
    return if (mode and ROUND_SUM != 0) rounded else rounded + c.toInt()
  }

  /** What is added before the rounding. */
  private val inside: Double get() = if (mode and ROUND_SUM != 0) c else 0.0

  private fun whole(x: Double): Int = if (mode and AWAY != 0) {
    if (x < 0) floor(x).toInt() else ceil(x).toInt()
  } else if (mode and NEAREST == 0) {
    x.toInt()
  } else if (mode and NEGATED == 0) {
    x.roundToInt()
  } else {
    -(-x).roundToInt()
  }

  /**
   * True when [offset] is this line's for [size] but for the last bit of a floating-point product (a JS guest's `Float` is a double):
   * never for a factor whose products are exact (`it / 2 * 2` is not `it`).
   */
  internal fun isNear(size: Int, offset: Int): Boolean {
    if (k * 1024 == round(k * 1024) || abs(at(size) - offset) > 1) return false
    // Where the rounding steps: at the whole numbers, or half way between them.
    val step = size * k + inside + if (mode and NEAREST != 0) 0.5 else 0.0
    return abs(step - round(step)) <= noise(size * k)
  }

  public fun toJson(): JsonElement =
    JsonArray(listOfNotNull(number(k), number(c), if (mode == 0) null else JsonPrimitive(mode)))

  public companion object {
    internal const val EXACT = 0
    internal const val FLOAT = 1
    internal const val DOUBLE = 2
    private const val ARITHMETIC = 3
    internal const val NEAREST = 4
    internal const val ROUND_SUM = 8
    internal const val NEGATED = 16
    internal const val AWAY = 32
    internal val MODES =
      listOf(0, ROUND_SUM, NEAREST, NEAREST + NEGATED, NEAREST + ROUND_SUM, NEAREST + NEGATED + ROUND_SUM)
        .flatMap { r -> listOf(EXACT, FLOAT, DOUBLE).map { it + r } } + AWAY

    /** Throws for a form this host does not know: its caller reports it and draws no transition. */
    public fun fromJson(json: JsonElement?): SlideOffset {
      if (json == null) return SlideOffset(0.0, 0.0, 0)
      val parts = json.jsonArray
      val mode = parts.getOrNull(2)?.jsonPrimitive?.int ?: 0
      require(parts.size in 2..3 && mode in MODES) { "a slide's offset this host does not know: $json" }
      val k = parts[0].jsonPrimitive.double
      val c = parts[1].jsonPrimitive.double
      require(abs(k) <= MAX_SLOPE && abs(c) <= Int.MAX_VALUE) { "a slide's offset out of range: $json" }
      require(c == round(c) || mode and ROUND_SUM != 0) { "a slide's offset with a fraction that nothing rounds: $json" }
      return SlideOffset(k, c, mode)
    }

    private fun number(k: Double): JsonPrimitive = if (k == floor(k)) JsonPrimitive(k.toInt()) else JsonPrimitive(k)

    internal fun noise(x: Double): Double = 1e-9 + abs(x) * 2.5e-7
  }
}

private const val MAX_SLOPE = 20.0

/** Far from a screen's sizes, so the slope between it and its double is exact to 8 digits; divisible by every number to 16. */
private const val FAR = 720_720 * 64

/**
 * The sizes a slope is taken at, each half the one before: a lambda that multiplies before it divides (`it * 30 / 100`) leaves an `Int` at
 * the far ones, and is taken at the farthest where it does not. The nearest are below the largest of [PROBES]: a product that fits an `Int`
 * for every size that is checked fits it there too.
 */
private val SPANS = List(15) { FAR shr it }

/** The sizes the same lambda is asked again at: when it gives there what it gave, its line is the one it had ([kept]). */
private val RECHECK = intArrayOf(0, 1, 7, 360, 1080, 2399, FAR)

/** Sizes in pixels the lambda is checked at: small, odd and prime ones, common widths and heights, and large ones. */
private val PROBES = intArrayOf(
  1, 2, 3, 5, 7, 10, 11, 16, 29, 48, 53, 97, 100, 131, 200, 257, 360, 411, 499, 640, 719, 720, 828, 997, 1079, 1080, 1170, 1201, 1440, 1801,
  1920, 2399, 2400, 2778, 3200, 3989, 4096, 6007, 9973,
)

/** Checked too where the constant is a fraction, whose place only sizes next to each other show. */
private val MORE_PROBES = (1..128) + (2001..2128)

/** One offset lambda of one size as the line it is. [signed]: the host calls it with negative sizes too (a container's slides). */
internal fun slideOffset(what: String, signed: Boolean = false, offset: (Int) -> Int): SlideOffset = fitOnce(offset, what, signed) { size, _ -> offset(size) }

/** A lambda from a size to an offset (`slideIn { size -> IntOffset(size.width, 0) }`): x a line of the width, y of the height. */
internal fun slideOffsets(what: String, offset: (IntSize) -> IntOffset): Pair<SlideOffset, SlideOffset> =
  fitOnce(offset, "$what's x (as a line of the width)", false) { size, other -> offset(IntSize(size, other)).x } to
    fitOnce(offset, "$what's y (as a line of the height)", false) { size, other -> offset(IntSize(other, size)).y }

/** The line of a [lambda] that was taken, and what it gave at [RECHECK]. */
private class Kept(val lambda: Any, val what: String, val signed: Boolean, val answers: List<Int>, val line: SlideOffset)

/**
 * The last lines, the newest first. A transition is made at every recomposition, mostly from the lambda of the time before (a constant of
 * the program, or one that Compose remembers). Few are held, since each holds what its lambda captured. The list is replaced, never
 * changed, so that two compositions on two threads (tests) lose at most a line that is found again.
 */
private var kept: List<Kept> = emptyList()
private const val KEPT = 8

/** [fit], but for the same [lambda] instance only when it no longer gives what it gave: it may read a state that has changed. */
private fun fitOnce(lambda: Any, what: String, signed: Boolean, offset: (size: Int, other: Int) -> Int): SlideOffset {
  val before = kept.firstOrNull { it.lambda === lambda && it.what == what && it.signed == signed }
  if (before != null && RECHECK.indices.all { recheck(what, RECHECK[it], offset) == before.answers[it] }) return before.line
  val line = fit(what, signed, offset)
  val answers = RECHECK.map { recheck(what, it, offset) }
  kept = (listOf(Kept(lambda, what, signed, answers, line)) + kept.filterNot { it === before }).take(KEPT)
  return line
}

private fun recheck(what: String, size: Int, offset: (size: Int, other: Int) -> Int): Int = called(what, size, 1000, offset)

private fun called(what: String, size: Int, other: Int, offset: (size: Int, other: Int) -> Int): Int = try {
  offset(size, other)
} catch (e: RuntimeException) {
  throw IllegalArgumentException("Keliver: $what throws for a size of $size px (${e::class.simpleName}: ${e.message}). $REASON", e)
}

private fun fit(what: String, signed: Boolean, offset: (size: Int, other: Int) -> Int): SlideOffset {
  fun call(size: Int, other: Int): Int = called(what, size, other, offset)
  // The other dimension changes from probe to probe: an offset that also depends on it is not a line of this one.
  val probes = if (signed) PROBES.map { it } + PROBES.map { -it } else PROBES.map { it }
  val answers = probes.mapIndexed { i, size -> size to call(size, 17 + i * 37 % 1009) }
  val c = call(0, 500)
  var twice = call(2 * FAR, 1000)
  val tried = LinkedHashSet<Double>()
  for (span in SPANS) {
    val once = call(span, 1000)
    val slope = (twice.toDouble() - once) / span
    twice = once
    if (abs(slope) > MAX_SLOPE) continue
    // Each answer is less than 1 px from the line, so the slope is within 1 / span of the lambda's own (or a `Float` factor's error).
    val error = maxOf(1.5e-7, 1.0 / span)
    // `it * 1234 / 10000` first: a simpler fraction as near to the slope can give the same answers at every size of PROBES, and not between.
    val decimal = (round(slope * 1e4) / 1e4).takeIf { abs(it - slope) <= error }
    val factors = listOfNotNull(decimal, fraction(slope, error), round(slope * 1e7) / 1e7).distinct()
    tried += factors
    val lines = factors.flatMap { k -> SlideOffset.MODES.map { SlideOffset(k, c.toDouble(), it) } }
    lines.lineOf(answers)?.let { return it }
  }
  // A constant inside the rounding may be a fraction, which the answer for 0 hides: `{ (it - 75) / 2 }` gives -37 there.
  val more = answers + (0 to c) + MORE_PROBES.flatMap { if (signed) listOf(it, -it) else listOf(it) }.map { it to call(it, 17 + it * 37 % 1009) }
  for (k in tried) fractional(k, more).lineOf(more)?.let { return it }
  throw IllegalArgumentException(
    "Keliver: $what is not of the form `k * size + c`: it gives $c for 0, " +
      answers.filter { it.first in SHOWN }.joinToString { (size, answer) -> "$answer for $size" } + ". $REASON",
  )
}

/**
 * The first line that gives every one of the [answers]; if none does, of those that give them but for a last bit ([SlideOffset.isNear])
 * the one that misses the fewest (a wrong way to round a half misses at every half, a last bit seldom).
 */
private fun List<SlideOffset>.lineOf(answers: List<Pair<Int, Int>>): SlideOffset? =
  firstOrNull { line -> answers.all { (size, answer) -> line.at(size) == answer } }
    ?: filter { line -> answers.all { (size, answer) -> line.at(size) == answer || line.isNear(size, answer) } }
      .minByOrNull { line -> answers.count { (size, answer) -> line.at(size) != answer } }

/** The lines of the factor [k] whose constant is inside the rounding, and may be a fraction: each answer says where it lies. */
private fun fractional(k: Double, answers: List<Pair<Int, Int>>): List<SlideOffset> = listOf(false, true).flatMap { nearest ->
  // `k * size + c` is between `answer - below` and `answer + above`.
  val low = answers.maxOf { (size, answer) ->
    answer - (
      if (nearest) {
        0.5
      } else if (answer > 0) {
        0.0
      } else {
        1.0
      }
      ) - size * k - SlideOffset.noise(size * k)
  }
  val high = answers.minOf { (size, answer) ->
    answer + (
      if (nearest) {
        0.5
      } else if (answer < 0) {
        0.0
      } else {
        1.0
      }
      ) - size * k + SlideOffset.noise(size * k)
  }
  if (low > high) return@flatMap emptyList()
  // The parts the lambda divides by (`/ 3` has thirds), then decimal ones, then any number between the two.
  val parts = listOfNotNull((1..128).firstOrNull { abs(k * it - round(k * it)) < 1e-9 }, 10, 100, 1000)
  val constants = parts.map { ceil(low * it) / it }.filter { it <= high } + round((low + high) / 2 * 1e6) / 1e6
  val modes = SlideOffset.MODES.filter { it and SlideOffset.ROUND_SUM != 0 && (it and SlideOffset.NEAREST != 0) == nearest }
  constants.distinct().flatMap { c -> modes.map { SlideOffset(k, c, it) } }
}

private val SHOWN = setOf(100, 360, 1080, 2400)

private const val REASON =
  "The size is measured on the host, so the lambda is sent as a line of it and called with sizes of Keliver's own. Write a factor of the size " +
    "(at most 20) plus a constant: { it }, { -it / 2 }, { (it - 75) / 2 }, { it * 30 / 100 } (multiply before you divide), { (it * 0.3f).toInt() }, { it - it / 4 }, { it + 40 }, { 200 } " +
    "(docs/COMPOSE_GENERATOR_DESIGN.md §48)."

/** The simplest fraction [x] is within [error] of (0.3333333 is 1/3, 0.30000001 is 3/10), by continued fractions; [x] if there is none. */
private fun fraction(x: Double, error: Double): Double {
  var p0 = 1.0
  var q0 = 0.0
  var p1 = floor(x)
  var q1 = 1.0
  var rest = x - p1
  while (abs(p1 / q1 - x) > error) {
    if (rest < 1e-9) return x
    val next = 1 / rest
    val a = floor(next)
    rest = next - a
    val p = a * p1 + p0
    val q = a * q1 + q0
    if (q > 10_000) return x
    p0 = p1
    q0 = q1
    p1 = p
    q1 = q
  }
  return p1 / q1
}
