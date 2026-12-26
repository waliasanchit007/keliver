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
@file:OptIn(ExperimentalTestApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalMap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentComposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.window.Dialog
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.widget.Widget
import dev.keliver.widget.compose.LocalKeliverUriHandler
import dev.keliver.widget.compose.LocalRootObjects
import dev.keliver.widget.compose.RootObjects
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertSame

/**
 * What [ScopedChildren.Render] provides, and where: the root's two locals once at the root and again in a window, nothing in the
 * slots between. And a slot never starts again because its answer changes.
 */
class RootLocalsTest {
  private class Links : UriHandler {
    override fun openUri(uri: String) = Unit
  }

  private class Drawn(private val content: @Composable () -> Unit) : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: KeliverModifier = KeliverModifier
    override val value: @Composable (Modifier) -> Unit = { content() }
  }

  private fun slot(content: @Composable () -> Unit) = ScopedChildren().apply { insert(0, Drawn(content)) }

  @Test fun aSlotInsideTheRootProvidesNothing() = runComposeUiTest {
    var outer: CompositionLocalMap? = null
    var inner: CompositionLocalMap? = null
    val nested = slot { inner = currentComposer.currentCompositionLocalMap }
    val root = slot {
      outer = currentComposer.currentCompositionLocalMap
      nested.Render(null)
    }
    setContent { root.Render(null) }
    waitForIdle()
    assertNotNull(outer)
    assertSame(outer, inner)
  }

  /** A host widget's own window around a slot that nothing marks as a window's. */
  @Test fun aSlotInAnUnmarkedWindowHasTheRootsLinksAndObjects() = runComposeUiTest {
    val links = Links()
    var rootObjects: RootObjects? = null
    var seenObjects: RootObjects? = null
    var seenLinks: UriHandler? = null
    val inTheWindow = slot {
      seenLinks = LocalUriHandler.current
      seenObjects = LocalRootObjects.current
    }
    val root = slot {
      rootObjects = LocalRootObjects.current
      Dialog(onDismissRequest = {}) { inTheWindow.Render(null) }
    }
    setContent { CompositionLocalProvider(LocalUriHandler provides links) { root.Render(null) } }
    waitForIdle()
    assertSame<UriHandler?>(links, seenLinks)
    assertNotNull(rootObjects)
    assertSame(rootObjects, seenObjects)
  }

  /** What one slot's content saw and how often it started; before, during and after a swap: [around] is between the root and the slot, [outside] is the host's handler. */
  private fun keepsItsState(
    seen: List<UriHandler>,
    around: @Composable (Boolean, @Composable () -> Unit) -> Unit = { _, slot -> slot() },
    outside: (Boolean) -> UriHandler,
  ) = runComposeUiTest {
    var swapped by mutableStateOf(false)
    val saw = mutableListOf<UriHandler>()
    var started = 0
    var apart = 0
    val nested = slot {
      remember { started++ }
      val now = LocalUriHandler.current
      if (saw.lastOrNull() !== now) saw += now
      if (LocalKeliverUriHandler.current !== now) apart++
    }
    val root = slot { around(swapped) { nested.Render(null) } }
    setContent { CompositionLocalProvider(LocalUriHandler provides outside(swapped)) { root.Render(null) } }
    waitForIdle()
    swapped = true
    waitForIdle()
    swapped = false
    waitForIdle()
    assertEquals(seen, saw)
    assertEquals(1, started)
    assertEquals(0, apart, "the root's handler and the one in scope are the same in every slot")
  }

  private val first = Links()
  private val second = Links()

  /** The host swaps its link rules while the screen is shown: every slot follows, and none starts again. */
  @Test fun aChangedHandlerReachesASlotThatKeepsItsState() =
    keepsItsState(seen = listOf(first, second, first)) { if (it) second else first }

  /**
   * The same, for a row of a list in a box that measures first: both are compositions of their own, and the box's follows a frame's
   * composition later. The row may not start again, whichever of the two locals it sees first.
   */
  @Test fun aChangedHandlerReachesARowThatKeepsItsState() = keepsItsState(
    seen = listOf(first, second, first),
    around = { _, slot -> BoxWithConstraints { LazyColumn { item { slot() } } } },
  ) { if (it) second else first }

  @Test fun aChangedHandlerReachesAnOpenUnmarkedWindow() = keepsItsState(
    seen = listOf(first, second, first),
    around = { _, slot -> Dialog(onDismissRequest = {}) { slot() } },
  ) { if (it) second else first }

  /** The window's own slot follows too when a slot between it and the root had to put the handler back for a moment. */
  @Test fun aChangedHandlerReachesAWindowBelowARow() {
    val inTheRow = ScopedChildren()
    keepsItsState(
      seen = listOf(first, second, first),
      around = { _, slot ->
        remember { inTheRow.insert(0, Drawn { Dialog(onDismissRequest = {}) { slot() } }) }
        BoxWithConstraints { LazyColumn { item { inTheRow.Render(null) } } }
      },
    ) { if (it) second else first }
  }

  /** A host widget that turns a handler of its own on and off around a slot: the slot has the root's all the time. */
  @Test fun aHandlerToggledInTheMiddleLeavesTheSlotAlone() = keepsItsState(
    seen = listOf(first),
    around = { on, slot -> CompositionLocalProvider(LocalUriHandler provides if (on) second else LocalUriHandler.current, slot) },
  ) { first }
}
