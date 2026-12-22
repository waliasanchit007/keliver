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
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavReveal
import dev.keliver.nav.RevealAck
import dev.keliver.nav.RevealAnswer
import dev.keliver.nav.RevealChannel
import dev.keliver.nav.RevealDeclineReason
import dev.keliver.nav.RevealOutcome
import dev.keliver.nav.RevealWire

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
}

/**
 * The guest's reveal engine (docs/nf5-b2/DESIGN.md 8.1 S6, SHOW_BEFORE_COMPUTE.md 3.2 and I13), behind [RevealChannel]:
 * one record per tap, **one outstanding token at a time**, **one answer per token** (explicit, in the first
 * composition after the click, whatever the click did), the **token-scoped cancel** that undoes token t's navigation only
 * while it is in effect and acks with an `e_ack` per entry it left in the container, and `revealLive`, which counts the
 * visit's first show for a revealed bind. It exists only where a host attached a channel
 * ([KeliverNavController.attachRevealChannel]), so a guest without reveals behaves as before.
 */
@OptIn(ExperimentalKeliverNavKindApi::class)
internal class RevealEngine<R : Any>(
  private val controller: KeliverNavController<R>,
  private val channel: RevealChannel,
) : KeliverNavReveal {
  private var record: RevealRecord? by mutableStateOf(null)
  private val answers = ArrayDeque<RevealAnswer>()
  private var ack: RevealAck? = null
  private var closed = false

  /** Debug and test: what the engine did, the last [LOG_LIMIT] lines. */
  val log: MutableList<String> = ArrayDeque()

  override var wire: RevealWire = RevealWire(emptyList(), null)
    private set

  private fun note(line: String) {
    log += line
    if (log.size > LOG_LIMIT) log.removeAt(0)
  }

  private fun publish() {
    wire = RevealWire(answers.toList(), ack)
    channel.publish(wire)
  }

  private val kinds get() = controller.kindController

  /** Whether a token is revealing the entry with [entryId] and has neither been answered nor cancelled (its bind is not yet a show). */
  fun isRevealing(entryId: Long): Boolean {
    val rec = record ?: return false
    return rec.entryKey == entryId.toString() && !rec.answered && !rec.cancelled
  }

  private fun entryByKey(key: String): KindEntry<R>? =
    kinds.prepared.firstOrNull { it.nav.id.toString() == key }
      ?: controller.entries.firstOrNull { it.id.toString() == key }?.kindEntry

  override fun reveal(token: Int, entryKey: String) {
    if (closed || !kinds.active) return
    // One outstanding token: a new reveal finds an older one unanswered only after a host that broke the rule (or a
    // lost answer). It is answered now, from the stack as it is (its click has run), so no token goes unanswered.
    record?.takeIf { !it.answered }?.let { commit(answerFor(it)) }
    note("reveal $token $entryKey")
    record = RevealRecord(token, entryKey, entryByKey(entryKey)?.kind?.id, controller.entries.map { it.id })
  }

  override fun cancelReveal(token: Int) {
    if (closed) return
    val rec = record?.takeIf { it.token == token }
    val eAck = LinkedHashMap<String, Int>()
    if (rec != null) {
      if (pushedByToken(rec)) {
        while (controller.entries.size > rec.stack.size) {
          val popped = controller.popTop() ?: break
          // A popped entry the pop PARKED stays in the container: the ack lists it. One it disposed is not listed.
          popped.kindEntry?.takeIf { it.phase == KindPhase.Parked }?.let { eAck[popped.id.toString()] = it.epoch }
        }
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
    val top = controller.entries.lastOrNull()?.takeIf { it.id.toString() == rec.entryKey } ?: return
    val entry = top.kindEntry ?: return
    rec.live = true
    entry.visitShows++
  }

  /** The stack still holds what the token's click pushed on top of the recorded one. */
  private fun pushedByToken(rec: RevealRecord): Boolean {
    val now = controller.entries.map { it.id }
    return now.size > rec.stack.size && now.subList(0, rec.stack.size) == rec.stack
  }

  override fun pendingAnswer(): RevealAnswer? {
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
    rec.answered = true
    answers.addLast(answer)
    while (answers.size > RevealWire.MAX_ANSWERS) answers.removeFirst()
    note("answer ${answer.token} ${answer.outcome}")
    publish()
  }

  override fun close() {
    closed = true
    record = null
  }

  companion object {
    private const val LOG_LIMIT: Int = 50
  }
}

/**
 * The answer, in the host's own composition (docs/SHOW_BEFORE_COMPUTE.md 3.2): `reveal(t)` writes the record, which
 * schedules this composition even if the click changed nothing; the click has run by then, so the stack says what it did.
 */
@OptIn(ExperimentalKeliverNavKindApi::class)
@Composable
internal fun <R : Any> RevealAnswers(controller: KindController<R>) {
  val engine = controller.reveal ?: return
  val pending = engine.pendingAnswer()
  if (pending != null) SideEffect { engine.commit(pending) }
}
