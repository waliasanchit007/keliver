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

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.BackHandler
import dev.keliver.compose.LocalOnBackPressedDispatcher
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** System back with no `BackHandler` of the app's: [KeliverNavHost] pops, as Navigation's `NavHost` does. */
@OptIn(ExperimentalKeliverNavApi::class)
class KeliverNavHostDefaultBackTest {
  private sealed interface Route {
    data object Home : Route
    data class Detail(val id: Int) : Route
  }

  private object NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
  }

  private object PlainFrame : KeliverNavFrame {
    @Composable
    override fun Stack(content: @Composable () -> Unit) = content()

    @Composable
    override fun Entry(visible: Boolean, content: @Composable () -> Unit) = content()
  }

  /** Newest enabled callback first, as Android's dispatcher. */
  private class Dispatcher : OnBackPressedDispatcher {
    private val callbacks = mutableListOf<OnBackPressedCallback>()

    override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable {
      callbacks += onBackPressedCallback
      return object : Cancellable {
        override fun cancel() {
          callbacks -= onBackPressedCallback
        }
      }
    }

    /** False: no callback takes the press, so the platform does (the activity closes). */
    fun press(): Boolean {
      val callback = callbacks.lastOrNull { it.isEnabled } ?: return false
      callback.handleOnBackPressed()
      return true
    }
  }

  private class Harness(val scope: TestScope) {
    val dispatcher = Dispatcher()
    private val clock = BroadcastFrameClock()
    private val recomposer = Recomposer(scope.coroutineContext + clock)
    private val composition = Composition(NoNodes, recomposer)
    private var frame = 0L

    init {
      scope.backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
    }

    fun setContent(content: @Composable () -> Unit) {
      composition.setContent {
        CompositionLocalProvider(LocalOnBackPressedDispatcher provides dispatcher, content = content)
      }
      settle()
    }

    fun settle() {
      repeat(10) {
        Snapshot.sendApplyNotifications()
        scope.runCurrent()
        frame += 16_000_000L
        clock.sendFrame(frame)
        scope.runCurrent()
      }
    }

    fun press(): Boolean = dispatcher.press().also { settle() }

    fun close() {
      composition.dispose()
      recomposer.cancel()
    }
  }

  private val home = listOf<Route>(Route.Home)

  private fun popsOneScreenPerPressAndLeavesTheRoot(retention: KeliverNavRetention?) = runTest {
    val harness = Harness(this)
    val nav = KeliverNavController<Route>(Route.Home)
    harness.setContent { KeliverNavHost(nav, retention) {} }
    assertFalse(harness.press(), "at the root the press is the platform's")

    nav.navigate(Route.Detail(1))
    nav.navigate(Route.Detail(2))
    harness.settle()
    assertEquals(true, harness.press())
    assertEquals(listOf(Route.Home, Route.Detail(1)), nav.backstack)
    assertEquals(true, harness.press())
    assertEquals(home, nav.backstack)
    assertFalse(harness.press())
    harness.close()
  }

  @Test
  fun backPopsByDefault() = popsOneScreenPerPressAndLeavesTheRoot(null)

  @Test
  fun backPopsByDefaultOnARetainedStack() =
    popsOneScreenPerPressAndLeavesTheRoot(KeliverNavRetention(PlainFrame, 2))

  @Test
  fun aBackHandlerInAScreenWins() = runTest {
    val harness = Harness(this)
    val nav = KeliverNavController<Route>(Route.Home)
    var dirty by mutableStateOf(false)
    var asked = 0
    harness.setContent {
      KeliverNavHost(nav, KeliverNavRetention(PlainFrame, 2)) { route ->
        if (route is Route.Detail) BackHandler(enabled = dirty) { asked++ }
      }
    }
    nav.navigate(Route.Detail(1))
    harness.settle()
    // Enabled after the screen was composed, as "discard changes?" is.
    dirty = true
    harness.settle()
    harness.press()
    assertEquals(1, asked)
    assertEquals(listOf(Route.Home, Route.Detail(1)), nav.backstack)

    dirty = false
    harness.settle()
    harness.press()
    assertEquals(home, nav.backstack)
    harness.close()
  }

  @Test
  fun theAppsOwnHandlerBesideTheHostPopsOnce() = runTest {
    val harness = Harness(this)
    val nav = KeliverNavController<Route>(Route.Home)
    var appHandled = 0
    harness.setContent {
      KeliverNavHost(nav) {}
      // What apps wrote before the host popped by itself: written after the host, it takes the press.
      BackHandler(enabled = nav.canPop) {
        appHandled++
        nav.pop()
      }
    }
    nav.navigate(Route.Detail(1))
    nav.navigate(Route.Detail(2))
    harness.settle()
    harness.press()
    assertEquals(1, appHandled)
    assertEquals(listOf(Route.Home, Route.Detail(1)), nav.backstack, "one press, one pop")
    harness.close()
  }

  @Test
  fun aNestedHostPopsBeforeItsParent() = runTest {
    val harness = Harness(this)
    val outer = KeliverNavController<Route>(Route.Home)
    val inner = KeliverNavController<Route>(Route.Home)
    harness.setContent {
      KeliverNavHost(outer, KeliverNavRetention(PlainFrame, 2)) { route ->
        if (route is Route.Detail) KeliverNavHost(inner) {}
      }
    }
    outer.navigate(Route.Detail(1))
    harness.settle()
    inner.navigate(Route.Detail(2))
    harness.settle()

    harness.press()
    assertEquals(home, inner.backstack)
    assertEquals(listOf(Route.Home, Route.Detail(1)), outer.backstack)
    harness.press()
    assertEquals(home, outer.backstack)
    harness.close()
  }
}
