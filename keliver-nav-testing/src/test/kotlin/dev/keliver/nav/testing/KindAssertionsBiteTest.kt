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
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

/**
 * T14, a test of each test: every assertion fails on a deliberately broken kind, and the message names the kind, the sample
 * route and the rule. An assertion that cannot fail is not done.
 */
class KindAssertionsBiteTest {
  private fun expectFailure(vararg fragments: String, block: () -> Unit) {
    val e = assertFailsWith<AssertionError> { block() }
    val message = e.message.orEmpty()
    for (f in fragments) assertContains(message, f, message = "the message must contain «$f»: $message")
  }

  @Test
  fun inertWhenPreparedFailsOnALoadInTheShell() = expectFailure("assertInertWhenPrepared", "kind 'profile'", "no route (prepared", "Rule: I6", "analytics \"screen viewed\"") {
    assertInertWhenPrepared(BrokenKinds.LoadInShell, fixtures())
  }

  @Test
  fun inertAfterVisitFailsOnACoroutineThatOutlivesThePark() = expectFailure("assertInertAfterVisit", "kind 'profile'", "sample route Profile(id=7)", "Rule: I6", "still running in the application's scope") {
    assertInertAfterVisit(BrokenKinds.OutlivesThePark, fixtures())
  }

  @Test
  fun rebindEquivalentAlsoFailsOnAProduceStateThatKeepsItsValue() = expectFailure("assertRebindEquivalent", "Rule: I7", "Grace Hopper", "produceState") {
    assertRebindEquivalent(BrokenKinds.ProduceStateKeepsItsValue, fixtures())
  }

  @Test
  fun shellHasNoDataAlsoFailsOnAProduceStateThatKeepsItsValue() = expectFailure("assertShellHasNoData", "Rule: M7", "after a visit and the park") {
    assertShellHasNoData(BrokenKinds.ProduceStateKeepsItsValue, fixtures())
  }

  @Test
  fun rebindEquivalentFailsOnARememberWithoutTheRouteAsKey() = expectFailure("assertRebindEquivalent", "kind 'profile'", "sample route Profile(id=", "Rule: I7", "never answer", "Grace Hopper", "not keyed on the route") {
    assertRebindEquivalent(BrokenKinds.RememberWithoutRoute, fixtures())
  }

  @Test
  fun shellHasNoDataFailsOnAShellThatKeepsAnItemsTitle() = expectFailure("assertShellHasNoData", "kind 'profile'", "sample route Profile(id=7)", "Rule: M7", "«Ada Lovelace»") {
    assertShellHasNoData(BrokenKinds.ShellKeepsTheTitle, fixtures())
  }

  @Test
  fun shellHasNoDataAlsoFailsOnARememberedName() = expectFailure("assertShellHasNoData", "Rule: M7", "after a visit and the park") {
    assertShellHasNoData(BrokenKinds.RememberWithoutRoute, fixtures())
  }

  @Test
  fun shellIsLoadingUiFailsOnAShellThatIsNotTheLoadingLook() = expectFailure("assertShellIsLoadingUi", "kind 'profile'", "sample route Profile(id=7)", "Rule: M7", "its loading UI") {
    assertShellIsLoadingUi(BrokenKinds.ShellIsNotTheLoadingUi, fixtures())
  }

  @Test
  fun dataArrivalFailsOnArgumentsDeclaredOnAKindThatFetches() = expectFailure("assertDataArrival", "kind 'profile'", "sample route Profile(id=7)", "Rule: decision 7", "dataArrives = Arguments", "http \"GET /user/7\"") {
    assertDataArrival(BrokenKinds.ArgumentsButFetches, fixtures())
  }

  @Test
  fun dataArrivalFailsOnFetchDeclaredOnAKindThatFetchesNothing() = expectFailure("assertDataArrival", "dataArrives = Fetch", "No http call was made") {
    assertDataArrival(BrokenKinds.FetchButNothingIsFetched, fixtures())
  }

  @Test
  fun dataArrivalFailsOnCacheDeclaredOnAKindThatCallsTheNetwork() = expectFailure("assertDataArrival", "dataArrives = Cache", "It also called http") {
    assertDataArrival(BrokenKinds.CacheButCallsTheNetwork, fixtures())
  }

  @Test
  fun aKindWithNoSamplesSaysSoAndDoesNotPass() {
    val calls = listOf<(KindFixtures<Route, Route.Profile>) -> Unit>(
      { assertInertWhenPrepared(BrokenKinds.NoSamples, it) },
      { assertInertAfterVisit(BrokenKinds.NoSamples, it) },
      { assertRebindEquivalent(BrokenKinds.NoSamples, it) },
      { assertShellHasNoData(BrokenKinds.NoSamples, it) },
      { assertShellIsLoadingUi(BrokenKinds.NoSamples, it) },
      { assertDataArrival(BrokenKinds.NoSamples, it) },
    )
    for (call in calls) expectFailure("kind 'profile'", "declares no samples", "Nothing was tested") { call(fixtures()) }
  }

  @Test
  fun aRevealableKindWithOneSampleFails() {
    expectFailure("kind 'profile'", "sample route Profile(id=7)", "at least two samples") {
      assertShellHasNoData(BrokenKinds.OneSample, fixtures())
    }
  }

  @Test
  fun aKindWhoseFixturesNameNoDataStringsDoesNotPassSilently() = expectFailure("assertDataArrival", "dataStrings", "Nothing was tested") {
    assertDataArrival(GoodKinds.Fetch, fixtures { emptyList() })
  }
}
