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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.gatea.composeui.HostBackDispatcher
import dev.keliver.compose.gatea.composeui.ScopedChildren
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.nf5.b1.B1Env
import dev.keliver.nf5.b1.B1Kind
import dev.keliver.nf5.b1.B1Nav
import dev.keliver.nf5.b1.B1Stack
import dev.keliver.nf5.b1.RevealsPrepared
import dev.keliver.nf5.b1.Section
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
  /** NF5 B1 sections: the detail is a chrome plus two [Section]s, each its own composition. */
  private val sectioned: Boolean = false,
  /**
   * NF5 B1 list kind (SECTIONS.md, "The list kind"): with [sectioned], the detail's chrome is only the
   * skeleton, one placeholder per section and nothing else: the frame (the fixed labels, the bound
   * title, the action) is section 0, the rows are sections 1..[rowSections].
   */
  private val listKind: Boolean = false,
  /** The list kind's row sections after the frame (section 0): 1 is the 24-order matrix, 2 a wider run. */
  private val rowSections: Int = 1,
  /** NF5 B1 lazy creation: a section's composition is created at its own call (B1Env.lazySections). */
  private val lazySections: Boolean = false,
) {
  val dispatcher = FakeBackDispatcher()
  val host = B1Host { test.mainClock.currentTime }
  val bridge = GuestBackBridge(dispatcher)
  private val loginRebindable = loginRebindable

  /** The guest's controller (a new one at each code swap). */
  var nav: B1Nav<Route> = newNav()
    private set
  private val guestState = mutableStateOf<B1Guest?>(null)

  /** The guest (a new one at each code swap): the host renders its root. */
  val guest: B1Guest get() = guestState.value!!
  val pays = mutableListOf<Int?>()
  val buys = mutableListOf<Int?>()
  var trailing = 0
  var leakStarts = 0
  var ticker by mutableIntStateOf(0)

  /** Detail data loads: each item's load completes only when the test says ([loads]). */
  val loads = mutableMapOf<Int, kotlinx.coroutines.CompletableDeferred<String>>()
  var loadStarts = mutableListOf<Int>()

  /** Recreates the host's view (activity recreation): a new composition with a new dispatcher. */
  var view by mutableIntStateOf(0)
  var viewDispatcher: HostBackDispatcher = dispatcher
  var attached by mutableStateOf(true)

  init {
    guestState.value = startGuest()
    test.mainClock.autoAdvance = false
    test.setContent {
      key(view) {
        CompositionLocalProvider(LocalB1Dispatcher provides viewDispatcher) {
          if (attached) guestState.value?.root?.Render(null)
        }
      }
    }
    settle()
  }

  private fun newNav() = B1Nav<Route>(Route.List) { route ->
    when (route) {
      is Route.Detail, Route.DetailShell -> DetailKind
      Route.Login, Route.LoginShell -> if (loginRebindable) LoginKind else null
      Route.List -> null
    }
  }

  private fun startGuest(): B1Guest {
    val g = B1Guest(b1GateA(host), bridge)
    bridge.guest = g
    host.guest = g
    g.sink = host::onEvent
    val n = nav
    g.setContent {
      B1Stack(n, B1Env(loopScope = g::loopScope, effects = g.tasks, sliced = true, lazySections = lazySections)) { Screen(n, it) }
    }
    return g
  }

  /** A code swap: the host's reveal state reset (M6, H2), the old guest closed, new code on the list. */
  fun swapCode() {
    host.reset()
    guest.close()
    nav = newNav()
    guestState.value = startGuest()
  }

  /** The guest killed (a crash): the content is unbound, the host's reveal state reset. */
  fun killGuest() {
    host.reset()
    guest.close()
    attached = false
  }

  @Composable
  private fun Screen(nav: B1Nav<Route>, route: Route) {
    when (route) {
      Route.List -> Column {
        Text("ticker $ticker")
        for (i in 1..3) {
          RevealsPrepared(DetailKind) { Text("row $i", Modifier.clickable { nav.navigate(Route.Detail(i)) }) }
        }
        RevealsPrepared(DetailKind) { Text("row login", Modifier.clickable { nav.navigate(Route.Login) }) }
        RevealsPrepared(DetailKind) { Text("row noop", Modifier.clickable { }) }
        RevealsPrepared(DetailKind) { Text("row disabled", Modifier.clickable(enabled = false) { nav.navigate(Route.Detail(5)) }) }
        RevealsPrepared(DetailKind) {
          // The row is the target; its trailing button's own click is not (M3).
          Row(Modifier.clickable { nav.navigate(Route.Detail(4)) }) {
            Text("row 4")
            Text("trailing", Modifier.clickable { trailing++ })
          }
        }
        Text("plain 2", Modifier.clickable { nav.navigate(Route.Detail(2)) })
      }
      // One call site for the shell and every item (M7): a bind updates the same nodes and effects.
      is Route.Detail, Route.DetailShell ->
        if (sectioned && listKind) {
          DetailListKind((route as? Route.Detail)?.id)
        } else if (sectioned) {
          DetailSectioned(nav, (route as? Route.Detail)?.id)
        } else {
          Detail(nav, (route as? Route.Detail)?.id)
        }
      Route.Login -> Text("Login screen")
      Route.LoginShell -> Text("Login shell")
    }
  }

  /** The detail starts an effect keyed on nothing (it outlives a park: the park check disposes the entry). */
  var leakyDetail = false

  /** The detail reads the nav's stack depth in its composition (the recompose-when-read hazard, 3.7). */
  var detailReadsStack = false

  /** The detail: ONE layout, whose loading state (id or data null) is its shell (M7). */
  @Composable
  private fun Detail(nav: B1Nav<Route>, id: Int?) {
    if (leakyDetail) {
      LaunchedEffect(Unit) {
        leakStarts++
        kotlinx.coroutines.awaitCancellation()
      }
    }
    val data = if (id != null) {
      produceState<String?>(null, id) {
        loadStarts += id
        value = loads.getOrPut(id) { kotlinx.coroutines.CompletableDeferred() }.await()
      }.value
    } else {
      null
    }
    // "Buy" reads the id through a State (the app's workaround for B1's stale-lambda finding);
    // "Pay" captures it, as most code would.
    val currentId by rememberUpdatedState(id)
    Column {
      if (detailReadsStack) Text("depth ${nav.stack.size}")
      Text(if (id == null) "Order …" else "Order $id")
      Text(data ?: "loading")
      Text("Pay", Modifier.clickable { pays += id })
      Text("Buy", Modifier.clickable { buys += currentId })
    }
  }

  // NF5 B1 sections: the heavy detail's stand-in, a chrome and two sections.

  /** Each composition's body ran: `chrome:<id>` and `s<k>:<id>` (id null for the shell), in order. */
  val composed = mutableListOf<String>()

  /** Effects started, in order: `chrome`, `s0`, `s1` (a LaunchedEffect(Unit) in each, held until the bind). */
  val effectStarts = mutableListOf<String>()

  /** Data loads started per section: `s<k>:<id>`; each completes only when the test says ([loadSection]). */
  val sectionStarts = mutableListOf<String>()
  private val sectionLoads = mutableMapOf<String, kotlinx.coroutines.CompletableDeferred<String>>()

  /** A section starts an effect keyed on nothing (it outlives a park: the park check disposes the entry). */
  var leakySection: Int? = null

  /** The sections' load effect is composed for the unbound key too (it then relaunches, held, at every park). */
  var relaunchAtPark = false

  /** A third Section that appears only for an item (after the bind): a data-dependent branch (SECTIONS.md, "A late section"). */
  var lateSection = false

  /** Section 0's content captures the CHROME's `id` instead of deriving from the route it is given (the route rule's hazard). */
  var captureChromeId = false

  /**
   * The detail as a chrome (the fixed label "Summary", the bound "Order n", the action "Pay") and two
   * sections, each with a fixed title, a bound data line and a bound line. The sections take the
   * route they are given (the stale-lambda rule): they never read the chrome's `id`.
   */
  @Composable
  private fun DetailSectioned(nav: B1Nav<Route>, id: Int?) {
    composed += "chrome:$id"
    LaunchedEffect(Unit) { effectStarts += "chrome" }
    Column {
      Text("Summary")
      Text(if (id == null) "Order …" else "Order $id")
      Section(0) { route -> SectionBody(0, if (captureChromeId) id else (route as? Route.Detail)?.id) }
      Section(1) { route -> SectionBody(1, (route as? Route.Detail)?.id) }
      if (lateSection && id != null) Section(2) { route -> SectionBody(2, (route as? Route.Detail)?.id) }
      Text("Pay", Modifier.clickable { pays += id })
    }
  }

  /**
   * The list kind's skeleton chrome (SECTIONS.md, "The list kind"): the entry's own composition holds the
   * Column and the placeholders and NOTHING else, not a fixed label, not the bound title. Section 0 is
   * the list's frame (the fixed "Summary" header, the bound "Order n", the action "Pay": everything the
   * detail's chrome holds in [DetailSectioned]), the others are groups of rows. The same texts as
   * [DetailSectioned] so that the sections' tests run on both; `id` is the chrome's own and only the
   * hazard ([captureChromeId]) reads it.
   */
  @Composable
  private fun DetailListKind(id: Int?) {
    composed += "chrome:$id"
    LaunchedEffect(Unit) { effectStarts += "chrome" }
    Column {
      Section(0) { route ->
        val routeId = (route as? Route.Detail)?.id
        Column {
          Text("Summary")
          Text(if (routeId == null) "Order …" else "Order $routeId")
          Text("Pay", Modifier.clickable { pays += routeId })
          SectionBody(0, if (captureChromeId) id else routeId)
        }
      }
      for (k in 1..rowSections) Section(k) { route -> SectionBody(k, (route as? Route.Detail)?.id) }
      if (lateSection && id != null) Section(rowSections + 1) { route -> SectionBody(rowSections + 1, (route as? Route.Detail)?.id) }
    }
  }

  @Composable
  private fun SectionBody(k: Int, id: Int?) {
    composed += "s$k:$id"
    LaunchedEffect(Unit) { effectStarts += "s$k" }
    if (leakySection == k) {
      LaunchedEffect(Unit) { kotlinx.coroutines.awaitCancellation() }
    }
    // As the plain Detail does: the load exists only for an item. An effect keyed on the route that
    // relaunches for the UNBOUND key at the park would be a (held, unstarted) active coroutine that
    // the park check counts as alive ([relaunchAtPark], the B1 finding in SECTIONS.md).
    val data = if (id != null || relaunchAtPark) {
      produceState<String?>(null, id) {
        if (id != null) {
          sectionStarts += "s$k:$id"
          value = sectionLoads.getOrPut("s$k:$id") { kotlinx.coroutines.CompletableDeferred() }.await()
        }
      }.value
    } else {
      null
    }
    Column {
      Text("Part $k")
      Text(data ?: "loading $k")
      Text(if (id == null) "line $k …" else "line $k of $id")
    }
  }

  fun loadSection(k: Int, id: Int, value: String) {
    sectionLoads.getOrPut("s$k:$id") { kotlinx.coroutines.CompletableDeferred() }.complete(value)
    guestSettle()
  }

  /** The host widgets under the entry [id], in tree order (node identities). */
  fun widgetsOf(id: String): List<Widget<*>> = allWidgetsUnder(host.container!!.entry(id)!!)

  /** The texts of the entry [id], in tree order. */
  fun textsOf(id: String): List<String> = textsUnder(host.container!!.entry(id)!!)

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
      val c = guest.clocks.toList().map { guestStep(it) }.any { it }
      if (!a && !b && !c && guest.tasks.isEmpty && !guest.clock.hasAwaiters && !(guest.splitClocks && guest.subClock.hasAwaiters) &&
        guest.clocks.none { it.hasAwaiters }
      ) {
        return
      }
    }
  }

  /** The guest runs its queued tasks (events) without a frame. */
  fun guestTasks() = guest.runTasks()

  /** Prepares the detail kind's shell (B3's idle policy would) and completes its slices. */
  fun prepare() {
    guest.guestTask { nav.prepare(DetailKind) }
    guestSettle()
    completeSlices()
    guestSettle()
    hostFrame()
  }

  /** Composes what is left of the Prepared entry being sliced, slice by slice. */
  fun completeSlices() {
    do {
      val done = nav.slice { false }
    } while (!done)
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

  /** The host's clock at the last [tap] (the reveal's time base in the timed tests). */
  var tapAt = 0L

  fun sinceTap(): Long = test.mainClock.currentTime - tapAt

  /** Host frames until [ms] after the last tap; the guest does not run. */
  fun framesUntil(ms: Long): List<Drawn> {
    val frames = mutableListOf<Drawn>()
    while (sinceTap() < ms) frames += hostFrame()
    return frames
  }

  /** A tap on the node showing [text] (a click: down and up, no frame between). */
  fun tap(text: String) {
    tapAt = test.mainClock.currentTime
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
