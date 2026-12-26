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

package dev.keliver.composeui

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler as AndroidBackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import dev.keliver.Modifier as RedwoodModifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.BackHandler
import dev.keliver.compose.RedwoodComposeNode
import dev.keliver.widget.Widget
import dev.keliver.widget.WidgetFactoryOwner
import dev.keliver.widget.WidgetSystem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** [RedwoodContent] inside a host widget of a screen, while that screen is covered and after, on Android's own dispatcher. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class CoveredRedwoodContentTest {
  @get:Rule
  val rule = createAndroidComposeRule<ComponentActivity>()

  private val log = mutableListOf<String>()
  private var starts = 0
  private var covered by mutableStateOf(false)
  private var innerEnabled by mutableStateOf(true)
  private var widgetEnabled by mutableStateOf(false)
  private val widgets = Widgets()

  // One object for every composition: another lambda would be another content.
  private val content: @Composable () -> Unit = {
    DisposableEffect(Unit) {
      starts++
      onDispose { log += "disposed" }
    }
    BackHandler { log += "outer" }
    BackHandler(innerEnabled) { log += "inner" }
    RedwoodComposeNode<Widgets, HandlerWidget, @Composable (Modifier) -> Unit>({ HandlerWidget() }, {}, {})
  }

  /** The content comes once the activity has started: until then androidx holds its own handlers back, and they would be the newer ones. */
  private fun show() {
    var there by mutableStateOf(false)
    rule.setContent {
      AndroidBackHandler { log += "on show" }
      if (there) CoveredBack(covered) { RedwoodContent(widgets, content = content) }
    }
    rule.runOnIdle { there = true }
    rule.waitForIdle()
  }

  private fun cover(now: Boolean) {
    rule.runOnIdle { covered = now }
    rule.waitForIdle()
  }

  private fun back() {
    rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
    rule.waitForIdle()
  }

  @Test fun contentFirstComposedWhileCoveredGetsBackOnceItIsOnShow() {
    covered = true
    show()
    back()
    cover(false)
    back()
    assertEquals(listOf("on show", "inner"), log)
    assertEquals(1, starts)
  }

  @Test fun contentThatIsCoveredLaterTakesNoBackUntilItIsOnShowAgain() {
    show()
    back()
    cover(true)
    back()
    cover(false)
    back()
    assertEquals(listOf("inner", "on show", "inner"), log)
    assertEquals(1, starts)
  }

  /** What the content disables meanwhile stays disabled, and its handlers keep their order. */
  @Test fun aHandlerThatChangesWhileItsScreenIsCovered() {
    show()
    cover(true)
    rule.runOnIdle { innerEnabled = false }
    back()
    cover(false)
    back()
    rule.runOnIdle { innerEnabled = true }
    rule.waitForIdle()
    back()
    assertEquals(listOf("on show", "outer", "inner"), log)
  }

  /** A widget's own handler (Material's open drawer) comes before the content's, whenever the screen was covered. */
  @Test fun aWidgetsHandlerStaysAboveTheContents() {
    show()
    rule.runOnIdle { widgetEnabled = true }
    back()
    cover(true)
    back()
    cover(false)
    back()
    rule.runOnIdle { widgetEnabled = false }
    back()
    assertEquals(listOf("widget", "on show", "widget", "inner"), log)
  }

  /** The gesture that began on the content is over; its end is the back of the screen on show. */
  @Test fun coveredInTheMiddleOfAGesture() {
    show()
    val dispatcher = rule.activity.onBackPressedDispatcher
    rule.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
    cover(true)
    back()
    cover(false)
    back()
    assertEquals(listOf("on show", "inner"), log)
  }

  private class Widgets :
    WidgetSystem<@Composable (Modifier) -> Unit>,
    WidgetFactoryOwner<@Composable (Modifier) -> Unit> {
    override fun apply(value: @Composable (Modifier) -> Unit, element: RedwoodModifier.UnscopedElement) = Unit
  }

  private inner class HandlerWidget : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: RedwoodModifier = RedwoodModifier
    override val value: @Composable (Modifier) -> Unit = { AndroidBackHandler(widgetEnabled) { log += "widget" } }
  }
}
