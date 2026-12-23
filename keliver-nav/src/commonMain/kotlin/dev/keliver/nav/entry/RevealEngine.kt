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
package dev.keliver.nav.entry

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavReveal
import dev.keliver.nav.RevealAck
import dev.keliver.nav.RevealAnswer
import dev.keliver.nav.RevealChannel
import dev.keliver.nav.RevealDeclineReason
import dev.keliver.nav.RevealOutcome
import dev.keliver.nav.RevealWire
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark

/** The reveal a token started: the stack as it was at `reveal(t)` (3.2), before the click ran. */
internal class RevealRecord(
  val token: Int,
  val entryKey: String,
  val kindId: String?,
  val stack: List<Long>,
) {
  var answered: Boolean by mutableStateOf(false)
  var cancelled: Boolean by mutableStateOf(false)
  var live: Boolean = false

  /** The epoch the revealed entry was bound at by this token's click, or null: the click bound no such entry. */
  var boundEpoch: Int? = null

  /** The ids the click pushed (fixed at the answer, or at a cancel before it): a cancel pops only these. */
  var pushed: Set<Long>? = null
}

/**
 * The guest's reveal engine (docs/nf5-b2/DESIGN.md 8.1 S6, SHOW_BEFORE_COMPUTE.md 3.2 and I13), behind [RevealChannel]:
 * one record per tap, **one outstanding token at a time**, **one answer per token** (explicit, in the first
 * composition after the click, whatever the click did), the **token-scoped cancel** that undoes token t's navigation only
 * while it is in effect and acks with an `e_ack` per entry it left in the container, and `revealLive`, which counts the
 * visit's first show for a revealed bind. It exists only where a host attached a channel
 * ([KeliverNavController.attachRevealChannel]), so a guest without reveals behaves as before.
 */
@OptIn(ExperimentalKeliverNavApi::class)
internal class RevealEngine<R : Any>(
  private val controller: KeliverNavController<R>,
  private val channel: RevealChannel,
) : KeliverNavReveal {
  private var record: RevealRecord? by mutableStateOf(null)
  private var answers: List<RevealAnswer> by mutableStateOf(emptyList())
  private var ack: RevealAck? by mutableStateOf(null)
  private var closed = false

  /** Debug and test: what the engine did, the last [LOG_LIMIT] lines. */
  val log: MutableList<String> = ArrayDeque()

  /**
   * Everything the guest says, as snapshot state: the answers already given PLUS the one the next composition will give
   * ([pendingAnswer]), and the newest ack. The composition that declares the entry's new state reads this, so the answer
   * leaves in the same batch as the state (3.2); the `SideEffect` of [RevealAnswers] only marks the token answered.
   */
  override val wire: RevealWire
    get() {
      val pending = pendingAnswer()
      val all = if (pending == null) answers else answers + pending
      return RevealWire(all.takeLast(RevealWire.MAX_ANSWERS), ack)
    }

  private fun note(line: String) {
    log += line
    if (log.size > LOG_LIMIT) log.removeAt(0)
  }

  private fun publish() {
    channel.publish(wire)
  }

  /** The click bound the revealed entry [entryId] at [epoch] (called by the bind, inside the click's task). */
  fun noteBound(entryId: Long, epoch: Int) {
    val rec = record ?: return
    if (rec.entryKey == entryId.toString() && !rec.answered && !rec.cancelled) rec.boundEpoch = epoch
  }

  private val kinds get() = controller.kindController

  /** The key of the entry the outstanding (unanswered, not cancelled) token revealed, or null. */
  fun outstandingEntryKey(): String? = record?.takeIf { !it.answered && !it.cancelled }?.entryKey

  /** Whether a token is revealing the entry with [entryId] and has neither been answered nor cancelled (its bind is not yet a show). */
  fun isRevealing(entryId: Long): Boolean {
    val rec = record ?: return false
    return rec.entryKey == entryId.toString() && !rec.answered && !rec.cancelled
  }

  private fun entryByKey(key: String): KindEntry<R>? =
    kinds.prepared.firstOrNull { it.nav.id.toString() == key }
      ?: controller.entries.firstOrNull { it.id.toString() == key }?.kindEntry

  override fun reveal(token: Int, entryKey: String) {
    if (closed) return
    // One outstanding token: a new reveal finds an older one unanswered only after a host that broke the rule (or a
    // lost answer). It is answered now, from the stack as it is (its click has run), so no token goes unanswered.
    record?.takeIf { !it.answered }?.let { commit(answerFor(it)) }
    note("reveal $token $entryKey")
    record = RevealRecord(token, entryKey, entryByKey(entryKey)?.kind?.id, controller.entries.map { it.id })
    // The guest answers EVERY token (3.2). With kinds not active (a code swap dropped them, or the host never had the
    // container) nothing was prepared to reveal: `Decline(noNavigation)`, at once, so the host does not wait for REVEAL_LIMIT.
    if (!kinds.active) commit(RevealAnswer(token, RevealOutcome.Decline(RevealDeclineReason.NoNavigation)))
  }

  override fun cancelReveal(token: Int) {
    if (closed) return
    val rec = record?.takeIf { it.token == token }
    val eAck = LinkedHashMap<String, Int>()
    if (rec != null) {
      // Only the ids the click pushed: the guest may have popped one since and pushed another, which is not the token's.
      val pushed = rec.pushed ?: pushedIds(rec)
      while (controller.entries.size > rec.stack.size && controller.entries.last().id in pushed) {
        val popped = controller.popTop() ?: break
        // A popped entry the pop PARKED stays in the container: the ack lists it. One it disposed is not listed.
        popped.kindEntry?.takeIf { it.phase == KindPhase.Parked }?.let { eAck[popped.id.toString()] = it.epoch }
      }
      entryByKey(rec.entryKey)?.let { eAck[rec.entryKey] = it.epoch }
      if (!rec.answered) rec.cancelled = true
    }
    note("cancel $token acked ${eAck.entries.joinToString { "${it.key}=${it.value}" }}")
    ack = RevealAck(token, eAck)
    publish()
  }

  override fun revealLive(token: Int) {
    if (closed) return
    val rec = record?.takeIf { it.token == token && !it.cancelled && !it.live } ?: return
    // The entry the token's click bound, at the epoch it bound it: still bound (the guest may have pushed over it), or
    // popped since (parked at the next epoch) and not rebound. The host showed it live either way.
    val bound = rec.boundEpoch ?: return
    val entry = entryByKey(rec.entryKey) ?: return
    val same = (entry.phase == KindPhase.Bound && entry.epoch == bound) ||
      (entry.phase == KindPhase.Parked && entry.epoch == bound + 1)
    if (!same) return
    rec.live = true
    // The shell is shown by nobody: a visit that already ended (parked) counts nothing.
    if (entry.phase == KindPhase.Bound) {
      entry.awaitingLive = false
      entry.visitShows++
    }
  }

  /** The stack still holds what the token's click pushed on top of the recorded one. */
  private fun pushedByToken(rec: RevealRecord): Boolean {
    val now = controller.entries.map { it.id }
    return now.size > rec.stack.size && now.subList(0, rec.stack.size) == rec.stack
  }

  /** The ids above the recorded stack, if it is still the stack's start; else none. */
  private fun pushedIds(rec: RevealRecord): Set<Long> {
    if (!pushedByToken(rec)) return emptySet()
    return controller.entries.drop(rec.stack.size).map { it.id }.toSet()
  }

  override fun pendingAnswer(): RevealAnswer? {
    // spike/bind-gap (`s`): the answer leaves with the declared state, a frame after the content.
    if (kinds.heldStack != null) return null
    val rec = record ?: return null
    if (rec.answered) return null
    return answerFor(rec)
  }

  private fun answerFor(rec: RevealRecord): RevealAnswer {
    val outcome: RevealOutcome = when {
      rec.cancelled -> RevealOutcome.Decline(RevealDeclineReason.Cancelled)
      !pushedByToken(rec) -> RevealOutcome.Decline(RevealDeclineReason.NoNavigation)
      else -> {
        val top = controller.entries.last()
        // The kind of the pushed route, not of its entry: a fresh entry composed inline (nothing was prepared) is a bind of
        // the kind too, with its own key, and the host treats a key that is not the revealed one as `otherKind`.
        if (rec.kindId != null && kinds.kinds?.kindOf(top.route)?.id == rec.kindId) {
          RevealOutcome.Bind(top.id.toString())
        } else {
          RevealOutcome.Decline(RevealDeclineReason.OtherKind)
        }
      }
    }
    return RevealAnswer(rec.token, outcome)
  }

  /** Publishes [answer] if it is for the current token and that token has not been answered: one answer per token. */
  fun commit(answer: RevealAnswer) {
    if (closed) return
    val rec = record ?: return
    if (rec.token != answer.token || rec.answered) return
    if (rec.pushed == null) rec.pushed = pushedIds(rec)
    rec.answered = true
    if (answer.outcome == RevealOutcome.Decline(RevealDeclineReason.OtherKind)) reportOtherKind(rec)
    if (answer.outcome == RevealOutcome.Decline(RevealDeclineReason.NoNavigation)) rec.kindId?.let { declinedNoNavigation[it] = kinds.timeSource.markNow() }
    answers = (answers + answer).takeLast(RevealWire.MAX_ANSWERS)
    note("answer ${answer.token} ${answer.outcome}")
    publish()
  }

  /** The pairs (kind on the row, what the click opened) already reported: debug says each once. */
  private val otherKindReported = mutableSetOf<String>()

  /**
   * A row marked `revealsPrepared(K)` whose click opened something that is not a route of K is a bug in the app (3.2's `otherKind`):
   * the shell flashed for nothing. Said loudly in debug, naming the kind on the row and what the click opened, once per such pair
   * (the guest does not see which row it was: the kind is what the mark names, and the pair is what the author can act on).
   */
  private fun reportOtherKind(rec: RevealRecord) {
    val onRow = rec.kindId ?: return
    val top = controller.entries.lastOrNull()
    val opened = top?.let { kinds.kinds?.kindOf(it.route)?.id }?.let { "a route of kind \"$it\"" }
      ?: "${top?.route ?: "a screen"} (a screen of no kind)"
    if (!otherKindReported.add("$onRow->$opened")) return
    kinds.reportDebug(
      "a row marked Modifier.revealsPrepared(\"$onRow\") opened $opened, not a route of \"$onRow\": the host showed the prepared " +
        "\"$onRow\" screen for nothing. Mark only a row whose click opens that kind.",
    )
  }

  /** The kinds whose last reveal was declined `noNavigation`, and when (the controller's injected clock): what [noteKindBind] watches. */
  private val declinedNoNavigation = mutableMapOf<String, TimeMark>()

  /** The kinds already reported as `lateBind`: debug says each once. */
  private val lateBindReported = mutableSetOf<String>()

  /**
   * NF5 B4f, 3.2's `lateBind`: a navigation to a route of [kindId] while the kind's last reveal was declined `noNavigation`
   * within `REVEAL_LIMIT` ago. The row's click navigates only AFTER something suspends (a check, a load), so the reveal declined
   * and the navigation came later, as an ordinary one: the row must not be marked `revealsPrepared`. Said loudly in debug,
   * once per kind (the guest does not see which row: the kind is what the author can act on); the bind itself is untouched.
   */
  fun noteKindBind(kindId: String) {
    val declined = declinedNoNavigation.remove(kindId) ?: return
    if (declined.elapsedNow() > LATE_BIND_WINDOW) return
    if (!lateBindReported.add(kindId)) return
    kinds.reportDebug(
      "lateBind: a row marked Modifier.revealsPrepared(\"$kindId\") was declined (its click navigated nowhere in the click's own " +
        "task) and the navigation to \"$kindId\" came ${declined.elapsedNow().inWholeMilliseconds} ms later, after something " +
        "suspended: the shell was shown for nothing and the screen opened as an ordinary one. Do not mark a row whose click " +
        "navigates only after a suspend (a check, a load).",
    )
  }

  override fun close() {
    closed = true
    record = null
  }

  companion object {
    private const val LOG_LIMIT: Int = 50

    /** `REVEAL_LIMIT` (the host's constant, 1 s): a navigation to the kind later than this is not "a late bind of the declined token". */
    private val LATE_BIND_WINDOW = 1000.milliseconds
  }
}

/**
 * The answer, in the host's own composition (docs/SHOW_BEFORE_COMPUTE.md 3.2): `reveal(t)` writes the record, which
 * schedules this composition even if the click changed nothing; the click has run by then, so the stack says what it did.
 */
@OptIn(ExperimentalKeliverNavApi::class)
@Composable
internal fun <R : Any> RevealAnswers(controller: KindController<R>) {
  val engine = controller.reveal ?: return
  if (NavSpike.quietAnswers) {
    val waiting = engine.pendingAnswer()
    SideEffect { if (waiting != null) engine.commit(waiting) }
    return
  }
  // Read in THIS composition: the wire (answers incl. the pending one) travels with the entry state declared by it. The
  // effect only marks the token answered, so a later composition does not say it twice.
  engine.wire
  val pending = engine.pendingAnswer()
  if (pending != null) SideEffect { engine.commit(pending) }
}
