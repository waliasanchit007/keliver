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
@file:OptIn(ExperimentalKeliverNavKindApi::class)

package dev.keliver.nav.testing

import dev.keliver.nav.ExperimentalKeliverNavKindApi
import kotlin.test.Test

/*
 * THE FORM of the file the scaffolder writes for each declared kind (NF5 B2 S5; the templates are S10's): one test class per
 * kind, named after it, one test per generated assertion, the fixtures at the top for the app to fill in. Here it is checked in
 * and run against the GOOD kinds of this module's test app, one for each way data arrives.
 */
class ProfileFetchKindTest {
  // FILL IN: the kind, and what the app's tests give it.
  private val kind = GoodKinds.Fetch
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

class ProfileArgumentsKindTest {
  private val kind = GoodKinds.Arguments

  // The data of an Arguments kind is in its route: what the route puts on screen.
  private val fixtures = fixtures(strings = { emptyList() }, route = { listOf("User #${it.id}") })

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/** B2: a Fetch kind that shows its route's name as a title while loading: the route's string is `routeStrings`, not data. */
class ProfileFetchWithRouteTitleKindTest {
  private val kind = GoodKinds.FetchWithRouteTitle
  private val fixtures = fixtures(route = { listOf("Profile #${it.id}") })

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/** B5: a Fetch kind through a bridge (the app's word) counts as a network call. */
class ProfileFetchViaBridgeKindTest {
  private val kind = GoodKinds.FetchViaBridge
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/** B1: a Cache kind whose storage read suspends. */
class ProfileCacheSuspendingKindTest {
  private val kind = GoodKinds.CacheSuspending
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/** O1: a kind with a button whose handler follows the route: every event of the rebound tree does what the fresh one's does. */
class ProfileFetchWithButtonKindTest {
  private val kind = GoodKinds.FetchWithButton
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/** O5: an infinite animation in the loading look. */
class ProfileFetchWithAnimatedLoadingKindTest {
  private val kind = GoodKinds.FetchWithAnimatedLoading
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/** Events that take arguments (a checkbox, a clickable): fired with an argument made up from their type. */
class ProfileFetchWithTypedEventsKindTest {
  private val kind = GoodKinds.FetchWithTypedEvents
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/** An animation of time in the loading look: compared with the shell at the same phase, not exempted. */
class ProfileFetchWithTimedLoadingKindTest {
  private val kind = GoodKinds.FetchWithTimedLoading
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/** #545's per-visit effects used as they are meant: `LaunchedOnceShown`, `LaunchedOnReturn` and `LaunchedWhileVisible`. */
class ProfileFetchWithPerVisitEffectsKindTest {
  private val kind = GoodKinds.FetchWithPerVisitEffects
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

/** Repeated calls that are right (a poll through a bridge, one event for two rows, a call per recomposition): all six pass. */
class ProfileFetchWithRepeatedCallsKindTest {
  private val kind = GoodKinds.FetchWithRepeatedCalls
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}

class ProfileCacheKindTest {
  private val kind = GoodKinds.Cache
  private val fixtures = fixtures()

  @Test fun inertWhenPrepared() = assertInertWhenPrepared(kind, fixtures)

  @Test fun inertAfterVisit() = assertInertAfterVisit(kind, fixtures)

  @Test fun rebindEquivalent() = assertRebindEquivalent(kind, fixtures)

  @Test fun shellHasNoData() = assertShellHasNoData(kind, fixtures)

  @Test fun shellIsLoadingUi() = assertShellIsLoadingUi(kind, fixtures)

  @Test fun dataArrival() = assertDataArrival(kind, fixtures)
}
