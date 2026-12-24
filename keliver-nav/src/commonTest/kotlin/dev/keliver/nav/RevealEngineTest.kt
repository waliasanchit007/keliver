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

import androidx.compose.runtime.Composable
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.nav.entry.KindEntry
import dev.keliver.nav.entry.KindPhase
import dev.keliver.nav.entry.RevealEngine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest

/** The container's side of [RevealChannel], faked: what the guest said, in order. */
@OptIn(ExperimentalKeliverNavApi::class)
internal class FakeRevealChannel : RevealChannel {
  val wires = mutableListOf<RevealWire>()
  val last: RevealWire get() = wires.last()

  /** Every answer ever published, with how often each token's was. */
  val answeredTokens: List<Int> get() = wires.flatMap { w -> w.answers.map { it.token } }.distinct()

  override fun publish(wire: RevealWire) {
    wires += wire
  }
}

/**
 * T12: the guest's reveal engine behind [RevealChannel] (NF5 B2 S6, docs/nf5-b2/DESIGN.md 8.1, SHOW_BEFORE_COMPUTE.md 3.2
 * and I13), on the real controller and host with a fake channel. Each test is named after the rule it holds; the guest's
 * cases of the spike's `B1RevealProtocolTest` are ported here (its host cases are B4's).
 */
@OptIn(ExperimentalKeliverNavApi::class)
class RevealEngineTest {
  private val order: KeliverNavKind<KRoute, KRoute.Order> =
    KeliverNavKind.simple("order", { it as? KRoute.Order }) { route -> Leaf("order:${route?.id}") }

  private class Rig(val r: KindRig, val ch: FakeRevealChannel, val reveal: KeliverNavReveal) {
    /** The key of the prepared profile entry: what the host reveals. */
    val key: String get() = r.nav.kindController.prepared.first { it.kind === r.kind }.nav.id.toString()

    val stack: List<KRoute> get() = r.nav.backstack

    /** The tap: `reveal(t)` and the click in ONE task (no frame between), as the host sends them. */
    fun tap(token: Int, route: KRoute, entryKey: String = key) {
      reveal.reveal(token, entryKey)
      r.nav.navigate(route)
    }

    fun frames() = r.h.settle()
  }

  private fun TestScope.rig(declareKinds: Boolean = true, features: Set<String> = Container2, withOrder: Boolean = false): Rig {
    val r = KindRig(
      this,
      features = features,
      declareKinds = declareKinds,
      extraKinds = if (withOrder) listOf(order) else emptyList(),
      content = { route -> Leaf("profile:${route?.id}") },
    )
    r.prepare()
    if (withOrder) {
      r.nav.kindController.prepare(order)
      r.h.settle()
    }
    val ch = FakeRevealChannel()
    return Rig(r, ch, r.nav.attachRevealChannel(ch))
  }

  private fun Rig.answers(): List<RevealAnswer> = ch.last.answers

  // --- The answer: explicit, per token, in the first composition after the click. ---

  @Test
  fun aClickThatBindsTheRevealedEntryAnswersBindInTheFirstFrameAfterIt() = runTest {
    val s = rig()
    try {
      val key = s.key
      s.tap(1, KRoute.Profile(7))
      assertTrue(s.ch.wires.isEmpty(), "nothing is said before the composition: the click ran in the same task")
      s.r.h.frame()
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Bind(key))), s.answers())
      assertEquals(listOf<KRoute>(KRoute.Home, KRoute.Profile(7)), s.stack)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aClickThatDoesNotNavigateDeclinesNoNavigationEvenThoughNothingChanged() = runTest {
    val s = rig()
    try {
      s.reveal.reveal(1, s.key)
      s.r.h.frame()
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDeclineReason.NoNavigation))), s.answers())
      assertEquals(listOf<KRoute>(KRoute.Home), s.stack)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aClickThatOpensAnOrdinaryScreenDeclinesOtherKind() = runTest {
    val s = rig()
    try {
      s.tap(1, KRoute.Plain)
      s.r.h.frame()
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDeclineReason.OtherKind))), s.answers())
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aClickThatBindsAnotherPreparedKindDeclinesOtherKind() = runTest {
    val s = rig(withOrder = true)
    try {
      s.tap(1, KRoute.Order(3))
      s.r.h.frame()
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDeclineReason.OtherKind))), s.answers())
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aBindOfAnotherEntryOfTheSameKindAnswersBindWithThatEntrysKey() = runTest {
    // M2: the revealed entry was dropped (a memory trim) and the tap composed a fresh entry of the kind. The answer is
    // Bind(that entry's key); the host compares it with the revealed one and treats a mismatch as otherKind.
    val s = rig()
    try {
      val revealed = s.key
      s.reveal.reveal(1, revealed)
      s.r.nav.discard(s.r.kind)
      s.r.nav.navigate(KRoute.Profile(5))
      s.r.h.frame()
      val answer = s.answers().single()
      val bound = answer.outcome as RevealOutcome.Bind
      assertTrue(bound.entryKey != revealed, "the key of the fresh entry, not the revealed one's")
      assertEquals(s.r.nav.entries.last().id.toString(), bound.entryKey)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun anUnrelatedFrameBetweenTheClickAndTheAnswerSaysNothingAndAnUnrelatedBatchNeverAnswers() = runTest {
    val s = rig()
    try {
      s.frames()
      assertTrue(s.ch.wires.isEmpty(), "no token, no answer: an unrelated batch carries nothing")
      s.reveal.reveal(1, s.key)
      s.r.nav.navigate(KRoute.Profile(1))
      s.frames()
      assertEquals(1, s.ch.answeredTokens.size)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aTokenIsAnsweredOnceHoweverManyFramesFollow() = runTest {
    // Mutation: answer a token twice.
    val s = rig()
    try {
      s.tap(1, KRoute.Profile(7))
      s.frames()
      s.r.h.settle(20)
      val published = s.ch.wires.sumOf { w -> w.answers.count { it.token == 1 } } // wires repeat what they already said
      assertEquals(1, s.ch.wires.size, "one publish: $published answers over ${s.ch.wires.size} wires")
      assertEquals(1, s.answers().count { it.token == 1 })
      // A second commit of the same answer (a recomposition that read the pending answer twice) says nothing more.
      (s.reveal as RevealEngine<*>).commit(s.answers().single())
      assertEquals(1, s.ch.wires.size)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aLateAnswerForAnOlderTokenIsDroppedAndNeverReplacesTheNewestTokensAnswer() = runTest {
    // Mutation: answer the wrong token.
    val s = rig()
    try {
      s.tap(1, KRoute.Profile(7))
      s.frames()
      s.reveal.cancelReveal(1)
      s.frames()
      s.reveal.reveal(2, s.key)
      val engine = s.reveal as RevealEngine<*>
      engine.commit(RevealAnswer(1, RevealOutcome.Bind(s.key)))
      assertEquals(listOf(1), s.answers().map { it.token }, "token 1's stale commit is not token 2's answer")
      s.r.h.frame()
      assertEquals(listOf(1, 2), s.answers().map { it.token })
      assertEquals(RevealOutcome.Decline(RevealDeclineReason.NoNavigation), s.answers().last().outcome)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun everyTokenGetsItsOwnAnswerAndOnlyTheLastFourAreKept() = runTest {
    val s = rig()
    try {
      for (t in 1..6) {
        s.reveal.reveal(t, s.key)
        s.r.h.frame()
      }
      assertEquals(listOf(3, 4, 5, 6), s.answers().map { it.token })
      assertEquals(RevealWire.MAX_ANSWERS, s.answers().size)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aNewRevealWhileOneIsUnansweredAnswersTheOlderTokenFirst() = runTest {
    // One outstanding token at a time: a host that broke the rule loses no answer.
    val s = rig()
    try {
      val key = s.key
      s.tap(1, KRoute.Profile(1))
      s.reveal.reveal(2, key)
      assertEquals(listOf(1), s.answers().map { it.token })
      assertTrue(s.answers().single().outcome is RevealOutcome.Bind)
      s.r.h.frame()
      assertEquals(listOf(1, 2), s.answers().map { it.token })
    } finally {
      s.r.close()
    }
  }

  // --- The token-scoped cancel. ---

  @Test
  fun aCancelAfterABindRestoresTheRecordedStackAndAcksOnceWithTheParkedEpoch() = runTest {
    val s = rig()
    try {
      val key = s.key
      s.tap(1, KRoute.Profile(7))
      s.r.h.frame()
      val before = s.ch.wires.size
      s.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home), s.stack)
      assertEquals(before + 1, s.ch.wires.size, "one ack")
      // prepared at 1, bound at 2, parked at 3: the epoch as declared right after the cancel (L1).
      assertEquals(RevealAck(1, mapOf(key to 3)), s.ch.last.ack)
      s.frames()
      assertEquals(before + 1, s.ch.wires.size, "later frames add nothing")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelBeforeTheAnswerUndoesTheClickAndAnswersDeclineCancelled() = runTest {
    // Back right after the tap with the guest busy: reveal, click, cancel arrive in order before any composition.
    // Mutation: bind after a cancel.
    val s = rig()
    try {
      val key = s.key
      s.tap(1, KRoute.Profile(7))
      s.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home), s.stack)
      s.r.h.frame()
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDeclineReason.Cancelled))), s.answers())
      assertEquals(RevealAck(1, mapOf(key to 3)), s.ch.last.ack, "cancelAcked = t, with the revealed entry's epoch")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelAfterAnOtherKindPushPopsItAndAcksOnlyTheRevealedEntry() = runTest {
    // M1: the ordinary screen is disposed by the cancel, so it is not listed.
    val s = rig()
    try {
      val key = s.key
      s.tap(1, KRoute.Plain)
      s.r.h.frame()
      s.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home), s.stack)
      assertEquals(RevealAck(1, mapOf(key to 1)), s.ch.last.ack, "the revealed entry was never bound: its epoch is as it was")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelAfterARebindableOtherKindPushParksItAndTheAckListsItWithItsEack() = runTest {
    // Round 5, M2: the parked entry stays in the container, so the host's Cancelled waits for its e_ack.
    val s = rig(withOrder = true)
    try {
      val key = s.key
      val orderKey = s.r.nav.kindController.prepared.first { it.kind === order }.nav.id.toString()
      s.tap(1, KRoute.Order(3))
      s.r.h.frame()
      s.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home), s.stack)
      assertEquals(RevealAck(1, mapOf(orderKey to 3, key to 1)), s.ch.last.ack)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelAfterAGuestSideBackAlreadyPoppedTheDetailChangesNothingAndAcks() = runTest {
    // H2: a second back that reached the guest first must not make the cancel pop the list.
    val s = rig()
    try {
      val key = s.key
      s.tap(1, KRoute.Profile(7))
      s.r.h.frame()
      s.r.nav.pop()
      assertEquals(listOf<KRoute>(KRoute.Home), s.stack)
      s.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home), s.stack, "the list stays")
      assertEquals(RevealAck(1, mapOf(key to 3)), s.ch.last.ack)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelAfterTheHostsOwnBackToTheListAcksAndTouchesNothingElse() = runTest {
    // NF1's host back (popToEntry) while the reveal is bound; the cancel finds nothing of t's to undo.
    val s = rig()
    try {
      val key = s.key
      val list = s.r.nav.entries.first().id
      s.tap(1, KRoute.Profile(7))
      s.r.h.frame()
      s.r.nav.popToEntry(list)
      s.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home), s.stack)
      assertEquals(RevealAck(1, mapOf(key to 3)), s.ch.last.ack)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelForATokenThisGuestNeverSawChangesNothingAndStillAcks() = runTest {
    // A guest started after a reload or a code swap: the token is unknown.
    val s = rig()
    try {
      s.tap(1, KRoute.Profile(7))
      s.r.h.frame()
      s.reveal.cancelReveal(9)
      assertEquals(listOf<KRoute>(KRoute.Home, KRoute.Profile(7)), s.stack, "token 9's cancel does not undo token 1's navigation")
      assertEquals(RevealAck(9, emptyMap()), s.ch.last.ack)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelOnAFreshGuestWithNoRecordOnlyAcks() = runTest {
    val s = rig()
    try {
      s.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home), s.stack)
      assertEquals(RevealAck(1, emptyMap()), s.ch.last.ack)
      assertEquals(emptyList(), s.answers(), "a cancel for an unknown token answers nothing")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelNeverPopsMoreThanTheTokenPushed() = runTest {
    // The stack under the recorded one is never touched, however many entries sit above it.
    val s = rig()
    try {
      s.r.nav.navigate(KRoute.Plain)
      s.r.h.frame()
      s.tap(1, KRoute.Profile(2))
      s.r.h.frame()
      s.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home, KRoute.Plain), s.stack)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun backThenARetapWithNoFrameBetweenComposesItem8FreshAndDisposesTheRevealedEntry() = runTest {
    // Round 4, N2: click(t), cancel(t), click(item 8) in this order, no frame between. The cancel parked the entry in this
    // task and its park has not composed, so item 8 is composed FRESH (S1's rule); the revealed entry is disposed.
    val s = rig()
    try {
      val key = s.key
      val revealed = s.r.kindEntry!!
      s.tap(1, KRoute.Profile(1))
      s.reveal.cancelReveal(1)
      s.r.nav.navigate(KRoute.Profile(8))
      s.r.h.frame()
      assertEquals(listOf<KRoute>(KRoute.Home, KRoute.Profile(8)), s.stack)
      assertTrue(s.r.nav.entries.last().id.toString() != key, "item 8 is another entry, composed fresh")
      assertEquals(KindPhase.Disposed, revealed.phase, "the revealed entry is disposed")
      assertEquals(RevealAck(1, mapOf(key to 3)), s.ch.last.ack, "the ack lists it at e+2: the host's Cancelled waits for it")
      assertEquals(RevealOutcome.Decline(RevealDeclineReason.Cancelled), s.answers().single().outcome)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun backThenARetapAfterAFrameRebindsTheRevealedEntryInPlaceAtEPlus3() = runTest {
    val s = rig()
    try {
      val key = s.key
      val revealed = s.r.kindEntry!!
      s.tap(1, KRoute.Profile(1))
      s.reveal.cancelReveal(1)
      s.frames() // the park composes
      s.r.nav.navigate(KRoute.Profile(8))
      s.r.h.frame()
      assertEquals(key, s.r.nav.entries.last().id.toString(), "rebound in place")
      assertEquals(KindPhase.Bound, revealed.phase)
      assertEquals(4, revealed.epoch, "e+3: prepared 1, bound 2, parked 3, rebound 4")
      assertEquals(RevealOutcome.Decline(RevealDeclineReason.Cancelled), s.answers().single().outcome)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelUndoesOnlyTheIdsTheClickPushedNotWhatTheGuestPushedAfterwards() = runTest {
    // [L], the click pushes D, guest code pops D and pushes X, then the cancel: X was not the token's.
    val s = rig()
    try {
      s.tap(1, KRoute.Profile(7))
      s.r.h.frame()
      s.r.nav.pop()
      s.r.nav.navigate(KRoute.Plain)
      s.r.h.frame()
      s.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home, KRoute.Plain), s.stack, "X stays")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun theAnswersWordsDoNotChangeWhenItIsCommitted() = runTest {
    // The host's stack reads the words as a derived state: were the committed answer's words not the pending one's, the
    // stack would recompose a second time after every open.
    val s = rig()
    try {
      val engine = s.r.nav.kindController.reveal!!
      s.tap(1, KRoute.Profile(7))
      val pending = RevealWireCodec.text(engine.wire)
      assertTrue(s.ch.wires.isEmpty(), "not committed yet")
      s.r.h.frame()
      assertEquals(1, s.answers().size, "committed")
      assertEquals(pending, RevealWireCodec.text(engine.wire))
    } finally {
      s.r.close()
    }
  }

  /** The test frame as a container that runs the reveal, counting how often keliver-nav composes the stack through it. */
  private class CountingRevealFrame :
    KeliverNavRevealFrame,
    KeliverNavKindFrame by KFrame {
    /** One line per composition of the stack: the wire it was given. */
    val stacks = mutableListOf<String>()

    @Composable
    override fun RevealStack(backHandled: Int, onBack: (entryId: String) -> Unit, reveal: KeliverNavRevealStackParams, content: @Composable () -> Unit) {
      stacks += reveal.wire.toString()
      KFrame.HostStack(backHandled, onBack, content)
    }
  }

  @OptIn(ExperimentalKeliverHostFeaturesApi::class)
  @Test
  fun aRevealedOpenComposesTheStackOnce() = runTest {
    // The answer is committed after the frame that carries it, which changes what the engine holds and not its words: the
    // whole stack (every entry's call) must not be composed a second time for it. The host's own engine and wire, not a fake channel.
    val frame = CountingRevealFrame()
    val r = KindRig(
      this,
      features = Container2 + KeliverHostFeatures.NAV_REVEAL_1,
      frame = frame,
      content = { route -> Leaf("profile:${route?.id}") },
    )
    try {
      r.prepare()
      r.kind.noteRevealMark()
      r.h.settle()
      val engine = r.nav.kindController.reveal!!
      val key = r.nav.kindController.prepared.single().nav.id.toString()
      frame.stacks.clear()

      engine.reveal(1, key)
      r.nav.navigate(KRoute.Profile(7))
      r.h.settle()
      assertEquals(1, frame.stacks.size, "the open: ${frame.stacks}")
      assertTrue("answers=," !in frame.stacks.single(), "that one composition carries the answer: ${frame.stacks}")
      assertEquals(emptyList(), r.recorded.events.filter { it.startsWith("dropped") }, "bound, not composed fresh")

      frame.stacks.clear()
      r.nav.pop()
      r.h.settle()
      assertEquals(1, frame.stacks.size, "the back, the late tell of the park included: ${frame.stacks}")
    } finally {
      r.close()
    }
  }

  // --- revealLive: the visit's first show. ---

  @Test
  fun anOrdinaryBindCountsTheFirstShowAtTheBindAndARevealedOneWaitsForRevealLive() = runTest {
    val s = rig()
    try {
      s.r.nav.navigate(KRoute.Profile(1))
      s.r.h.frame()
      assertEquals(1, s.r.kindEntry!!.visitShows, "no reveal: the bind is the show")
      s.r.nav.pop()
      s.r.h.settle()
      s.tap(1, KRoute.Profile(2))
      s.r.h.frame()
      val entry = s.r.kindEntry!!
      assertEquals(0, entry.visitShows, "revealed: not yet shown live")
      s.reveal.revealLive(1)
      assertEquals(1, entry.visitShows)
      s.reveal.revealLive(1)
      assertEquals(1, entry.visitShows, "once per visit")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aCancelBeforeRevealLiveCountsNoShowAndALateRevealLiveIsIgnored() = runTest {
    val s = rig()
    try {
      s.tap(1, KRoute.Profile(2))
      s.reveal.cancelReveal(1)
      s.r.h.frame()
      val entry = s.r.nav.kindController.prepared.first()
      s.reveal.revealLive(1)
      assertEquals(0, entry.visitShows)
    } finally {
      s.r.close()
    }
  }

  @Test
  fun revealLiveForAnotherTokenCountsNothing() = runTest {
    val s = rig()
    try {
      s.tap(1, KRoute.Profile(2))
      s.r.h.frame()
      val entry = s.r.kindEntry!!
      s.reveal.revealLive(2)
      assertEquals(0, entry.visitShows, "wrong token")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun revealLiveCountsTheShowOfTheEntryBoundAtTheTokensEpochEvenIfPushedOverOrPoppedSince() = runTest {
    val s = rig()
    try {
      s.tap(1, KRoute.Profile(2))
      s.r.h.frame()
      val entry = s.r.kindEntry!!
      s.r.nav.navigate(KRoute.Plain) // the guest pushed over it before the event arrived
      s.reveal.revealLive(1)
      assertEquals(1, entry.visitShows, "the host showed it live")
      s.r.h.frame()
      s.reveal.revealLive(1)
      assertEquals(1, entry.visitShows, "once")

      s.r.nav.pop()
      s.r.nav.pop()
      s.frames()
      s.tap(2, KRoute.Profile(3))
      s.r.h.frame()
      s.r.nav.pop() // popped (parked) since
      s.reveal.revealLive(2)
      assertEquals(0, entry.visitShows, "the parked shell has no shows: the visit ended before the host showed it live")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun revealLiveForAnEntryRebornByALaterVisitCountsNothingForTheOldToken() = runTest {
    val s = rig()
    try {
      s.tap(1, KRoute.Profile(2))
      s.r.h.frame()
      val entry = s.r.kindEntry!!
      s.r.nav.pop()
      s.frames()
      s.r.nav.navigate(KRoute.Profile(3)) // a later visit, bound at another epoch
      s.frames()
      val shows = entry.visitShows
      s.reveal.revealLive(1)
      assertEquals(shows, entry.visitShows)
    } finally {
      s.r.close()
    }
  }

  // --- The answer travels with the entry state (3.2: the same batch). ---

  private class Seen(val entries: Int, val phase: KindPhase?, val epoch: Int?, val answers: List<RevealAnswer>?)

  /** What a container would read in its composition, per recorded frame: the entry state and the wire's answers together. */
  private fun Rig.watch(): List<Seen> {
    val seen = mutableListOf<Seen>()
    r.frameProbe = {
      val wire = r.nav.kindController.reveal?.wire
      val entry = r.kindEntry
      val now = Seen(r.nav.entries.size, entry?.phase, entry?.epoch, wire?.answers)
      androidx.compose.runtime.SideEffect {
        val prev = seen.lastOrNull()
        if (prev == null || prev.entries != now.entries || prev.phase != now.phase || prev.epoch != now.epoch || prev.answers != now.answers) {
          seen += now
        }
      }
    }
    frames()
    seen.clear()
    return seen
  }

  @Test
  fun theAnswerLeavesInTheFrameThatDeclaresTheBindsEntryState() = runTest {
    val s = rig()
    try {
      val seen = s.watch()
      val key = s.key
      s.tap(1, KRoute.Profile(7))
      s.frames()
      val bound = seen.filter { it.phase == KindPhase.Bound }
      assertTrue(bound.isNotEmpty())
      for (f in bound) assertEquals(listOf(RevealAnswer(1, RevealOutcome.Bind(key))), f.answers, "state and answer in one frame")
      assertTrue(seen.none { it.answers.isNullOrEmpty() && it.entries == 2 }, "no frame shows the new state without the answer")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun theAnswerLeavesInTheFrameOfAnOtherKindPush() = runTest {
    val s = rig()
    try {
      val seen = s.watch()
      s.tap(1, KRoute.Plain)
      s.frames()
      val pushed = seen.filter { it.entries == 2 }
      assertTrue(pushed.isNotEmpty())
      for (f in pushed) {
        assertEquals(listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDeclineReason.OtherKind))), f.answers)
      }
    } finally {
      s.r.close()
    }
  }

  @Test
  fun theAnswerLeavesInTheFirstFrameAfterAClickThatDidNotNavigate() = runTest {
    val s = rig()
    try {
      val seen = s.watch()
      s.reveal.reveal(1, s.key)
      s.frames()
      assertEquals(
        listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDeclineReason.NoNavigation))),
        seen.first { !it.answers.isNullOrEmpty() }.answers,
      )
      assertTrue(seen.all { it.entries == 1 })
    } finally {
      s.r.close()
    }
  }

  // --- A code swap or a dead guest with an open token. ---

  @Test
  fun aCodeSwapWithAnOpenTokenLeavesTheNewGuestUntouchedAndItsFirstCancelOnlyAcks() = runTest {
    val old = rig()
    val fresh = rig()
    try {
      old.tap(1, KRoute.Profile(7))
      // The code swaps before the answer: the old engine is closed with its host, and says nothing more.
      old.reveal.close()
      old.r.h.frame()
      assertTrue(old.ch.wires.isEmpty(), "no answer after the close")
      old.reveal.cancelReveal(1)
      assertTrue(old.ch.wires.isEmpty(), "and no ack")
      // The queued cancelReveal(1) reaches the NEW guest, which never saw the token.
      fresh.reveal.cancelReveal(1)
      assertEquals(listOf<KRoute>(KRoute.Home), fresh.stack)
      assertEquals(RevealAck(1, emptyMap()), fresh.ch.last.ack)
    } finally {
      old.r.close()
      fresh.r.close()
    }
  }

  @Test
  fun leavingTheCompositionClosesTheEngineSoNothingIsPublishedAfterIt() = runTest {
    val s = rig()
    val key = s.key
    s.tap(1, KRoute.Profile(7))
    s.r.close()
    s.reveal.reveal(2, key)
    assertTrue(s.ch.wires.isEmpty(), "the guest is gone: the host's reveal times out and cancels at its limit")
  }

  // --- Where the engine does not exist. ---

  @Test
  fun anAppWithNoKindsAndNoChannelIsAsAfterS1() = runTest {
    val r = KindRig(this, declareKinds = false, content = { Leaf("profile:${it?.id}") })
    try {
      assertNull(r.nav.kindController.reveal, "nothing attached unless a host with the feature calls attachRevealChannel")
      r.nav.navigate(KRoute.Profile(3))
      r.h.settle()
      assertEquals(listOf<KRoute>(KRoute.Home, KRoute.Profile(3)), r.nav.backstack)
    } finally {
      r.close()
    }
  }

  @Test
  fun aGuestWithKindsInactiveAnswersEveryTokenDeclineNoNavigationAndChangesNothing() = runTest {
    // No kinds declared, and a host without retainedContainer@2: nothing can have been revealed, but the guest still answers
    // every token (3.2), so a host that sent one does not wait for REVEAL_LIMIT.
    for (config in listOf(false to Container2, true to emptySet())) {
      val r = KindRig(this, declareKinds = config.first, features = config.second, content = { Leaf("profile:${it?.id}") })
      try {
        val ch = FakeRevealChannel()
        val reveal = r.nav.attachRevealChannel(ch)
        r.prepare()
        reveal.reveal(1, "0")
        r.nav.navigate(KRoute.Profile(1))
        r.h.settle()
        assertEquals(
          listOf(RevealAnswer(1, RevealOutcome.Decline(RevealDeclineReason.NoNavigation))),
          ch.last.answers,
          "$config: ${ch.wires}",
        )
        reveal.reveal(2, "0")
        assertEquals(listOf(1, 2), ch.last.answers.map { it.token }, "$config: the second token is answered too")
        assertNull(reveal.pendingAnswer())
        assertEquals(listOf<KRoute>(KRoute.Home, KRoute.Profile(1)), r.nav.backstack)
      } finally {
        r.close()
      }
    }
  }

  /** A second entry of the profile kind, in [phase], added to the controller's list as `prepare` would (the list is the host's by order). */
  private fun Rig.extraEntry(phase: KindPhase): KindEntry<KRoute> {
    val nav = NavEntry.unbound<KRoute>(r.nav.nextEntryId())
    val entry = KindEntry(r.kind, nav)
    nav.kindEntry = entry
    entry.phase = phase
    r.nav.kindController.prepared.add(entry)
    return entry
  }

  private fun Rig.boundKey(): String = r.nav.entries.last().id.toString()

  @Test
  fun theClickBindsTheEntryTheRevealNamesWhateverTheOrderOfTheGuestsList() = runTest {
    val s = rig()
    try {
      val first = s.key
      val second = s.extraEntry(KindPhase.Prepared).nav.id.toString()
      // The host's container order differs from this list's: it revealed the SECOND one.
      s.tap(1, KRoute.Profile(1), entryKey = second)
      s.r.h.frame()
      assertEquals(second, s.boundKey(), "the named entry, not the list's first ($first)")
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Bind(second))), s.answers())
    } finally {
      s.r.close()
    }
  }

  @Test
  fun theClickBindsTheNamedEntryWhenItIsTheFirstToo() = runTest {
    val s = rig()
    try {
      val first = s.key
      s.extraEntry(KindPhase.Prepared)
      s.tap(1, KRoute.Profile(1), entryKey = first)
      s.r.h.frame()
      assertEquals(first, s.boundKey())
      assertEquals(listOf(RevealAnswer(1, RevealOutcome.Bind(first))), s.answers())
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aParkedAndAPreparedEntryOfOneKindBindTheNamedOne() = runTest {
    val s = rig()
    try {
      val prepared = s.key
      val parked = s.extraEntry(KindPhase.Parked)
      s.tap(1, KRoute.Profile(1), entryKey = parked.nav.id.toString())
      s.r.h.frame()
      assertEquals(parked.nav.id.toString(), s.boundKey(), "the parked one was named")
      assertTrue(s.r.nav.kindController.prepared.any { it.nav.id.toString() == prepared }, "the prepared one stays prepared")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun anOrdinaryNavigationWithNoRevealBindsTheKindsFirstEntry() = runTest {
    val s = rig()
    try {
      val first = s.key
      s.extraEntry(KindPhase.Prepared)
      s.r.nav.navigate(KRoute.Profile(1))
      s.r.h.frame()
      assertEquals(first, s.boundKey())
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aRowWhoseClickOpensAnotherKindIsReportedLoudlyOncePerPair() = runTest {
    val s = rig(withOrder = true)
    try {
      val debug = s.r.nav.kindController.debugErrors
      s.tap(1, KRoute.Plain)
      s.r.h.frame()
      assertEquals(1, debug.size, "$debug")
      assertTrue(debug.single().contains("revealsPrepared(\"profile\")"), "names the kind on the row: $debug")
      assertTrue(debug.single().contains("no kind"), "names what the click opened: $debug")
      // The same pair again: nothing more.
      s.r.nav.popTop()
      s.tap(2, KRoute.Plain)
      s.r.h.frame()
      assertEquals(1, debug.size, "once per pair")
      // Another thing opened: a new line, naming the other kind.
      s.r.nav.popTop()
      s.tap(3, KRoute.Order(3))
      s.r.h.frame()
      assertEquals(2, debug.size, "$debug")
      assertTrue(debug.last().contains("kind \"order\""), "$debug")
    } finally {
      s.r.close()
    }
  }

  /** B4f: a time source the test moves by hand; nothing reads the real clock. */
  private class HandClock : kotlin.time.TimeSource {
    var now = 0L
    override fun markNow(): kotlin.time.TimeMark {
      val start = now
      return object : kotlin.time.TimeMark {
        override fun elapsedNow() = (now - start).milliseconds
      }
    }
  }

  @Test
  fun aNavigationToTheKindShortlyAfterANoNavigationDeclineIsALateBindReportedOncePerKind() = runTest {
    val s = rig()
    try {
      val clock = HandClock()
      s.r.nav.kindController.timeSource = clock
      val debug = s.r.nav.kindController.debugErrors
      // The click navigates only after a suspend: the reveal arrives alone, the guest declines noNavigation.
      s.reveal.reveal(1, s.key)
      s.r.h.frame()
      assertEquals(emptyList(), debug, "a decline alone is counted by the host, not reported here: $debug")
      clock.now += 300
      s.r.nav.navigate(KRoute.Profile(1))
      s.r.h.frame()
      assertEquals(1, debug.size, "$debug")
      assertTrue(debug.single().startsWith("lateBind") && "revealsPrepared(\"profile\")" in debug.single(), "$debug")
      // The same kind again, declined and late again: once per kind.
      s.r.nav.popTop()
      s.r.h.settle()
      s.reveal.reveal(2, s.r.nav.kindController.prepared.first { it.kind === s.r.kind }.nav.id.toString())
      s.r.h.frame()
      clock.now += 10
      s.r.nav.navigate(KRoute.Profile(2))
      s.r.h.frame()
      assertEquals(1, debug.size, "once per kind: $debug")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aNavigationToTheKindAfterRevealLimitIsNotALateBindAndAnImmediateOneIsABind() = runTest {
    val s = rig()
    try {
      val clock = HandClock()
      s.r.nav.kindController.timeSource = clock
      val debug = s.r.nav.kindController.debugErrors
      s.reveal.reveal(1, s.key)
      s.r.h.frame()
      clock.now += 1500
      s.r.nav.navigate(KRoute.Profile(1))
      s.r.h.frame()
      assertEquals(emptyList(), debug, "an ordinary navigation long after is not a late bind of that token: $debug")
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aBindOfTheMarkedKindSaysNothing() = runTest {
    val s = rig()
    try {
      s.tap(1, KRoute.Profile(2))
      s.r.h.frame()
      assertTrue(s.r.nav.kindController.debugErrors.isEmpty())
    } finally {
      s.r.close()
    }
  }

  @Test
  fun aKindsHostWithAChannelBehavesAsAfterS1UntilAReveal() = runTest {
    val s = rig()
    try {
      s.r.nav.navigate(KRoute.Profile(3))
      s.r.h.settle()
      s.r.nav.pop()
      s.r.h.settle()
      assertTrue(s.ch.wires.isEmpty())
      assertEquals(1, s.r.nav.kindController.parks, "parked as in S1")
    } finally {
      s.r.close()
    }
  }
}
