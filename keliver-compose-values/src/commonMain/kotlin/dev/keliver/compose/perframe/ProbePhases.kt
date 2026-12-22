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
package dev.keliver.compose.perframe

import kotlin.time.DurationUnit
import kotlin.time.TimeSource

/*
 * MS4-51b (docs/COMPOSE_GENERATOR_DESIGN.md §37.5): where a probe's time goes, by phase. Off by default (one boolean test per
 * mark); the QuickJS profile harness (`perframe=1`) turns it on to print the table of calls and milliseconds per part. The
 * clock of the engine may tick in whole milliseconds: a tick lands in the interval that contains it, so the SUM over many probes
 * attributes time in proportion to what each phase took, which is what the harness reports (a mean over many probes).
 */
internal object ProbePhases {
  var on: Boolean = false

  private var cur = "other"
  private var inLambda = false
  private var mark = TimeSource.Monotonic.markNow()
  private val calls = LinkedHashMap<String, Int>()
  private val own = LinkedHashMap<String, Double>()
  private val lam = LinkedHashMap<String, Double>()

  fun reset() {
    calls.clear()
    own.clear()
    lam.clear()
    cur = "other"
    inLambda = false
    mark = TimeSource.Monotonic.markNow()
  }

  private fun flush() {
    val e = mark.elapsedNow().toDouble(DurationUnit.MILLISECONDS)
    val into = if (inLambda) lam else own
    into[cur] = (into[cur] ?: 0.0) + e
    mark = TimeSource.Monotonic.markNow()
  }

  /** Runs [block] as part [name] (nested parts return to their parent's name). */
  inline fun <T> phase(name: String, block: () -> T): T {
    if (!on) return block()
    val previous = enter(name)
    try {
      return block()
    } finally {
      enter(previous)
    }
  }

  fun enter(name: String): String {
    flush()
    val previous = cur
    cur = name
    return previous
  }

  /** One call of the guest's lambda (or one run of a layer block), charged to the current part. */
  inline fun <T> lambda(block: () -> T): T {
    if (!on) return block()
    begin()
    try {
      return block()
    } finally {
      end()
    }
  }

  /** Counts an event that is not a phase (a layer block run that was not answered from the memo). */
  fun count(name: String) {
    if (on) calls[name] = (calls[name] ?: 0) + 1
  }

  fun begin() {
    flush()
    calls[cur] = (calls[cur] ?: 0) + 1
    inLambda = true
  }

  fun end() {
    flush()
    inLambda = false
  }

  /** `{"phase":{"calls":n,"lambdaMs":x,"ownMs":y}, …}`: totals since [reset]. */
  fun json(): String {
    val names = (calls.keys + own.keys + lam.keys).distinct()
    return names.joinToString(",", "{", "}") { n ->
      "\"$n\":{\"calls\":${calls[n] ?: 0},\"lambdaMs\":${lam[n] ?: 0.0},\"ownMs\":${own[n] ?: 0.0}}"
    }
  }
}
