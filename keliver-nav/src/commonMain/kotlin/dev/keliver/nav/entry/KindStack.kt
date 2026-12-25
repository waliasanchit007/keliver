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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.KeliverScreenPresence
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.LocalHostSignals
import dev.keliver.compose.LocalKeliverScreenPresence
import dev.keliver.nav.BoundStateRegistry
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavDiscardReason
import dev.keliver.nav.KeliverNavDropReason
import dev.keliver.nav.KeliverNavEntryLifecycle
import dev.keliver.nav.KeliverNavEntryState
import dev.keliver.nav.KeliverNavIdle
import dev.keliver.nav.KeliverNavKindFrame
import dev.keliver.nav.KindPlan
import dev.keliver.nav.KindScreen
import dev.keliver.nav.LocalKeliverNavEntryLifecycle
import dev.keliver.nav.LocalKeliverNavEntryShows
import dev.keliver.nav.LocalKeliverNavEntryVisit
import dev.keliver.nav.NavEntry
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

/**
 * The host's side of one kind entry, composed in the entry's slot of the main composition inside the entry's
 * providers: it remembers the locals every composition of the entry reads (the lifecycle, the back handlers, the
 * entry) and disposes the entry when the slot leaves the composition. It emits no widget.
 */
@OptIn(ExperimentalKeliverNavApi::class)
@Composable
internal fun <R : Any> KindContentHost(controller: KindController<R>, entry: KindEntry<R>) {
  val context = currentCompositionLocalContext
  SideEffect { entry.locals = context }
  // Shows within a visit: the bind counted the first (or revealLive will); a return is a show after the entry was
  // covered, in the same visit. The shell is never shown, and a rebind is the next visit's first show, not a return.
  val lifecycle = LocalKeliverNavEntryLifecycle.current
  LaunchedEffect(entry, lifecycle) {
    var visit = 0
    var seen = ShowPhase.None
    snapshotFlow { (if (entry.route == null) 0 else entry.epoch) to (lifecycle.value == KeliverNavEntryLifecycle.Visible) }
      .collect { (now, visible) ->
        if (now == 0) {
          visit = 0
          seen = ShowPhase.None
        } else {
          if (now != visit) {
            visit = now
            seen = ShowPhase.None
          }
          if (visible) {
            if (seen == ShowPhase.HiddenAfterShow && !entry.awaitingLive) entry.visitShows++
            seen = ShowPhase.Shown
          } else if (seen == ShowPhase.Shown) {
            seen = ShowPhase.HiddenAfterShow
          }
        }
      }
  }
  DisposableEffect(entry) {
    onDispose { controller.dispose(entry) }
  }
}

private enum class ShowPhase { None, Shown, HiddenAfterShow }

/**
 * The entry's node, where `HostEntry` would be: a kind's entry (declaring its state and the epoch it
 * is at, once the driver started it) or an ordinary entry that declares too (an entry of a container with
 * kinds must declare, or the container's order rule applies to the whole). [content] is the entry's content
 * with its providers; for a kind's entry it composes no widget (see [KindContentHost]).
 */
@OptIn(ExperimentalKeliverNavApi::class)
@Composable
internal fun <R : Any> KindEntryEmit(
  frame: KeliverNavKindFrame,
  item: NavEntry<R>,
  entryId: String,
  state: KeliverNavEntryState,
  hostBack: Boolean,
  /** Whether the entry declares its kind's id (NF5 B4c): only where the host declares `keliver.nav.reveal@1`. */
  declareKind: Boolean,
  content: @Composable () -> Unit,
) {
  val entry = item.kindEntry
  if (entry != null) {
    if (entry.phase != KindPhase.Planned) {
      frame.KindEntry(entryId, state, entry.epoch, hostBack, if (declareKind) entry.kind.id else "") { entry.node = it }
    }
    content()
  } else {
    frame.DeclaredEntry(entryId, state, ORDINARY_EPOCH, hostBack, content)
  }
}

/** An ordinary entry's epoch: its content never rebinds, so the epoch never changes. */
internal const val ORDINARY_EPOCH: Int = 1

/**
 * The content of a kind's entry, composed by the entry's OWN composition: it reads the entry's route and
 * epoch in ONE pass (they are written in one snapshot), and the `ContentEpoch` root carries the epoch it read.
 * Its effects release (R-release) after the bind's recomposition applied, from the `SideEffect` here, which
 * runs after every applied recomposition; at a park the entry reports that it composed the park.
 */
@OptIn(ExperimentalKeliverNavApi::class, ExperimentalKeliverBackApi::class)
@Composable
internal fun <R : Any> KindContent(
  controller: KindController<R>,
  entry: KindEntry<R>,
  env: KindEnv,
  composition: EntryComposition,
) {
  // What the content reads lags a park by one frame (KindEntry.untold), so the back's frame composes the list only.
  val epoch = entry.contentVisit.value
  val route = entry.contentRoute.value
  val context = entry.locals
  val who = remember { Any() }
  SideEffect { composition.held.releaseIfArmed() }
  // `route == null`: a composition before the content is told (it recomposed for some other state) has not composed the park.
  if (entry.parkPending && route == null) SideEffect { controller.parkComposed(entry, who) }
  env.frame.EntryContent {
    env.stateHolder.SaveableStateProvider(entry.nav.id) {
      // The entry's own registry, given again below: the main composition's locals carry the one of the whole back stack.
      val entryRegistry = LocalSaveableStateRegistry.current
      val boundRegistry = remember(entryRegistry) { entryRegistry?.let { BoundStateRegistry(it) { entry.route != null } } }
      val body: @Composable () -> Unit = {
        // A kind's shows are counted per VISIT, and its show effects belong to the visit (S4).
        val enclosing = LocalKeliverScreenPresence.current
        val presence = remember(enclosing, entry) { KindPresence(enclosing, entry) }
        CompositionLocalProvider(
          LocalSaveableStateRegistry provides boundRegistry,
          LocalKeliverScreenPresence provides presence,
          LocalKeliverNavEntryShows provides entry.contentShows,
          LocalKeliverNavEntryVisit provides entry.contentVisit,
        ) {
          // The screen's name is announced when the bound content goes live (B4e): only while a route is bound, never on the shell
          // or a parked entry (their route is null), so it is never read for them. Read here, so a title that changes is observed.
          val paneTitle = if (route != null) entry.kind.paneTitle?.invoke() else null
          env.frame.EpochRoot(epoch, paneTitle) { KindBody(entry, route) }
        }
      }
      if (context != null) CompositionLocalProvider(context, body) else body()
    }
  }
}

/**
 * A kind's entry is seen while the entry it sits in is, it is bound to a route and its visit has been shown (a shell,
 * prepared or parked, is not; a revealed bind is at `revealLive`). Its visit is the epoch: a park ends it.
 */
@OptIn(ExperimentalKeliverBackApi::class)
private class KindPresence(private val enclosing: KeliverScreenPresence?, private val entry: KindEntry<*>) : KeliverScreenPresence {
  override val isSeen: Boolean get() = enclosing?.isSeen != false && entry.route != null && entry.visitShows >= 1
  override val visit: Int get() = entry.epoch
  override val isGone: Boolean get() = enclosing?.isGone == true || entry.phase == KindPhase.Disposed
}

@OptIn(ExperimentalKeliverNavApi::class)
@Suppress("UNCHECKED_CAST")
@Composable
private fun <R : Any> KindBody(entry: KindEntry<R>, route: Any?) {
  when (val plan = entry.kind.plan) {
    is KindPlan.Simple -> KindScreen(route, (plan as KindPlan.Simple<Any?>).content)
  }
}

/**
 * The driver (docs/nf5-b2/DESIGN.md 3.2): while a call waits, ONE per frame, in the frame's callback, where the
 * gate is asked just before the call. A closed gate does not make it poll frames: it waits on a snapshot read of the
 * gate's own answer, so it wakes when state the gate read changes (or another gate is assigned), not before.
 */
@OptIn(ExperimentalKeliverNavApi::class, ExperimentalKeliverHostFeaturesApi::class)
@Composable
internal fun <R : Any> KindDriver(controller: KindController<R>) {
  LaunchedEffect(controller) {
    snapshotFlow { controller.hasWork() }.collectLatest { has ->
      while (has && controller.hasWork()) {
        val ran = withFrameNanos { controller.runNextCall() }
        controller.settleOwnWrites()
        if (!ran) snapshotFlow { controller.gateOpen() }.first { it }
      }
    }
  }
  // A park is told to the content in the frame AFTER the pop's. The effect starts once the composition of the pop's frame
  // has applied, and `withFrameNanos` then waits for the next one, whichever of the entry's and this recomposer runs first.
  // Keyed on HOW MANY parks were held, so every park gets a frame of its own, also one that comes while an earlier one is being
  // told. Always composed: a group that came with the back and went a frame later shifted the slot table under the whole stack.
  val heldParks = controller.heldParks
  LaunchedEffect(controller, heldParks) {
    if (controller.hasUntold()) withFrameNanos { controller.tellParks(heldParks) }
  }
  // B3: under the idle policy, the gate's timer, its view of what changed in the guest, and preparing again. Nothing here
  // asks for a frame: each part waits on snapshot state.
  val idle = controller.gate as? KeliverNavIdle
  if (idle != null) {
    // B3b: the host's signals, only on a host that declares them (the guest then tells it that it wants them, which is what
    // makes it send). Nothing is asked of any other host.
    @OptIn(ExperimentalKeliverHostFeaturesApi::class)
    val signals = if (KeliverHostFeatures.HOST_SIGNALS_1 in LocalHostFeatures.current) LocalHostSignals.current else null
    LaunchedEffect(controller, idle, signals) {
      // The gate keeps ONE apply observer and ONE timer for all the hosts that share it; this host only says whose writes
      // are its own and takes itself away when it leaves.
      idle.start(
        scope = this,
        ownWrites = { controller.ownWrites },
        discardAll = { reason ->
          controller.discardAll(
            when (reason) {
              KeliverNavDiscardReason.MemoryPressure -> KeliverNavDropReason.MemoryPressure
              KeliverNavDiscardReason.Background -> KeliverNavDropReason.Background
            },
          )
        },
        signals = signals,
        returnedToFront = controller::forgetSlowPreparations,
      )
      try {
        snapshotFlow { controller.reprepareCandidate() }.collect { kind ->
          if (kind != null) {
            controller.reprepare(kind)
            controller.settleOwnWrites()
          }
        }
      } finally {
        idle.stop(this)
      }
    }
  }
}
