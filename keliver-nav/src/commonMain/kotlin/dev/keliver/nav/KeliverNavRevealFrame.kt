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
import androidx.compose.runtime.Stable

/**
 * What the guest says about reveals, as the container's two properties carry it (NF5 B4, docs/SHOW_BEFORE_COMPUTE.md 3.2):
 * the text of `revealAnswers` and of `revealAck`, in the shapes `core-extras.lock.json` locks. A frame sets the container's
 * properties from [answers] and [ack] and nothing else; both are "" while the guest has nothing to say, so a container that
 * never revealed is sent what it always was.
 *
 * A class and not a data class on purpose (a data class freezes its constructor and `copy` in the API dump); it is made by
 * keliver-nav, in the composition that declares the entries' states, so what it says leaves in the same batch as they do.
 */
@ExperimentalKeliverNavKindApi
@Stable
public class KeliverNavRevealWire internal constructor(
  /** The container's `revealAnswers`: one answer per token, the newest four, oldest first; "" for none. */
  public val answers: String,
  /** The container's `revealAck`: the newest `cancelReveal` handled, with each entry's `e_ack`; "" for none. */
  public val ack: String,
) {
  override fun equals(other: Any?): Boolean = other is KeliverNavRevealWire && other.answers == answers && other.ack == ack

  override fun hashCode(): Int = 31 * answers.hashCode() + ack.hashCode()

  override fun toString(): String = "KeliverNavRevealWire(answers=$answers, ack=$ack)"
}

/**
 * The container's events that reach keliver-nav's reveal (NF5 B4, 3.2): a frame forwards each event of its container to the
 * method of the same name. The host sends `reveal` and the click it belongs to in one task, `reveal` first, so the guest
 * handles them in that order.
 */
@ExperimentalKeliverNavKindApi
@Stable
public class KeliverNavRevealEvents internal constructor(private val target: KeliverNavReveal) {
  /** `reveal(token, entryKey)`: the host revealed the entry with this key for the click that follows. */
  public fun reveal(token: Int, entryKey: String) {
    target.reveal(token, entryKey)
  }

  /** `cancelReveal(token)`: the user left the reveal (or `REVEAL_LIMIT` passed). */
  public fun cancelReveal(token: Int) {
    target.cancelReveal(token)
  }

  /** `revealLive(token)`: the revealed entry went live on the host. */
  public fun revealLive(token: Int) {
    target.revealLive(token)
  }
}

/**
 * Everything [KeliverNavRevealFrame.RevealStack] is given for the reveal, in ONE object, so that a later slice (B4c, B4d) can
 * add to it without changing the interface a frame implements: what the guest says ([wire]) and where the container's events
 * go ([events]).
 */
@ExperimentalKeliverNavKindApi
@Stable
public class KeliverNavRevealStackParams internal constructor(
  /** What the guest says: set the container's `revealAnswers` and `revealAck` from it. */
  public val wire: KeliverNavRevealWire,
  /** Forward the container's `reveal`, `cancelReveal` and `revealLive` events to it. */
  public val events: KeliverNavRevealEvents,
  /**
   * Whether the reveal's wire has started: false until the first row marked `revealsPrepared` is made. While false, emit the
   * container exactly as [KeliverNavKindFrame.HostStack] does (set none of the five reveal members, wire and events included) and
   * set them all once it turns true, on the SAME node: the container is one call site, so nothing is recreated. A frame that
   * ignores this is correct but sends the reveal's members from the start.
   */
  public val started: Boolean = true,
) {
  override fun toString(): String = "KeliverNavRevealStackParams($wire, started=$started)"
}

/**
 * A [KeliverNavKindFrame] whose container also runs the reveal protocol (the host feature `keliver.nav.reveal@1`, which
 * requires `keliver.nav.retainedContainer@2`): keliver-nav calls [RevealStack] instead of [HostStack], and only where the
 * host declares both features and the app declares kinds. Anywhere else the frame is asked for [HostStack] as before, so a
 * frame that implements this interface behaves as its plain self for an app without reveals.
 */
@ExperimentalKeliverNavKindApi
public interface KeliverNavRevealFrame : KeliverNavKindFrame {
  /**
   * [HostStack] with the reveal's properties and events: set the container's `revealAnswers` and `revealAck` from
   * [reveal]'s `wire`, and forward its `reveal`, `cancelReveal` and `revealLive` events to its `events`.
   */
  @Composable
  public fun RevealStack(
    backHandled: Int,
    onBack: (entryId: String) -> Unit,
    reveal: KeliverNavRevealStackParams,
    content: @Composable () -> Unit,
  )
}
