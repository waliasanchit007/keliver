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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * NF5 B4a: the host's half of the reveal protocol (docs/SHOW_BEFORE_COMPUTE.md 3.2, I12, I13, I14) as a plain class with
 * an injected clock, ported from the host's half of the prototype's `B1RevealProtocolTest` (removed, MS4-40). Each test is named after
 * the rule it holds. Nothing here draws: the machine's states and effects are the whole of it, which is why the tests can
 * say, for each rule, exactly what the host would do. Time is `now`, set by the test; no test reads a real clock.
 */
class RevealStateMachineTest {
  private val list = "1"
  private val detail = "2"
  private var now = 0L

  /** Tokens count process-wide, so a test counts from the last one handed out before it. */
  private val base = lastRevealToken
  private val machine = RevealStateMachine { now }

  /** What the container and the guest say, scripted. */
  private class View : RevealView {
    var answersList = mutableListOf<RevealAnswer>()
    override val answers: List<RevealAnswer> get() = answersList
    override var ack: RevealAck? = null
    override var declaredShown: String? = null
    val shown = mutableSetOf<String>()
    val epochs = mutableMapOf<String, Int>()

    override fun inContainer(key: String) = key in epochs

    override fun isShown(key: String) = key in shown

    override fun effectiveEpoch(key: String) = epochs[key]

    fun bind(token: Int, key: String = "2") {
      answersList += RevealAnswer(token, RevealOutcome.Bind(key))
    }

    fun decline(token: Int, reason: RevealDecline) {
      answersList += RevealAnswer(token, RevealOutcome.Decline(reason))
    }
  }

  private val view = View().also {
    it.epochs[list] = 1
    it.epochs[detail] = 1
    it.shown += list
    it.declaredShown = list
  }

  private fun tap(entry: String? = detail): RevealTap = machine.tap("detail", entry, list)

  private fun revealed(): Int {
    val t = tap()
    assertIs<RevealTap.Reveal>(t)
    return t.token
  }

  private inline fun <reified S : RevealState> assertState(): S {
    val s = machine.state
    assertIs<S>(s, "state was $s")
    return s
  }

  private fun at(ms: Long) {
    now = ms
  }

  private fun resolve(): List<RevealEffect> = machine.resolve(view)

  // ---- the tap --------------------------------------------------------------------------------------------------------

  @Test
  fun aTapOnAPreparedEntryRevealsItRegistersTheBackCallbackAndSendsRevealWithTheToken() {
    val tap = tap()
    assertIs<RevealTap.Reveal>(tap)
    assertEquals(base + 1, tap.token)
    assertEquals(listOf(RevealEffect.AddBackCallback, RevealEffect.SendReveal(base + 1, detail)), tap.effects)
    assertEquals(RevealState.Revealed(base + 1, "detail", detail, list, 0), machine.state)
    assertTrue(machine.inert, "the shell is inert from the click on (H4)")
    assertTrue(machine.backCallbackRegistered)
  }

  @Test
  fun aTapOnAnEntryThatIsNotPreparedIsSkippedAndCounted() {
    val tap = tap(entry = null)
    assertIs<RevealTap.Skipped>(tap)
    assertEquals(listOf(RevealEffect.Telemetry("nav.revealSkipped", "detail", "notPrepared")), tap.effects)
    assertNull(machine.state)
    assertFalse(machine.backCallbackRegistered)
  }

  @Test
  fun aSecondTapWhileATokenIsOutstandingIsSkippedNotRevealed() {
    // One outstanding token at a time (H4): the second finger's row never reaches the guest as a reveal.
    revealed()
    val second = machine.tap("detail", "3", list)
    assertIs<RevealTap.Skipped>(second)
    assertEquals("outstanding", second.reason)
    assertEquals(detail, machine.state?.entryKey, "the first token's entry is still the revealed one")
    assertEquals(base + 1, machine.state?.token)
  }

  @Test
  fun everyStateKeepsTheOneOutstandingTokenSoATapIsSkippedInEachOfThem() {
    val token = revealed()
    // Revealed
    assertIs<RevealTap.Skipped>(tap())
    // Binding
    view.bind(token)
    resolve()
    assertState<RevealState.Binding>()
    assertIs<RevealTap.Skipped>(tap())
    // Cancelled
    machine.back()
    assertState<RevealState.Cancelled>()
    assertIs<RevealTap.Skipped>(tap())
  }

  @Test
  fun backThenARetapIsSkippedAsOutstandingUntilCancelledHasEnded() {
    val token = revealed()
    at(20)
    machine.back()
    at(50)
    assertIs<RevealTap.Skipped>(tap(), "the re-tap takes the non-revealing path while Cancelled")
    view.ack = RevealAck(token, mapOf(detail to 2))
    view.epochs[detail] = 2
    resolve()
    assertNull(machine.state)
    // After the end the next tap reveals again, with the next token.
    val next = tap()
    assertIs<RevealTap.Reveal>(next)
    assertEquals(base + 2, next.token)
  }

  // ---- the answers ----------------------------------------------------------------------------------------------------

  @Test
  fun aBindForTheRevealedEntryGoesToBindingAndTheEntryIsLiveWhenItsStateAndContentAgree() {
    val token = revealed()
    assertEquals(emptyList(), resolve(), "no answer yet: nothing changes")
    view.bind(token)
    assertEquals(emptyList(), resolve())
    assertState<RevealState.Binding>()
    assertTrue(machine.inert, "Binding is still the inert shell, whatever Pending says (N1)")
    at(150)
    view.shown += detail
    assertEquals(listOf(RevealEffect.RemoveBackCallback, RevealEffect.SendLive(token)), resolve())
    assertNull(machine.state)
    assertFalse(machine.backCallbackRegistered)
  }

  @Test
  fun liveIsSentOnceNotOnEveryResolve() {
    val token = revealed()
    view.bind(token)
    view.shown += detail
    assertEquals(listOf(RevealEffect.RemoveBackCallback, RevealEffect.SendLive(token)), resolve())
    assertEquals(emptyList(), resolve())
    assertEquals(emptyList(), resolve())
  }

  @Test
  fun anAnswerForAnOldTokenIsNeverThisTokensAnswer() {
    // H4: answers are kept per token. Token 1 ended; token 2 is outstanding while the guest still lists token 1's Bind.
    val first = revealed()
    view.bind(first)
    view.shown += detail
    resolve()
    assertNull(machine.state)
    view.shown -= detail
    val second = revealed()
    assertEquals(base + 2, second)
    assertEquals(emptyList(), resolve(), "token 1's Bind is not token 2's answer")
    assertState<RevealState.Revealed>()
    view.decline(second, RevealDecline.NoNavigation)
    assertEquals(listOf(RevealEffect.Telemetry("nav.revealDeclined", "detail", "noNavigation"), RevealEffect.RemoveBackCallback), resolve())
  }

  @Test
  fun aDeclineOfNoNavigationEndsTheRevealInTheFrameTheDeclineIsApplied() {
    val token = revealed()
    view.decline(token, RevealDecline.NoNavigation)
    assertEquals(listOf(RevealEffect.Telemetry("nav.revealDeclined", "detail", "noNavigation"), RevealEffect.RemoveBackCallback), resolve())
    assertNull(machine.state)
  }

  @Test
  fun aDeclineAfterACancelledAnswerEndsTheRevealToo() {
    val token = revealed()
    view.decline(token, RevealDecline.Cancelled)
    assertEquals(listOf(RevealEffect.Telemetry("nav.revealDeclined", "detail", "cancelled"), RevealEffect.RemoveBackCallback), resolve())
    assertNull(machine.state)
  }

  @Test
  fun anOtherKindDeclineKeepsTheShellUntilWhatReplacesItIsEffective() {
    // Decision 15: no list frame between the shell and the other destination.
    val token = revealed()
    view.declaredShown = "9"
    view.epochs["9"] = 1
    view.decline(token, RevealDecline.OtherKind)
    assertEquals(listOf(RevealEffect.Telemetry("nav.revealDeclined", "detail", "otherKind")), resolve())
    val declining = assertState<RevealState.Declining>()
    assertEquals("9", declining.replacement)
    assertTrue(machine.inert, "the shell stays, inert, meanwhile")
    view.shown += "9"
    assertEquals(listOf(RevealEffect.RemoveBackCallback), resolve())
    assertNull(machine.state)
  }

  @Test
  fun aBindOfAnotherEntryOfTheKindIsTreatedExactlyAsOtherKind() {
    // M2: the click bound a fresh entry, or a parked one other than the revealed one.
    val token = revealed()
    view.declaredShown = "5"
    view.epochs["5"] = 1
    view.bind(token, key = "5")
    assertEquals(listOf(RevealEffect.Telemetry("nav.revealDeclined", "detail", "otherKind")), resolve())
    assertEquals("5", assertState<RevealState.Declining>().replacement)
  }

  @Test
  fun aDeclineWhoseReplacementLeftTheContainerEndsAtOnce() {
    val token = revealed()
    view.declaredShown = null
    view.decline(token, RevealDecline.OtherKind)
    resolve()
    assertNull(machine.state)
  }

  @Test
  fun theRevealedEntryRemovedKeepsTheTokenOutstandingUntilAnAnswerOrBack() {
    // M2: "the token stays outstanding, with its back callback and REVEAL_LIMIT, until it is answered".
    val token = revealed()
    view.epochs.remove(detail)
    assertEquals(emptyList(), resolve())
    assertState<RevealState.Revealed>()
    assertTrue(machine.backCallbackRegistered)
    // The answer then resolves it as the table says (a Bind of the missing entry cannot arrive; a decline can).
    view.decline(token, RevealDecline.NoNavigation)
    resolve()
    assertNull(machine.state)
  }

  @Test
  fun anUnrelatedBatchBetweenTheClickAndTheAnswerChangesNothing() {
    revealed()
    view.epochs[list] = 2
    view.epochs["9"] = 1
    repeat(3) { assertEquals(emptyList(), resolve()) }
    assertState<RevealState.Revealed>()
  }

  // ---- the limits (I12) -----------------------------------------------------------------------------------------------

  @Test
  fun aGuestThatNeverAnswersShowsTheIndicatorAt700TheListAt1000AndCancelsAtOnce() {
    val token = revealed()
    at(699)
    assertFalse(machine.indicatorVisible(shellPressed = false))
    assertEquals(emptyList(), resolve())
    at(700)
    assertTrue(machine.indicatorVisible(shellPressed = false), "REVEAL_LIMIT less 300 ms")
    assertEquals(emptyList(), resolve())
    at(999)
    assertEquals(emptyList(), resolve())
    assertTrue(machine.inert)
    at(1000)
    assertEquals(
      listOf(RevealEffect.Telemetry("nav.revealTimeout", "detail", "Revealed"), RevealEffect.SendCancel(token)),
      resolve(),
    )
    assertState<RevealState.Cancelled>()
    assertFalse(machine.inert, "the list is drawn: a shell is never on screen longer than REVEAL_LIMIT")
    assertFalse(machine.indicatorVisible(shellPressed = false))
  }

  @Test
  fun aPressOnTheShellShowsTheIndicatorAtOnce() {
    revealed()
    at(50)
    assertFalse(machine.indicatorVisible(shellPressed = false))
    assertTrue(machine.indicatorVisible(shellPressed = true))
  }

  @Test
  fun aBindWhoseContentNeverArrivesEndsAtTheLimitInCancelled() {
    val token = revealed()
    at(100)
    view.bind(token)
    resolve()
    assertState<RevealState.Binding>()
    at(999)
    assertEquals(emptyList(), resolve())
    at(1000)
    assertEquals(
      listOf(RevealEffect.Telemetry("nav.revealTimeout", "detail", "Binding"), RevealEffect.SendCancel(token)),
      resolve(),
    )
    assertState<RevealState.Cancelled>()
  }

  @Test
  fun anAnswerInsideTheIndicatorsWindowIsHandled() {
    val token = revealed()
    at(850)
    assertTrue(machine.indicatorVisible(shellPressed = false))
    view.bind(token)
    view.shown += detail
    assertEquals(listOf(RevealEffect.RemoveBackCallback, RevealEffect.SendLive(token)), resolve())
    assertNull(machine.state)
  }

  @Test
  fun anAnswerAfterTheLimitIsIgnored() {
    val token = revealed()
    at(1200)
    view.bind(token)
    view.shown += detail
    val effects = resolve()
    assertEquals(listOf(RevealEffect.Telemetry("nav.revealTimeout", "detail", "Revealed"), RevealEffect.SendCancel(token)), effects)
    assertState<RevealState.Cancelled>()
    assertFalse(RevealEffect.SendLive(token) in effects, "the late bind is never live")
  }

  @Test
  fun theLimitsCountOnlyWhileTheHostIsStarted() {
    val token = revealed()
    at(200)
    machine.setStarted(false)
    at(10_200)
    assertEquals(emptyList(), resolve(), "stopped: nothing times out")
    machine.setStarted(true)
    assertEquals(200, machine.elapsed(), "the 10 s away do not count")
    view.bind(token)
    view.shown += detail
    assertEquals(listOf(RevealEffect.RemoveBackCallback, RevealEffect.SendLive(token)), resolve())
    assertNull(machine.state)
  }

  // ---- back and cancel (I13) ------------------------------------------------------------------------------------------

  @Test
  fun backWhileRevealedIsTheRevealsAndSendsCancelRevealAtOnce() {
    for (ms in listOf(0L, 20L, 80L, 200L)) {
      now = 0
      val m = RevealStateMachine { now }
      val t = m.tap("detail", detail, list) as RevealTap.Reveal
      now = ms
      val (consumed, effects) = m.back()
      assertTrue(consumed, "back at $ms ms is the host's, never the activity's")
      assertEquals(listOf(RevealEffect.SendCancel(t.token)), effects)
      assertEquals(RevealState.Cancelled(t.token, "detail", detail, list, ms), m.state)
    }
  }

  @Test
  fun backWhileBindingCancelsTooAndWhileDecliningToo() {
    val token = revealed()
    view.bind(token)
    resolve()
    assertState<RevealState.Binding>()
    assertEquals(listOf(RevealEffect.SendCancel(token)), machine.back().second)
    assertState<RevealState.Cancelled>()
    // Declining
    val other = RevealStateMachine { now }
    val t2 = other.tap("detail", detail, list) as RevealTap.Reveal
    val v2 = View().also {
      it.epochs[detail] = 1
      it.declaredShown = "9"
      it.epochs["9"] = 1
    }
    v2.decline(t2.token, RevealDecline.OtherKind)
    other.resolve(v2)
    assertIs<RevealState.Declining>(other.state)
    assertEquals(listOf(RevealEffect.SendCancel(t2.token)), other.back().second)
    assertIs<RevealState.Cancelled>(other.state)
  }

  @Test
  fun aBackAfterTheEntryWentLiveIsNotTheReveals() {
    val token = revealed()
    view.bind(token)
    view.shown += detail
    resolve()
    val (consumed, effects) = machine.back()
    assertFalse(consumed, "the retained back takes over (NF1)")
    assertEquals(emptyList(), effects)
  }

  @Test
  fun twoBacksWithin100MsHoldOneAndRedispatchItAfterTheAckAsABackOnTheList() {
    val token = revealed()
    at(10)
    assertEquals(listOf(RevealEffect.SendCancel(token)), machine.back().second)
    at(60)
    assertTrue(machine.back().first, "the second press is held, never sent to the guest")
    at(90)
    val third = machine.back()
    assertTrue(third.first)
    assertEquals(emptyList(), third.second, "at most one is held; further presses are dropped")
    assertTrue((machine.state as RevealState.Cancelled).heldBack)
    view.ack = RevealAck(token, mapOf(detail to 2))
    view.epochs[detail] = 2
    assertEquals(listOf(RevealEffect.RemoveBackCallback, RevealEffect.RedispatchBack), resolve())
    assertNull(machine.state)
  }

  @Test
  fun aStalledGuestWithBackAt20And300HoldsOneBackAndReleasesItAtCancelLimit() {
    val token = revealed()
    at(20)
    assertEquals(listOf(RevealEffect.SendCancel(token)), machine.back().second)
    at(300)
    machine.back()
    at(1019)
    assertEquals(emptyList(), resolve())
    at(1020)
    assertEquals(
      listOf(RevealEffect.Telemetry("nav.cancelTimeout", "detail"), RevealEffect.RemoveBackCallback, RevealEffect.RedispatchBack),
      resolve(),
      "at CANCEL_LIMIT the callback is removed, the held back re-dispatched, and nav.cancelTimeout counted",
    )
    val cancelled = assertState<RevealState.Cancelled>()
    assertTrue(cancelled.released, "what t pushed stays hidden until the ack (N3): Cancelled itself stays")
    assertFalse(cancelled.heldBack)
    // A later back is not held: it reaches the guest's own callback.
    assertFalse(machine.back().second.isNotEmpty())
    assertEquals(emptyList(), resolve())
  }

  @Test
  fun aGuestThatNeverAcksLeavesCancelledForever() {
    val token = revealed()
    machine.back()
    at(1000)
    resolve()
    at(10_000)
    repeat(3) { assertEquals(emptyList(), resolve()) }
    assertTrue((machine.state as RevealState.Cancelled).released, "bounded only by a crash or a code swap (L2)")
    assertEquals(token, machine.state?.token)
    // A later navigation the guest declares is not the machine's business: nothing leaves Cancelled but the ack.
    view.shown += detail
    assertEquals(emptyList(), resolve())
    assertState<RevealState.Cancelled>()
  }

  // ---- the ack's end condition (round 4, N2; round 5, M2; round 6, L-c) ------------------------------------------------

  @Test
  fun cancelledEndsOnlyWhenTheAckAndEveryListedEntryHasReachedItsEAck() {
    val token = revealed()
    machine.back()
    view.epochs[detail] = 1
    view.epochs["9"] = 1
    // The ack lists the revealed entry at 3 and a parked one at 2.
    view.ack = RevealAck(token, mapOf(detail to 3, "9" to 2))
    assertEquals(emptyList(), resolve(), "the ack is here but no entry has reached its e_ack")
    view.epochs[detail] = 3
    assertEquals(emptyList(), resolve(), "one of two entries")
    assertState<RevealState.Cancelled>()
    view.epochs["9"] = 2
    assertEquals(listOf(RevealEffect.RemoveBackCallback), resolve())
    assertNull(machine.state)
  }

  @Test
  fun cancelledNeedsNoMoreThanTheAckWhenItListsNothing() {
    val token = revealed()
    machine.back()
    view.ack = RevealAck(token, emptyMap())
    resolve()
    assertNull(machine.state)
  }

  @Test
  fun anAckOfAnEarlierTokenDoesNotEndCancelled() {
    revealed()
    view.ack = RevealAck(0, emptyMap())
    machine.back()
    assertEquals(emptyList(), resolve())
    assertState<RevealState.Cancelled>()
  }

  @Test
  fun anEntryThatIsNoLongerInTheContainerNeedsNothingMore() {
    // Round 6, L-c: an entry the cancel disposed is not listed; one listed and since removed is not waited for either.
    val token = revealed()
    machine.back()
    view.ack = RevealAck(token, mapOf(detail to 5, "9" to 2))
    view.epochs.remove(detail)
    view.epochs["9"] = 2
    resolve()
    assertNull(machine.state)
  }

  @Test
  fun aShownDeclaredAfterTheAckIsANewNavigationAndDoesNotKeepCancelledAlive() {
    // Item 8's re-tap: the guest declares (Shown, e+3) after the ack's e_ack of e+2: the condition is >=.
    val token = revealed()
    machine.back()
    view.ack = RevealAck(token, mapOf(detail to 2))
    view.epochs[detail] = 3
    view.shown += detail
    resolve()
    assertNull(machine.state)
  }

  // ---- reset (M6) -----------------------------------------------------------------------------------------------------

  @Test
  fun aCodeSwapResetsTheStateAndRemovesTheBackCallbackInThatCall() {
    revealed()
    assertTrue(machine.backCallbackRegistered)
    assertEquals(listOf(RevealEffect.RemoveBackCallback), machine.reset())
    assertNull(machine.state, "no later frame shows the shell")
    assertFalse(machine.backCallbackRegistered)
    assertFalse(machine.inert)
    assertFalse(machine.back().first, "the next back reaches the new code's content")
    assertEquals(emptyList(), resolve())
  }

  @Test
  fun aCodeSwapDuringCancelledResetsToo() {
    val token = revealed()
    machine.back()
    machine.reset()
    assertNull(machine.state)
    view.ack = RevealAck(token, emptyMap())
    assertEquals(emptyList(), resolve(), "a stale ack changes nothing")
  }

  @Test
  fun aCodeSwapWithNothingOutstandingDoesNothing() {
    assertEquals(emptyList(), machine.reset())
    assertNull(machine.state)
  }

  @Test
  fun tokensKeepCountingAcrossACodeSwapSoANewGuestNeverSeesAnOldToken() {
    assertEquals(base + 1, revealed())
    machine.reset()
    assertEquals(base + 2, revealed())
  }

  @Test
  fun aNewMachineNeverRepeatsATokenAnOldOneHandedOut() {
    val first = RevealStateMachine { now }
    val second = RevealStateMachine { now }
    val a = (first.tap("detail", detail, list) as RevealTap.Reveal).token
    val b = (second.tap("detail", detail, list) as RevealTap.Reveal).token
    first.reset()
    val c = (first.tap("detail", detail, list) as RevealTap.Reveal).token
    val d = (RevealStateMachine { now }.tap("detail", detail, list) as RevealTap.Reveal).token
    assertEquals(4, setOf(a, b, c, d).size, "tokens $a $b $c $d: all different")
    assertTrue(a < b && b < c && c < d, "counting up, process-wide")
  }

  @Test
  fun backAfterCancelledWasReleasedIsNotConsumed() {
    val token = revealed()
    machine.back()
    at(1000)
    resolve()
    assertEquals(true, (machine.state as RevealState.Cancelled).released)
    val (consumed, effects) = machine.back()
    assertFalse(consumed, "a stray route cannot swallow a back once the callback is gone")
    assertEquals(emptyList(), effects)
    view.ack = RevealAck(token, emptyMap())
    resolve()
    assertNull(machine.state)
  }

  @Test
  fun anOutcomeThisHostDoesNotKnowIsADeclineThatEndsAtOnce() {
    val token = revealed()
    view.decline(token, RevealDecline.Unknown)
    assertEquals(
      listOf(RevealEffect.Telemetry("nav.revealDeclined", "detail", "unknown"), RevealEffect.RemoveBackCallback),
      resolve(),
    )
    assertNull(machine.state, "no inert shell is left to REVEAL_LIMIT")
  }

  @Test
  fun theCallbackIsRegisteredFromTheTapToTheEndAndNotBeyondCancelledsRelease() {
    val token = revealed()
    assertTrue(machine.backCallbackRegistered)
    machine.back()
    assertTrue(machine.backCallbackRegistered, "held while Cancelled")
    at(1000)
    resolve()
    assertFalse(machine.backCallbackRegistered, "removed at CANCEL_LIMIT")
    view.ack = RevealAck(token, emptyMap())
    assertEquals(emptyList(), resolve().filterIsInstance<RevealEffect.RemoveBackCallback>(), "removed once")
  }
}
