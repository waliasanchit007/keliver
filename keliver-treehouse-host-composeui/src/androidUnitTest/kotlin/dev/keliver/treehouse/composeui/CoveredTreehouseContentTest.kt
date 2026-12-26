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
@file:OptIn(RedwoodCodegenApi::class)

package dev.keliver.treehouse.composeui

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import app.cash.zipline.Zipline
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.composeui.CoveredBack
import dev.keliver.treehouse.AppService
import dev.keliver.treehouse.Content
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseContentSource
import dev.keliver.treehouse.TreehouseDispatchers
import dev.keliver.treehouse.TreehouseView
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An app shown inside a host widget of another app's screen, while that screen is covered and after, on Android's own dispatcher. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class CoveredTreehouseContentTest {
  @get:Rule
  val rule = createAndroidComposeRule<ComponentActivity>()

  private val log = mutableListOf<String>()
  private var covered by mutableStateOf(false)
  private var widgetEnabled by mutableStateOf(true)
  private val app = InnerApp()

  private fun show() {
    rule.setContent {
      BackHandler { log += "on show" }
      CoveredBack(covered) {
        TreehouseContent(app, InnerWidgets, contentSource = { error("the fake content never asks for a UI") })
      }
    }
    rule.waitForIdle()
    rule.runOnIdle { app.view!!.onBackPressedDispatcher.addCallback(Handler("guest")) }
  }

  private fun cover(now: Boolean) {
    rule.runOnIdle { covered = now }
    rule.waitForIdle()
  }

  private fun back() {
    rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
    rule.waitForIdle()
  }

  @Test fun aGuestFirstComposedWhileCoveredGetsBackOnceItIsOnShow() {
    covered = true
    show()
    back()
    cover(false)
    back()
    assertEquals(listOf("on show", "guest"), log)
    assertEquals(1, app.binds)
  }

  @Test fun aGuestThatIsCoveredLaterTakesNoBackUntilItIsOnShowAgain() {
    show()
    back()
    cover(true)
    back()
    cover(false)
    back()
    assertEquals(listOf("guest", "on show", "guest"), log)
    assertEquals(1, app.binds)
  }

  /** A host widget's own handler (Material's open drawer) comes before the guest's, whenever the app was covered. */
  @Test fun aWidgetsHandlerStaysAboveTheGuestsWhenTheAppIsShownAgain() {
    show()
    showWidget()
    backToWidgetThenGuest()
    cover(true)
    back()
    cover(false)
    backToWidgetThenGuest()
    assertEquals(listOf("widget", "guest", "on show", "widget", "guest"), log)
  }

  @Test fun aWidgetsHandlerStaysAboveTheGuestsInAnAppFirstComposedWhileCovered() {
    covered = true
    show()
    showWidget()
    back()
    cover(false)
    backToWidgetThenGuest()
    assertEquals(listOf("on show", "widget", "guest"), log)
  }

  /** The guest's changes put a widget with an enabled handler into the app, after the guest registered its own. */
  private fun showWidget() {
    @Suppress("UNCHECKED_CAST")
    rule.runOnIdle { (app.view!!.children as Widget.Children<@Composable (Modifier) -> Unit>).insert(0, HandlerWidget()) }
    rule.waitForIdle()
  }

  private fun backToWidgetThenGuest() {
    back()
    rule.runOnIdle { widgetEnabled = false }
    back()
    rule.runOnIdle { widgetEnabled = true }
    rule.waitForIdle()
  }

  private inner class HandlerWidget : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: RedwoodModifier = RedwoodModifier
    override val value: @Composable (Modifier) -> Unit = { BackHandler(widgetEnabled) { log += "widget" } }
  }

  private inner class Handler(private val name: String) : OnBackPressedCallback(true) {
    override fun handleOnBackPressed() {
      log += name
    }
  }
}

private object InnerWidgets : WidgetSystem<@Composable (Modifier) -> Unit> {
  override fun apply(value: @Composable (Modifier) -> Unit, element: RedwoodModifier.UnscopedElement) = Unit
}

private class InnerApp : TreehouseApp<AppService>() {
  var view: TreehouseView<*>? = null
  var binds = 0

  override val name = "inner"
  override val dispatchers: TreehouseDispatchers get() = error("unused")
  override val zipline: StateFlow<Zipline?> = MutableStateFlow(null)

  override fun createContent(source: TreehouseContentSource<AppService>): Content = object : Content {
    override val state = MutableStateFlow(Content.State(loadCount = 0, attached = false, deliveredChangeCount = 0))

    override fun preload(onBackPressedDispatcher: OnBackPressedDispatcher, uiConfiguration: StateFlow<UiConfiguration>) = Unit

    override fun bind(view: TreehouseView<*>) {
      this@InnerApp.view = view
      binds++
    }

    override fun unbind() = Unit
  }

  override fun start() = Unit
  override fun stop() = Unit
  override fun restart() = Unit
  override fun close() = Unit
}
