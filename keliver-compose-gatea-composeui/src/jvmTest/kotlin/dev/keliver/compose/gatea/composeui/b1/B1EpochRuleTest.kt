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
package dev.keliver.compose.gatea.composeui.b1

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * I14 on the spike's stack, with BOTH orders of the two recomposers' changes forced (two guest frame
 * clocks: the main composition's, which declares the entry's state and the answers, and the entry's
 * sub-composition's, which composes its content and ContentEpoch).
 */
@OptIn(ExperimentalTestApi::class)
class B1EpochRuleTest {
  @Test
  fun theMainPathOnOneClockRevealsInTheTapsFrameAndGoesLiveWithTheBind() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.prepare()
      assertEquals(listOf(Route.List), f.guestStack())
      val shellId = f.nav.prepared.single().id
      assertTrue(f.drawn().has("row 1"))

      f.tap("row 1")
      val reveal = f.hostFrame()
      assertEquals(shellId, reveal.id, "the shell, in the tap's frame, before the guest ran: $reveal")
      assertTrue(reveal.inert && reveal.has("Order …") && !reveal.has("row 1"), "$reveal")
      assertEquals(emptyList(), f.nav.log, "the guest has not run")

      f.guestTasks()
      assertEquals(listOf("reveal 1 $shellId"), f.nav.log, "reveal(t), then the click, in one task")
      assertTrue(f.guestStep(), "the bind's batch")
      assertTrue(f.nav.log.contains("answer 1 Bind($shellId)"), "${f.nav.log}")
      val live = f.hostFrame()
      assertEquals(shellId, live.id)
      assertFalse(live.inert, "live in the frame its state and content agree: $live")
      assertTrue(live.has("Order 1"))
      assertTrue("live 1" in f.host.counts)
      assertFalse(f.host.callbackRegistered, "the reveal's back callback is gone once live")

      f.guestSettle()
      assertEquals(1, f.nav.stack.last().visitShows, "the visit's first show, counted at revealLive")
      assertEquals(listOf(1), f.loadStarts, "the load started at the bind")
    } finally {
      f.close()
    }
  }

  @Test
  fun stateFirstTheShellStaysInertUntilTheContentsFrame() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.guest.splitClocks = true
      f.prepare()
      f.tap("row 1")
      f.guestTasks()
      // The main composition's batch: Bind(t) and (Shown, e+1); the content is still the shell's.
      assertTrue(f.guestStep(f.guest.clock))
      repeat(3) {
        val frame = f.hostFrame()
        assertTrue(frame.inert && frame.has("Order …") && !frame.has("row 1"), "the shell, not the list: $frame")
      }
      // The sub-composition's batch: the content at e+1.
      assertTrue(f.guestStep(f.guest.subClock))
      val live = f.hostFrame()
      assertTrue(!live.inert && live.has("Order 1"), "$live")
    } finally {
      f.close()
    }
  }

  @Test
  fun contentFirstTheBoundContentIsInertUntilTheStatesFrame() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.guest.splitClocks = true
      f.prepare()
      f.tap("row 1")
      f.guestTasks()
      // The sub-composition's batch first: the bound content at e+1, the state still (Prepared, e).
      assertTrue(f.guestStep(f.guest.subClock))
      val bound = f.hostFrame()
      assertTrue(bound.inert && bound.has("Order 1"), "the bound content, inert: $bound")
      assertTrue(f.guestStep(f.guest.clock))
      val live = f.hostFrame()
      assertTrue(!live.inert && live.has("Order 1"), "$live")
    } finally {
      f.close()
    }
  }

  @Test
  fun theParkCoalescedWhileATapComesTakesTheNonRevealingPathAndNeverShowsTheLastItem() = runComposeUiTest {
    // H1, scenario A: item 1 live; back; the park's (Prepared, e+2) lands before its content. The
    // entry is Pending: the list is drawn, a tap on row 3 cannot reveal, and item 1 is never drawn.
    val f = B1Fixture(this)
    try {
      f.guest.splitClocks = true
      f.prepare()
      f.tap("row 1")
      f.guestSettle()
      f.load(1, "data of one")
      assertTrue(f.hostFrame().has("data of one"))

      f.back()
      val afterBack = f.hostFrame()
      assertTrue(afterBack.has("row 1") && !afterBack.has("Order 1"), "NF1's host back: the list at once: $afterBack")
      f.guestTasks()
      assertTrue(f.guestStep(f.guest.clock), "the park's state and backHandled, without the content")
      val frames = mutableListOf(f.hostFrame())
      f.tap("row 3")
      assertTrue("revealSkipped(detail, notPrepared)" in f.host.counts, "${f.host.counts}")
      frames += f.hostFrame()
      f.guestTasks()
      f.guestStep(f.guest.clock)
      frames += f.hostFrame()
      f.guestStep(f.guest.subClock)
      frames += f.hostFrame()
      f.guestSettle()
      frames += f.hostFrame()
      for (frame in frames) assertFalse(frame.has("Order 1") || frame.has("data of one"), "item 1 drawn: $frames")
      assertTrue(frames.last().has("Order 3"), "$frames")
      assertEquals(listOf(Route.List, Route.Detail(3)), f.guestStack())
    } finally {
      f.close()
    }
  }

  @Test
  fun withoutTheComposedParkRuleACoalescedRebindShowsTheLastItemsData() = runComposeUiTest {
    // The hazard behind bindOnlyComposedParks: the park and the bind recompose as one, Detail(1)
    // straight into Detail(3), and produceState(null, id) (remembered without its key) keeps item 1's
    // data. The host's epoch rule cannot see it: the content IS at the bound epoch.
    val f = B1Fixture(this)
    try {
      f.nav.bindOnlyComposedParks = false
      f.guest.splitClocks = true
      f.prepare()
      f.tap("row 1")
      f.guestSettle()
      f.load(1, "data of one")
      f.back()
      f.guestTasks()
      f.guestStep(f.guest.clock)
      f.tap("row 3")
      f.guestSettle()
      val frame = f.hostFrame()
      assertTrue(frame.has("Order 3") && frame.has("data of one"), "item 1's data under item 3: $frame")
    } finally {
      f.close()
    }
  }

  @Test
  fun theNonRevealingPathStateBeforeContentKeepsTheListUntilTheContent() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.guest.splitClocks = true
      f.prepare()
      f.tap("plain 2")
      assertEquals(null, f.host.reveal, "an unmarked row reveals nothing")
      f.guestTasks()
      f.guestStep(f.guest.clock)
      val before = f.hostFrame()
      assertTrue(before.has("row 1") && !before.inert, "the list while the bound entry is Pending: $before")
      f.guestStep(f.guest.subClock)
      val after = f.hostFrame()
      assertTrue(after.has("Order 2") && !after.inert, "the detail in its content's frame: $after")
    } finally {
      f.close()
    }
  }
}
