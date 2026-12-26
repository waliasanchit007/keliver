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
@file:OptIn(ExperimentalTestApi::class, ExperimentalKeliverBackApi::class, RedwoodCodegenApi::class)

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
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.composeui.CoveredBack
import dev.keliver.ui.BackGestureEvent
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * An app shown inside a host widget of another app's screen, while that screen is covered and after, on iOS's back ([BackCallbacks]): its
 * dispatcher is the same for the app inside and the screen on show, so only the gate keeps the swipe from the app that is not seen.
 */
class CoveredAppBackTest {
  private val log = mutableListOf<String>()
  private val swipe = BackCallbacks {}
  private val app = FakeApp("inner", log)
  private var outer by mutableStateOf(false)
  private var inner by mutableStateOf(false)
  private val event = BackGestureEvent(progress = 0.5f, swipeEdge = BackGestureEvent.EDGE_LEFT)

  @Composable
  private fun App(app: FakeApp, backEnabled: Boolean = true) {
    TreehouseContent(
      treehouseApp = app,
      widgetSystem = NoWidgets,
      contentSource = { error("the fake content never asks for a UI") },
      backEnabled = backEnabled,
    )
  }

  /** The screen on show registered its back before the app inside did. */
  private fun ComposeUiTest.show(content: @Composable () -> Unit) {
    swipe.addCallback(GuestBackHandler("on show", enabled = true, log, gestures = true))
    setContent { CompositionLocalProvider(LocalDesktopBackDispatcher provides swipe, content = content) }
    waitForIdle()
    register()
  }

  private fun register() {
    for (view in app.boundViews.keys) {
      view.onBackPressedDispatcher.addCallback(GuestBackHandler("inner", enabled = true, log, gestures = true))
    }
  }

  private fun ComposeUiTest.back() {
    runOnIdle { swipe.back() }
  }

  private fun ComposeUiTest.cover(now: Boolean) {
    outer = now
    waitForIdle()
  }

  @Test fun aCoveredAppTakesNoBackUntilItIsOnShowAgain() = runComposeUiTest {
    show { CoveredBack(outer) { App(app) } }
    back()
    cover(true)
    back()
    cover(false)
    back()
    assertEquals(listOf("inner", "on show", "inner"), log)
    assertEquals(1, app.viewportsAtBind.size, "the app does not start again")
  }

  @Test fun anAppFirstComposedWhileCovered() = runComposeUiTest {
    outer = true
    show { CoveredBack(outer) { App(app) } }
    back()
    cover(false)
    back()
    assertEquals(listOf("on show", "inner"), log)
  }

  /** The app is on show only when nothing around it is covered. */
  @Test fun coversInsideEachOther() = runComposeUiTest {
    show { CoveredBack(outer) { CoveredBack(inner) { App(app) } } }
    for ((o, i) in listOf(true to false, true to true, false to true, false to false)) {
      inner = i
      cover(o)
      back()
    }
    assertEquals(listOf("on show", "on show", "on show", "inner"), log)
  }

  /** The app around it takes no back (it waits beneath another one): nor does the app in its widget. */
  @Test fun anAppInAnAppWithoutBack() = runComposeUiTest {
    val around = FakeApp("around", log)
    show { App(around, backEnabled = !outer) }
    runOnIdle {
      @Suppress("UNCHECKED_CAST")
      (around.boundViews.keys.single().children as Widget.Children<@Composable (Modifier) -> Unit>).insert(0, AppWidget())
    }
    waitForIdle()
    register()
    back()
    cover(true)
    back()
    cover(false)
    back()
    assertEquals(listOf("inner", "on show", "inner"), log)
  }

  /** The app hears one end of the swipe it followed; what is left of it belongs to the screen on show. */
  @Test fun coveredWhileASwipeIsUnderWay() = runComposeUiTest {
    show { CoveredBack(outer) { App(app) } }
    runOnIdle {
      swipe.started(event)
      swipe.progressed(event)
    }
    cover(true)
    runOnIdle { swipe.progressed(event) }
    back()
    assertEquals(listOf("inner started", "inner at 0.5", "inner cancelled", "on show"), log)
    log.clear()
    runOnIdle {
      swipe.started(event)
      swipe.cancelled()
    }
    assertEquals(listOf("on show started", "on show cancelled"), log)
  }

  private inner class AppWidget : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: RedwoodModifier = RedwoodModifier
    override val value: @Composable (Modifier) -> Unit = { App(app) }
  }
}
