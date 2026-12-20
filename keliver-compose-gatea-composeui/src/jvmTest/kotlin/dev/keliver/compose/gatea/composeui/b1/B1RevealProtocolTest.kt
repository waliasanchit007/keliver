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
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * I12 and I13 on the spike's stack (SHOW_BEFORE_COMPUTE.md, the B1 row's list): host frames on a
 * stopped clock, the guest run only when a test says (its bind batch "150 ms after the click" in the
 * timed ones). Each test names the case it is from.
 */
@OptIn(ExperimentalTestApi::class)
class B1RevealProtocolTest {
  private fun Drawn.isList() = has("row 1") && !inert && !has("Order")

  // I12.

  @Test
  fun aGuestThatNeverAnswersShowsTheIndicatorAt700AndTheListAt1000() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 1")
      // Frames are 16 ms apart: the last of these is before 700 ms, the next after it.
      val early = f.framesUntil(680)
      assertTrue(early.all { it.inert && it.has("Order …") }, "the shell, inert: $early")
      assertFalse(f.host.indicatorShown)
      f.framesUntil(710)
      assertTrue(f.host.indicatorShown, "the indicator from REVEAL_LIMIT − 300 ms")
      val shell = f.framesUntil(980)
      assertTrue(shell.all { it.inert }, "$shell")
      val atLimit = f.framesUntil(1010).last()
      assertTrue(atLimit.isList(), "the list at 1.0 s: $atLimit")
      assertTrue("revealTimeout(Revealed)" in f.host.counts, "${f.host.counts}")
      assertIs<Reveal.Cancelled>(f.host.reveal)

      // The guest catches up: it runs the click, then the cancel, and ends on [List].
      f.guestSettle()
      assertTrue(f.nav.log.any { it.startsWith("cancel 1 acked") }, "${f.nav.log}")
      assertEquals(null, f.host.reveal, "Cancelled ends at the ack")
      assertTrue(f.hostFrame().isList())
      assertEquals(listOf(Route.List), f.guestStack())
      assertEquals(emptyList(), f.loadStarts, "the item's load never started: no composition saw the bind")
    } finally {
      f.close()
    }
  }

  @Test
  fun aBindWhoseContentNeverArrivesEndsAtTheLimitInCancelled() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.guest.splitClocks = true
      f.prepare()
      f.tap("row 1")
      f.guestTasks()
      assertTrue(f.guestStep(f.guest.clock), "the bind's state; its content never comes")
      assertIs<Reveal.Binding>(f.host.reveal)
      val frames = f.framesUntil(980)
      assertTrue(frames.all { it.inert && !it.has("Order 1") }, "$frames")
      assertTrue(f.framesUntil(1010).last().isList())
      assertTrue("revealTimeout(Binding)" in f.host.counts, "${f.host.counts}")
      f.guestSettle()
      assertEquals(null, f.host.reveal)
      val after = f.hostFrame()
      assertTrue(after.isList(), "$after")
      assertEquals(listOf(Route.List), f.guestStack())
    } finally {
      f.close()
    }
  }

  @Test
  fun anAnswerInsideTheIndicatorsWindowIsHandled() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 1")
      f.framesUntil(850)
      assertTrue(f.host.indicatorShown)
      f.guestTasks()
      f.guestStep()
      val live = f.hostFrame()
      assertTrue(!live.inert && live.has("Order 1"), "$live")
      assertTrue("live 1" in f.host.counts && f.host.counts.none { it.startsWith("revealTimeout") }, "${f.host.counts}")
      assertFalse(f.host.indicatorShown)
    } finally {
      f.close()
    }
  }

  @Test
  fun stoppedAt200AndStarted10sLaterTheRevealResumes() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 1")
      f.framesUntil(200)
      f.host.started = false
      mainClock.advanceTimeBy(10_000)
      f.host.resolve()
      f.host.started = true
      val back = f.hostFrame()
      assertTrue(back.inert && back.has("Order …"), "the reveal where the user left it: $back")
      f.guestTasks()
      f.guestStep()
      assertTrue(f.hostFrame().has("Order 1"))
      assertTrue(f.host.counts.none { it.startsWith("revealTimeout") }, "${f.host.counts}")
    } finally {
      f.close()
    }
  }

  @Test
  fun aGuestStalled2sWithBackAt20And300() = runComposeUiTest {
    // Round 4, N3: at 1.0 s after the cancel the callback goes, the held back reaches the activity
    // (the guest last reported its back disabled), and no frame from the first back on shows the detail.
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 1")
      f.framesUntil(20)
      f.back()
      assertIs<Reveal.Cancelled>(f.host.reveal)
      val frames = f.framesUntil(300).toMutableList()
      f.back()
      assertTrue((f.host.reveal as Reveal.Cancelled).heldBack)
      assertEquals(0, f.dispatcher.activityBacks)
      frames += f.framesUntil(1030)
      assertTrue("cancelTimeout" in f.host.counts, "${f.host.counts}")
      assertFalse(f.host.callbackRegistered)
      assertEquals(1, f.dispatcher.activityBacks, "the held back, re-dispatched as a back on the list")
      frames += f.framesUntil(2000)
      f.guestSettle()
      frames += f.hostFrame()
      frames += f.hostFrame()
      assertTrue(frames.all { it.isList() }, "$frames")
      assertEquals(null, f.host.reveal, "the ack came")
      assertEquals(listOf(Route.List), f.guestStack())
      assertEquals(0, f.bridge.guestBacks)
    } finally {
      f.close()
    }
  }

  @Test
  fun aGuestThatNeverAcksKeepsTheListAndLaterBacksReachIt() = runComposeUiTest {
    // I12: the cancel never acked. After CANCEL_LIMIT back is the guest's again, what t pushed is
    // never drawn (10 s), and a later navigation the guest declares is not drawn either (L2).
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 1")
      f.framesUntil(20)
      f.guest.inboxPaused = true
      f.back()
      f.guest.dropInbox()
      f.guestSettle()
      assertEquals(listOf(Route.List, Route.Detail(1)), f.guestStack(), "the guest ran the click; the cancel was lost")
      val frames = f.framesUntil(1030).toMutableList()
      assertTrue("cancelTimeout" in f.host.counts)
      repeat(10) {
        mainClock.advanceTimeBy(1_000)
        frames += f.hostFrame()
      }
      assertTrue(frames.all { it.isList() }, "$frames")
      f.back()
      f.guestSettle()
      assertEquals(1, f.bridge.guestBacks, "a later back reaches the guest's callback")
      assertEquals(listOf(Route.List), f.guestStack())
      f.guest.guestTask { f.nav.navigate(Route.Detail(2)) }
      f.guestSettle()
      val later = f.hostFrame()
      assertTrue(later.isList(), "a later navigation is not drawn while Cancelled stays: $later")
    } finally {
      f.close()
    }
  }

  // I13.

  @Test
  fun aClickThatDoesNotNavigateDeclinesWithTheListInTheDeclinesFrame() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row noop")
      assertTrue(f.hostFrame().inert)
      f.guestTasks()
      f.guestStep()
      assertTrue("revealDeclined(noNavigation)" in f.host.counts, "${f.host.counts}")
      assertEquals(null, f.host.reveal)
      assertTrue(f.drawn().isList(), "the list in the decline's frame")
      assertFalse(f.host.callbackRegistered)
    } finally {
      f.close()
    }
  }

  @Test
  fun aClickThatOpensALoginShowsItInTheFrameAfterTheDeclineWithNoListBetween() {
    for (rebindable in listOf(false, true)) {
      runComposeUiTest {
        val f = B1Fixture(this, loginRebindable = rebindable)
        try {
          f.guest.splitClocks = true
          f.prepare()
          f.tap("row login")
          val frames = mutableListOf(f.hostFrame())
          f.guestTasks()
          f.guestStep(f.guest.clock)
          frames += f.hostFrame()
          f.guestStep(f.guest.subClock)
          frames += f.hostFrame()
          assertTrue("revealDeclined(otherKind)" in f.host.counts, "${f.host.counts}")
          assertTrue(frames.first().inert, "$frames")
          assertTrue(frames.none { it.isList() }, "no list frame between the shell and the login: $frames")
          assertTrue(frames.last().has("Login screen") && !frames.last().inert, "rebindable=$rebindable: $frames")
        } finally {
          f.close()
        }
      }
    }
  }

  @Test
  fun otherKindThenBackBeforeTheLoginIsEffective() {
    // M1 and round 5's M2: the cancel pops the login too; a rebindable login is parked, the ack
    // lists it with its e_ack, and Cancelled holds until its parked state and content are applied.
    for (rebindable in listOf(false, true)) {
      runComposeUiTest {
        val f = B1Fixture(this, loginRebindable = rebindable)
        try {
          f.prepare()
          f.tap("row login")
          val frames = mutableListOf(f.hostFrame())
          f.back()
          frames += f.hostFrame()
          f.guestSettle()
          frames += f.hostFrame()
          if (rebindable) {
            val login = f.nav.prepared.single { it.kind === LoginKind }
            assertTrue(f.nav.log.any { it.startsWith("cancel 1 acked") && "${login.id}=2" in it }, "${f.nav.log}")
            assertIs<Reveal.Cancelled>(f.host.reveal, "held until the parked login is applied")
            f.completeSlices()
            f.guestSettle()
            frames += f.hostFrame()
          }
          assertEquals(null, f.host.reveal, "rebindable=$rebindable")
          assertTrue(frames.drop(1).all { it.isList() }, "rebindable=$rebindable: $frames")
          assertTrue(frames.none { it.has("Login") })
          assertEquals(listOf(Route.List), f.guestStack())
          assertEquals(0, f.dispatcher.activityBacks)
          assertEquals(0, f.bridge.guestBacks)
        } finally {
          f.close()
        }
      }
    }
  }

  @Test
  fun backAt0And20And80And200Ms() {
    for (at in listOf(0L, 20L, 80L, 200L)) {
      runComposeUiTest {
        val f = B1Fixture(this)
        try {
          f.prepare()
          f.tap("row 1")
          val before = f.framesUntil(minOf(at, 150)).toMutableList()
          if (at > 150) {
            f.guestSettle()
            before += f.framesUntil(at)
            assertTrue(before.last().has("Order 1") && !before.last().inert, "live at 150 ms: ${before.last()}")
          }
          f.back()
          val after = mutableListOf(f.drawn())
          after += f.framesUntil(150)
          f.guestSettle()
          after += f.framesUntil(400)
          assertTrue(after.all { it.isList() }, "back at $at ms: $after")
          assertEquals(listOf(Route.List), f.guestStack(), "back at $at ms")
          assertEquals(0, f.dispatcher.activityBacks, "back at $at ms")
          assertEquals(null, f.host.reveal)
        } finally {
          f.close()
        }
      }
    }
  }

  @Test
  fun theAckFirstWithTheParkedContentABatchLater() = runComposeUiTest {
    // Round 3 (N2): the ack and the park's (Prepared, e+2) come in the main composition's batch, the
    // parked content in the sub-composition's, later. Cancelled holds until the entry reaches e_ack.
    val f = B1Fixture(this)
    try {
      f.guest.splitClocks = true
      f.prepare()
      f.tap("row 1")
      f.framesUntil(20)
      f.back()
      f.guestTasks()
      assertTrue(f.guestStep(f.guest.clock), "the ack's batch")
      val acked = f.nav.log.single { it.startsWith("cancel 1 acked") }
      assertIs<Reveal.Cancelled>(f.host.reveal, "$acked: the parked content has not arrived")
      val frames = mutableListOf(f.hostFrame(), f.hostFrame())
      assertTrue(f.guestStep(f.guest.subClock), "the parked content's batch")
      assertEquals(null, f.host.reveal)
      frames += f.hostFrame()
      assertTrue(frames.all { it.isList() }, "$frames")
      assertEquals(listOf(Route.List), f.guestStack())
    } finally {
      f.close()
    }
  }

  @Test
  fun twoBacksWithin100MsWithTheGuestBusy() = runComposeUiTest {
    // H2: the second press is held, never reaches the guest while Cancelled, and is re-dispatched
    // after the ack as a back on the list (the list has nothing to pop: the activity's); a third is dropped.
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 1")
      f.framesUntil(20)
      f.back()
      f.framesUntil(80)
      f.back()
      f.back()
      assertTrue("back dropped while cancelled" in f.host.counts)
      f.framesUntil(150)
      assertEquals(0, f.bridge.guestBacks)
      f.guestSettle()
      assertEquals(null, f.host.reveal)
      assertEquals(1, f.dispatcher.activityBacks, "the held back, after the ack")
      assertEquals(0, f.bridge.guestBacks, "never the guest's while it still held the detail")
      assertEquals(listOf(Route.List), f.guestStack())
    } finally {
      f.close()
    }
  }

  @Test
  fun backThenARetapWithin50MsTakesTheNonRevealingPath() {
    // Round 4, N2: item 2 shows in the frame its content is applied, until then the list; item 1 is
    // never drawn; CANCEL_LIMIT is not reached. Item 2's click in the ack's batch, then in the batch after.
    for (clickInAcksBatch in listOf(true, false)) {
      runComposeUiTest {
        val f = B1Fixture(this)
        try {
          f.prepare()
          f.tap("row 1")
          val start = f.tapAt
          f.framesUntil(10)
          f.back()
          f.framesUntil(40)
          if (!clickInAcksBatch) f.guest.inboxPaused = true
          f.tap("row 2")
          f.tapAt = start
          assertTrue("revealSkipped(detail, outstanding)" in f.host.counts, "${f.host.counts}")
          val frames = f.framesUntil(150).toMutableList()
          f.guestSettle()
          frames += f.hostFrame()
          if (!clickInAcksBatch) {
            assertEquals(null, f.host.reveal, "the ack's batch ended Cancelled")
            assertTrue(frames.last().isList())
            f.guest.releaseInbox()
            f.guestSettle()
            frames += f.hostFrame()
          }
          assertTrue(frames.none { it.has("Order 1") }, "$frames")
          assertTrue(frames.dropLast(1).all { it.isList() }, "$frames")
          assertTrue(frames.last().has("Order 2") && !frames.last().inert, "${frames.last()}")
          assertTrue("cancelTimeout" !in f.host.counts)
          assertEquals(listOf(Route.List, Route.Detail(2)), f.guestStack())
          if (!clickInAcksBatch) assertEquals(f.nav.stack.last().id, frames.last().id, "the parked entry bound in place")
        } finally {
          f.close()
        }
      }
    }
  }

  @Test
  fun aTwoFingerTapRevealsOnce() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.prepare()
      val one = onNodeWithText("row 1").fetchSemanticsNode().boundsInRoot.center
      val two = onNodeWithText("row 2").fetchSemanticsNode().boundsInRoot.center
      onRoot().performTouchInput {
        down(0, one)
        down(1, two)
        up(0)
        up(1)
      }
      // The second finger's click is dropped by the host (or consumed, if a frame came between).
      println("B1 two-finger tap: ${f.host.counts}")
      f.guestSettle()
      f.hostFrame()
      assertEquals(listOf(Route.List, Route.Detail(1)), f.guestStack(), "one reveal, one click")
      assertTrue(f.hostFrame().has("Order 1"))
    } finally {
      f.close()
    }
  }

  @Test
  fun nonClicksDoNotReveal() = runComposeUiTest {
    // M3: a disabled row, a trailing button's click, a press that moves off the row.
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row disabled")
      assertEquals(null, f.host.reveal)
      f.tap("trailing")
      assertEquals(null, f.host.reveal, "a child's click is not the row's")
      onNodeWithText("row 3").performTouchInput {
        down(center)
        moveBy(androidx.compose.ui.geometry.Offset(0f, 400f))
        up()
      }
      assertEquals(null, f.host.reveal)
      f.guestSettle()
      assertEquals(1, f.trailing)
      assertEquals(listOf(Route.List), f.guestStack())
      // The row itself does reveal (its own click, on its label rather than the trailing button).
      onNodeWithText("row 4").performTouchInput {
        down(centerLeft + androidx.compose.ui.geometry.Offset(2f, 0f))
        up()
      }
      assertIs<Reveal.Revealed>(f.host.reveal)
    } finally {
      f.close()
    }
  }

  @Test
  fun tapsOnTheShellReachNothingAndShowTheIndicator() = runComposeUiTest {
    // H4: the shell's button at 50 ms reaches no handler; after the bind the same tap reaches it
    // with the bound id. ("Buy": its handler reads the id through a State; see the next test.)
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 1")
      f.guestSettle()
      f.hostFrame()
      val buy = onNodeWithText("Buy").fetchSemanticsNode().boundsInRoot.center
      f.back()
      f.guestSettle()
      f.hostFrame()
      f.tap("row 2")
      f.framesUntil(50)
      assertTrue(f.drawn().inert)
      onRoot().performTouchInput {
        down(buy)
        up()
      }
      f.hostFrame()
      assertTrue(f.host.indicatorShown, "a press on the shell shows the indicator at once")
      f.guestSettle()
      assertEquals(emptyList(), f.buys, "the shell's button reached nothing")
      assertTrue(f.hostFrame().has("Order 2"))
      onRoot().performTouchInput {
        down(buy)
        up()
      }
      f.guestSettle()
      assertEquals(listOf<Int?>(2), f.buys)
    } finally {
      f.close()
    }
  }

  @Test
  fun aBindRefreshesAClickLambdaWhoseOnlyChangeIsWhatItCaptured() = runComposeUiTest {
    // B1's finding (docs/nf5-b1/README.md, "Stale click lambdas"): ModifierEventElement used to equal
    // every other event element, so `Text("Pay", Modifier.clickable { pays += id })` was SKIPPED when
    // the bind changed only `id`, and the shell's lambda (id null) stayed the handler. Main's fix
    // (the element compares its lambda) is merged, so this now records the FIXED behaviour: the
    // bound id reaches the handler.
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 2")
      f.guestSettle()
      assertTrue(f.hostFrame().has("Order 2"))
      f.tap("Pay")
      f.tap("Buy")
      f.guestSettle()
      assertEquals(listOf<Int?>(2), f.pays, "the bound lambda: the id the bind brought")
      assertEquals(listOf<Int?>(2), f.buys, "read through a State: the bound id")
    } finally {
      f.close()
    }
  }

  @Test
  fun anUnrelatedBatchBetweenTheClickAndTheAnswerChangesNothing() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.guest.inboxPaused = true
      f.tap("row 1")
      f.hostFrame()
      f.guest.guestTask { f.ticker++ }
      assertTrue(f.guestStep(), "the ticker's batch")
      val frame = f.hostFrame()
      assertTrue(frame.inert && frame.has("Order …"), "$frame")
      assertIs<Reveal.Revealed>(f.host.reveal)
      f.guest.releaseInbox()
      f.guestSettle()
      assertTrue(f.hostFrame().has("Order 1"))
      assertTrue("live 1" in f.host.counts)
    } finally {
      f.close()
    }
  }

  @Test
  fun theRevealedEntryRemovedThenABindOfAnotherEntryOfTheKind() = runComposeUiTest {
    // M2: the list while the revealed entry is gone, the back callback kept until the answer; the
    // bind of another entry is treated as otherKind: it shows in the frame it is effective.
    val f = B1Fixture(this)
    try {
      f.prepare()
      val revealed = f.nav.prepared.single().id
      f.guest.inboxPaused = true
      f.tap("row 1")
      f.guest.guestTask {
        f.nav.discard(DetailKind)
        f.nav.prepare(DetailKind)
      }
      f.guestSettle()
      val gone = f.hostFrame()
      assertTrue(gone.isList(), "$gone")
      assertTrue(f.host.callbackRegistered)
      f.completeSlices()
      f.guestSettle()
      val other = f.nav.prepared.single().id
      f.guest.releaseInbox()
      f.guestSettle()
      assertTrue("answer 1 Bind($other)" in f.nav.log, "${f.nav.log}")
      assertTrue("revealDeclined(otherKind)" in f.host.counts, "${f.host.counts}")
      val shown = f.hostFrame()
      assertTrue(shown.id == other && shown.has("Order 1") && !shown.inert, "$shown, revealed $revealed")
      assertFalse(f.host.callbackRegistered)
    } finally {
      f.close()
    }
  }

  @Test
  fun aTapDuringASliceComposesFresh() = runComposeUiTest {
    // B-3: the shell is still being sliced (nothing of it applied), so the tap cannot reveal; the
    // click drops the half-composed entry and composes the detail fresh.
    val f = B1Fixture(this)
    try {
      f.guest.guestTask { f.nav.prepare(DetailKind) }
      f.guestSettle()
      f.nav.slice { true }
      assertTrue(f.nav.slicing() != null)
      f.hostFrame()
      f.tap("row 1")
      assertTrue("revealSkipped(detail, notPrepared)" in f.host.counts, "${f.host.counts}")
      f.guestSettle()
      assertTrue(f.nav.log.any { it.startsWith("tap during a slice") }, "${f.nav.log}")
      assertTrue(f.hostFrame().has("Order 1"))
    } finally {
      f.close()
    }
  }

  @Test
  fun theGuestKilledAt50Ms() = runComposeUiTest {
    val f = B1Fixture(this)
    try {
      f.prepare()
      f.tap("row 1")
      f.framesUntil(50)
      f.killGuest()
      f.hostFrame()
      assertFalse(f.host.callbackRegistered)
      assertTrue(onAllNodesWithContentDescription("Loading").fetchSemanticsNodes().isEmpty())
      f.back()
      assertEquals(1, f.dispatcher.activityBacks, "the next back reaches the activity")
    } finally {
      f.close()
    }
  }

  @Test
  fun theCodeSwappedAt50MsAndBetweenTheClickAndTheNextComposition() {
    for (at in listOf(50L, 0L)) {
      runComposeUiTest {
        val f = B1Fixture(this)
        try {
          f.prepare()
          f.tap("row 1")
          assertTrue(f.host.callbackRegistered)
          f.framesUntil(at)
          f.swapCode()
          assertFalse(f.host.callbackRegistered, "swap at $at ms")
          assertTrue(f.dispatcher.callbacks.none { it.javaClass.name.startsWith(B1Host::class.java.name) }, "N4")
          f.settle()
          assertTrue(f.drawn().isList(), "${f.drawn()}")
          f.back()
          f.guestSettle()
          assertEquals(1, f.dispatcher.activityBacks, "the new code's list has nothing to pop")
          assertEquals(listOf(Route.List), f.guestStack())
        } finally {
          f.close()
        }
      }
    }
  }

  @Test
  fun activityRecreationInEachStateKeepsBackTheHosts() {
    for (state in listOf("Revealed", "Binding", "Cancelled")) {
      runComposeUiTest {
        val f = B1Fixture(this)
        try {
          f.guest.splitClocks = state == "Binding"
          f.prepare()
          f.tap("row 1")
          f.hostFrame()
          if (state == "Binding") {
            f.guestTasks()
            f.guestStep(f.guest.clock)
          }
          if (state == "Cancelled") f.back()
          assertEquals(state, f.host.reveal!!::class.simpleName)
          val before = f.hostFrame()
          val newDispatcher = FakeBackDispatcher()
          f.viewDispatcher = newDispatcher
          f.view++
          val after = f.hostFrame()
          assertEquals(before, after, "the new view draws what the old one did ($state)")
          assertTrue(f.host.callbackRegistered)
          assertTrue(f.dispatcher.callbacks.none { it.javaClass.name.startsWith(B1Host::class.java.name) }, "$state")
          newDispatcher.onBackPressed()
          val r = f.host.reveal
          assertIs<Reveal.Cancelled>(r, state)
          if (state == "Cancelled") assertTrue(r.heldBack, "held")
          assertEquals(0, newDispatcher.activityBacks, state)
          assertEquals(0, f.bridge.guestBacks, state)
          f.guestSettle()
          assertTrue(f.hostFrame().isList())
          assertEquals(listOf(Route.List), f.guestStack())
        } finally {
          f.close()
        }
      }
    }
  }
}
