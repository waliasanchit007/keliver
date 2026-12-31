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

import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.compose.wire.PerFrameComponent
import kotlin.math.abs

/*
 * MS4-51b (docs/COMPOSE_GENERATOR_DESIGN.md §37.5, route (c)): the forms the guest has recognised, kept for the next open.
 *
 * Recognition is the cost (a layer block of three values is 1 800 calls and 70 ms in QuickJS on a Mac, about 0.8 s on an A12),
 * and an app opens the same screen again and again with the same lambdas. [PerFrameCache] remembers a lambda INSTANCE, so a second
 * open (new instances) probed in full. This remembers the RESULT of a recognition by what the lambda IS, which the guest can observe
 * without an identity (on Kotlin/JS every function has one class, and no source position reaches a generated stub):
 *
 *   key = the call site's text, the inputs' ranges, and the lambda's values (every component) at six fixed points
 *
 * A key that is known is not trusted: the stored form is VERIFIED against the lambda on the full recognition's own points (one
 * input: its ladder, the checks in every gap and the usual points; two and three inputs: the grid that decided the form, and each
 * input's ladder with the others in the middle; a rounded form up to the recogniser's own half-Int rule) and only then used. A form
 * that fails it is recognised in full and replaces the entry. So a hit costs about 6 + 250 to 600 calls and no fit, snap, corner
 * search or refinement, and what it returns is what the full recognition returned for the same lambda. What it does not see is
 * what the full recognition sees beyond these points (two or three inputs off the axes and the grid; the full recognition's own
 * extra probes at the corners it bisects); the debug build's sampled check ([PerFrameCache.sample], [PerFrameLayerSampler]) probes
 * again in full ([PerFrameProbes.bypassMemo]) and reports a difference.
 */
internal object FormMemo {
  /** The most entries kept (least recently used out). */
  const val SIZE: Int = 128

  /** Tests and the QuickJS harness turn it off to measure a first open. */
  var enabled: Boolean = true

  var hits: Int = 0
    private set
  var misses: Int = 0
    private set

  // Insertion order is recency: a hit is removed and put back at the end.
  private val entries = LinkedHashMap<String, List<PerFrameComponent>>()

  val size: Int get() = entries.size

  /**
   * The points asked for inputs of the same ranges (design §37.7): they depend on the ranges, on [rounded] and on the form's cuts
   * only, and a page's blocks animate over the same range, so making them again for each block was a tenth of its probe. The arrays
   * are never written after they are made.
   */
  private class RangePoints(val fingerprint: List<FloatArray>) {
    val verification = HashMap<String, List<FloatArray>>()
  }

  private val points = HashMap<String, RangePoints>()

  private fun pointsOf(rangesKey: String, ranges: List<ProbeRange>): RangePoints {
    points[rangesKey]?.let { return it }
    if (points.size >= POINTS) points.clear()
    return RangePoints(fingerprintPoints(ranges)).also { points[rangesKey] = it }
  }

  /** [verificationPoints], kept for the next form with the same ranges and cuts. */
  private fun verificationPointsOf(kept: RangePoints, ranges: List<ProbeRange>, rounded: Boolean, held: List<PerFrameComponent>): List<FloatArray> {
    val key = StringBuilder(if (rounded) "r" else "f")
    // Only one input's points follow the cuts.
    if (ranges.size == 1) {
      for (c in held) if (c is PerFrameComponent.Lines) for (cut in c.cuts) key.append(',').append(cut.toRawBits())
    }
    val k = key.toString()
    kept.verification[k]?.let { return it }
    if (kept.verification.size >= POINTS) kept.verification.clear()
    checksMade++
    return verificationPoints(ranges, rounded, held).also { kept.verification[k] = it }
  }

  /** The points whose values make a lambda's key. */
  fun fingerprintOf(ranges: List<ProbeRange>): List<FloatArray> = pointsOf(keyOf(ranges), ranges).fingerprint

  /** The points a lambda is checked at before [held] is taken for its form. */
  fun checksOf(ranges: List<ProbeRange>, rounded: Boolean, held: List<PerFrameComponent>): List<FloatArray> =
    verificationPointsOf(pointsOf(keyOf(ranges), ranges), ranges, rounded, held)

  /** How many lists of check points were made since [clear] (a test reads it). */
  var checksMade = 0
    private set

  fun clear() {
    entries.clear()
    points.clear()
    checksMade = 0
    hits = 0
    misses = 0
    PerFrameProbeStats.memoHits = 0
    PerFrameProbeStats.memoMisses = 0
  }

  private const val ROUNDED_LIMIT = 4194304f // 2^22
  private const val TWO_TO_MINUS_24 = 5.9604644775390625e-8

  /** Below it a number and its ULP are finite. */
  private const val NEAR_LIMIT = 1e38f

  /** The most ranges, and the most sets of cuts of one range, whose points are kept (then forgotten together). */
  private const val POINTS = 32

  private val FINGERPRINT = doubleArrayOf(0.1234567, 0.4142136, 0.7071068, 1.2718282, -0.1618034, 0.9)

  /** Six points along a diagonal of the inputs' usual ranges (a different fraction for each input). */
  private fun fingerprintPoints(ranges: List<ProbeRange>): List<FloatArray> = List(FINGERPRINT.size) { j ->
    FloatArray(ranges.size) { i ->
      val r = ranges[i]
      val span = r.usualEnd.toDouble() - r.usualStart
      fr(r.usualStart + (if (span > 0.0) span else 1.0) * FINGERPRINT[(j + 2 * i) % FINGERPRINT.size]).coerceIn(r.lo, r.hi)
    }
  }

  /**
   * The points a stored form is verified at: the full recognition's OWN points (review of #541). One input: its ladder, the checks
   * in every gap between the ladder's points and the form's cuts, and the usual points (what `recogniseFloat` and `recogniseRounded`
   * ask for after the ladder), so a lambda the full recognition would tell from the form (a band at 256, a clamp at 5) is told
   * here; the fit and the snap are what a hit skips. Two and three inputs: the grid that decided the form, and each input's whole
   * ladder with the others at the middle of theirs.
   */
  private fun verificationPoints(ranges: List<ProbeRange>, rounded: Boolean, held: List<PerFrameComponent>): List<FloatArray> {
    if (ranges.size == 1) {
      val cuts = held.flatMap { c -> (c as? PerFrameComponent.Lines)?.cuts?.toList().orEmpty() }
      return recognitionPoints(ranges[0], cuts).map { floatArrayOf(it) }
    }
    // Each input's ladder with the others in the middle of theirs (the ladder reaches 2^24 along every axis, and a branch or a
    // clamp out there is what the grid does not see).
    val axes = ArrayList<FloatArray>()
    for (i in ranges.indices) {
      for (x in ranges[i].ladderPoints) {
        val p = FloatArray(ranges.size) { j -> ranges[j].middle }
        p[i] = x
        axes += p
      }
    }
    if (ranges.size == 2) {
      val xs = if (rounded) denseOf(ranges[0]).filterIndexed { i, _ -> i % 2 == 0 } else gridOf(ranges[0])
      val ys = if (rounded) denseOf(ranges[1]).filterIndexed { i, _ -> i % 2 == 0 } else gridOf(ranges[1])
      return xs.flatMap { x -> ys.map { y -> floatArrayOf(x, y) } } + axes
    }
    val xs = thin(gridOf(ranges[0]))
    val ys = thin(gridOf(ranges[1]))
    val zs = thin(gridOf(ranges[2]))
    return xs.flatMap { x -> ys.flatMap { y -> zs.map { z -> floatArrayOf(x, y, z) } } } + axes
  }

  /** The unrounded value of a rounded component at [p] (the exact line or sum before `roundToInt()`), or null if it is not rounded. */
  private fun exactOf(c: PerFrameComponent, p: FloatArray): Double? = when (c) {
    is PerFrameComponent.Lines -> if (c.rounded) PerFrameComponent.Lines(c.cuts, c.slopes, c.intercepts, c.constant, false).eval(p[0]).toDouble() else null
    is PerFrameComponent.Rounded -> if (p.size == 2) c.inner.eval2(p[0], p[1]).toDouble() else c.inner.eval3(p[0], p[1], p[2]).toDouble()
    is PerFrameComponent.OfSecond -> exactOf(c.inner, floatArrayOf(p[1]))
    is PerFrameComponent.OfThird -> exactOf(c.inner, floatArrayOf(p[2]))
    is PerFrameComponent.On -> exactOf(c.inner, floatArrayOf(p[c.i], p[c.j]))
    else -> null
  }

  /**
   * [full] recognises the lambda in full (what [probe] always did); this answers from the memory when it can. [value] is the
   * lambda's component [k] at a point (it throws [NotBindable] for a probe the hooks refused: then nothing is remembered and
   * [full] meets the refusal itself, with its own message). [host] is a stored component's value at a point.
   */
  fun recognise(
    site: String,
    rounded: Boolean,
    size: Int,
    ranges: List<ProbeRange>,
    value: (point: FloatArray, fresh: Boolean) -> FloatArray,
    host: (c: PerFrameComponent, point: FloatArray) -> Float,
    full: () -> List<PerFrameComponent>,
  ): List<PerFrameComponent> {
    if (!enabled || PerFrameProbes.bypassMemo) return full()
    val rangesKey = keyOf(ranges)
    val points = pointsOf(rangesKey, ranges)
    val key = try {
      keyOf(site, rounded, size, rangesKey, points.fingerprint, value)
    } catch (e: NotBindable) {
      // A lambda that gave two values for one input is refused now (the full recognition's own repeat check, which these calls would
      // otherwise move past); any other refusal is the full recognition's to make, with its own message.
      if (e.kind == NotBindable.Kind.UNOBSERVABLE) throw e
      return full()
    }
    val held = entries.remove(key)
    PerFrameProbeStats.memoLastMiss = if (held == null) "no entry for the key" else ""
    if (held != null) {
      val ok = try {
        verify(held, verificationPointsOf(points, ranges, rounded, held), rounded, value, host)
      } catch (e: NotBindable) {
        PerFrameProbeStats.memoLastMiss = "the lambda was refused during the check: ${e.detail}"
        false
      }
      if (ok) {
        entries[key] = held
        hits++
        PerFrameProbeStats.memoHits = hits
        return held
      }
    }
    misses++
    PerFrameProbeStats.memoMisses = misses
    val out = full()
    entries[key] = out
    if (entries.size > SIZE) entries.remove(entries.keys.first())
    return out
  }

  private fun keyOf(ranges: List<ProbeRange>): String {
    val sb = StringBuilder()
    for (r in ranges) {
      sb.append('|').append(r.usualStart.toRawBits()).append(',').append(r.usualEnd.toRawBits()).append(',').append(r.lo.toRawBits()).append(',').append(r.hi.toRawBits())
    }
    return sb.toString()
  }

  private fun keyOf(site: String, rounded: Boolean, size: Int, rangesKey: String, points: List<FloatArray>, value: (FloatArray, Boolean) -> FloatArray): String {
    val sb = StringBuilder()
    sb.append(site).append('|').append(if (rounded) 'r' else 'f').append(size).append(rangesKey).append('|')
    var first = FloatArray(0)
    for ((j, p) in points.withIndex()) {
      val v = value(p, false)
      // Copied: a layer block's next run may write its values into the same array.
      if (j == 0) first = v.copyOf()
      for (k in 0 until size) sb.append(v[k].toRawBits()).append(',')
    }
    // The first point again, asked of the lambda afresh: a read the guest cannot observe (a plain `var`) that changed during these
    // calls is the full recognition's UNOBSERVABLE, and would not be seen once these calls had moved past the moment it changed.
    val again = value(points[0], true)
    for (k in 0 until size) {
      if (again[k].toRawBits() != first[k].toRawBits()) {
        throw NotBindable("it gave ${fr(first[k])} and then ${fr(again[k])} for the same input", NotBindable.Kind.UNOBSERVABLE)
      }
    }
    return sb.toString()
  }

  private fun verify(
    held: List<PerFrameComponent>,
    points: List<FloatArray>,
    rounded: Boolean,
    value: (FloatArray, Boolean) -> FloatArray,
    host: (PerFrameComponent, FloatArray) -> Float,
  ): Boolean {
    val form = HeldForm(held)
    return points.all { p -> agrees(form, p, value(p, false), rounded, host) }
  }

  /** Whether [form] gives the lambda's [values] at [p], as the host computes it ([host]). */
  fun agrees(form: HeldForm, p: FloatArray, values: FloatArray, rounded: Boolean, host: (PerFrameComponent, FloatArray) -> Float): Boolean {
    // The recognisers' tolerance for the number of inputs (4, 8 and 12 ULPs of the largest term; here of the larger value, at least 1).
    val ulps = when (p.size) {
      1 -> 4.0
      2 -> 8.0
      else -> 12.0
    }
    val held = form.components
    val fixed = form.fixed
    val numbers = form.numbers
    for (k in numbers.indices) {
      val v = values[k]
      if (fixed[k] && numbers[k] == v) continue
      val h = if (fixed[k]) numbers[k] else host(held[k], p)
      if (!rounded) {
        // The tolerance below without the bits of a Float, which are two conversions each on Kotlin/JS: an ULP of a number is never
        // less than the number times 2^-24, so what is this near is within it. What is not is measured below.
        val term = maxOf(abs(h), abs(v), 1f)
        if (h == v || (term < NEAR_LIMIT && abs(h.toDouble() - v) <= ulps * term * TWO_TO_MINUS_24)) continue
      }
      if (h.toRawBits() == v.toRawBits()) continue
      // A rounded value beyond what a Float still separates (2^22) is not a whole number there: the recognition does not use it (§37).
      if (rounded && (abs(v) > ROUNDED_LIMIT || abs(h) > ROUNDED_LIMIT)) continue
      // The ladder has points where a rounded line sits on a half (`x * 120` at 2^-4): one Int off is the recogniser's own rule
      // there (its `nearHalf`), whichever side the lambda's Float arithmetic took.
      if (rounded && abs(h - v) == 1f) {
        val exact = exactOf(held[k], p)
        if (exact != null && abs(abs(exact - kotlin.math.floor(exact)) - 0.5) <= 64.0 * ulpOf(maxOf(abs(exact), 1.0))) continue
      }
      if (rounded || !v.isFinite() || !h.isFinite() || abs(h.toDouble() - v) > ulps * ulpOf(maxOf(abs(h.toDouble()), abs(v.toDouble()), 1.0))) {
        PerFrameProbeStats.memoLastMiss = "component $k at ${p.joinToString(prefix = "(", postfix = ")")}: the lambda gives $v, the remembered form $h"
        return false
      }
    }
    return true
  }
}

/** A form that lambdas are checked against. */
internal class HeldForm(val components: List<PerFrameComponent>) {
  /** A component that follows no input is one number at every point: most of a layer block's eight are, so theirs is read once. */
  val fixed = BooleanArray(components.size) { components[it] is PerFrameComponent.Constant }
  val numbers = FloatArray(components.size) { (components[it] as? PerFrameComponent.Constant)?.value ?: 0f }
}
