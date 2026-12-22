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
  fun dataArrivalFailsOnFetchDeclaredOnAKindThatFetchesNothing() = expectFailure("assertDataArrival", "dataArrives = Fetch", "No network call was made", "do not go through KindCallLog", "KindChannel.Network") {
    assertDataArrival(BrokenKinds.FetchButNothingIsFetched, fixtures())
  }

  // B3: fakes that skip the call log prove nothing, so a Fetch kind whose answered visit records no call fails, saying so.
  @Test
  fun inertChecksFailWhenTheFakesDoNotGoThroughTheCallLog() {
    val unlogged = fixtures(http = { FakeHttp(null) })
    expectFailure("assertInertWhenPrepared", "sample route Profile(id=7)", "recorded no call", "do not go through KindCallLog", "this test proves nothing") {
      assertInertWhenPrepared(GoodKinds.Fetch, unlogged)
    }
    expectFailure("assertInertAfterVisit", "recorded no call", "do not go through KindCallLog") {
      assertInertAfterVisit(GoodKinds.Fetch, unlogged)
    }
    expectFailure("assertDataArrival", "do not go through KindCallLog") {
      assertDataArrival(GoodKinds.Fetch, unlogged)
    }
  }

  @Test
  fun anArgumentsKindThatRecordsNoCallIsFine() {
    val f = fixtures(strings = { emptyList() }, route = { listOf("User #${it.id}") })
    assertInertWhenPrepared(GoodKinds.Arguments, f)
    assertInertAfterVisit(GoodKinds.Arguments, f)
  }

  // B4: 30 s of virtual time while prepared: a prefetch delayed one second after the composition is seen.
  @Test
  fun inertWhenPreparedSeesACallDelayedByASecond() = expectFailure("assertInertWhenPrepared", "no route (prepared", "Rule: I6", "http \"HEAD /ping\"") {
    assertInertWhenPrepared(BrokenKinds.PrefetchAfterOneSecond, fixtures())
  }

  // B5: calls are counted from the bind: a network call made only by the prepared shell is not the kind's fetch.
  @Test
  fun dataArrivalCountsCallsFromTheBind() = expectFailure("assertDataArrival", "dataArrives = Fetch", "No network call was made after the bind", "(calls: none)") {
    assertDataArrival(BrokenKinds.NetworkCallOnlyAtPrepare, fixtures())
  }

  // B6: the samples must tell the arguments apart; two that share the tab leave its text unexplained, and the message says so.
  @Test
  fun shellIsLoadingUiSaysWhenTheSamplesDoNotTellAnArgumentApart() = expectFailure("assertShellIsLoadingUi", "kind 'tabbed'", "the samples do not tell the argument that feeds it apart") {
    assertShellIsLoadingUi(BrokenKinds.TabbedSamplesAgree, tabbedFixtures())
  }

  @Test
  fun shellIsLoadingUiCombinesTheDifferencesOfAllSamples() = assertShellIsLoadingUi(GoodKinds.TabbedArguments, tabbedFixtures())

  // The good kind below proves nothing unless its effects run: count them (once per visit, never for the shell, the poll ends at the park).
  @Test
  fun thePerVisitEffectsOfTheGoodKindRunOncePerVisitAndNeverForTheShell() = kotlinx.coroutines.test.runTest {
    val log = KindCallLog(KindCapabilityMode.AnswerAtOnce)
    val g = KindGuest(this, GoodKinds.FetchWithPerVisitEffects, fixtures(), log)
    fun viewed() = log.calls.count { it.what == "screen viewed" }
    fun polls() = log.calls.count { it.what == "GET /poll" }
    g.prepare()
    g.runFor(6, 100)
    kotlin.test.assertEquals(0, viewed(), "the shell fires nothing")
    g.bind(Route.Profile(7))
    g.runFor(8, 100)
    kotlin.test.assertEquals(1, viewed(), "one visit, one event")
    val polled = polls()
    kotlin.test.assertTrue(polled >= 1, "the poll runs while the entry is visible: ${log.calls}")
    g.pop()
    g.runFor(10, 100)
    kotlin.test.assertEquals(polled, polls(), "the park ends the poll")
    g.bind(Route.Profile(8))
    g.runFor(8, 100)
    kotlin.test.assertEquals(2, viewed(), "the next visit fires its own")
    g.close()
  }

  // #545's per-visit effects: used correctly they pass all six (ProfileFetchWithPerVisitEffectsKindTest); misused they fail.
  @Test
  fun aScreenViewedEventFiredForTheShellFails() = expectFailure("assertInertWhenPrepared", "kind 'profile'", "no route (prepared", "Rule: I6", "analytics \"screen viewed\"") {
    assertInertWhenPrepared(BrokenKinds.ViewedFiredForTheShell, fixtures())
  }

  @Test
  fun aScreenViewedEventFiredTwiceInOneVisitFails() = expectFailure("assertInertAfterVisit", "kind 'profile'", "sample route Profile(id=7)", "Rule: I7", "once in the visit", "analytics \"screen viewed\" x2", "LaunchedOnceShown") {
    assertInertAfterVisit(BrokenKinds.ViewedTwiceInAVisit, fixtures())
  }

  // "Once per visit" is the FIXTURE's marker: an unmarked call may repeat, and the same call marked fails.
  @Test
  fun repeatedUnmarkedCallsInAVisitAreFine() {
    val f = fixtures()
    assertInertWhenPrepared(GoodKinds.FetchWithRepeatedCalls, f)
    assertInertAfterVisit(GoodKinds.FetchWithRepeatedCalls, f)
    assertRebindEquivalent(GoodKinds.FetchWithRepeatedCalls, f)
  }

  // delay: virtual time reaches a kind's own effect.
  @Test
  fun aLoadAfterADebouncePassesDataArrival() {
    assertDataArrival(GoodKinds.FetchAfterADebounce, fixtures())
    assertRebindEquivalent(GoodKinds.FetchAfterADebounce, fixtures())
  }

  @Test
  fun aLateCallAfterADelayInTheShellFails() = expectFailure("assertInertWhenPrepared", "kind 'profile'", "Rule: I6", "analytics \"late\"") {
    assertInertWhenPrepared(BrokenKinds.LateCallAfterADelayInTheShell, fixtures())
  }

  // An exception from the app's own handler is reported as that, and listed.
  @Test
  fun aHandlerThatThrowsASerializationExceptionIsNotAWrongArgumentType() = kotlinx.coroutines.test.runTest {
    val g = KindGuest(this, BrokenKinds.HandlerThrowsSerializationException, fixtures(), KindCallLog(KindCapabilityMode.AnswerAtOnce))
    g.prepare()
    g.bind(Route.Profile(7))
    g.runFor(6, 100)
    val results = g.tree.kindEventCandidates(bound = true).filter { it.notFiredBecause == null }.map { g.fire(it) }
    val done = kotlin.test.assertIs<FireResult.Done>(results.firstOrNull { it !is FireResult.NotAnEvent }, "the handler ran and threw: not NeedsArguments: $results")
    kotlin.test.assertContains(done.threw.orEmpty(), "not a number: true")
    g.close()
  }

  // O5: animated values are compared (the frame clock is virtual time), not exempted.
  @Test
  fun shellIsLoadingUiComparesAnAnimationThatStartsAtTheWrongPhase() = expectFailure("assertShellIsLoadingUi", "kind 'profile'", "sample route Profile(id=", "Rule: M7", "its loading UI", "Loading...") {
    assertShellIsLoadingUi(BrokenKinds.TimedLoadingStartsAtTheWrongPhase, fixtures())
  }

  @Test
  fun shellIsLoadingUiComparesAnAnimatedTextThatSaysAnotherWord() = expectFailure("assertShellIsLoadingUi", "kind 'profile'", "Rule: M7", "its loading UI", "Fetching") {
    assertShellIsLoadingUi(BrokenKinds.TimedLoadingSaysAnotherWord, fixtures())
  }

  // O1: the stale handler. Fire each event of the rebound and of the fresh tree.
  @Test
  fun rebindEquivalentFiresEventsAndSeesAStaleClickHandler() = expectFailure("assertRebindEquivalent", "kind 'profile'", "Rule: I7", "each event", "Other(id=7)", "Other(id=8)", "still acts on") {
    assertRebindEquivalent(BrokenKinds.StaleClickHandler, fixtures())
  }

  // Events that take arguments: the harness makes the argument up from the event's type, so a stale handler is found there too.
  @Test
  fun rebindEquivalentFiresACheckboxWithABooleanAndSeesAStaleHandler() = expectFailure("assertRebindEquivalent", "kind 'profile'", "sample route Profile(id=", "Rule: I7", "with [true]", "Other(id=7)", "Other(id=8)", "still acts on") {
    assertRebindEquivalent(BrokenKinds.StaleCheckboxHandler, fixtures())
  }

  @Test
  fun rebindEquivalentFiresAModifierEventAndSeesAStaleClickable() = expectFailure("assertRebindEquivalent", "kind 'profile'", "Rule: I7", "modifier event onClick", "Other(id=7)", "Other(id=8)", "still acts on", "onSizeChanged (it sends payload words the harness cannot make up)") {
    assertRebindEquivalent(BrokenKinds.StaleClickableModifier, fixtures())
  }

  @Test
  fun typedEventsOfAGoodKindPass() = assertRebindEquivalent(GoodKinds.FetchWithTypedEvents, fixtures())

  // O2: a late answer. Item 7's request comes back after the kind was rebound to item 8.
  @Test
  fun rebindEquivalentSeesALateAnswerOfThePreviousVisit() = expectFailure("assertRebindEquivalent", "kind 'profile'", "sample route Profile(id=", "Rule: I7", "arrives after the kind was rebound", "still out were answered", "Grace Hopper", "launched into a scope that outlives the visit") {
    assertRebindEquivalent(BrokenKinds.LateAnswerOverwrites, fixtures())
  }

  @Test
  fun aVisitLeftWithARequestOutAndALoopRunningDisposesTheEntry() = expectFailure("assertRebindEquivalent", "kind 'profile'", "Rule: I6", "not parked but disposed", "not keyed on the route") {
    assertRebindEquivalent(BrokenKinds.LoadingLoopOutlivesThePark, fixtures())
  }

  @Test
  fun aKeyedEffectIsNotHurtByALateAnswer() = assertRebindEquivalent(GoodKinds.Fetch, fixtures())

  // O3: a collector in the guest's own scope outlives the park.
  @Test
  fun inertAfterVisitSeesACollectorInTheGuestsOwnScope() = expectFailure("assertInertAfterVisit", "sample route Profile(id=7)", "Rule: I6", "guest's own scope") {
    assertInertAfterVisit(BrokenKinds.CollectorInGuestScope, fixtures())
  }

  // O6: an exception an effect threw fails with its text.
  @Test
  fun anEffectThatThrowsFailsWithItsText() = expectFailure("assertInertAfterVisit", "It threw", "IllegalStateException", "boom: the profile of 7 has no avatar") {
    assertInertAfterVisit(BrokenKinds.EffectThrows, fixtures())
  }

  // O7: strings are searched by value, not in the dump (whose tag numbers a short string matches).
  @Test
  fun aShortStringIsNotFoundInTagNumbers() {
    assertShellHasNoData(GoodKinds.Fetch, fixtures(strings = { listOf("1", "0", "{") }))
  }

  // O8: an empty shell tested nothing.
  @Test
  fun anEmptyShellFailsSayingNothingWasTested() {
    expectFailure("assertShellHasNoData", "kind 'profile'", "The shell is empty", "nothing was tested") {
      assertShellHasNoData(BrokenKinds.EmptyShell, fixtures())
    }
    expectFailure("assertShellIsLoadingUi", "The shell is empty", "nothing was tested") {
      assertShellIsLoadingUi(BrokenKinds.EmptyShell, fixtures())
    }
  }

  // O4: a call recorded off the test thread names the dispatcher problem.
  @Test
  fun aCallFromAnotherThreadNamesTheDispatcherProblem() = expectFailure("assertDataArrival", "A call was made from another thread", "io-fake", "Dispatchers.IO", "virtual time") {
    assertDataArrival(BrokenKinds.FetchesOnAnotherThread, fixtures())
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
    assertDataArrival(GoodKinds.Fetch, fixtures(strings = { emptyList() }))
  }
}
