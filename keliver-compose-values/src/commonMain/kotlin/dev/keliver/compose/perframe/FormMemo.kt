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
import kotlin.math.pow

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
 * A key that is known is not trusted: the stored form is VERIFIED against the lambda on the grid that decided it the first time
 * (the 7 x 7 grid of two inputs, 5 x 5 x 5 of three, the sixteen usual points and a few far ones of one; a rounded form on a
 * half-density dense set and bit for bit) and only then used. A form that fails it is recognised in full and replaces the entry. So a
 * hit costs about 6 + 25 to 170 calls and no fit, snap, corner search or refinement, and what it returns is what the full
 * recognition returned for the same lambda. What it does not see is what the full recognition sees beyond these points (the
 * ladder's far end, a corner between two grid points that the key's six points also miss); the debug build's sampled check
 * ([PerFrameCache.sample], [PerFrameLayerSampler]) probes again in full ([PerFrameProbes.bypassMemo]) and reports a difference.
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

  fun clear() {
    entries.clear()
    hits = 0
    misses = 0
    PerFrameProbeStats.memoHits = 0
    PerFrameProbeStats.memoMisses = 0
  }

  private const val ROUNDED_LIMIT = 4194304f // 2^22

  private val FINGERPRINT = doubleArrayOf(0.1234567, 0.4142136, 0.7071068, 1.2718282, -0.1618034, 0.9)

  /** Six points along a diagonal of the inputs' usual ranges (a different fraction for each input). */
  private fun fingerprintPoints(ranges: List<ProbeRange>): List<FloatArray> = List(FINGERPRINT.size) { j ->
    FloatArray(ranges.size) { i ->
      val r = ranges[i]
      val span = r.usualEnd.toDouble() - r.usualStart
      fr(r.usualStart + (if (span > 0.0) span else 1.0) * FINGERPRINT[(j + 2 * i) % FINGERPRINT.size]).coerceIn(r.lo, r.hi)
    }
  }

  /** The points a stored form is verified at: the set that decided it in the first place (see the file's note). */
  private fun verificationPoints(ranges: List<ProbeRange>, rounded: Boolean): List<FloatArray> {
    // Far out along each input with the others in the middle of theirs (the full recognition's ladder reaches 2^24 along every
    // axis, and a branch or a clamp out there is what the grid does not see).
    val axes = ArrayList<FloatArray>()
    for (i in ranges.indices) {
      val r = ranges[i]
      for (e in listOf(-4, 6, 14, 22)) {
        for (sign in listOf(1f, -1f)) {
          val p = FloatArray(ranges.size) { j -> ranges[j].middle }
          // Not a power of two itself: `x * 120` is then exactly a half at 2^-4, where a rounded line and the lambda may take either.
          p[i] = fr(sign * 2f.pow(e) * 1.2345679f).coerceIn(r.lo, r.hi)
          axes += p
        }
      }
    }
    return when (ranges.size) {
      1 -> {
        val r = ranges[0]
        val usual = (0 until 16).map { k -> fr(r.usualStart + (r.usualEnd.toDouble() - r.usualStart) * ((k + 0.41421356237) / 16.0)) }
        (usual.map { floatArrayOf(it) } + axes).distinctBy { it[0].toRawBits() }
      }
      2 -> {
        val xs = if (rounded) denseOf(ranges[0]).filterIndexed { i, _ -> i % 2 == 0 } else gridOf(ranges[0])
        val ys = if (rounded) denseOf(ranges[1]).filterIndexed { i, _ -> i % 2 == 0 } else gridOf(ranges[1])
        xs.flatMap { x -> ys.map { y -> floatArrayOf(x, y) } } + axes
      }
      else -> {
        val xs = thin(gridOf(ranges[0]))
        val ys = thin(gridOf(ranges[1]))
        val zs = thin(gridOf(ranges[2]))
        xs.flatMap { x -> ys.flatMap { y -> zs.map { z -> floatArrayOf(x, y, z) } } } + axes
      }
    }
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
    val key = try {
      keyOf(site, rounded, size, ranges, value)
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
        verify(held, ranges, rounded, value, host)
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

  private fun keyOf(site: String, rounded: Boolean, size: Int, ranges: List<ProbeRange>, value: (FloatArray, Boolean) -> FloatArray): String {
    val sb = StringBuilder()
    sb.append(site).append('|').append(if (rounded) 'r' else 'f').append(size)
    for (r in ranges) {
      sb.append('|').append(r.usualStart.toRawBits()).append(',').append(r.usualEnd.toRawBits()).append(',').append(r.lo.toRawBits()).append(',').append(r.hi.toRawBits())
    }
    sb.append('|')
    val points = fingerprintPoints(ranges)
    var first = FloatArray(0)
    for ((j, p) in points.withIndex()) {
      val v = value(p, false)
      if (j == 0) first = v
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
    ranges: List<ProbeRange>,
    rounded: Boolean,
    value: (FloatArray, Boolean) -> FloatArray,
    host: (PerFrameComponent, FloatArray) -> Float,
  ): Boolean {
    // The recognisers' tolerance for the number of inputs (4, 8 and 12 ULPs of the largest term; here of the larger value, at least 1).
    val ulps = when (ranges.size) {
      1 -> 4.0
      2 -> 8.0
      else -> 12.0
    }
    for (p in verificationPoints(ranges, rounded)) {
      val values = value(p, false)
      for (k in held.indices) {
        val v = values[k]
        val h = host(held[k], p)
        if (h.toRawBits() == v.toRawBits()) continue
        // A rounded value beyond what a Float still separates (2^22) is not a whole number there: the recognition does not use it (§37).
        if (rounded && (abs(v) > ROUNDED_LIMIT || abs(h) > ROUNDED_LIMIT)) continue
        if (rounded || !v.isFinite() || !h.isFinite() || abs(h.toDouble() - v) > ulps * ulpOf(maxOf(abs(h.toDouble()), abs(v.toDouble()), 1.0))) {
          PerFrameProbeStats.memoLastMiss = "component $k at ${p.joinToString(prefix = "(", postfix = ")")}: the lambda gives $v, the remembered form $h"
          return false
        }
      }
    }
    return true
  }
}
