/*
 * Copyright (C) 2026 Keliver contributors.
 * Licensed under the Apache License, Version 2.0.
 */
@file:OptIn(ExperimentalKeliverNavApi::class)

package dev.keliver.sample.threeway.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.keliver.compose.BackHandler
import dev.keliver.compose.foundation.background
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.graphics.Color
import dev.keliver.compose.ui.platform.testTag
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavDataArrives
import dev.keliver.nav.KeliverNavDefaults
import dev.keliver.nav.KeliverNavDropReason
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavIdle
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavListener
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.LocalKeliverNavDefaults
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.core.revealsPrepared
import dev.keliver.nav.rememberKeliverNavController
import dev.keliver.sample.threeway.DetailScreen
import dev.keliver.sample.threeway.FetchedDetailScreen
import dev.keliver.sample.threeway.HeavyDetailScreen
import dev.keliver.sample.threeway.ListScreen
import dev.keliver.sample.threeway.LocalDetailHidden
import dev.keliver.sample.threeway.ThreewayStack
import dev.keliver.sample.threeway.data.Item
import dev.keliver.sample.threeway.data.ItemsPage
import dev.keliver.sample.threeway.data.ThreewayApi
import dev.keliver.sample.threeway.data.ThreewayMarks
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** The bench's navigation numbers start here (ThreewayScreens.kt's NAV_BASE, ThreewayActivity's, index.html's). */
private const val NAV_BASE = 100_000

/** The two screens as keliver-nav routes. The detail's route carries its row's item: the data is in the route. */
internal sealed interface BenchRoute {
  data object List : BenchRoute

  /** [nav]: the number of the open (the marks' sequence); the detail takes it from here and reads no counter of the app's. */
  data class Detail(val item: Item, val nav: Int = 0) : BenchRoute
}

/**
 * What the run asks of the app (the experiments `x=…`): which production path the detail takes.
 *
 * | arm | container | kind | tap |
 * |---|---|---|---|
 * | (none) | plain `KeliverNavHost`: only the top screen is composed | no | the guest's click |
 * | `retainhost` | the retained container (`KeliverNavDefaults(CoreKeliverNavFrame)`) | no | the guest's click |
 * | `prepkind` | the same | `DetailKind`, prepared while idle, bound at the tap | the guest's click |
 * | `prepkind,reveal` | the same | the same | `Modifier.revealsPrepared(DetailKind)` on the rows (the host declares `reveal@1`) |
 *
 * `detailfetch` (with any): the detail loads its item by id after the tap, [KeliverNavDataArrives.Fetch]. `heavy`: the
 * heavy detail. `-reveal` alone changes nothing on the guest without `prepkind`.
 */
internal class CoreMode(experiments: Set<String>) {
  val kinds: Boolean = "prepkind" in experiments
  val retained: Boolean = kinds || "retainhost" in experiments
  val reveal: Boolean = kinds && "reveal" in experiments
  val fetch: Boolean = "detailfetch" in experiments

  /**
   * `fresh` (B5): every open meets a freshly PREPARED entry: after each back the popped (parked) entry is discarded and the kind is
   * prepared again, so no open is a parked rebind (a parked entry is what keliver-nav keeps on a pop: the other arms' opens 2..N).
   */
  val fresh: Boolean = kinds && "fresh" in experiments

  /** `idle` (B5, B-3's production row): the preparation gate is [KeliverNavIdle], the host declares `hostSignals@1` and feeds it. */
  val idle: Boolean = kinds && "idle" in experiments
}

/** What the detail kind's content reads: the bench's pieces, which a top-level kind cannot close over. */
private class Env(
  val marks: ThreewayMarks,
  val api: ThreewayApi,
  val fetch: Boolean,
  val back: () -> Unit,
)

private val LocalEnv = staticCompositionLocalOf<Env> { error("no bench environment") }

/** A detail's shell has no item: this is what it draws (empty texts) while it waits. */
private val ShellItem = Item(id = 0, title = "", subtitle = "", amount = "", status = "")

@Composable
private fun DetailContent(route: BenchRoute.Detail?) {
  val env = LocalEnv.current
  // Not a read of the app's open counter: a back changes that, and would recompose the parked detail in its own frame.
  val nav = route?.nav ?: 0
  // A shell (no route) reports nothing: its `composed` is the bind's, with the bound route and the tap's number.
  CompositionLocalProvider(LocalDetailHidden provides (route == null)) {
    // NF5 B5: the destination's root carries a test tag the bench host's decorator turns into its first-draw probe (README section 4).
    // A tag is semantics only: it adds no widget and no work to the app's own code path (the same in every core arm).
    Column(Modifier.fillMaxSize().background(Color.White).testTag("b5.dest")) {
      when {
        env.fetch -> FetchedDetailScreen(route?.item?.id, env.api, nav, env.marks, env.back)
        env.marks.heavyDetail -> HeavyDetailScreen(route?.item ?: ShellItem, nav, env.marks, env.back)
        else -> DetailScreen(route?.item ?: ShellItem, nav, env.marks, env.back)
      }
    }
  }
}

private val ArgumentsKind: KeliverNavKind<BenchRoute, BenchRoute.Detail> = KeliverNavKind.simple<BenchRoute, BenchRoute.Detail>(
  id = "detail",
  match = { it as? BenchRoute.Detail },
  dataArrives = KeliverNavDataArrives.Arguments,
  samples = listOf(BenchRoute.Detail(ShellItem)),
) { route -> DetailContent(route) }

private val FetchKind: KeliverNavKind<BenchRoute, BenchRoute.Detail> = KeliverNavKind.simple<BenchRoute, BenchRoute.Detail>(
  id = "detail",
  match = { it as? BenchRoute.Detail },
  dataArrives = KeliverNavDataArrives.Fetch,
  samples = listOf(BenchRoute.Detail(ShellItem)),
) { route -> DetailContent(route) }

/** The rows' extra modifier: the real tap (`Modifier.revealsPrepared`), or nothing. The stack's other members are not used. */
private class MarkedRows(private val kind: KeliverNavKind<*, *>?) : ThreewayStack {
  @Composable
  override fun Show(keys: List<Any>, next: Any?, onBack: () -> Unit, content: @Composable (Any) -> Unit) = error("MarkedRows draws no stack")

  @Composable
  override fun rowPress(key: Any): Modifier = if (kind == null) Modifier else Modifier.revealsPrepared(kind)
}

/** What keliver-nav's listener counted, since the run began and since the last open's tap. */
internal class KindCounts {
  var parked = 0L
  var disposed = 0L
  var leaked = 0L
  var dropped = 0L
  var droppedAtTap = 0L
  var callsTotal = 0L

  // Since the last open's tap (the calls a preparation made while idle, which the open's numbers carry).
  var calls = 0L
  var callMaxMs = 0L
  var callSumMs = 0L
  var callsOver100 = 0L

  // The calls since the last open's tap, each with its end (wall ms, the guest's Date.now) and its length (ms): the host looks up the
  // frame that held each (B5Probes.kt's CallFrames), so that B1's call + emit is measured on the frame of the call and nowhere else.
  private val callEnds = ArrayList<Long>()
  private val callLens = ArrayList<Long>()

  fun addCall(endWallMs: Long, millis: Long) {
    if (callEnds.size < CALL_SLOTS) {
      callEnds += endWallMs
      callLens += millis
    }
  }

  /**
   * What the kind's entry is, by the listener's events: [NONE], [PARTIAL] (call 0 ran, the content not composed), [COMPLETE]
   * (prepared, not yet bound) or [PARKED] (popped and kept). Read at the open's click: B5's proof of which open it was.
   */
  var state = NONE

  /** Calls over twice the limit (`prepareTooSlow`), and the last one's ms. One alone changes nothing: see [marked]. */
  var tooSlow = 0L
  var tooSlowMs = 0L

  /** How often a kind was marked too slow: from then on it is opened inline for the session. */
  var marked = 0L

  /** [state] at the last open's click, which the back after it reports: whether that back has an entry to park. */
  var atLastTap = NONE

  fun takeCallsInto(marks: ThreewayMarks, seq: Int) {
    atLastTap = state
    marks.mark(seq, "n_atTap", state.toLong())
    marks.mark(seq, "n_tooSlow", tooSlow)
    marks.mark(seq, "n_tooSlowMs", tooSlowMs)
    marks.mark(seq, "n_tooSlowMarked", marked)
    // The click binds a prepared or parked entry, or drops a partial one and composes inline: either way nothing waits any more.
    state = NONE
    marks.mark(seq, "n_prepCalls", calls)
    marks.mark(seq, "n_prepMaxMs", callMaxMs)
    marks.mark(seq, "n_prepSumMs", callSumMs)
    marks.mark(seq, "n_prepOver100", callsOver100)
    for (k in callEnds.indices) {
      marks.mark(seq, "n_pce$k", callEnds[k])
      marks.mark(seq, "n_pcm$k", callLens[k])
    }
    callEnds.clear()
    callLens.clear()
    marks.mark(seq, "n_parked", parked)
    marks.mark(seq, "n_disposed", disposed)
    marks.mark(seq, "n_leaked", leaked)
    marks.mark(seq, "n_dropped", dropped)
    calls = 0
    callMaxMs = 0
    callSumMs = 0
    callsOver100 = 0
  }

  companion object {
    /** The calls one open reports (the host reads the same number: ThreewayActivity's KindCallSlots). */
    const val CALL_SLOTS = 8
    const val NONE = 0
    const val PARTIAL = 1
    const val COMPLETE = 2
    const val PARKED = 3
  }
}

/**
 * The bench's two screens on keliver-nav (the production container), in the arm [mode] says. The list loads its 20 items at
 * start and on the two reload actions; the detail opens from a row (a route, no request) and, with `detailfetch`, loads its
 * item after the tap. Marks and numbering as ThreewayApp's (the same driver reads them).
 *
 * The 'Load 20' action also DROPS the prepared detail (`discard`), and the new page prepares it again: a bench step that
 * taps a row while that preparation runs (B-3) has something to tap into.
 */
@Composable
internal fun CoreThreewayApp(api: ThreewayApi, marks: ThreewayMarks, mode: CoreMode, counts: KindCounts) {
  var page by remember { mutableStateOf<ItemsPage?>(null) }
  var request by remember { mutableStateOf(1) }
  var size by remember { mutableStateOf("small") }
  val nav = remember { mutableStateOf(0) }
  val controller = rememberKeliverNavController<BenchRoute>(BenchRoute.List)
  val scope = androidx.compose.runtime.rememberCoroutineScope()
  val kind = if (mode.fetch) FetchKind else ArgumentsKind

  LaunchedEffect(request) {
    val seq = request
    marks.mark(seq, "request")
    page = api.items(size, seq)
  }

  // `fresh`: bumped after each back, so the kind's KeliverNavPrepare is composed anew and prepares a new entry.
  var prepEpoch by remember { mutableStateOf(0) }

  if (mode.kinds) {
    remember(controller) {
      // B-3's production row: the idle policy (the host's touch signals reach it), the list's data being the `ready`.
      // Without `idle` the default gate is open: a kind is prepared as soon as its data is there.
      if (mode.idle) controller.preparationGate = KeliverNavIdle(ready = { page != null })
      controller.listener = object : KeliverNavListener {
        override fun prepareCall(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long) {
          counts.calls++
          counts.callsTotal++
          counts.callSumMs += millis
          if (millis > counts.callMaxMs) counts.callMaxMs = millis
          if (millis > 100) counts.callsOver100++
          counts.addCall(kotlin.js.Date.now().toLong(), millis)
          // A simple kind has two calls (start, content): the second makes the entry complete.
          counts.state = if (callIndex >= 1) KindCounts.COMPLETE else KindCounts.PARTIAL
        }

        override fun prepareTooSlow(kind: KeliverNavKind<*, *>, callIndex: Int, millis: Long, marked: Boolean) {
          counts.tooSlow++
          counts.tooSlowMs = millis
          if (marked) counts.marked++
        }

        override fun preparedDropped(kind: KeliverNavKind<*, *>, reason: KeliverNavDropReason, callIndex: Int) {
          counts.dropped++
          counts.state = KindCounts.NONE
          if (reason == KeliverNavDropReason.Tap) {
            counts.droppedAtTap++
            // The open in flight (nav was counted at its click) landed in a preparation: B-3's measure that the tap met one.
            marks.mark(NAV_BASE + nav.value, "n_landedInPrep", 1)
          }
        }

        override fun parked(kind: KeliverNavKind<*, *>) {
          counts.parked++
          counts.state = KindCounts.PARKED
        }

        override fun disposed(kind: KeliverNavKind<*, *>, leaked: Boolean) {
          counts.disposed++
          counts.state = KindCounts.NONE
          if (leaked) counts.leaked++
        }
      }
    }
  }

  val frameMark: (Int) -> Unit = { seq ->
    if (marks.frameMarks) scope.launch(start = CoroutineStart.UNDISPATCHED) { androidx.compose.runtime.withFrameNanos { marks.mark(seq, "frame") } }
  }
  val load = { newSize: String ->
    marks.mark(request + 1, "click")
    frameMark(request + 1)
    // The prepared detail is dropped with the old page and prepared again with the new one (B-3's arm).
    if (mode.kinds) controller.discard(kind)
    size = newSize
    request += 1
  }
  val open: (Item) -> Unit = { item ->
    val seq = NAV_BASE + nav.value + 1
    marks.mark(seq, "click")
    if (mode.kinds) counts.takeCallsInto(marks, seq)
    frameMark(seq)
    nav.value += 1
    val droppedBefore = counts.dropped
    controller.navigate(BenchRoute.Detail(item, nav.value))
    // The tap bound the entry that was there: complete or kept, and not dropped on the way, for whatever reason (stage retap's verdict).
    if (mode.kinds) marks.mark(seq, "n_bound", if (counts.atLastTap >= KindCounts.COMPLETE && counts.dropped == droppedBefore) 1 else 0)
  }
  val back: () -> Unit = {
    val seq = NAV_BASE + nav.value + 1
    marks.mark(seq, "click")
    if (mode.kinds) marks.mark(seq, "n_atTapBack", counts.atLastTap.toLong())
    frameMark(seq)
    nav.value += 1
    controller.pop()
    if (mode.fresh) {
      // The pop parked the entry; drop it and prepare the kind again, so the next open binds a fresh preparation.
      controller.discard(kind)
      prepEpoch += 1
    }
  }
  val env = remember(api, marks, mode) { Env(marks, api, mode.fetch, back) }
  val rows = remember(mode) { MarkedRows(if (mode.reveal) kind else null) }

  ReportListComposed(nav, controller, marks)

  val defaults = remember(mode) { if (mode.retained) KeliverNavDefaults(hostFrame = CoreKeliverNavFrame) else null }
  CompositionLocalProvider(LocalKeliverNavDefaults provides defaults, LocalEnv provides env) {
    val content: @Composable (BenchRoute) -> Unit = { route ->
      when (route) {
        BenchRoute.List -> Column(Modifier.fillMaxSize().background(Color.White)) {
          ListScreen(page = page, nav = 0, marks = marks, onLoad = load, onOpen = open, stack = rows)
          // Prepared once the list's data is there; a new page prepares it again (the key).
          val current = page
          if (mode.kinds && current != null) key(current.seq, prepEpoch) { KeliverNavPrepare(controller, kind) }
        }
        is BenchRoute.Detail -> if (mode.kinds) kind.Destination(route) else DetailContent(route)
      }
    }
    if (mode.kinds) {
      // Remembered: a new object each time makes the host compose again whenever this does (each open and back: `canPop`).
      val kinds = remember(kind) { KeliverNavKinds(kind) }
      KeliverNavHost(controller, kinds = kinds, content = content)
    } else {
      KeliverNavHost(controller, content = content)
    }
    // After the host, so that it wins over the host's own pop: the kit's back rows need back()'s marks and counters.
    BackHandler(enabled = controller.canPop) { back() }
  }
}

/**
 * The list is retained under the detail (a container) or recomposed after it (plain host): either way its `composed` for a
 * back is reported here, as ThreewayApp's stack branch does, and ListScreen's own `nav` is 0. A composable of its own, so the
 * bench's own count of steps recomposes this and not the app's root: the kit measures an app, not the kit.
 */
@Composable
private fun ReportListComposed(nav: State<Int>, controller: KeliverNavController<BenchRoute>, marks: ThreewayMarks) {
  val n = nav.value
  DisposableEffect(n) {
    if (n > 0 && controller.current is BenchRoute.List) marks.composed("list", NAV_BASE + n)
    onDispose {}
  }
}
