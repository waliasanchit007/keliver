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
@file:OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.lazy.grid.rememberLazyGridState as guestLazyGridState
import dev.keliver.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState as guestLazyStaggeredGridState
import dev.keliver.compose.foundation.pager.rememberPagerState as guestPagerState
import dev.keliver.compose.remote.RemoteObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.async

/**
 * MS4-15: foundation's host-owned state objects, as G2 config: `PagerState`, `LazyGridState` and
 * `LazyStaggeredGridState`. Each is driven both ways (the guest's awaited command reaches the host's real
 * state; the host's move reaches the guest's observed field) and through a process-death restore, on the
 * generated proxy, the generated host registry and [fakeHost]: their widgets (the pagers and the grids)
 * come in MS4-38, so a fake plays the renderer.
 */
class FoundationStatesRemoteTest {
  /** One state class: how to make the guest proxy, draw the real state, and read and move the position. */
  private class Case<G : Any>(
    val make: @Composable () -> G,
    val remote: (G) -> RemoteObject,
    val widget: @Composable (Any) -> Unit,
    /** The observed position field the screen reads. */
    val field: (G) -> Int,
    /** The awaited command that moves to a position. */
    val command: suspend (G, Int) -> Unit,
    val hostPosition: (Any) -> Int,
    /** A move that is the host's own (the user's scroll). */
    val hostMove: (Any, Int) -> Unit,
    val hostTarget: Int,
    val guestTarget: Int,
    /** The factory argument the saved state carries the position in. */
    val restoreKey: String,
  )

  private val pager = Case(
    make = { guestPagerState(pageCount = { 5 }) },
    remote = { it.remote },
    widget = { s -> HorizontalPager(s as PagerState, Modifier.size(100.dp)) { Box(Modifier.fillMaxSize()) } },
    field = { it.currentPage },
    command = { g, p -> g.scrollToPage(p) },
    hostPosition = { (it as PagerState).currentPage },
    hostMove = { s, p -> (s as PagerState).requestScrollToPage(p) },
    hostTarget = 3,
    guestTarget = 1,
    restoreKey = "initialPage",
  )

  private val grid = Case(
    make = { guestLazyGridState() },
    remote = { it.remote },
    widget = { s ->
      LazyVerticalGrid(GridCells.Fixed(2), Modifier.size(200.dp), state = s as LazyGridState) {
        items(200) { Box(Modifier.height(50.dp)) }
      }
    },
    field = { it.firstVisibleItemIndex },
    command = { g, i -> g.scrollToItem(i) },
    hostPosition = { (it as LazyGridState).firstVisibleItemIndex },
    hostMove = { s, i -> (s as LazyGridState).requestScrollToItem(i) },
    hostTarget = 40,
    guestTarget = 20,
    restoreKey = "initialFirstVisibleItemIndex",
  )

  private val staggered = Case(
    make = { guestLazyStaggeredGridState() },
    remote = { it.remote },
    widget = { s ->
      LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2), Modifier.size(200.dp), state = s as LazyStaggeredGridState) {
        items(200) { Box(Modifier.height(50.dp)) }
      }
    },
    field = { it.firstVisibleItemIndex },
    command = { g, i -> g.scrollToItem(i) },
    hostPosition = { (it as LazyStaggeredGridState).firstVisibleItemIndex },
    hostMove = { s, i -> (s as LazyStaggeredGridState).requestScrollToItem(i) },
    hostTarget = 40,
    guestTarget = 20,
    restoreKey = "initialFirstVisibleItemIndex",
  )

  private fun ComposeUiTest.idle() {
    repeat(3) {
      Snapshot.sendApplyNotifications()
      waitForIdle()
    }
  }

  private fun ComposeUiTest.until(what: String, done: () -> Boolean) {
    repeat(300) {
      if (done()) return
      idle()
    }
    assertTrue(done(), what)
  }

  /** A run of one case: the proxy and the real state, once composed. */
  private class Run<G : Any> {
    lateinit var proxy: G
    var real: Any? = null
  }

  private fun <G : Any> ComposeUiTest.start(case: Case<G>, run: Run<G>, registry: SaveableStateRegistry? = null) {
    fakeHost(
      registry = registry,
      make = { case.make().also { run.proxy = it } },
      remoteOf = case.remote,
      widget = { s ->
        run.real = s
        case.widget(s)
      },
    )
  }

  private fun <G : Any> roundTrips(case: Case<G>) = runComposeUiTest {
    val run = Run<G>()
    start(case, run)
    idle()
    // Host to guest: a field is observed from its first read; then the host's own move reaches the guest.
    assertEquals(0, case.field(run.proxy), "before the host's first report the field reads its initial value")
    until("the field is observed") { case.remote(run.proxy).wire.observed.isNotEmpty() }
    case.hostMove(run.real!!, case.hostTarget)
    until("the host's move reaches the guest") { case.field(run.proxy) == case.hostTarget }
    assertEquals(case.hostTarget, case.hostPosition(run.real!!))
    // Guest to host: an awaited command returns when the host's call returned.
    val call = GlobalScope.async(Dispatchers.Unconfined) { case.command(run.proxy, case.guestTarget) }
    until("the command returned") { call.isCompleted }
    call.getCompleted()
    assertEquals(case.guestTarget, case.hostPosition(run.real!!), "the command ran on the host's real state")
    assertTrue(case.remote(run.proxy).wire.commands.isEmpty(), "an acknowledged command left the wire")
    until("and the guest's field follows") { case.field(run.proxy) == case.guestTarget }
  }

  private fun <G : Any> restores(case: Case<G>) {
    var saved: Map<String, List<Any?>> = emptyMap()
    runComposeUiTest {
      val registry = SaveableStateRegistry(null) { true }
      val run = Run<G>()
      start(case, run, registry)
      idle()
      // The screen reads nothing: the host reports the position once the state has been still.
      case.hostMove(run.real!!, case.hostTarget)
      idle()
      mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
      until("the position settled into the saved state") { "\"${case.restoreKey}\":${case.hostTarget}" in registry.performSave().toString() }
      saved = registry.performSave()
    }
    // A new process: a new guest from what was saved, and a new host state made from its arguments.
    runComposeUiTest {
      val run = Run<G>()
      start(case, run, SaveableStateRegistry(saved) { true })
      assertEquals(case.hostTarget, case.field(run.proxy), "the field reads the restored position before the host's first report")
      idle()
      until("the host's state is created on the restored position") { run.real != null && case.hostPosition(run.real!!) == case.hostTarget }
    }
  }

  /** H2: a position read for the first time in an event handler (`onClick = { next(currentPage + 1) }`) is the host's, not the seed. */
  private fun <G : Any> firstReadInAClick(case: Case<G>) = runComposeUiTest {
    val run = Run<G>()
    start(case, run)
    idle()
    case.hostMove(run.real!!, case.hostTarget)
    until("the host moved") { case.hostPosition(run.real!!) == case.hostTarget }
    // Still for a moment: the host reports the restorable field settled, which also sets the guest's field.
    idle()
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    repeat(5) { idle() }
    assertEquals(case.hostTarget, case.field(run.proxy), "the first read of the field, outside composition, is the host's position")
  }

  @Test fun pagerFirstReadInAClickSeesTheHostsPage() = firstReadInAClick(pager)

  @Test fun lazyGridFirstReadInAClickSeesTheHostsPosition() = firstReadInAClick(grid)

  @Test fun pagerStateRoundTripsBothWays() = roundTrips(pager)

  @Test fun lazyGridStateRoundTripsBothWays() = roundTrips(grid)

  @Test fun lazyStaggeredGridStateRoundTripsBothWays() = roundTrips(staggered)

  @Test fun pagerStateRestoresAfterProcessDeath() = restores(pager)

  @Test fun lazyGridStateRestoresAfterProcessDeath() = restores(grid)

  @Test fun lazyStaggeredGridStateRestoresAfterProcessDeath() = restores(staggered)
}
