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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.KeliverNavEntryState
import dev.keliver.nav.KeliverNavKindFrame
import dev.keliver.nav.KindPlan
import dev.keliver.nav.NavEntry
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

/**
 * The host's side of one kind entry, composed in the entry's slot of the main composition inside the entry's
 * providers: it remembers the locals every composition of the entry reads (the lifecycle, the back handlers, the
 * entry) and disposes the entry when the slot leaves the composition. It emits no widget.
 */
@OptIn(ExperimentalKeliverNavKindApi::class)
@Composable
internal fun <R : Any> KindContentHost(controller: KindController<R>, entry: KindEntry<R>) {
  val context = currentCompositionLocalContext
  SideEffect { entry.locals = context }
  DisposableEffect(entry) {
    onDispose { controller.dispose(entry) }
  }
}

/**
 * The entry's node, where `HostEntry` would be: a kind's entry (declaring its state and the epoch it
 * is at, once the driver started it) or an ordinary entry that declares too (an entry of a container with
 * kinds must declare, or the container's order rule applies to the whole). [content] is the entry's content
 * with its providers; for a kind's entry it composes no widget (see [KindContentHost]).
 */
@OptIn(ExperimentalKeliverNavKindApi::class)
@Composable
internal fun <R : Any> KindEntryEmit(
  frame: KeliverNavKindFrame,
  item: NavEntry<R>,
  entryId: String,
  state: KeliverNavEntryState,
  hostBack: Boolean,
  content: @Composable () -> Unit,
) {
  val entry = item.kindEntry
  if (entry != null) {
    if (entry.phase != KindPhase.Planned) {
      frame.KindEntry(entryId, state, entry.epoch, hostBack) { entry.node = it }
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
@OptIn(ExperimentalKeliverNavKindApi::class)
@Composable
internal fun <R : Any> KindContent(
  controller: KindController<R>,
  entry: KindEntry<R>,
  env: KindEnv,
  composition: EntryComposition,
) {
  val epoch = entry.epoch
  val route = entry.route
  val context = entry.locals
  val who = remember { Any() }
  SideEffect { composition.held.releaseIfArmed() }
  if (entry.parkPending) SideEffect { controller.parkComposed(entry, who) }
  env.frame.EntryContent {
    env.stateHolder.SaveableStateProvider(entry.nav.id) {
      val body: @Composable () -> Unit = {
        env.frame.EpochRoot(epoch) { KindBody(entry, route) }
      }
      if (context != null) CompositionLocalProvider(context, body) else body()
    }
  }
}

@OptIn(ExperimentalKeliverNavKindApi::class)
@Suppress("UNCHECKED_CAST")
@Composable
private fun <R : Any> KindBody(entry: KindEntry<R>, route: Any?) {
  when (val plan = entry.kind.plan) {
    is KindPlan.Simple -> (plan as KindPlan.Simple<Any?>).content(route)
  }
}

/**
 * The driver (docs/nf5-b2/DESIGN.md 3.2): while a call waits, ONE per frame, in the frame's callback, where the
 * gate is asked just before the call. A closed gate does not make it poll frames: it waits on a snapshot read of the
 * gate's own answer, so it wakes when state the gate read changes (or another gate is assigned), not before.
 */
@Composable
internal fun <R : Any> KindDriver(controller: KindController<R>) {
  LaunchedEffect(controller) {
    snapshotFlow { controller.hasWork() }.collectLatest { has ->
      while (has && controller.hasWork()) {
        val ran = withFrameNanos { controller.runNextCall() }
        if (!ran) snapshotFlow { controller.gateOpen() }.first { it }
      }
    }
  }
}
