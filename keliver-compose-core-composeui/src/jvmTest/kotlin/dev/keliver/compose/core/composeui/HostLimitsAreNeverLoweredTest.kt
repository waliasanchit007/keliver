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
 * keliver-compose-values's internal limits (an icon's, a gradient's, the reader's 400 levels) are held by its
 * ValueLimitsAreNeverLoweredTest.
 */
class HostLimitsAreNeverLoweredTest {
  @Test fun aTreeThatAReleasedHostTakes() {
    neverLower("TreeWeights.MAX_TREE_WEIGHT", TreeWeights.MAX_TREE_WEIGHT, 1_134)
    neverLower("TreeWeights.MAX_NODES", TreeWeights.MAX_NODES, 100_000)
    neverLower("TreeWeights.MAX_CHILDREN", TreeWeights.MAX_CHILDREN, 10_000)
    neverRaise("TreeWeights.WIDGET_WEIGHT", TreeWeights.WIDGET_WEIGHT, 14)
    neverRaise("TreeWeights.ELEMENT_WEIGHT", TreeWeights.ELEMENT_WEIGHT, 3)
    // The limit follows the UI thread's stack: half of it in units of 922 bytes, at most MAX_TREE_WEIGHT.
    neverLower("the limit at 8 MB (Android's main thread, an iPhone app linked with -stack_size 0x800000)", TreeWeights.forStackBytes(8L * 1024 * 1024), 1_134)
    neverLower("the limit at an iPhone's default main-thread stack (1,032,192 bytes)", TreeWeights.forStackBytes(1_032_192L), 559)
    neverLower("the limit for a stack the host cannot read", TreeWeights.forStackBytes(null), 559)
    neverLower("the limit at 2,091,096 bytes", TreeWeights.forStackBytes(2_091_096L), 1_134)
  }

  @Test fun aValueThatAReleasedHostReadsWhole() {
    neverLower("WireDepth.MAX", WireDepth.MAX, 100)
    neverLower("WireDepth.MAX_COMMANDS", WireDepth.MAX_COMMANDS, 10_000)
    neverLower("WireDepth.MAX_COMMAND_VALUES", WireDepth.MAX_COMMAND_VALUES, 100_000)
    neverLower("LazyRuns.MAX_POSITIONS", LazyRuns.MAX_POSITIONS, 1_000_000)
    neverLower("LazyRuns.MAX_STICKY_POSITIONS", LazyRuns.MAX_STICKY_POSITIONS, 10_000)
    neverLower("ParsedAnnotatedString.MAX_ANNOTATIONS", ParsedAnnotatedString.MAX_ANNOTATIONS, 10_000)
    neverLower("MAX_DEFAULT_REQUESTS (keyboard default actions run in one frame)", MAX_DEFAULT_REQUESTS, 8)
  }

  private fun neverLower(name: String, now: Int, released: Int) =
    assertTrue(now >= released, "$name is $now; hosts since 0.5.0 take $released, and bundles on phones may need it")

  private fun neverRaise(name: String, now: Int, released: Int) =
    assertTrue(now <= released, "$name is $now; hosts since 0.5.0 have $released, and bundles on phones may need it")
}
