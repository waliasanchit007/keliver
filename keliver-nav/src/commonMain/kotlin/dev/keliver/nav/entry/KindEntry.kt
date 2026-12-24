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

import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.NavEntry

/** Where a [KindEntry] is in its life (docs/nf5-b2/DESIGN.md 2.1). */
internal enum class KindPhase {
  /** Created by `prepare`; nothing emitted yet. The plan's call C0 starts it. */
  Planned,

  /** C0 ran: the main composition emits the entry's node; C1 waits for it. */
  Started,

  /** C1 ran: the content is composed and applied, effects held. Ready to bind. */
  Prepared,

  /** Bound to a route and on the stack. */
  Bound,

  /** Popped and kept: route null, effects held. */
  Parked,

  /** Every composition disposed. */
  Disposed,
}

/**
 * One prepared kind's entry: a route and an epoch (snapshot state, written in ONE snapshot at bind and park,
 * so a composition reads both in one pass), the compositions that supply its content (a list with a role per
 * element: S1 has one) and the park check's bookkeeping. It owns one [NavEntry], whose id survives park and
 * unpark (the `SaveableStateHolder` key); the NavEntry is on the controller's stack only while the entry is bound.
 */
@OptIn(ExperimentalKeliverNavApi::class)
internal class KindEntry<R : Any>(
  val kind: KeliverNavKind<R, *>,
  val nav: NavEntry<R>,
) {
  /** [epoch]'s state, which the entry's content reads as the per-visit key of `LaunchedOnceShown` and `LaunchedOnReturn` (S4). */
  val epochState: MutableIntState = mutableIntStateOf(1)

  /** [visitShows]'s state: what the content's `LocalKeliverNavEntryShows` is, for a kind's entry (S4). */
  val visitShowsState: MutableIntState = mutableIntStateOf(0)

  /** The bound route (an `A` of [kind]), null for the shell. */
  var route: Any? by mutableStateOf(null)
    internal set

  /** Incremented in the same snapshot as every route change (prepare, bind, park): I14. */
  var epoch: Int by epochState
    internal set

  /**
   * First shows in the current visit: 1 at an ordinary bind, 0 at a revealed bind until `revealLive` (3.2: "screen
   * viewed" only for a screen the user saw live). Reset at every bind; S4's per-visit helpers read it.
   */
  var visitShows: Int by visitShowsState
    internal set

  /**
   * A revealed bind whose `revealLive` has not come: the visit's first show is counted there, so a cover and a return
   * before it count no show (they are not a return to a screen the user has seen live).
   */
  var awaitingLive: Boolean = false

  /** What a park wrote and the CONTENT has not been told yet (see [untold]); null: the content reads the entry as it is. */
  private var held: Told? by mutableStateOf(null)

  private class Told(val route: Any?, val epoch: Int, val shows: Int, val park: Int)

  /**
   * A park is told to the content ONE FRAME LATE: the main composition declares the entry `Prepared` at its new epoch at
   * once (the host shows the list), while the content, still rooted at the old epoch and so `Pending` on the host and never
   * drawn (I14), composes the shell in the next frame instead of in the back's. A tap that comes first tells it (and composes
   * the shell) itself: [KindController.tryBind]. Until [tell], [contentRoute],
   * [contentVisit] and [contentShows] are what they were before the park. Derived, so that neither the park nor the tell
   * invalidates a reader whose value did not change.
   */
  val untold: Boolean get() = held != null

  /** Which of the controller's held parks (counted from 1) the content waits to be told of; null: none. */
  val untoldPark: Int? get() = held?.park

  /** [route] as the content reads it. */
  val contentRoute: State<Any?> = derivedStateOf { held.let { if (it == null) route else it.route } }

  /** [epoch] as the content reads it: its `ContentEpoch` root and the visit's key. */
  val contentVisit: State<Int> = derivedStateOf { held?.epoch ?: epochState.intValue }

  /** [visitShows] as the content reads it. */
  val contentShows: State<Int> = derivedStateOf { held?.shows ?: visitShowsState.intValue }

  /** Before the controller's [park]th held park writes: keeps what the content sees. */
  fun holdContent(park: Int) {
    held = Told(route, epoch, visitShows, park)
  }

  /** The content reads the entry as it is from here on. */
  fun tell() {
    held = null
  }

  var phase: KindPhase by mutableStateOf(KindPhase.Planned)
    internal set

  /** The node of the entry's container entry, once the main composition applied it (the compositions' root). */
  var node: Any? by mutableStateOf(null)
    internal set

  /** The main composition's locals at the entry, which every composition of it reads (B1: 3.7). */
  var locals: CompositionLocalContext? by mutableStateOf(null)

  /** Every composition of the entry, with its role. */
  val compositions: MutableList<EntryComposition> = mutableListOf()

  /** The park check's bookkeeping: set at the hold in the pop's task (the record again at a late tell), cleared when every composition has composed the park. */
  var parkRecord: ParkRecord? = null
  var parkPending: Boolean = false
  val parkReported: MutableSet<Any> = HashSet()

  /** The protocol-node-free debug counter's base: recompositions since the entry became Prepared or parked. */
  var preparedBase: Long = 0L

  /** The number of the next call of the plan (0: C0, 1: C1), which is how many have run; the plan's length once complete. */
  val callIndex: Int
    get() = when (phase) {
      KindPhase.Planned -> 0
      KindPhase.Started -> 1
      else -> KindController.PLAN_CALLS
    }

  /** True once a call of this preparation took over twice the limit: the preparation is one strike (Q6), however many calls were slow. */
  var slowCall: Boolean = false

  val pendingCalls: Int get() = KindController.PLAN_CALLS - callIndex

  val complete: Boolean get() = phase == KindPhase.Prepared || phase == KindPhase.Bound || phase == KindPhase.Parked

  fun releaseAfterApply() {
    compositions.forEach { it.held.arm() }
  }

  fun holdAll() {
    compositions.forEach { it.held.hold() }
  }

  fun disposeAll() {
    compositions.forEach { it.dispose() }
    compositions.clear()
  }

  fun changeCount(): Long = compositions.sumOf { it.recomposer.changeCount }
}
