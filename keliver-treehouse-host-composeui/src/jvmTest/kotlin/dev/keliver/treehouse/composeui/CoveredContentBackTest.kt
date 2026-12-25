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
package dev.keliver.treehouse.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.Widget
import dev.keliver.widget.compose.LocalContentShown
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A whole app that is composed but not on show (`backEnabled = false`, or inside content that is not shown): a widget's own back handler on
 * the platform's dispatcher, as Material's in an open drawer, takes no back either.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverBackApi::class, KeliverFrameWidgetApi::class)
class CoveredContentBackTest {
  private val platform = FakePlatformBackDispatcher()
  private val log = mutableListOf<String>()
  private val input = DirectNavigationEventInput()
  private val root = object : NavigationEventDispatcherOwner {
    override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(input) }
  }
  private var backEnabled by mutableStateOf(true)
  private var shown by mutableStateOf(true)

  @Composable
  private fun Handler(name: String) {
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = { log += name })
  }

  private inner class Child : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: RedwoodModifier = RedwoodModifier
    override val value: @Composable (Modifier) -> Unit = { Handler("widget") }
  }

  private fun ComposeUiTest.show() {
    val app = FakeApp("guest", platform.received)
    setContent {
      CompositionLocalProvider(
        LocalDesktopBackDispatcher provides platform,
        LocalNavigationEventDispatcherOwner provides root,
        LocalContentShown provides shown,
      ) {
        Handler("host")
        TreehouseContent(
          treehouseApp = app,
          widgetSystem = NoWidgets,
          contentSource = { error("the fake content never asks for a UI") },
          backEnabled = backEnabled,
        )
      }
    }
    waitForIdle()
    for (view in app.boundViews.keys) {
      @Suppress("UNCHECKED_CAST")
      (view.children as Widget.Children<@Composable (Modifier) -> Unit>).insert(0, Child())
    }
    waitForIdle()
  }

  private fun ComposeUiTest.back() {
    runOnIdle { input.backCompleted() }
    waitForIdle()
  }

  @Test fun anAppWithoutBackTakesNoneInItsWidgets() = runComposeUiTest {
    show()
    back()
    backEnabled = false
    back()
    backEnabled = true
    back()
    assertEquals(listOf("widget", "host", "widget"), log)
  }

  @Test fun anAppInContentThatIsNotShownTakesNoneInItsWidgets() = runComposeUiTest {
    show()
    back()
    shown = false
    back()
    shown = true
    back()
    assertEquals(listOf("widget", "host", "widget"), log)
  }
}
