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

import androidx.compose.runtime.Composable
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.samples.guest.StaggeredDots as GuestStaggeredDots
import dev.keliver.compose.core.composeui.samples.native.StaggeredDots as NativeStaggeredDots
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * `renderPair` provides the guest ONE set of host features, [CORPUS_HOST_FEATURES] plus the caller's extras, so a sample that asks
 * for `animatedContent@1` still gets `recordedDraw@1` (KNOWN_BUGS U73 came back silently when an inner provider replaced the outer set).
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
class CorpusHostFeaturesTest {
  private fun seenBy(features: Set<String> = emptySet()): Set<String> {
    var seen: Set<String>? = null
    val probe = CorpusEntry("probe") { Probe { seen = it } }
    renderPair(901, CorpusEntry("probe") { NativeStaggeredDots(true) }, probe, artifacts = "host-features", pausedClock = false, features = features)
    return seen!!
  }

  @Composable
  private fun Probe(record: (Set<String>) -> Unit) {
    record(LocalHostFeatures.current)
    GuestStaggeredDots(true)
  }

  @Test fun theGuestHasRecordedDrawWithNoExtras() {
    assertTrue(KeliverHostFeatures.RECORDED_DRAW_1 in seenBy())
  }

  @Test fun theGuestKeepsRecordedDrawWhenTheCallerAsksForAnExtra() {
    val seen = seenBy(setOf(KeliverHostFeatures.ANIMATED_CONTENT_1))
    assertTrue(KeliverHostFeatures.ANIMATED_CONTENT_1 in seen, "the extra is provided: $seen")
    assertTrue(KeliverHostFeatures.RECORDED_DRAW_1 in seen, "recordedDraw@1 is still provided: $seen")
  }
}
