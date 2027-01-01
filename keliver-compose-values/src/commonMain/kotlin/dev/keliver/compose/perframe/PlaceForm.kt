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

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import dev.keliver.compose.wire.PerFrameComponent
import kotlin.math.abs

/** What a recognition gave: the [components], or why the lambda has none ([refusal]). */
internal class Found(val components: List<PerFrameComponent>?, val refusal: NotBindable?)

/**
 * The form a place sends ([PerFrameTurn]), and what tells whether the next lambda there has it too (design §37.8). A place gets a new
 * lambda whenever its caller runs again with another capture, or builds the modifier in a plain function: the code is the same and so,
 * nearly always, is the form.
 */
internal class PlaceForm(
  private val reads: List<Any>,
  private val ranges: List<ProbeRange>,
  private val rounded: Boolean,
  val components: List<PerFrameComponent>,
  /** The points of [looksLike], and the bits of the lambda's values there. */
  private val telling: List<FloatArray>,
  private val tellingBits: List<IntArray>,
) {
  /** Every point a remembered form is checked at ([FormMemo.checksOf]); made for the first lambda that comes after, and most have none. */
  val points: List<FloatArray> by lazy(LazyThreadSafetyMode.NONE) { FormMemo.checksOf(ranges, rounded, components) }

  private val held by lazy(LazyThreadSafetyMode.NONE) { HeldForm(components) }

  /** Where the next lambda's checks begin: each looks at other points, so a place whose lambda changes in every frame checks them all. */
  var next = 0

  /** Whether a lambda of these [reads], [ranges] and components follows the same host values over the same ranges. */
  fun fits(reads: List<Any>, ranges: List<ProbeRange>, rounded: Boolean, size: Int): Boolean =
    this.reads == reads && this.rounded == rounded && size == components.size && ranges.indices.all { this.ranges[it].sameAs(ranges[it]) }

  /** Whether [probed] has the very values of this form's lambda at the points that tell ([tellingPoints]). */
  fun looksLike(probed: ProbedLambda<*>): Boolean = telling.indices.all { sameAt(probed, it) }

  /** Whether [probed] still has its value at the first point: one that does not reads something the guest cannot observe. */
  fun repeats(probed: ProbedLambda<*>): Boolean = sameAt(probed, 0)

  private fun sameAt(probed: ProbedLambda<*>, j: Int): Boolean {
    val values = probed.values(telling[j], true)
    val bits = tellingBits[j]
    return bits.indices.all { values[it].toRawBits() == bits[it] }
  }

  /** Whether the form is [probed]'s at [count] of the [points], from the one at [from] on (after the last comes the first). */
  fun holds(probed: ProbedLambda<*>, from: Int, count: Int): Boolean {
    for (n in 0 until count) {
      val p = points[(from + n) % points.size]
      if (!FormMemo.agrees(held, p, probed.values(p, true), rounded, probed::host)) return false
    }
    return true
  }

  companion object {
    /**
     * The place's form after [probed] was recognised, or null when the lambda is refused at a point the recognition did not ask. To be
     * called in [ProbedLambda.probing].
     */
    fun of(probed: ProbedLambda<*>, components: List<PerFrameComponent>): PlaceForm? {
      val telling = tellingPoints(probed.ranges, components)
      val bits = try {
        telling.map { p ->
          val v = probed.values(p, true)
          IntArray(probed.size) { v[it].toRawBits() }
        }
      } catch (e: NotBindable) {
        return null
      }
      return PlaceForm(probed.reads, probed.ranges, probed.rounded, components, telling, bits)
    }

    /**
     * The few points where a lambda with another number in it shows, compared by the bits of the values:
     *
     * - three of a key's points: another factor or another summand;
     * - the ends of the usual range and of the domain: a corner that was not there and that the line does not come back from;
     * - every corner of the form, and a point close to it on each side: a corner that moved.
     *
     * What is left is a lambda that leaves the form and comes back to it between two of these points: the rest of the check finds it.
     */
    private fun tellingPoints(ranges: List<ProbeRange>, components: List<PerFrameComponent>): List<FloatArray> {
      val out = ArrayList<FloatArray>()
      fun add(p: FloatArray) {
        if (out.none { it.contentEquals(p) }) out += p
      }
      val key = FormMemo.fingerprintOf(ranges)
      for (j in 0 until 3) add(key[j])
      add(FloatArray(ranges.size) { ranges[it].usualStart })
      add(FloatArray(ranges.size) { ranges[it].usualEnd })
      add(FloatArray(ranges.size) { ranges[it].lo })
      add(FloatArray(ranges.size) { ranges[it].hi })
      val corners = ArrayList<Pair<Int, Float>>()
      for (c in components) {
        cutsOf(c, 0) { input, cut ->
          val r = ranges[input]
          val near = maxOf(abs(cut), r.usualEnd - r.usualStart) / 1024f
          // Setters that bend at the same place, a rounding away, share its points: each has all setters' values.
          if (corners.any { it.first == input && abs(it.second - cut) <= near / 16 }) return@cutsOf
          corners += input to cut
          for (x in listOf(cut, cut - near, cut + near)) {
            val p = key[0].copyOf()
            p[input] = fr(x).coerceIn(r.lo, r.hi)
            add(p)
          }
        }
      }
      return out
    }

    /** Tells [each] the corners of [c], a component of the input [input], with the input each corner is of. */
    private fun cutsOf(c: PerFrameComponent, input: Int, each: (input: Int, cut: Float) -> Unit) {
      when (c) {
        is PerFrameComponent.Lines -> for (cut in c.cuts) each(input, cut)

        is PerFrameComponent.OfSecond -> cutsOf(c.inner, 1, each)

        is PerFrameComponent.OfThird -> cutsOf(c.inner, 2, each)

        is PerFrameComponent.On -> cutsOf(c.inner, 0) { i, cut -> each(if (i == 0) c.i else c.j, cut) }

        is PerFrameComponent.Rounded -> cutsOf(c.inner, input, each)

        is PerFrameComponent.Sum -> {
          cutsOf(c.a, 0, each)
          cutsOf(c.b, 1, each)
        }

        is PerFrameComponent.Prod -> {
          cutsOf(c.a, 0, each)
          cutsOf(c.b, 1, each)
        }

        is PerFrameComponent.ShiftedProd -> {
          cutsOf(c.a, 0, each)
          cutsOf(c.b, 1, each)
        }

        else -> {}
      }
    }
  }
}

/**
 * The recognition of one lambda over given ranges, as a derived state of the guest state its runs read (never of the host values,
 * which the hooks answer). So a new target of an animation, which changes the lambda's value at rest only, asks for no new one.
 *
 * With a [guess], the form of the lambda that was in its place before (design §37.8): a lambda that has that lambda's values at the
 * few points that tell keeps the form, and the rest of the check is [left] for the frames that follow ([look]). A point where it
 * differs makes the recognition start again, in full.
 */
internal class Recognition(private val probed: ProbedLambda<*>, guess: PlaceForm?) {
  private val guess = guess?.takeIf { it.fits(probed.reads, probed.ranges, probed.rounded, probed.size) }

  /** How often a later check found a difference: from the first on the lambda is recognised in full, and each asks for that again. */
  private var differences by mutableIntStateOf(0)

  /** The states the runs of [find] read: a later run that reads another one is not covered by [state]. */
  private val covered = HashSet<Any>()

  /** The form, for the next lambda at this place; null when the lambda has none. */
  var form: PlaceForm? = null
    private set

  /** The point to check next, and how many have not been checked yet. */
  private var next = 0
  var left: Int = 0
    private set

  /** A later check found that the [guess] is not this lambda's form. */
  var differed: Boolean = false
    private set

  private val state = derivedStateOf(referentialEqualityPolicy()) { find() }

  val found: Found get() = state.value

  /** Whether a run of the lambda read its layer's size: [find] has seen it, or a later check has, which makes [find] run again. */
  val readsSize: Boolean get() = probed.run.sizeRead

  /** [probing] for a form that is known already: whether the lambda has it and followed nothing that [find] had not seen it follow. */
  private fun holds(check: () -> Boolean): Boolean {
    val sized = readsSize
    var uncovered = false
    val same = try {
      probed.probing({ if (it !in covered) uncovered = true }, check)
    } catch (e: NotBindable) {
      false
    }
    return same && !uncovered && readsSize == sized
  }

  private fun find(): Found {
    left = 0
    form = null
    covered.clear()
    // Read whether or not there is a guess: a later check of a lambda that took this one's place may find a difference too.
    val inFull = differences > 0
    if (guess != null && !inFull) {
      next = guess.next
      val share = minOf(SHARE, guess.points.size)
      val same = try {
        probed.probing({ covered += it }) { guess.looksLike(probed) && guess.holds(probed, next, share) }
      } catch (e: NotBindable) {
        false // The full recognition meets it, and has the message for it.
      }
      if (same) {
        next = (next + share) % guess.points.size
        guess.next = next
        left = guess.points.size - share
        form = guess
        return Found(guess.components, null)
      }
    }
    return try {
      probed.probing {
        Found(probed.recognise(), null)
      }.also { found -> if (probed.run.turn != null) form = probed.probing({ covered += it }) { ProbePhases.phase("place") { PlaceForm.of(probed, found.components!!) } } }
    } catch (e: NotBindable) {
      Found(null, e)
    }
  }

  /**
   * Whether this is still the recognition of the same lambda, which follows [reads] over [ranges] now. Asked again at the points that
   * tell: something the guest cannot observe (a plain `var`) may have changed since.
   */
  fun stillHolds(reads: List<Any>, ranges: List<ProbeRange>): Boolean {
    if (found.components == null) return false
    val form = form?.takeIf { it.fits(reads, ranges, probed.rounded, probed.size) } ?: return false
    return try {
      probed.probing { form.looksLike(probed) }
    } catch (e: NotBindable) {
      false
    }
  }

  /** How often another lambda has taken the place of the one that was recognised ([takes]). */
  var taken: Int = 0
    private set

  /**
   * Whether the lambda that now runs in [probed] ([PlaceLambda.lambda]) has the form too: asked as a [guess] is, the rest [left] for the
   * frames that follow. One that reads a state the kept form does not follow has not.
   */
  fun takes(): Boolean {
    val form = form ?: return false
    val share = minOf(SHARE, form.points.size)
    if (!holds { form.looksLike(probed) && form.holds(probed, form.next, share) }) return false
    next = (form.next + share) % form.points.size
    form.next = next
    left = form.points.size - share
    differed = false
    taken++
    return true
  }

  /** Checks up to [most] of the points that are [left]; how many runs that took. */
  fun look(most: Int): Int {
    val form = checkNotNull(form)
    val count = minOf(most, left)
    if (holds { form.holds(probed, next, count) && (count < left || form.repeats(probed)) }) {
      next = (next + count) % form.points.size
      left -= count
    } else {
      left = 0
      differed = true
      differences++
    }
    return count
  }

  private companion object {
    /** The points checked at once, besides those that tell, when a lambda takes its place's form. */
    const val SHARE: Int = 2
  }
}
