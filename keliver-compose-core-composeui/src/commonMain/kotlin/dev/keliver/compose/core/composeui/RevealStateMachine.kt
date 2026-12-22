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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/*
 * NF5 B4a (docs/SHOW_BEFORE_COMPUTE.md 3.2, I12, I13): the HOST'S half of the reveal protocol as a plain class: the host-only
 * states of one token, the limits, the ack's end condition. It draws nothing, registers nothing and sends nothing itself: its
 * inputs are the tap, back, the host's start and stop, and `resolve` over what the guest said and what the container holds;
 * its outputs are [RevealEffect]s for whoever drives it (B4b to B4d: the container, the click dispatch, the back callback).
 * The clock is injected, so a test never reads a real one.
 */

/** `REVEAL_LIMIT`: the longest a revealed shell is on screen, from the tap until it is live (decision 2, proposed 1 s). */
internal const val REVEAL_LIMIT_MS: Long = 1_000L

/** `CANCEL_LIMIT`: the longest back is held after a cancel (decision 2, proposed 1 s). */
internal const val CANCEL_LIMIT_MS: Long = 1_000L

/** The indicator appears this long before `REVEAL_LIMIT`, so it is seen rather than flashed (3.2). */
internal const val REVEAL_INDICATOR_LEAD_MS: Long = 300L

/** Why the guest declined a token (the wire's `o`). */
internal enum class RevealDecline(val wire: String) {
  NoNavigation("noNavigation"),
  OtherKind("otherKind"),
  Cancelled("cancelled"),

  /** An outcome this host does not know (a newer guest's): read as a decline that ends at once, never guessed as a bind (I12). */
  Unknown("unknown"),
}

/** The guest's answer to one token: `Bind(entryKey)` or `Decline(reason)`. */
internal sealed class RevealOutcome {
  data class Bind(val entryKey: String) : RevealOutcome()

  data class Decline(val reason: RevealDecline) : RevealOutcome()
}

internal data class RevealAnswer(val token: Int, val outcome: RevealOutcome)

/** `cancelAcked(token)` with each entry's `e_ack`, by entry key. */
internal data class RevealAck(val token: Int, val entries: Map<String, Int>)

/** The container's two JSON properties, read (the shapes `core-extras.lock.json` locks). Unreadable text is "nothing said". */
internal object RevealWireText {
  /** How many texts were parsed (a test counts them: the container parses once, in the setter, never on a read). */
  internal var parses: Int = 0
    private set

  /** Never throws, whatever the text: every value is read as a primitive or not at all, and the whole read is guarded. */
  fun answers(text: String): List<RevealAnswer> {
    if (text.isEmpty()) return emptyList()
    parses++
    return runCatching { readAnswers(text) }.getOrDefault(emptyList())
  }

  fun ack(text: String): RevealAck? {
    if (text.isEmpty()) return null
    parses++
    return runCatching { readAck(text) }.getOrNull()
  }

  private fun readAnswers(text: String): List<RevealAnswer> {
    val array = Json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
    return array.mapNotNull { element ->
      val o = element as? JsonObject ?: return@mapNotNull null
      val token = (o["t"] as? JsonPrimitive)?.intOrNull ?: return@mapNotNull null
      val kind = (o["o"] as? JsonPrimitive)?.contentOrNull
      val outcome = if (kind == "bind") {
        val key = (o["k"] as? JsonPrimitive)?.contentOrNull
        if (key == null) RevealOutcome.Decline(RevealDecline.Unknown) else RevealOutcome.Bind(key)
      } else {
        RevealOutcome.Decline(RevealDecline.entries.firstOrNull { it.wire == kind } ?: RevealDecline.Unknown)
      }
      RevealAnswer(token, outcome)
    }
  }

  private fun readAck(text: String): RevealAck? {
    val o = Json.parseToJsonElement(text) as? JsonObject ?: return null
    val token = (o["t"] as? JsonPrimitive)?.intOrNull ?: return null
    val entries = (o["e"] as? JsonObject)
      ?.mapNotNull { (key, value) -> (value as? JsonPrimitive)?.intOrNull?.let { key to it } }
      ?.toMap()
      .orEmpty()
    return RevealAck(token, entries)
  }
}

/** What the machine reads of the container and the guest: the wire, and the entries' effective states (I14). */
internal interface RevealView {
  /** The guest's answers, one per token, as it last said them. */
  val answers: List<RevealAnswer>

  /** The guest's newest ack. */
  val ack: RevealAck?

  /** The key of the entry the guest has declared `Shown` last (what an `otherKind` decline will show). */
  val declaredShown: String?

  /** Whether the entry is in the container at all. */
  fun inContainer(key: String): Boolean

  /** Whether the entry is effectively `Shown`: its declared state and its content agree (I14). */
  fun isShown(key: String): Boolean

  /** The newest epoch at which the entry's state and content agreed, or null if it is not in the container. */
  fun effectiveEpoch(key: String): Int?
}

/** The host-only states for one token (3.2). */
internal sealed class RevealState {
  abstract val token: Int
  abstract val kind: String
  abstract val entryKey: String

  /** The entry shown at the tap (the list): what `Cancelled` draws. */
  abstract val shownAtTap: String?

  /** The shell, inert, until the guest answers. */
  data class Revealed(override val token: Int, override val kind: String, override val entryKey: String, override val shownAtTap: String?, val start: Long) : RevealState()

  /** The guest bound the entry; the shell stays, inert, until the entry's state and content agree. */
  data class Binding(override val token: Int, override val kind: String, override val entryKey: String, override val shownAtTap: String?, val start: Long) : RevealState()

  /** Declined for another destination: the shell stays until [replacement] is effective, so no list frame shows between (decision 15). */
  data class Declining(
    override val token: Int,
    override val kind: String,
    override val entryKey: String,
    override val shownAtTap: String?,
    val start: Long,
    val replacement: String?,
  ) : RevealState()

  /**
   * The user left the reveal (or `REVEAL_LIMIT` passed): the list is drawn, and back is held, until the guest's ack. [released]:
   * `CANCEL_LIMIT` passed, back is no longer held and the callback is gone, but the list stays until the ack (N3).
   */
  data class Cancelled(
    override val token: Int,
    override val kind: String,
    override val entryKey: String,
    override val shownAtTap: String?,
    val since: Long,
    val heldBack: Boolean = false,
    val released: Boolean = false,
  ) : RevealState()
}

/** What the machine asks of whoever drives it. */
internal sealed interface RevealEffect {
  /** Send `reveal(token, entryKey)`, in the same Zipline task as the click, before it (B4c). */
  data class SendReveal(val token: Int, val entryKey: String) : RevealEffect

  /** Send `cancelReveal(token)`. */
  data class SendCancel(val token: Int) : RevealEffect

  /** Send `revealLive(token)`. */
  data class SendLive(val token: Int) : RevealEffect

  /** Register the reveal's back callback, last, on the host's dispatcher (B4d). */
  data object AddBackCallback : RevealEffect

  /** Remove it. */
  data object RemoveBackCallback : RevealEffect

  /** A held back is released: dispatch it as a back on the list (B4d). */
  data object RedispatchBack : RevealEffect

  /** Release telemetry: `nav.revealDeclined(kind, reason)`, `nav.revealSkipped(kind, reason)`, `nav.revealTimeout(kind, state)`, `nav.cancelTimeout(kind)`. */
  data class Telemetry(val name: String, val kind: String, val detail: String? = null) : RevealEffect
}

/** What a tap on a row marked `revealsPrepared` does. */
internal sealed class RevealTap {
  abstract val effects: List<RevealEffect>

  /** Show the shell now and send [effects]; the click follows in the same task. */
  data class Reveal(val token: Int, override val effects: List<RevealEffect>) : RevealTap()

  /** No reveal: the click goes to the guest as an ordinary click. [effects] is the telemetry. */
  data class Skipped(val reason: String, override val effects: List<RevealEffect>) : RevealTap()
}

/**
 * The last token any machine in this process handed out. Counted process-wide (the main thread's, like the machine itself), so
 * that a new machine, made for a new view or a new code, never repeats a token: a guest's answer to an old token is never read
 * as a new one's.
 */
private var lastToken = 0

/** The last token handed out in this process (a test reads it to count from; production never does). */
internal val lastRevealToken: Int get() = lastToken

/**
 * One token at a time. [clock] is the host's time in milliseconds; both limits count only while the host is started
 * ([setStarted]), so a user who comes back finds the reveal where they left it (3.2, "In the background").
 */
internal class RevealStateMachine(private val clock: () -> Long) {
  /** The state of the outstanding token, or null: none. Snapshot state, so a container can read it in composition. */
  var state: RevealState? by mutableStateOf(null)
    private set

  private var started = true
  private var stoppedAt = 0L
  private var pausedFor = 0L

  /** Whether the reveal's back callback should be registered now (the effects say when it changes). */
  var backCallbackRegistered: Boolean = false
    private set

  /** The limits' time: the host's clock less the time spent stopped. */
  fun elapsed(): Long = (if (started) clock() else stoppedAt) - pausedFor

  /** `ON_STOP` (false) and `ON_START` (true): the limits pause while stopped. */
  fun setStarted(value: Boolean) {
    if (started && !value) stoppedAt = clock()
    if (!started && value) pausedFor += clock() - stoppedAt
    started = value
  }

  /**
   * A click the row's own widget emitted, on a row that [kind]'s reveal is marked on. [preparedEntryKey] is the kind's entry
   * if it is effectively `Prepared` (null: it is not), [shownAtTap] the key of the entry on screen.
   */
  fun tap(kind: String, preparedEntryKey: String?, shownAtTap: String?): RevealTap {
    if (state != null) return RevealTap.Skipped("outstanding", listOf(RevealEffect.Telemetry("nav.revealSkipped", kind, "outstanding")))
    if (preparedEntryKey == null) return RevealTap.Skipped("notPrepared", listOf(RevealEffect.Telemetry("nav.revealSkipped", kind, "notPrepared")))
    val token = ++lastToken
    state = RevealState.Revealed(token, kind, preparedEntryKey, shownAtTap, elapsed())
    backCallbackRegistered = true
    return RevealTap.Reveal(token, listOf(RevealEffect.AddBackCallback, RevealEffect.SendReveal(token, preparedEntryKey)))
  }

  /** Whether `reveal(t)` is outstanding in a state that is inert: a tap, scroll or focus on the shell reaches nothing (H4). */
  val inert: Boolean
    get() = when (state) {
      is RevealState.Revealed, is RevealState.Binding, is RevealState.Declining -> true
      else -> false
    }

  /**
   * Back: the reveal's own callback, ahead of every other. Whether it was consumed, and what to send. In `Cancelled` at most
   * one back is held and further presses are dropped (H2).
   */
  fun back(): Pair<Boolean, List<RevealEffect>> {
    return when (val r = state) {
      is RevealState.Revealed, is RevealState.Binding, is RevealState.Declining -> true to cancel(r)
      is RevealState.Cancelled -> {
        // Once `CANCEL_LIMIT` released it the callback is gone: a stray route here must not swallow the back.
        if (r.released) return false to emptyList()
        if (!r.heldBack) state = r.copy(heldBack = true)
        true to emptyList()
      }
      null -> false to emptyList()
    }
  }

  /**
   * A code swap, or the guest replaced: the state is reset and the callback removed (M6, H2). Tokens keep counting (process-wide).
   * **A back held while `Cancelled` is dropped, not re-dispatched** (the prototype does the same): the guest it was meant for is
   * gone, the user's press is used up, and the new content starts with no reveal and no back held for one. With a recreation of
   * the activity the same holds (no machine survives it, DESIGN 2.5).
   */
  fun reset(): List<RevealEffect> {
    val effects = if (backCallbackRegistered) listOf(RevealEffect.RemoveBackCallback) else emptyList()
    backCallbackRegistered = false
    state = null
    return effects
  }

  /** Milliseconds since the tap while the shell is inert (`Revealed`, `Binding`, `Declining`), counted as the limits are; else null. */
  fun sinceTap(): Long? {
    val start = when (val r = state) {
      is RevealState.Revealed -> r.start
      is RevealState.Binding -> r.start
      is RevealState.Declining -> r.start
      else -> return null
    }
    return elapsed() - start
  }

  /** Whether the reveal's indicator shows: from `REVEAL_LIMIT` less 300 ms after the tap, or at a press on the shell, while it is up. */
  fun indicatorVisible(shellPressed: Boolean): Boolean {
    val start = when (val r = state) {
      is RevealState.Revealed -> r.start
      is RevealState.Binding -> r.start
      is RevealState.Declining -> r.start
      else -> return false
    }
    return shellPressed || elapsed() - start >= REVEAL_LIMIT_MS - REVEAL_INDICATOR_LEAD_MS
  }

  /**
   * After each batch the host applied, and on every host frame: the transitions of 3.2's table, from what the guest said and
   * what the container holds. Idempotent: calling it again with nothing new changes nothing.
   */
  fun resolve(view: RevealView): List<RevealEffect> {
    val effects = mutableListOf<RevealEffect>()
    while (step(view, effects)) Unit
    return effects
  }

  /** One transition; true if the state changed and another may follow. */
  private fun step(view: RevealView, effects: MutableList<RevealEffect>): Boolean {
    return when (val r = state ?: return false) {
      is RevealState.Revealed -> {
        if (limitPassed(r.start)) return timeout(r, "Revealed", effects)
        // This token's answer only: an answer for an earlier token is never this one's (H4).
        val answer = view.answers.firstOrNull { it.token == r.token } ?: return false
        val outcome = answer.outcome
        when {
          outcome is RevealOutcome.Bind && outcome.entryKey == r.entryKey -> state = RevealState.Binding(r.token, r.kind, r.entryKey, r.shownAtTap, r.start)
          outcome is RevealOutcome.Bind || (outcome is RevealOutcome.Decline && outcome.reason == RevealDecline.OtherKind) -> {
            // A bind of another entry of the kind is treated exactly as otherKind (M2).
            effects += RevealEffect.Telemetry("nav.revealDeclined", r.kind, RevealDecline.OtherKind.wire)
            state = RevealState.Declining(r.token, r.kind, r.entryKey, r.shownAtTap, r.start, view.declaredShown)
          }
          else -> {
            effects += RevealEffect.Telemetry("nav.revealDeclined", r.kind, (outcome as RevealOutcome.Decline).reason.wire)
            end(effects)
          }
        }
        true
      }
      is RevealState.Binding -> {
        if (limitPassed(r.start)) return timeout(r, "Binding", effects)
        if (!view.isShown(r.entryKey)) return false
        end(effects)
        effects += RevealEffect.SendLive(r.token)
        true
      }
      is RevealState.Declining -> {
        if (limitPassed(r.start)) return timeout(r, "Declining", effects)
        val replacement = r.replacement
        if (replacement != null && view.inContainer(replacement) && !view.isShown(replacement)) return false
        end(effects)
        true
      }
      is RevealState.Cancelled -> {
        if (!r.released && elapsed() - r.since >= CANCEL_LIMIT_MS) {
          // Back is released, and only back: what t pushed stays hidden until the ack (N3).
          effects += RevealEffect.Telemetry("nav.cancelTimeout", r.kind)
          removeCallback(effects)
          state = r.copy(released = true, heldBack = false)
          if (r.heldBack) effects += RevealEffect.RedispatchBack
          return true
        }
        val ack = view.ack ?: return false
        if (ack.token < r.token) return false
        // Every entry the ack lists has reached its e_ack, or is no longer in the container (round 4, N2; round 6, L-c).
        val reached = ack.entries.all { (key, epoch) -> view.effectiveEpoch(key)?.let { it >= epoch } ?: true }
        if (!reached) return false
        val held = r.heldBack && !r.released
        end(effects)
        if (held) effects += RevealEffect.RedispatchBack
        true
      }
    }
  }

  private fun limitPassed(start: Long): Boolean = elapsed() - start >= REVEAL_LIMIT_MS

  /** `REVEAL_LIMIT`: `Cancelled` and `cancelReveal` at once; any answer after it is ignored (it is not read in `Cancelled`). */
  private fun timeout(r: RevealState, where: String, effects: MutableList<RevealEffect>): Boolean {
    effects += RevealEffect.Telemetry("nav.revealTimeout", r.kind, where)
    effects += cancel(r)
    return true
  }

  private fun cancel(r: RevealState): List<RevealEffect> {
    state = RevealState.Cancelled(r.token, r.kind, r.entryKey, r.shownAtTap, elapsed())
    return listOf(RevealEffect.SendCancel(r.token))
  }

  private fun end(effects: MutableList<RevealEffect>) {
    removeCallback(effects)
    state = null
  }

  private fun removeCallback(effects: MutableList<RevealEffect>) {
    if (!backCallbackRegistered) return
    backCallbackRegistered = false
    effects += RevealEffect.RemoveBackCallback
  }
}
