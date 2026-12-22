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
package dev.keliver.nav

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/**
 * NF5 B4e review: the kind's `paneTitle` reaches the frame's content root ([KeliverNavKindFrame.EpochRoot]) only while a route is
 * bound to the entry: never for the prepared shell, never for a parked entry, and the title's lambda is not even called for them.
 */
@OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)
class KindPaneTitleTest {
  private fun KNode.panes(): List<String?> = all("epoch").map { it.pane }

  @Test
  fun theTitleIsOnTheBoundRootAndNotOnTheShellOrAParkedEntry() = runTest {
    var calls = 0
    val rig = KindRig(this, paneTitle = { "Profile".also { calls++ } }) { Leaf("profile:${it?.id}") }
    try {
      rig.prepare()
      rig.h.settle()
      assertTrue(rig.h.root.panes().none { it != null }, "the shell has no title: ${rig.dump}")
      assertEquals(0, calls, "the title is not read for the shell")
      rig.nav.navigate(KRoute.Profile(7))
      rig.h.settle()
      assertEquals(listOf("Profile"), rig.h.root.panes().filterNotNull(), "the bound root has it: ${rig.dump}")
      rig.nav.pop()
      rig.h.settle()
      assertTrue(rig.h.root.panes().none { it != null }, "parked: none: ${rig.dump}")
    } finally {
      rig.close()
    }
  }

  @Test
  fun aKindWithNoTitleSendsNoneAndTheTreeIsWhatItWas() = runTest {
    val rig = KindRig(this) { Leaf("profile:${it?.id}") }
    try {
      rig.prepare()
      rig.nav.navigate(KRoute.Profile(7))
      rig.h.settle()
      assertTrue(rig.h.root.panes().all { it == null })
      assertTrue("\"" !in rig.dump, rig.dump)
    } finally {
      rig.close()
    }
  }
}
