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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.material3.Text
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.KeliverNavDataArrives
import dev.keliver.nav.KeliverNavKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A small app for the tests of the tests: a profile screen with a fake HTTP, a fake storage and a fake analytics. */
sealed interface Route {
  data object Home : Route
  data class Profile(val id: Int) : Route
}

val Names = mapOf(7 to "Ada Lovelace", 8 to "Grace Hopper")

class FakeHttp(private val log: KindCallLog) {
  suspend fun get(path: String): String = log.call("http", "GET $path") { Names[path.substringAfterLast('/').toIntOrNull()] ?: "" }
}

class FakeStorage(private val log: KindCallLog) {
  fun read(key: String): String? = log.callNow("storage", "read $key") { Names[key.substringAfterLast('/').toIntOrNull()] }
}

class FakeAnalytics(private val log: KindCallLog) {
  fun event(name: String) = log.callNow("analytics", name) { }
}

val LocalHttp = compositionLocalOf<FakeHttp> { error("no http") }
val LocalStorage = compositionLocalOf<FakeStorage> { error("no storage") }
val LocalAnalytics = compositionLocalOf<FakeAnalytics> { error("no analytics") }
val LocalAppScope = compositionLocalOf<CoroutineScope> { error("no app scope") }

/** The app-global "last viewed" holder some apps keep: the broken kind below shows it in its shell. */
object LastViewed {
  var title by mutableStateOf("")
}

val Samples = listOf(Route.Profile(7), Route.Profile(8))

fun fixtures(strings: (Route.Profile) -> List<String> = { listOfNotNull(Names[it.id]) }): KindFixtures<Route, Route.Profile> = KindFixtures(
  home = Route.Home,
  provide = { env, content ->
    CompositionLocalProvider(
      LocalHttp provides FakeHttp(env.log),
      LocalStorage provides FakeStorage(env.log),
      LocalAnalytics provides FakeAnalytics(env.log),
      LocalAppScope provides env.appScope,
    ) {
      content()
    }
  },
  dataStrings = strings,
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

  val NoSamples = kind(KeliverNavDataArrives.Fetch, samples = emptyList()) { route -> Screen(route?.id?.toString()) }

  val OneSample = kind(KeliverNavDataArrives.Fetch, samples = listOf(Route.Profile(7))) { route -> Screen(route?.id?.toString()) }
}
