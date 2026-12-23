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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import dev.keliver.compose.foundation.lazy.LazyListState

/*
 * The per-visit helpers (NF5 B2, docs/nf5-b2/DESIGN.md 1.3 and SHOW_BEFORE_COMPUTE.md 3.3, I7). A prepared kind's
 * entry is KEPT across visits (it is parked, not disposed, so that the next tap composes nothing), which means state
 * that `remember` holds survives the park: item 8 would open on item 7's scroll position and text. These three are
 * `remember`, `rememberSaveable` and `rememberLazyListState` made fresh at each visit: the key is the entry's visit
 * (its epoch, which changes at every bind and every park).
 *
 * **Opt-in, and the same as Compose elsewhere.** In a screen that is not a kind's content (an ordinary entry, or a kind
 * whose screen is composed inline, where nothing is kept) there is no visit, and each of them behaves exactly as the
 * Compose function it is named after. Nothing here is needed for a screen that is not prepared. The key changes the
 * remembered value only, never the composition's identity: no node is replaced (I4b).
 */

/**
 * As [remember], and recalculated when [keys] change **or the visit changes**: a parked entry bound to the next item
 * starts [calculation] again. Outside a prepared kind's entry it is [remember] with [keys].
 *
 * Use it for local state that belongs to ONE visit and is not a function of the route (a text the user typed, an
 * expanded row, a scroll position). When the state is a function of the item, `remember(route?.id)` is enough, and says
 * more.
 */
@ExperimentalKeliverNavApi
@Composable
public fun <T> rememberPerVisit(vararg keys: Any?, calculation: () -> T): T {
  val visit = LocalKeliverNavEntryVisit.current?.value
  return remember(visit, *keys, calculation = calculation)
}

/**
 * As [rememberSaveable] (default saver and automatic key), and fresh at each visit as [rememberPerVisit] is. Outside a
 * prepared kind's entry it is [rememberSaveable] with [inputs].
 */
@ExperimentalKeliverNavApi
@Composable
public fun <T : Any> rememberSaveablePerVisit(vararg inputs: Any?, init: () -> T): T {
  val visit = LocalKeliverNavEntryVisit.current?.value
  return rememberSaveable(visit, *inputs, init = init)
}

/**
 * As `rememberLazyListState()`, and back at the top at each visit. Outside a prepared kind's entry it is
 * `rememberLazyListState()`.
 */
@ExperimentalKeliverNavApi
@Composable
public fun rememberPerVisitLazyListState(): LazyListState {
  val visit = LocalKeliverNavEntryVisit.current?.value
  return rememberSaveable(visit, saver = LazyListState.Saver) { LazyListState() }
}
