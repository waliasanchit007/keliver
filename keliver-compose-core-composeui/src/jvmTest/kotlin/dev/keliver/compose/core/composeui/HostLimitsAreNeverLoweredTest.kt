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

import dev.keliver.compose.wire.LazyRuns
import dev.keliver.compose.wire.WireDepth
import dev.keliver.protocol.host.TreeWeights
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * What a released host takes from a guest, a later one takes too (docs/COMPATIBILITY_RULES.md, "The protocol"): a limit is never lowered and
 * a weight never raised, or a bundle that already runs on phones is refused, or drawn with parts missing, after an update of the app.
 * The numbers here are those of 0.5.0 and never change. They are written out on purpose, and raising a limit leaves this test green.
 */
class HostLimitsAreNeverLoweredTest {
  @Test fun aTreeThatAReleasedHostTakes() {
    neverLower("TreeWeights.LARGE_STACK_LIMIT", TreeWeights.LARGE_STACK_LIMIT, 1_134)
    neverLower("TreeWeights.SMALL_STACK_LIMIT", TreeWeights.SMALL_STACK_LIMIT, 378)
    neverLower("TreeWeights.MAX_NODES", TreeWeights.MAX_NODES, 100_000)
    neverLower("TreeWeights.MAX_CHILDREN", TreeWeights.MAX_CHILDREN, 10_000)
    neverRaise("TreeWeights.WIDGET_WEIGHT", TreeWeights.WIDGET_WEIGHT, 14)
    neverRaise("TreeWeights.ELEMENT_WEIGHT", TreeWeights.ELEMENT_WEIGHT, 3)
    neverRaise("the stack from which the large limit applies", TreeWeights.LARGE_STACK_BYTES.toInt(), 4 * 1024 * 1024)
    // The main thread of iOS and Android has 8 MB.
    neverLower("the limit of a phone's main thread", TreeWeights.forStackBytes(8L * 1024 * 1024), 1_134)
  }

  @Test fun aValueThatAReleasedHostReadsWhole() {
    neverLower("WireDepth.MAX", WireDepth.MAX, 100)
    neverLower("WireDepth.MAX_COMMANDS", WireDepth.MAX_COMMANDS, 10_000)
    neverLower("WireDepth.MAX_COMMAND_VALUES", WireDepth.MAX_COMMAND_VALUES, 100_000)
    neverLower("LazyRuns.MAX_POSITIONS", LazyRuns.MAX_POSITIONS, 1_000_000)
    neverLower("LazyRuns.MAX_STICKY_POSITIONS", LazyRuns.MAX_STICKY_POSITIONS, 10_000)
    neverLower("ParsedAnnotatedString.MAX_ANNOTATIONS", ParsedAnnotatedString.MAX_ANNOTATIONS, 10_000)
  }

  private fun neverLower(name: String, now: Int, released: Int) =
    assertTrue(now >= released, "$name is $now; hosts since 0.5.0 take $released, and bundles on phones may need it")

  private fun neverRaise(name: String, now: Int, released: Int) =
    assertTrue(now <= released, "$name is $now; hosts since 0.5.0 have $released, and bundles on phones may need it")
}
