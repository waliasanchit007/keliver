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
@file:OptIn(ExperimentalKeliverNavKindApi::class, ExperimentalKeliverNavRetentionApi::class)

package dev.keliver.nav.testing

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Checkbox
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.layout.onSizeChanged
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.ExperimentalKeliverNavRetentionApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavDataArrives
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.LaunchedOnReturn
import dev.keliver.nav.LaunchedOnceShown
import dev.keliver.nav.LaunchedWhileVisible
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** A small app for the tests of the tests: a profile screen with a fake HTTP, a fake storage and a fake analytics. */
sealed interface Route {
  data object Home : Route
  data class Profile(val id: Int) : Route

  /** A route that is not a kind's: what a tap on a button of a profile opens. */
  data class Other(val id: Int) : Route

  /** A kind whose arguments are an id and a tab. */
  data class Tabbed(val id: Int, val tab: String) : Route
}

val Names = mapOf(7 to "Ada Lovelace", 8 to "Grace Hopper")

private fun nameOf(path: String) = Names[path.substringAfterLast('/').toIntOrNull()]

/** A fake HTTP; with no [log] it answers without recording (the mistake B3 catches). */
class FakeHttp(private val log: KindCallLog?) {
  suspend fun get(path: String): String = log?.call(KindChannel.Network, "GET $path", "http") { nameOf(path) ?: "" } ?: (nameOf(path) ?: "")

  /** A fake that does its work on a thread of its own (a `Dispatchers.IO` in the app): outside the test's virtual time. */
  suspend fun getFromAnotherThread(path: String): String {
    var answer = ""
    val t = thread(name = "io-fake") { answer = log!!.callNow(KindChannel.Network, "GET $path", "http") { nameOf(path) ?: "" } }
    t.join()
    return answer
  }

  fun ping() = log!!.callNow(KindChannel.Network, "HEAD /ping", "http") { }
}

/** A bridge to the platform's own network client: the app's word is "bridge", the call is a network call. */
class FakeBridge(private val log: KindCallLog) {
  suspend fun fetchUser(id: Int): String = log.call(KindChannel.Network, "user $id", "bridge") { Names[id] ?: "" }
}

class FakeStorage(private val log: KindCallLog) {
  fun read(key: String): String? = log.callNow(KindChannel.Storage, "read $key") { nameOf(key) }

  /** A storage that suspends (DataStore, an async SQL driver). */
  suspend fun readSuspending(key: String): String? = log.call(KindChannel.Storage, "read $key") { nameOf(key) }
}

class FakeAnalytics(private val log: KindCallLog) {
  /** [oncePerVisit] is THIS FAKE's declaration (the fixture's), never the app's: an event that must happen once in a visit. */
  fun event(name: String, oncePerVisit: Boolean = name == "screen viewed") = log.callNow(KindChannel.Other, name, "analytics", oncePerVisit) { }
}

val LocalHttp = compositionLocalOf<FakeHttp> { error("no http") }
val LocalBridge = compositionLocalOf<FakeBridge> { error("no bridge") }
val LocalStorage = compositionLocalOf<FakeStorage> { error("no storage") }
val LocalAnalytics = compositionLocalOf<FakeAnalytics> { error("no analytics") }
val LocalAppScope = compositionLocalOf<CoroutineScope> { error("no app scope") }

/** The scope of the guest's own root composition, which an app that provides one keeps for its whole life. */
val LocalGuestScope = compositionLocalOf<CoroutineScope> { error("no guest scope") }
val LocalNav = compositionLocalOf<KeliverNavController<Route>> { error("no nav") }

/** The app-global "last viewed" holder some apps keep: the broken kind below shows it in its shell. */
object LastViewed {
  var title by mutableStateOf("")
}

val Samples = listOf(Route.Profile(7), Route.Profile(8))

fun fixtures(
  strings: (Route.Profile) -> List<String> = { listOfNotNull(Names[it.id]) },
  route: (Route.Profile) -> List<String> = { emptyList() },
  http: (KindCallLog) -> FakeHttp = { FakeHttp(it) },
): KindFixtures<Route, Route.Profile> = KindFixtures(
  home = Route.Home,
  provide = { env, content ->
    val guestScope = rememberCoroutineScope()
    CompositionLocalProvider(
      LocalHttp provides http(env.log),
      LocalBridge provides FakeBridge(env.log),
      LocalStorage provides FakeStorage(env.log),
      LocalAnalytics provides FakeAnalytics(env.log),
      LocalAppScope provides env.appScope,
      LocalGuestScope provides guestScope,
      LocalNav provides env.nav,
    ) {
      content()
    }
  },
  routeStrings = route,
  dataStrings = strings,
)

fun tabbedFixtures(): KindFixtures<Route, Route.Tabbed> = KindFixtures(
  home = Route.Home,
  routeStrings = { listOf(it.tab, "#${it.id}") },
)

private fun kind(
  dataArrives: KeliverNavDataArrives,
  samples: List<Route.Profile> = Samples,
  revealable: Boolean = true,
  content: @Composable (Route.Profile?) -> Unit,
): KeliverNavKind<Route, Route.Profile> = KeliverNavKind.simple("profile", { it as? Route.Profile }, dataArrives = dataArrives, samples = samples, revealable = revealable, content = content)

@Composable
private fun Screen(name: String?) {
  Column {
    Text("Profile")
    Text(name ?: "Loading…")
  }
}

/** The good kinds: one for each way data arrives. Each passes all six. */
object GoodKinds {
  val Fetch = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    // Keyed on the route, so the previous visit's name is gone the moment the route changes (a produceState would keep it).
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    Screen(name)
  }

  val Arguments = kind(KeliverNavDataArrives.Arguments) { route ->
    Column {
      Text("Profile")
      Text(route?.let { "User #${it.id}" } ?: "")
    }
  }

  val Cache = kind(KeliverNavDataArrives.Cache) { route ->
    val store = LocalStorage.current
    val cached = remember(route) { route?.let { store.read("user/${it.id}") } }
    Column {
      Text("Profile")
      Text(cached ?: "")
    }
  }

  /** B1: a cache whose storage read SUSPENDS (DataStore, an async driver): it must be answered when only storage answers. */
  val CacheSuspending = kind(KeliverNavDataArrives.Cache) { route ->
    val store = LocalStorage.current
    var cached by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) cached = store.readSuspending("user/${route.id}") }
    Column {
      Text("Profile")
      Text(cached ?: "")
    }
  }

  /** B2: shows its route's name as a title while the data loads (the route supplies it: `routeStrings`, not `dataStrings`). */
  val FetchWithRouteTitle = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    Column {
      Text(route?.let { "Profile #${it.id}" } ?: "Profile")
      Text(name ?: "Loading…")
    }
  }

  /** B5: fetches through a bridge to the platform's client (the app's word for it is "bridge"): a network call all the same. */
  val FetchViaBridge = kind(KeliverNavDataArrives.Fetch) { route ->
    val bridge = LocalBridge.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = bridge.fetchUser(route.id) }
    Screen(name)
  }

  /** O1: a button whose handler reads the route as it is NOW (so it opens item N's page under item N). */
  val FetchWithButton = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val nav = LocalNav.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    Column {
      Text("Profile")
      Text(name ?: "Loading…")
      Button(onClick = { route?.let { nav.navigate(Route.Other(it.id)) } }) { Text("More") }
    }
  }

  /**
   * #545's per-visit effects, used as they are meant: "screen viewed" once per visit in `LaunchedOnceShown` keyed on the route, a
   * refresh in `LaunchedOnReturn` (after a screen opened over it is popped), a poll in `LaunchedWhileVisible` (the park ends it).
   */
  val FetchWithPerVisitEffects = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val analytics = LocalAnalytics.current
    val nav = LocalNav.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    LaunchedOnceShown(route) { if (route != null) analytics.event("screen viewed") }
    LaunchedOnReturn(route) { if (route != null) analytics.event("returned") }
    // A poll every 500 ms with an ordinary `delay` (the app writes nothing for the harness): virtual time reaches it.
    LaunchedWhileVisible(route) {
      if (route != null) {
        while (true) {
          delay(500)
          http.get("/poll")
        }
      }
    }
    Column {
      Text("Profile")
      Text(name ?: "Loading…")
      Button(onClick = { route?.let { nav.navigate(Route.Other(it.id)) } }) { Text("More") }
    }
  }

  /**
   * Calls that repeat in a visit and are right: a `LaunchedWhileVisible` poll through a BRIDGE (the `Other` channel, labelled
   * "bridge"), one event logged for each of two rows, and a call made again on every recomposition once there is a route. None is
   * marked once-per-visit, so the app writes nothing for the harness.
   */
  val FetchWithRepeatedCalls = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val analytics = LocalAnalytics.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    if (route != null) {
      SideEffect { analytics.event("rendered", false) }
    }
    LaunchedWhileVisible(route) {
      if (route != null) {
        while (true) {
          delay(500)
          analytics.event("bridge poll", false)
        }
      }
    }
    Column {
      Text("Profile")
      Text(name ?: "Loading…")
      for (row in 0..1) {
        Text("row $row")
        LaunchedEffect(route) { if (route != null) analytics.event("row viewed", false) }
      }
    }
  }

  /** A debounce: the load starts after a 300 ms `delay`, which virtual time reaches. */
  val FetchAfterADebounce = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) {
      if (route != null) {
        delay(300)
        name = http.get("/user/${route.id}")
      }
    }
    Screen(name)
  }

  /** Events that take arguments: a checkbox (a Boolean) and a clickable column (a modifier event), both reading the route as it is NOW. */
  val FetchWithTypedEvents = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val nav = LocalNav.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    var checked by remember(route) { mutableStateOf(false) }
    Column(modifier = Modifier.clickable { route?.let { nav.navigate(Route.Other(it.id)) } }.onSizeChanged { }) {
      Text("Profile")
      Text(name ?: "Loading…")
      Checkbox(checked = checked, onCheckedChange = { on ->
        checked = on
        if (on) route?.let { nav.navigate(Route.Other(it.id)) }
      })
    }
  }

  /** O5: an infinite animation in the loading look (frames counted since the load began): its text changes by itself. */
  val FetchWithAnimatedLoading = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    val loading = name == null
    val visiting = route != null
    val phase by produceState(0, loading, visiting) {
      value = 0
      while (loading && visiting) {
        androidx.compose.runtime.withFrameNanos { }
        value = (value + 1) % 8
      }
    }
    Column {
      Text("Profile")
      Text(name ?: "Loading" + ".".repeat(phase))
    }
  }

  /**
   * An infinite animation of TIME in the loading look (the first frame is its start, the phase one step per 100 ms): the guest's
   * frame clock is virtual time, so it is compared with the shell, not exempted.
   */
  val FetchWithTimedLoading = timedLoading(startPhase = 0, label = "Loading")

  /** B6: three samples, two of which share the id and two the tab: each text is told apart by SOME pair. */
  val TabbedArguments: KeliverNavKind<Route, Route.Tabbed> = tabbedKind(listOf(Route.Tabbed(1, "posts"), Route.Tabbed(2, "posts"), Route.Tabbed(1, "likes")))
}

/**
 * A loading look whose dots follow time. [startPhase] is where the animation begins (0 is the shell's look); [label] is the word the
 * bound kind draws while loading (the shell draws "Loading").
 */
private fun timedLoading(startPhase: Int, label: String): KeliverNavKind<Route, Route.Profile> = kind(KeliverNavDataArrives.Fetch) { route ->
  val http = LocalHttp.current
  var name by remember(route) { mutableStateOf<String?>(null) }
  LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
  val visiting = route != null
  var phase by remember(visiting) { mutableStateOf(0) }
  LaunchedEffect(visiting, name == null) {
    if (visiting && name == null) {
      var t0 = -1L
      while (true) {
        val n = androidx.compose.runtime.withFrameNanos { it }
        if (t0 < 0) t0 = n
        phase = ((n - t0) / 100_000_000L + startPhase).toInt() % 8
      }
    }
  }
  Column {
    Text("Profile")
    Text(name ?: (if (visiting) label else "Loading") + ".".repeat(phase))
  }
}

private fun tabbedKind(samples: List<Route.Tabbed>): KeliverNavKind<Route, Route.Tabbed> = KeliverNavKind.simple(
  "tabbed",
  { it as? Route.Tabbed },
  dataArrives = KeliverNavDataArrives.Arguments,
  samples = samples,
) { route ->
  Column {
    Text("Tabbed")
    Text(route?.tab ?: "Loading…")
    Text(route?.let { "#${it.id}" } ?: "")
  }
}

/** Each deliberately wrong in one way, named by the assertion it exists to fail. */
object BrokenKinds {
  /** A load in the shell: an analytics event in a SideEffect body, which runs at PREPARE time. */
  val LoadInShell = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val analytics = LocalAnalytics.current
    SideEffect { analytics.event("screen viewed") }
    val name by produceState<String?>(null, route) { value = route?.let { http.get("/user/${it.id}") } }
    Screen(name)
  }

  /** A coroutine that outlives the park: a poll launched into a scope the visit does not own. */
  val OutlivesThePark = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val appScope = LocalAppScope.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) {
      if (route != null) {
        name = http.get("/user/${route.id}")
        appScope.launch {
          while (true) {
            delay(500)
            http.get("/poll")
          }
        }
      }
    }
    Screen(name)
  }

  /** A produceState keyed on the route: it keeps its value when the key changes, so item 7's name is there until item 8's arrives. */
  val ProduceStateKeepsItsValue = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val name by produceState<String?>(null, route) { value = route?.let { http.get("/user/${it.id}") } }
    Screen(name)
  }

  /** A remember without the route as its key: the next item draws this one's name until its own arrives. */
  val RememberWithoutRoute = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    var name by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    Screen(name)
  }

  /**
   * A LATE answer: the request is launched into the application's scope and writes a state that is reset (not re-made) at each
   * route. Every check that waits for the answer passes (the reset happens when the route changes); item 7's answer, when it
   * comes back after the rebind to item 8, lands in item 8's state.
   */
  val LateAnswerOverwrites = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val appScope = LocalAppScope.current
    val name = remember { mutableStateOf<String?>(null) }
    LaunchedEffect(route) {
      name.value = null
      if (route != null) appScope.launch { name.value = http.get("/user/${route.id}") }
    }
    Screen(name.value)
  }

  /** A loading animation not keyed on the route: it runs on in the parked shell for as long as the data is awaited, so the park check disposes the entry. */
  val LoadingLoopOutlivesThePark = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    val loading = name == null
    val phase by produceState(0, loading) {
      while (loading) {
        androidx.compose.runtime.withFrameNanos { }
        value = (value + 1) % 8
      }
    }
    Column {
      Text("Profile")
      Text(name ?: "Loading" + ".".repeat(phase))
    }
  }

  /** A shell that keeps item 7's title: an app-global "last viewed" shown by the shell. */
  val ShellKeepsTheTitle = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val name by produceState<String?>(null, route) {
      value = route?.let { http.get("/user/${it.id}") }
      value?.let { LastViewed.title = it }
    }
    Column {
      Text("Profile")
      Text(name ?: LastViewed.title.ifEmpty { "Loading…" })
    }
  }

  /** A shell that is not the loading look: the shell is one empty text, the loading state a column. */
  val ShellIsNotTheLoadingUi = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val name by produceState<String?>(null, route) { value = route?.let { http.get("/user/${it.id}") } }
    if (route == null) Text("") else Screen(name)
  }

  /** `Arguments` declared on a kind that fetches. */
  val ArgumentsButFetches = kind(KeliverNavDataArrives.Arguments) { route ->
    val http = LocalHttp.current
    val name by produceState<String?>(null, route) { value = route?.let { http.get("/user/${it.id}") } }
    Screen(name)
  }

  /** `Fetch` declared on a kind that does not fetch (the data is in the route). */
  val FetchButNothingIsFetched = kind(KeliverNavDataArrives.Fetch) { route ->
    Column {
      Text("Profile")
      Text(route?.let { Names[it.id] } ?: "")
    }
  }

  /** Cache declared on a kind that calls the network. */
  val CacheButCallsTheNetwork = kind(KeliverNavDataArrives.Cache) { route ->
    val http = LocalHttp.current
    val name by produceState<String?>(null, route) { value = route?.let { http.get("/user/${it.id}") } }
    Screen(name)
  }

  /** B4: a prefetch started in the composition and delayed past the first second: the prepared shell calls the network after 1 s. */
  val PrefetchAfterOneSecond = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val appScope = LocalAppScope.current
    // A held effect would not run while prepared, so the delay is in the app's scope and a state it sets brings the call into a recomposition.
    val tick = remember { mutableStateOf(0) }
    remember {
      appScope.launch {
        delay(1_000)
        tick.value = 1
      }
    }
    if (tick.value > 0) SideEffect { http.ping() }
    val name by produceState<String?>(null, route) { value = route?.let { http.get("/user/${it.id}") } }
    Screen(name)
  }

  /** B5: the SHELL makes the network call (at prepare); the bind makes none, and shows its data from the route. */
  val NetworkCallOnlyAtPrepare = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    remember { http.ping() }
    Column {
      Text("Profile")
      Text(route?.let { Names[it.id] } ?: "")
    }
  }

  /** O1: a click handler remembered without the route as a key: after a visit to item 7 it still opens item 7's page under item 8. */
  val StaleClickHandler = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val nav = LocalNav.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    val first = remember { arrayOfNulls<Route.Profile>(1) }
    if (first[0] == null && route != null) first[0] = route
    Column {
      Text("Profile")
      Text(name ?: "Loading…")
      Button(onClick = { first[0]?.let { nav.navigate(Route.Other(it.id)) } }) { Text("More") }
    }
  }

  /** An app's own handler that parses a string and throws a SerializationException, in both runs. */
  val HandlerThrowsSerializationException = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    var checked by remember(route) { mutableStateOf(false) }
    Column {
      Text("Profile")
      Text(name ?: "Loading…")
      Checkbox(checked = checked, onCheckedChange = { throw kotlinx.serialization.SerializationException("not a number: $it") })
    }
  }

  /** A call made after a `delay` in the SHELL's own effect (not keyed on the route): the late call of a debounce, which must be seen. */
  val LateCallAfterADelayInTheShell = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val analytics = LocalAnalytics.current
    val scope = LocalAppScope.current
    SideEffect {
      // a plain body runs at prepare time and starts a coroutine that calls after a debounce
      scope.launch {
        delay(300)
        analytics.event("late")
      }
    }
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    Screen(name)
  }

  /** "Screen viewed" fired for the SHELL: a DisposableEffect body runs when the content is composed, at prepare time. */
  val ViewedFiredForTheShell = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val analytics = LocalAnalytics.current
    DisposableEffect(Unit) {
      analytics.event("screen viewed")
      onDispose { }
    }
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    Screen(name)
  }

  /** "Screen viewed" twice in one visit: `LaunchedOnceShown` keyed on the data too restarts when the data arrives. */
  val ViewedTwiceInAVisit = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val analytics = LocalAnalytics.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    LaunchedOnceShown(route, name) { if (route != null) analytics.event("screen viewed") }
    Screen(name)
  }

  /** A checkbox whose handler was remembered without the route as its key: it still opens item 7 under item 8. */
  val StaleCheckboxHandler = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val nav = LocalNav.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    val first = remember { arrayOfNulls<Route.Profile>(1) }
    if (first[0] == null && route != null) first[0] = route
    var checked by remember(route) { mutableStateOf(false) }
    Column {
      Text("Profile")
      Text(name ?: "Loading…")
      Checkbox(checked = checked, onCheckedChange = { on ->
        checked = on
        if (on) first[0]?.let { nav.navigate(Route.Other(it.id)) }
      })
    }
  }

  /** A `clickable` (a modifier event) with the same mistake. */
  val StaleClickableModifier = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val nav = LocalNav.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.get("/user/${route.id}") }
    val first = remember { arrayOfNulls<Route.Profile>(1) }
    if (first[0] == null && route != null) first[0] = route
    Column(modifier = Modifier.clickable { first[0]?.let { nav.navigate(Route.Other(it.id)) } }.onSizeChanged { }) {
      Text("Profile")
      Text(name ?: "Loading…")
    }
  }

  /** O3: a collector launched into a scope the app's root composition keeps (the guest's own), which is alive after the park. */
  val CollectorInGuestScope = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    val guestScope = LocalGuestScope.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) {
      if (route != null) {
        name = http.get("/user/${route.id}")
        guestScope.launch { MutableSharedFlow<Int>().collect { } }
      }
    }
    Screen(name)
  }

  /** O6: an effect that throws. */
  val EffectThrows = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) {
      if (route != null) {
        name = http.get("/user/${route.id}")
        error("boom: the profile of ${route.id} has no avatar")
      }
    }
    Screen(name)
  }

  /** O8: draws nothing without a route. */
  val EmptyShell = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    if (route != null) {
      val name by produceState<String?>(null, route) { value = http.get("/user/${route.id}") }
      Screen(name)
    }
  }

  /** O4: the fake HTTP answers on a thread of its own. */
  val FetchesOnAnotherThread = kind(KeliverNavDataArrives.Fetch) { route ->
    val http = LocalHttp.current
    var name by remember(route) { mutableStateOf<String?>(null) }
    LaunchedEffect(route) { if (route != null) name = http.getFromAnotherThread("/user/${route.id}") }
    Screen(name)
  }

  /** The animation begins at the wrong phase: at the bind its dots are not the shell's (it was exempted when animated values were). */
  val TimedLoadingStartsAtTheWrongPhase = timedLoading(startPhase = 3, label = "Loading")

  /** A skeleton whose animated text is a different word from the shell's. */
  val TimedLoadingSaysAnotherWord = timedLoading(startPhase = 0, label = "Fetching")

  /** B6: two samples that agree on the tab: the samples do not tell the tab text apart, which differs from the shell's. */
  val TabbedSamplesAgree: KeliverNavKind<Route, Route.Tabbed> = tabbedKind(listOf(Route.Tabbed(1, "posts"), Route.Tabbed(2, "posts")))

  val NoSamples = kind(KeliverNavDataArrives.Fetch, samples = emptyList()) { route -> Screen(route?.id?.toString()) }

  val OneSample = kind(KeliverNavDataArrives.Fetch, samples = listOf(Route.Profile(7))) { route -> Screen(route?.id?.toString()) }
}
