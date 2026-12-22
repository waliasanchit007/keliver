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

// Everything in this file is INTERNAL (NF5 B2 S6): the seam between the engine and the container's wire. B4 makes public
// exactly what keliver-nav-core-frame's hook needs, as non-data classes with `KeliverNav…` names (docs/nf5-b2/DESIGN.md 8).

/** Why the guest declined a reveal token (docs/SHOW_BEFORE_COMPUTE.md 3.2: `Decline(reason)`). */
internal enum class RevealDeclineReason {
  /** The click did not navigate (or navigated only after a suspension): an ordinary navigation, if any, comes later. */
  NoNavigation,

  /** The click opened another kind (or an ordinary screen). */
  OtherKind,

  /** A `cancelReveal` for the token was handled before the answer: the click's navigation is already undone. */
  Cancelled,
}

/** What the guest answers for one token: `Bind(entryKey)` (the revealed entry, or another of its kind) or `Decline(reason)`. */
internal sealed class RevealOutcome {
  /** The click bound the entry with this key (the entry the host revealed, or another entry of the same kind: the host compares). */
  internal data class Bind(val entryKey: String) : RevealOutcome()

  internal data class Decline(val reason: RevealDeclineReason) : RevealOutcome()
}

/** The guest's answer to ONE token (H4): a later token's answer never replaces it. */
internal data class RevealAnswer(val token: Int, val outcome: RevealOutcome)

/**
 * `cancelAcked(token)` with an `e_ack` per entry the cancel left in the container: the epoch each entry was declared at
 * right after the cancel (round 5, L1), keyed by the entry's key. An entry the cancel disposed is not listed.
 */
internal data class RevealAck(val token: Int, val entries: Map<String, Int>)

/** Everything the guest says about reveals: the answers of the last [MAX_ANSWERS] tokens it handled (oldest first), and the newest ack. */
internal data class RevealWire(val answers: List<RevealAnswer>, val ack: RevealAck?) {
  companion object {
    /** The answers kept: one per token, the last this many. */
    const val MAX_ANSWERS: Int = 4
  }
}

/**
 * The seam between keliver-nav's reveal engine and the container's wire (NF5 B4 implements it, with the real widgets
 * and events; the engine's tests use a fake). The engine calls [publish] whenever what it says is committed, on the guest's
 * main thread, with the whole [RevealWire]; calls are idempotent. The container does NOT depend on this call for the
 * answer's timing: [KeliverNavReveal.wire] is snapshot state that already includes the pending answer, and the composition
 * that declares the entry's state reads it, so both travel in one batch.
 *
 * The other direction is [KeliverNavReveal]: the container's events call its methods.
 */
internal interface RevealChannel {
  fun publish(wire: RevealWire)
}

/**
 * The guest's half of the reveal protocol (docs/SHOW_BEFORE_COMPUTE.md 3.2, I13), obtained from
 * [KeliverNavController.attachRevealChannel]. The container's events call these in the order the host sent them
 * (`reveal(t)` and the row's click in ONE Zipline task, `reveal` first). Does nothing where the host has no kinds active.
 */
internal interface KeliverNavReveal {
  /** `reveal(token, entryKey)`: records the stack as it is, before the click that follows. One token is outstanding at a time. */
  fun reveal(token: Int, entryKey: String)

  /** `cancelReveal(token)`: undoes the token's navigation while it is in effect, and only that; then acks, once per call. */
  fun cancelReveal(token: Int)

  /** `revealLive(token)`: the revealed entry went live on the host; the visit's first show counts now. */
  fun revealLive(token: Int)

  /**
   * The answer the next composition will give, from the stack as it is now (read it in composition to carry it in the batch
   * that declares the entry's new state), or null: no token waits for an answer.
   */
  fun pendingAnswer(): RevealAnswer?

  /** Snapshot state: the answers given plus the pending one, and the newest ack. Read it in the composition that declares the entry state. */
  val wire: RevealWire

  /** Detaches: nothing more is published (the container left the composition, or the code swapped). */
  fun close()
}
