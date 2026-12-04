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
package dev.keliver.compose.gatea.composeui.b1

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.gatea.composeui.HostBackDispatcher
import dev.keliver.compose.gatea.composeui.ScopedChildren
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.nf5.b1.B1Env
import dev.keliver.nf5.b1.B1Kind
import dev.keliver.nf5.b1.B1Nav
import dev.keliver.nf5.b1.B1Stack
import dev.keliver.nf5.b1.RevealsPrepared
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.widget.Widget

/** The platform's back dispatcher: the newest enabled callback takes a press; none, and the activity does. */
internal class FakeBackDispatcher : HostBackDispatcher {
  val callbacks = mutableListOf<OnBackPressedCallback>()
  var activityBacks = 0

  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
    callbacks += onBackPressedCallback
    return object : Cancellable {
      override fun cancel() {
        callbacks.remove(onBackPressedCallback)
      }
    }
  }

  override fun onBackPressed() {
    val callback = callbacks.lastOrNull { it.isEnabled }
    if (callback != null) callback.handleOnBackPressed() else activityBacks++
  }
}

/**
 * The guest's `BackHandler`s on the host: each is a host callback, enabled as the guest last
 * reported, whose press reaches the guest as a task (asynchronously, as through Treehouse).
 */
internal class GuestBackBridge(private val host: FakeBackDispatcher) : OnBackPressedDispatcher {
  lateinit var guest: B1Guest
  var guestBacks = 0

  override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
    val proxy = object : OnBackPressedCallback(onBackPressedCallback.isEnabled) {
      override fun handleOnBackPressed() {
        guestBacks++
        guest.postTask { onBackPressedCallback.handleOnBackPressed() }
      }
    }
    val previous = onBackPressedCallback.enabledChangedCallback
    onBackPressedCallback.enabledChangedCallback = {
      previous?.invoke()
      proxy.isEnabled = onBackPressedCallback.isEnabled
    }
    val registration = host.addCallback(proxy)
    return object : Cancellable {
      override fun cancel() = registration.cancel()
    }
  }
}

internal sealed interface Route {
  data object List : Route
  data class Detail(val id: Int) : Route
  data object DetailShell : Route
  data object Login : Route
  data object LoginShell : Route
}

internal val DetailKind = B1Kind<Route>("detail", Route.DetailShell)
internal val LoginKind = B1Kind<Route>("login", Route.LoginShell, revealable = false)

/** What the host draws in a frame: the container's drawn entry, whether inert, and its texts. */
internal data class Drawn(val id: String?, val inert: Boolean, val texts: List<String>) {
  fun has(text: String) = texts.any { text in it }
  override fun toString() = "$id${if (inert) " (inert)" else ""} $texts"
}

/**
 * NF5 B1's scripted app on the spike's stack: a list whose rows reveal the detail kind, a detail
 * (its shell is its loading UI) with a "Pay" button, and a login. Host frames are the test's main
 * clock (stopped: each [hostFrame] is one frame); the guest runs only when a test says so.
 */
@OptIn(ExperimentalTestApi::class)
internal class B1Fixture(
  val test: ComposeUiTest,
  /** The login is a rebindable kind (its own entry, parked at a cancel) rather than composed fresh. */
  loginRebindable: Boolean = false,
) {
  val dispatcher = FakeBackDispatcher()
  val host = B1Host { test.mainClock.currentTime }
  private val bridge = GuestBackBridge(dispatcher)
  val guest = B1Guest(b1GateA(host), bridge)
  val nav = B1Nav<Route>(Route.List) { route ->
    when (route) {
      is Route.Detail, Route.DetailShell -> DetailKind
      Route.Login, Route.LoginShell -> if (loginRebindable) LoginKind else null
      Route.List -> null
    }
  }
  val pays = mutableListOf<Int?>()
  var ticker by mutableIntStateOf(0)

  /** Detail data loads: each item's load completes only when the test says ([loads]). */
  val loads = mutableMapOf<Int, kotlinx.coroutines.CompletableDeferred<String>>()
  var loadStarts = mutableListOf<Int>()

  /** Recreates the host's view (activity recreation): a new composition with a new dispatcher. */
  var view by mutableIntStateOf(0)
  var viewDispatcher: HostBackDispatcher = dispatcher
  var attached by mutableStateOf(true)

  init {
    bridge.guest = guest
    host.guest = guest
    guest.sink = host::onEvent
    guest.setContent {
      B1Stack(nav, B1Env(loopScope = guest::loopScope, effects = guest.tasks, sliced = true)) { Screen(it) }
    }
    test.mainClock.autoAdvance = false
    test.setContent {
      key(view) {
        CompositionLocalProvider(LocalB1Dispatcher provides viewDispatcher) {
          if (attached) guest.root.Render(null)
        }
      }
    }
    settle()
  }

  @Composable
  private fun Screen(route: Route) {
    when (route) {
      Route.List -> Column {
        Text("ticker $ticker")
        for (i in 1..3) {
          RevealsPrepared(DetailKind) { Text("row $i", Modifier.clickable { nav.navigate(Route.Detail(i)) }) }
        }
        RevealsPrepared(DetailKind) { Text("row login", Modifier.clickable { nav.navigate(Route.Login) }) }
        RevealsPrepared(DetailKind) { Text("row noop", Modifier.clickable { }) }
        Text("plain 2", Modifier.clickable { nav.navigate(Route.Detail(2)) })
      }
      is Route.Detail -> Detail(route.id)
      Route.DetailShell -> Detail(null)
      Route.Login -> Text("Login screen")
      Route.LoginShell -> Text("Login shell")
    }
  }

  /** The detail: ONE layout, whose loading state (id or data null) is its shell (M7). */
  @Composable
  private fun Detail(id: Int?) {
    val data = if (id != null) {
      produceState<String?>(null, id) {
        loadStarts += id
        value = loads.getOrPut(id) { kotlinx.coroutines.CompletableDeferred() }.await()
      }.value
    } else {
      null
    }
    Column {
      Text(if (id == null) "Order …" else "Order $id")
      Text(data ?: "loading")
      Text("Pay", Modifier.clickable { pays += id })
    }
  }

  // The guest.

  /** One guest frame on [clock], its batch applied on the host, the reveal resolved; true if a batch. */
  fun guestStep(clock: BroadcastFrameClock = guest.clock): Boolean {
    val had = guest.pump(clock)
    host.resolve()
    return had
  }

  fun guestSettle() {
    repeat(20) {
      val a = guestStep(guest.clock)
      val b = if (guest.splitClocks) guestStep(guest.subClock) else false
      if (!a && !b && guest.tasks.isEmpty && !guest.clock.hasAwaiters) return
    }
  }

  /** The guest runs its queued tasks (events) without a frame. */
  fun guestTasks() = guest.runTasks()

  /** Prepares the detail kind's shell (B3's idle policy would) and completes its slices. */
  fun prepare() {
    guest.postTask { nav.prepare(DetailKind) }
    guestSettle()
    while (!nav.slice { false }) Unit
    guestSettle()
    hostFrame()
  }

  fun load(id: Int, value: String) {
    loads.getOrPut(id) { kotlinx.coroutines.CompletableDeferred() }.complete(value)
    guestSettle()
  }

  // The host.

  fun hostFrame(): Drawn {
    test.mainClock.advanceTimeByFrame()
    host.resolve()
    return drawn()
  }

  fun hostFrames(ms: Long): List<Drawn> {
    val frames = mutableListOf<Drawn>()
    val end = test.mainClock.currentTime + ms
    while (test.mainClock.currentTime < end) frames += hostFrame()
    return frames
  }

  fun settle() {
    guestSettle()
    hostFrame()
    hostFrame()
  }

  /** A tap on the node showing [text] (a click: down and up, no frame between). */
  fun tap(text: String) {
    test.onNodeWithText(text).performTouchInput {
      down(center)
      up()
    }
  }

  fun back() = dispatcher.onBackPressed()

  fun drawn(): Drawn {
    val c = host.container ?: return Drawn(null, false, emptyList())
    val (entry, inert) = c.displayedWithInert()
    return Drawn(entry?.id, inert, entry?.let { textsUnder(it) }.orEmpty())
  }

  /** Every text the guest's widgets under [widget] carry (the host's drawn tree). */
  fun textsUnder(widget: Widget<*>): List<String> {
    val out = mutableListOf<String>()
    fun visit(w: Widget<*>) {
      var cls: Class<*>? = w.javaClass
      while (cls != null) {
        for (f in cls.declaredFields) {
          f.isAccessible = true
          when (val v = f.get(w)) {
            is ScopedChildren -> v.widgets.forEach(::visit)
            is String -> if (f.name == "p_text") out += v
          }
        }
        cls = cls.superclass
      }
    }
    visit(widget)
    return out
  }

  fun guestStack() = nav.stack.map { it.route }

  fun close() {
    guest.close()
  }
}
