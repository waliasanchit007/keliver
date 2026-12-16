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
package dev.keliver.compose.core.composeui

internal class SemanticsResult(val native: String, val guest: String) {
  val difference: String get() = SemanticsOracle.difference(native, guest)
}

/**
 * The oracle's verdict over [results] against [expected] (sample id → the EXACT expected difference text, the
 * oracle's own): a difference not listed, a listed sample that now matches (the list only shrinks), a listed
 * sample whose difference is not the listed one (a new difference inside a listed sample) and a listed id that
 * names no sample, each a line.
 */
internal fun checkSemantics(results: List<Pair<String, SemanticsResult>>, expected: Map<String, String>): List<String> {
  val unexpected = results.filter { (id, r) -> r.difference.isNotEmpty() && id !in expected }.map { (id, r) -> "$id: ${r.difference}" }
  val nowEqual = results.filter { (id, r) -> r.difference.isEmpty() && id in expected }.map { (id, _) -> "$id: now equal, remove it from the expected differences" }
  val other = results.filter { (id, r) -> r.difference.isNotEmpty() && id in expected && r.difference != expected.getValue(id) }
    .map { (id, r) -> "$id: the semantics difference is not the expected one: expected `${expected.getValue(id)}`, got `${r.difference}`" }
  val unknown = expected.keys.filter { id -> results.none { it.first == id } }.map { "$it: an expected difference that names no sample" }
  return unexpected + nowEqual + other + unknown
}

/**
 * The pixel verdict: [results] are (sample id, differing pixels; -1 when the sizes differ) and [expected] maps an
 * id to a bound `<=N`. A listed sample must differ, by at most N pixels, and the sizes must agree.
 */
internal fun checkPixels(results: List<Pair<String, Int>>, expected: Map<String, String>): List<String> {
  val problems = mutableListOf<String>()
  for ((id, pixels) in results) {
    val bound = expected[id]?.removePrefix("<=")?.toInt()
    when {
      pixels == 0 && bound != null -> problems += "$id: pixels now equal, remove it from expected-differences.txt"
      pixels != 0 && bound == null -> problems += "$id: ${if (pixels < 0) "the pictures differ in size" else "$pixels differing pixels"}"
      pixels < 0 -> problems += "$id: the pictures differ in size"
      bound != null && pixels > bound -> problems += "$id: $pixels differing pixels, more than the listed bound $bound"
    }
  }
  expected.keys.filter { id -> results.none { it.first == id } }.forEach { problems += "$it: an expected pixel difference that names no rendered sample" }
  return problems
}
