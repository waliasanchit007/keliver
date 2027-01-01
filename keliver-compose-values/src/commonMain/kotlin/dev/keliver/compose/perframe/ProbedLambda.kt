/*
 * Copyright (C) 2027 Keliver contributors.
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
package dev.keliver.compose.perframe

import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.wire.PerFrameComponent

/**
 * A per-frame lambda whose host values ([reads], one to three) are known: it runs at chosen values of them. [targets] are their
 * values at rest, [run] is what the read hooks answer from.
 */
internal class ProbedLambda<R>(
  val site: Site,
  private val lambda: () -> R,
  val size: Int,
  private val components: (R, Int) -> Float,
  val rounded: Boolean,
  val run: ProbeRun,
  val reads: List<Any>,
  private val targets: List<Float>,
) {
  val ranges: List<ProbeRange> = reads.indices.map { rangeOf(reads[it], targets[it]) }

  /**
   * The lambda's results, kept across the components of one recognition when it reads two or three host values and there are several
   * components (design §37.5; for one input a lookup costs as much as the call it saves).
   */
  private var results: ProbeResults? = null
  private var wrote = false

  /** Runs [block], in which the lambda is asked for values at probe inputs. [onRead] is told each snapshot state it reads. */
  fun <T> probing(onRead: ((Any) -> Unit)? = null, block: () -> T): T {
    val previous = PerFrameProbes.current
    run.discovering = false
    run.chosen = reads[0]
    run.chosen2 = reads.getOrNull(1)
    run.chosen3 = reads.getOrNull(2)
    wrote = false
    try {
      PerFrameProbes.current = run
      return Snapshot.observe(readObserver = onRead, writeObserver = { wrote = true }, block = block)
    } finally {
      PerFrameProbes.current = previous
      results = null
      run.forget?.invoke()
    }
  }

  private fun at(x: Float, y: Float, z: Float): String = when (reads.size) {
    1 -> "input $x"
    2 -> "inputs ($x, $y)"
    else -> "inputs ($x, $y, $z)"
  }

  /** The lambda's result at these inputs. [fresh]: from a run of its own, not from an earlier component's. */
  private fun result(x: Float, y: Float, z: Float, fresh: Boolean): R {
    @Suppress("UNCHECKED_CAST")
    if (!fresh) results?.next(x, y, z)?.let { return it as R }
    PerFrameProbes.calls++
    val run = run
    val inputs = reads.size
    run.x = x
    run.readChosen = false
    if (inputs > 1) {
      run.y = y
      run.z = z
      run.readChosen2 = false
      run.readChosen3 = false
    }
    run.second = null
    val result = try {
      ProbePhases.lambda { lambda() }
    } catch (e: ProbeAbort) {
      null
    } catch (e: NotBindable) {
      throw e
    } catch (e: Exception) {
      if (run.second == null) throw NotBindable("it throws at ${at(x, y, z)} (${e.message ?: e::class.simpleName})", NotBindable.Kind.THROWS)
      null
    }
    run.second?.let { throw another(it, x) }
    if (!run.readChosen || (inputs > 1 && !run.readChosen2) || (inputs > 2 && !run.readChosen3)) throw missing(x, y, z)
    if (wrote) throw NotBindable("", NotBindable.Kind.WRITES)
    if (!fresh) results?.store(result as Any)
    @Suppress("UNCHECKED_CAST")
    return result as R
  }

  /** The lambda read [other], which it did not read at rest. */
  private fun another(other: Any, x: Float): NotBindable = NotBindable(
    when (reads.size) {
      1 -> "it reads two host values (${describe(reads[0])} and ${describe(other)}), the second only at some inputs (at ${describe(reads[0])} = $x)"
      2 -> "it reads three host values (${describe(reads[0])}, ${describe(reads[1])} and ${describe(other)}), the third only at some inputs"
      else -> "it reads four host values (${reads.joinToString(", ") { describe(it) }} and ${describe(other)}), the fourth only at some inputs"
    },
    NotBindable.Kind.TWO_INPUTS,
  )

  private fun missing(x: Float, y: Float, z: Float): NotBindable = NotBindable(
    when (reads.size) {
      1 -> "it reads ${describe(reads[0])} at rest but not at ${at(x, y, z)}, so it follows another value there"
      2 -> "it reads ${describe(reads[0])} and ${describe(reads[1])} at rest but not both at ${at(x, y, z)}, so it follows another value there"
      else ->
        "it reads ${reads.joinToString(", ") { describe(it) }} at rest but not all of them at ${at(x, y, z)}, so it follows another value there"
    },
    NotBindable.Kind.TWO_INPUTS,
  )

  /** Every component at [p]. The array may be the next call's too. */
  fun values(p: FloatArray, fresh: Boolean): FloatArray {
    val r = if (reads.size == 1) {
      // Every point is asked for once here, so a layer block's own memo of its runs is left out (design §37.7).
      run.askedOnce = true
      try {
        result(p[0], 0f, 0f, fresh)
      } finally {
        run.askedOnce = false
      }
    } else {
      result(fr(p[0]), fr(p[1]), if (reads.size == 3) fr(p[2]) else 0f, fresh)
    }
    // A layer block's result is its components.
    return (r as? FloatArray) ?: FloatArray(size) { components(r, it) }
  }

  /** What the host computes for [c] at [p]. */
  fun host(c: PerFrameComponent, p: FloatArray): Float = when (reads.size) {
    1 -> c.eval(p[0])
    2 -> c.eval2(p[0], p[1])
    else -> c.eval3(p[0], p[1], p[2])
  }

  /** The form of each component: from the remembered ones, or recognised in full. To be called in [probing]. */
  fun recognise(): List<PerFrameComponent> =
    FormMemo.recognise(site.text, rounded, size, ranges, value = ::values, host = ::host) { recogniseInFull() }

  private fun recogniseInFull(): List<PerFrameComponent> = when (reads.size) {
    1 -> recogniseOne(ranges[0])

    // Two host values (design §37.4): a sum or a product of one form of each.
    2 -> {
      if (size > 1) results = ProbeResults()
      List(size) { k ->
        results?.startPass()
        recogniseTwo({ x, y -> components(result(fr(x), fr(y), 0f, false), k) }, ranges[0], ranges[1], targets[0], targets[1], rounded).component
      }
    }

    // Three host values (design §37.4 (D)): each component follows one, two, or all three (a sum or a product).
    else -> {
      if (size > 1) results = ProbeResults()
      List(size) { k ->
        results?.startPass()
        recogniseThree({ x, y, z -> components(result(fr(x), fr(y), fr(z), false), k) }, ranges, targets).component
      }
    }
  }

  private fun recogniseOne(range: ProbeRange): List<PerFrameComponent> {
    // A layer block gives its own array; another lambda's result becomes one.
    val all: (Float) -> FloatArray = { x -> result(x, 0f, 0f, true).let { r -> (r as? FloatArray) ?: FloatArray(size) { components(r, it) } } }
    // Most of a layer block's eight setters follow nothing: one pass over the points finds those (design §37.7).
    val pass = if (!rounded) {
      run.keptInOrder = true
      try {
        ProbePhases.phase("pass") { componentsOf(size, range, all) }
      } finally {
        run.keptInOrder = false
      }
    } else {
      null
    }
    // The finder keeps what it asks, too: a layer block's own memo hashes three numbers for each run.
    val kept: (Float) -> FloatArray = { x ->
      run.keptInOrder = true
      try {
        all(x)
      } finally {
        run.keptInOrder = false
      }
    }
    val finder = pass?.let { PieceFinder(range.sortedPoints, it.rows, kept) }
    return List(size) { k ->
      pass?.constants?.get(k) ?: ProbePhases.phase("pieces") { finder?.find(k) } ?: run {
        pass?.start()
        val f: (Float) -> Float = { x -> pass?.at(x)?.get(k) ?: components(result(fr(x), 0f, 0f, true), k) }
        (if (rounded) recogniseRounded(f, range) else recogniseFloat(f, range, closer = true)).component
      }
    }
  }
}
