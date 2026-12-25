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
package dev.keliver.compose.core.composeui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.background as guestBackground
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.fillMaxSize as guestFillMaxSize
import dev.keliver.compose.material3.LocalContentColor as GuestLocalContentColor
import dev.keliver.compose.material3.MaterialTheme as GuestTheme
import dev.keliver.compose.material3.Surface as GuestSurface
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.graphics.Color as GuestColor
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
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A theme around the navigation reaches a PREPARED screen (docs/COMPOSE_GENERATOR_DESIGN.md §51): it is composed by a composition of its
 * own, ahead of use, and still reads the scope's values in the guest, and its widgets stand in the scope on the host.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverNavApi::class, ExperimentalKeliverHostFeaturesApi::class, KeliverNavTestingApi::class)
class ThemeScopeEntriesTest {
  private sealed interface Route {
    data object List : Route
    data class Detail(val id: Int) : Route
  }

  @Test fun aPreparedScreenHasTheThemeAroundTheNavigation() = runComposeUiTest {
    val host = KindGuestHost()
    val reads = mutableListOf<GuestColor>()
    var surface by mutableStateOf(GuestColor.Red)
    val kind = KeliverNavKind.simple<Route, Route.Detail>("detail", { it as? Route.Detail }) {
      reads += GuestTheme.colorScheme.surface
      GuestSurface(modifier = GuestModifier.guestFillMaxSize()) {}
    }
    lateinit var nav: KeliverNavController<Route>
    try {
      host.setContent {
        nav = rememberKeliverNavController(Route.List)
        CompositionLocalProvider(
          LocalHostFeatures provides setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2),
          LocalKeliverNavEntryLoopContext provides host::entryContext,
        ) {
          GuestTheme(colorScheme = GuestTheme.colorScheme.copy(surface = surface)) {
            KeliverNavHost(nav, KeliverNavRetention(CoreKeliverNavFrame, 2), { KeliverNavEntryRetention.Retain }, KeliverNavKinds(kind)) { route ->
              if (route is Route.Detail) kind.Destination(route) else GuestSurface(color = GuestColor.White, modifier = GuestModifier.guestFillMaxSize()) {}
            }
            KeliverNavPrepare(nav, kind)
          }
        }
      }
      setContent { Box(Modifier.size(60.dp).testTag("slot")) { host.root.Render(null) } }
      fun sync() = repeat(8) {
        host.settle()
        waitForIdle()
      }
      fun pixel() = onNodeWithTag("slot").captureToImage().toPixelMap()[30, 30]
      sync()
      assertEquals(listOf(GuestColor.Red), reads.distinct(), "the prepared screen's own composition reads the scope's")
      assertEquals(Color.White, pixel(), "the list is shown")
      nav.navigate(Route.Detail(7))
      sync()
      assertEquals(Color.Red, pixel(), "a Surface's default colour in the prepared screen is the scope's")
      surface = GuestColor.Blue
      sync()
      assertEquals(GuestColor.Blue, reads.last(), "a change of the theme reaches it")
      assertEquals(Color.Blue, pixel())
    } finally {
      host.close()
    }
  }

  /** A colour read around the navigation is that one in a prepared screen, in a slot of it, and in a screen that was kept and came back. */
  @Test fun aPreparedAndAKeptScreenDrawWhatWasReadAroundTheNavigation() = runComposeUiTest {
    val host = KindGuestHost()
    var content by mutableStateOf(GuestColor.Green)
    var around = GuestColor.Unspecified
    val kind = KeliverNavKind.simple<Route, Route.Detail>("detail", { it as? Route.Detail }) {
      GuestSurface(contentColor = GuestColor.Black) { GuestBox(GuestModifier.guestFillMaxSize().guestBackground(around)) }
    }
    lateinit var nav: KeliverNavController<Route>
    try {
      host.setContent {
        nav = rememberKeliverNavController(Route.List)
        CompositionLocalProvider(
          LocalHostFeatures provides setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2),
          LocalKeliverNavEntryLoopContext provides host::entryContext,
        ) {
          GuestSurface(contentColor = content) {
            around = GuestLocalContentColor.current
            KeliverNavHost(nav, KeliverNavRetention(CoreKeliverNavFrame, 2), { KeliverNavEntryRetention.Retain }, KeliverNavKinds(kind)) { route ->
              if (route is Route.Detail) {
                kind.Destination(route)
              } else {
                GuestSurface(contentColor = GuestColor.Yellow) { GuestBox(GuestModifier.guestFillMaxSize().guestBackground(around)) }
              }
            }
            KeliverNavPrepare(nav, kind)
          }
        }
      }
      setContent { Box(Modifier.size(60.dp).testTag("slot")) { host.root.Render(null) } }
      fun sync() = repeat(8) {
        host.settle()
        waitForIdle()
      }
      fun pixel() = onNodeWithTag("slot").captureToImage().toPixelMap()[30, 30]
      sync()
      assertEquals(Color.Green, pixel(), "the list")
      nav.navigate(Route.Detail(7))
      sync()
      assertEquals(Color.Green, pixel(), "the screen that was prepared")
      content = GuestColor.Blue
      sync()
      assertEquals(Color.Blue, pixel(), "the colour around the navigation is another one")
      nav.pop()
      sync()
      assertEquals(Color.Blue, pixel(), "the list, which was kept")
    } finally {
      host.close()
    }
  }
}
