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
import dev.keliver.compose.wire.KeliverGeneratedApi

/**
 * The lambda of a place whose caller makes a new one each time it runs ([PerFrameTurn.keyFor], design §37.8). What the place sends is
 * remembered under this object and always runs [lambda], so a new lambda that gives the same can take the old one's place without
 * anything being recorded, compared as text or sent again.
 */
@KeliverGeneratedApi
public class PlaceLambda internal constructor(lambda: Any) {
  /** The lambda the caller gave last. To be read when it is run, never kept. */
  public var lambda: Any = lambda
    private set

  /** What [lambda] gave at rest, and how to ask again. */
  private var rest: Any? = null
  private var again: (() -> Any)? = null

  /** The host values it read at rest with their values there, and the references its form carries. */
  private var run: ProbeRun? = null

  /** The snapshot states it read at rest: what the remembered probe follows. */
  private val covered = HashSet<Any>()

  /** Says that the lambda gave [rest] at rest, and that [again] runs [PlaceLambda.lambda] to give the same thing. */
  public fun atRest(rest: Any, again: () -> Any) {
    this.rest = rest
    this.again = again
  }

  internal fun reads(state: Any) {
    covered += state
  }

  /** A probe of [lambda] begins; until it [found] a form nothing can take this lambda's place. */
  internal fun begins() {
    run = null
    again = null
    covered.clear()
  }

  internal fun found(run: ProbeRun) {
    this.run = run
  }

  /**
   * Puts [next] in the place of [lambda] when all that was kept for [lambda] holds for it: the same at rest, from the same host values
   * and states, and the same form ([Recognition.takes]). Else nothing changes.
   */
  internal fun takes(next: Any): Boolean {
    val kept = run ?: return false
    if (kept.recognition == null && !kept.deferred && kept.discovered.isNotEmpty()) return false // A refused one.
    val old = lambda
    lambda = next
    val same = Snapshot.withoutReadObservation { sameAtRest(kept) && (kept.deferred || kept.recognition?.takes() != false) }
    if (!same) lambda = old
    return same
  }

  internal val recognition: Recognition? get() = run?.recognition

  internal companion object {
    /** The lambda that [key] stands for now: [PlaceLambda.lambda], or [key] itself. */
    fun of(key: Any): Any = if (key is PlaceLambda) key.lambda else key
  }

  private fun sameAtRest(kept: ProbeRun): Boolean {
    val ask = again ?: return false
    val now = ProbeRun()
    val previous = PerFrameProbes.current
    var other = false
    PerFrameProbes.calls++
    val value = try {
      PerFrameProbes.current = now
      Snapshot.observe(readObserver = { if (it !in covered) other = true }, writeObserver = { other = true }, block = ask)
    } catch (e: Throwable) { // On Kotlin/JS the engine's own errors are no `Exception`.
      return false // The probe meets it, and has the message for it.
    } finally {
      PerFrameProbes.current = previous
    }
    return !other && value == rest && sameReads(now.discovered, kept.discovered) && kept.inputRefs.all { (h, ref) -> h.ref == ref }
  }

  /** The same host values in the same order, with the same values at rest. */
  private fun sameReads(a: Map<Any, Any?>, b: Map<Any, Any?>): Boolean {
    if (a.size != b.size) return false
    val others = b.entries.iterator()
    return a.entries.all { (read, value) -> others.next().let { it.key == read && it.value == value } }
  }
}
