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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, ExperimentalKeliverNavApi::class, KeliverNavTestingApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.focusable
import dev.keliver.compose.foundation.gestures.Orientation
import dev.keliver.compose.foundation.gestures.draggable
import dev.keliver.compose.foundation.gestures.rememberDraggableState
import dev.keliver.compose.foundation.interaction.MutableInteractionSource
import dev.keliver.compose.foundation.interaction.collectIsPressedAsState
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.padding
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.material3.Text
import dev.keliver.compose.ui.Modifier
import dev.keliver.compose.ui.focus.FocusRequester
import dev.keliver.compose.ui.focus.focusRequester
import dev.keliver.compose.ui.unit.dp
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavEntryRetention
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.nav.KeliverNavTestingApi
import dev.keliver.nav.LocalKeliverNavEntryLoopContext
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.rememberKeliverNavController
import dev.keliver.protocol.Create
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A widget whose chain changes KIND while it lives (plain, clickable, with an interaction source, …): `rememberModifierEvents` takes
 * a short path for a plain or clickable chain and composes for the others, and a change of path must neither make the
 * widget again, nor lose what its content remembers, nor lose a click.
 */
class ChangingChainTest {
  private enum class Chain { Plain, Click, ClickWithSource, ClickAndFocus, Drag }

  /** Changes between a chain of the short path and one of the long, and between two of each. */
  private val changes = listOf(
    Chain.Click,
    Chain.ClickWithSource,
    Chain.Plain,
    Chain.ClickAndFocus,
    Chain.Click,
    Chain.Drag,
    Chain.ClickWithSource,
    Chain.ClickAndFocus,
    Chain.Plain,
    Chain.Drag,
    Chain.Plain,
  )

  /** The widget: a row whose chain is [chain]. */
  private class Subject {
    var chain by mutableStateOf(Chain.Plain)
    var clicks = 0
    var remembered = 0
    private val source = MutableInteractionSource()
    private val requester = FocusRequester()

    @Composable
    fun Content(modifier: Modifier = Modifier) {
      val pressed by source.collectIsPressedAsState()
      val drag = Modifier.draggable(rememberDraggableState { }, Orientation.Horizontal)
      val own = when (chain) {
        Chain.Plain -> Modifier.padding(4.dp)
        Chain.Click -> Modifier.clickable { clicks++ }
        Chain.ClickWithSource -> Modifier.clickable(interactionSource = source, indication = null) { clicks++ }
        Chain.ClickAndFocus -> Modifier.focusRequester(requester).focusable().clickable { clicks++ }
        Chain.Drag -> drag
      }
      Row(modifier then own) {
        remember { remembered++ }
        Text(if (pressed) "pressed" else "subject")
      }
    }
  }

  private fun ComposeUiTest.sync(host: KindGuestHost) {
    repeat(6) {
      host.pump()
      waitForIdle()
      host.entryClocks.toList().forEach {
        host.pump(it)
        waitForIdle()
      }
    }
  }

  private fun ComposeUiTest.start(content: @Composable () -> Unit): KindGuestHost {
    val host = KindGuestHost()
    val features = setOf(
      KeliverHostFeatures.FOCUS_1,
      KeliverHostFeatures.NAV_RETAINED_CONTAINER_1,
      KeliverHostFeatures.NAV_RETAINED_CONTAINER_2,
    )
    host.setContent {
      CompositionLocalProvider(
        LocalHostFeatures provides features,
        LocalKeliverNavEntryLoopContext provides host::entryContext,
        content = content,
      )
    }
    setContent { host.root.Render(null) }
    sync(host)
    return host
  }

  /** Every change of chain, and a click after each when the widget is [shown]: nothing is made again, no click is lost. */
  private fun ComposeUiTest.change(host: KindGuestHost, subject: Subject, shown: Boolean = true) {
    val built = host.batches.size
    for (next in changes) {
      val before = subject.clicks
      subject.chain = next
      sync(host)
      if (shown) {
        onNodeWithText("subject").performClick()
        sync(host)
        val expected = if (next == Chain.Plain || next == Chain.Drag) 0 else 1
        assertEquals(expected, subject.clicks - before, "the click after the change to $next")
      }
    }
    assertEquals(emptyList(), host.batches.drop(built).flatten().filterIsInstance<Create>(), "no widget is made again")
    assertEquals(1, subject.remembered, "its content keeps its state")
  }

  /** It is also the widget that watches the composition's channels. */
  @Test fun theFirstWidgetOfAComposition() = runComposeUiTest {
    val subject = Subject()
    val host = start { subject.Content() }
    change(host, subject)
    host.close()
  }

  @Test fun aWidgetInALazyItem() = runComposeUiTest {
    val subject = Subject()
    val host = start {
      Column {
        Text("above")
        LazyColumn {
          item { Text("first item") }
          item { subject.Content() }
        }
      }
    }
    change(host, subject)
    host.close()
  }

  private sealed interface Route {
    data object List : Route
    data object Detail : Route
  }

  private lateinit var nav: KeliverNavController<Route>

  /** The list is an ordinary entry, kept while the detail covers it; the detail is a kind: prepared, in a composition of its own. */
  @Composable
  private fun Screens(list: @Composable () -> Unit, detail: @Composable () -> Unit) {
    nav = rememberKeliverNavController(Route.List)
    val kind = remember { KeliverNavKind.simple<Route, Route.Detail>("detail", { it as? Route.Detail }) { detail() } }
    KeliverNavHost(nav, KeliverNavRetention(CoreKeliverNavFrame, 2), { KeliverNavEntryRetention.Retain }, KeliverNavKinds(kind)) { route ->
      if (route is Route.Detail) kind.Destination(route) else list()
    }
    KeliverNavPrepare(nav, kind)
  }

  @Test fun aWidgetInAKeptEntry() = runComposeUiTest {
    val subject = Subject()
    val host = start { Screens(list = { subject.Content() }, detail = { Text("detail") }) }
    nav.navigate(Route.Detail)
    sync(host)
    change(host, subject, shown = false)
    nav.pop()
    sync(host)
    change(host, subject)
    host.close()
  }

  @Test fun aWidgetInAPreparedEntryWithItsOwnComposition() = runComposeUiTest {
    val subject = Subject()
    val host = start { Screens(list = { Text("list") }, detail = { subject.Content() }) }
    assertEquals(1, subject.remembered, "prepared")
    change(host, subject, shown = false)
    nav.navigate(Route.Detail)
    sync(host)
    change(host, subject)
    host.close()
  }
}
