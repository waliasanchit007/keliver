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

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * NF5 B4e review: `KeliverNavKind.paneTitle` over the REAL protocol (the guest's runtime and keliver-nav, JSON on the wire, the
 * generated host renderers). The guest puts it on the bound root only while a route is bound; the host's semantics tree then
 * gets a pane title exactly when a screen reader should announce one: once per visit, never for the shell or a parked entry.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class RevealPaneTitleTest {
  private val reveal = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2, KeliverHostFeatures.NAV_REVEAL_1)

  /** A pane: the node that carries a title (its id is the layout node's, so a recreated node is a different id). */
  private data class Pane(val id: Int, val title: String)

  private fun ComposeUiTest.panes(): List<Pane> {
    val found = mutableListOf<Pane>()
    fun walk(node: SemanticsNode) {
      node.config.getOrNull(SemanticsProperties.PaneTitle)?.let { found += Pane(node.id, it) }
      node.children.forEach(::walk)
    }
    walk(onRoot(useUnmergedTree = true).fetchSemanticsNode())
    return found
  }

  /** Watches the semantics tree frame by frame, as Android's accessibility bridge does: a pane that was not there before is announced. */
  private class Announcer {
    private var last: Set<Pane> = emptySet()
    val announced = mutableListOf<Pane>()

    fun observe(now: List<Pane>) {
      for (pane in now) if (pane !in last) announced += pane
      last = now.toSet()
    }
  }

  private fun RevealRig.settle(test: ComposeUiTest, announcer: Announcer, rounds: Int = 3) {
    repeat(rounds) {
      sync(test)
      announcer.observe(test.panes())
    }
  }

  private fun RevealRig.open(id: Int, test: ComposeUiTest, a: Announcer) {
    nav.navigate(RevealRoute.Detail(id))
    settle(test, a)
  }

  private fun RevealRig.back(test: ComposeUiTest, a: Announcer) {
    nav.pop()
    settle(test, a)
  }

  @Test
  fun theTitleIsAnnouncedOncePerVisitAndNeverForTheShellOrAParkedEntry() = runComposeUiTest {
    val r = RevealRig(features = reveal, paneTitle = { "Order" })
    try {
      val a = Announcer()
      r.start(this)
      a.observe(panes())
      assertEquals(emptyList(), a.announced, "the list and the prepared shell: no pane")
      r.open(7, this, a)
      assertEquals(listOf("Order"), a.announced.map { it.title }, "the bind: one announcement")
      val first = a.announced.single()
      // Frames go by with the screen up: nothing again, and the same node carries it.
      r.settle(this, a, 4)
      assertEquals(1, a.announced.size)
      assertEquals(listOf(first), panes())
      // Back: the entry is parked (no route): its title is gone from the tree, and nothing is announced for that.
      r.back(this, a)
      assertEquals(emptyList(), panes(), "after back: the list and a shell, no pane")
      assertEquals(1, a.announced.size)
      // Another item, the same kind: a new visit, announced again.
      r.open(8, this, a)
      assertEquals(listOf("Order", "Order"), a.announced.map { it.title })
      // Back and forth, twice more: each visit once.
      r.back(this, a)
      r.open(9, this, a)
      r.back(this, a)
      r.open(7, this, a)
      assertEquals(4, a.announced.size, "four visits, four announcements: ${a.announced}")
      assertEquals(1, panes().size)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aKindWithNoTitleNeverHasAPane() = runComposeUiTest {
    val r = RevealRig(features = reveal)
    try {
      val a = Announcer()
      r.start(this)
      r.open(7, this, a)
      r.back(this, a)
      r.open(8, this, a)
      assertEquals(emptyList(), a.announced)
      assertTrue(panes().isEmpty())
    } finally {
      r.host.close()
    }
  }

  /** The pane's node is the SAME node for the whole visit: its id is the layout node's, so a recreated node would differ. */
  @Test
  fun theVisitsPaneIsOneNodeThroughTheVisit() = runComposeUiTest {
    val r = RevealRig(features = reveal, paneTitle = { "Order" })
    try {
      val a = Announcer()
      r.start(this)
      r.open(7, this, a)
      val ids = mutableSetOf<Int>()
      repeat(6) {
        r.sync(this)
        ids += panes().map { it.id }
      }
      assertEquals(1, ids.size, "one node: $ids")
    } finally {
      r.host.close()
    }
  }
}
