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
@file:OptIn(ExperimentalMaterial3Api::class, RedwoodCodegenApi::class)

package dev.keliver.composeui

import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.SearchBar
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.LifecycleOwner
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import androidx.navigationevent.setViewTreeNavigationEventDispatcherOwner
import dev.keliver.RedwoodCodegenApi
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** [CoveredBack] on Android's own back dispatcher, with Material's real drawer and search bar in the content that is covered. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class CoveredBackAndroidTest {
  @get:Rule
  val rule = createAndroidComposeRule<ComponentActivity>()

  private val log = mutableListOf<String>()
  private var covered by mutableStateOf(false)
  private val dispatcher get() = rule.activity.onBackPressedDispatcher

  private fun back() {
    rule.runOnIdle { dispatcher.onBackPressed() }
    rule.waitForIdle()
  }

  private fun cover(now: Boolean) {
    rule.runOnIdle { covered = now }
    rule.waitForIdle()
  }

  /** The handler of the screen on show is older than those of [content]. */
  private fun show(content: @Composable () -> Unit) {
    rule.setContent {
      BackHandler { log += "on show" }
      CoveredBack(covered, content)
    }
    rule.waitForIdle()
  }

  @Test fun aCoveredDrawerStaysOpenAndTakesTheBackOnceItIsOnShowAgain() {
    val drawer = DrawerState(DrawerValue.Open)
    show {
      ModalNavigationDrawer(drawerState = drawer, drawerContent = { ModalDrawerSheet(drawer) { Text("sheet") } }) { Text("page") }
    }
    cover(true)
    back()
    assertEquals(listOf("on show"), log)
    assertEquals(DrawerValue.Open, drawer.currentValue)
    cover(false)
    back()
    assertEquals(DrawerValue.Closed, drawer.currentValue)
    assertEquals(listOf("on show"), log)
    back()
    assertEquals(listOf("on show", "on show"), log)
  }

  @Test fun aCoveredSearchBarStaysExpanded() {
    var expanded by mutableStateOf(true)
    show {
      SearchBar(inputField = { Text("query") }, expanded = expanded, onExpandedChange = { expanded = it }) { Text("results") }
    }
    cover(true)
    back()
    assertEquals(listOf("on show"), log)
    assertEquals(true, expanded)
    cover(false)
    back()
    assertEquals(listOf("on show"), log)
    assertEquals(false, expanded)
  }

  /** The handlers of the content keep their order among themselves, and nothing else in it is composed again. */
  @Test fun theContentIsNeitherComposedAgainNorDisposed() {
    var composed = 0
    var disposed = 0
    show {
      BackHandler { log += "outer" }
      BackHandler { log += "inner" }
      Beside(onCompose = { composed++ }, onLeave = { disposed++ })
    }
    back()
    cover(true)
    back()
    cover(false)
    back()
    assertEquals(listOf("inner", "on show", "inner"), log)
    assertEquals(1, composed)
    assertEquals(0, disposed)
  }

  /** Covered from its first composition, as a prepared screen is. */
  @Test fun contentThatStartsCovered() {
    covered = true
    show { BackHandler { log += "inner" } }
    back()
    cover(false)
    back()
    assertEquals(listOf("on show", "inner"), log)
  }

  /** A back pressed in the newest dialog: Android sends it to the dialog's own dispatcher. */
  private fun backInDialog() {
    rule.runOnIdle { (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed() }
    rule.waitForIdle()
  }

  /** An app widget's own dialog is a window with a dispatcher of its own: a handler inside it is there, before its dismissal. */
  @Test fun aHandlerInADialogTakesTheDialogsBack() {
    show {
      CoveredBack(covered = false) {
        Dialog(onDismissRequest = { log += "dismiss" }) {
          BackHandler { log += "inside" }
          Text("dialog")
        }
      }
    }
    backInDialog()
    assertEquals(listOf("inside"), log)
    // Covered and on show again, with the dialog still open.
    cover(true)
    cover(false)
    backInDialog()
    assertEquals(listOf("inside", "inside"), log)
  }

  /** Activity 1.12 and later: the activity's view and each dialog's have a navigation event dispatcher, set by hand here. */
  @Test fun aDialogKeepsItsOwnNavigationEventDispatcher() {
    class Window : NavigationEventDispatcherOwner {
      val input = DirectNavigationEventInput()
      override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(input) }
    }

    val activity = Window()
    val dialog = Window()

    @Composable fun Handler(name: String) =
      NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = { log += name })
    rule.runOnUiThread { rule.activity.window.decorView.setViewTreeNavigationEventDispatcherOwner(activity) }
    rule.setContent {
      Handler("on show")
      CoveredBack(covered) {
        CoveredBack(covered = false) {
          Handler("inner")
          Dialog(onDismissRequest = {}) {
            val view = LocalView.current
            remember(view) { view.apply { setViewTreeNavigationEventDispatcherOwner(dialog) } }
            Handler("inside")
          }
        }
      }
    }
    rule.waitForIdle()
    for (now in listOf(false, true, false)) {
      cover(now)
      rule.runOnIdle { activity.input.backCompleted() }
      rule.runOnIdle { dialog.input.backCompleted() }
    }
    assertEquals(listOf("inner", "inside", "on show", "inside", "inner", "inside"), log)
  }

  /** A screen that says it is on show, inside one that is covered. */
  @Test fun coveredInCoveredContent() {
    covered = true
    show { CoveredBack(covered = false) { BackHandler { log += "inner" } } }
    back()
    cover(false)
    back()
    assertEquals(listOf("on show", "inner"), log)
  }

  /** An app that embeds Keliver and provides an owner of its own: the content stays on it. */
  @Test fun anOwnerThatIsProvidedExplicitly() {
    val own = object : OnBackPressedDispatcherOwner, LifecycleOwner by rule.activity {
      override val onBackPressedDispatcher = OnBackPressedDispatcher()
    }
    rule.setContent {
      CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides own) {
        BackHandler { log += "on show" }
        CoveredBack(covered) { BackHandler { log += "inner" } }
      }
    }
    rule.waitForIdle()
    for (now in listOf(false, true, false)) {
      cover(now)
      rule.runOnIdle { own.onBackPressedDispatcher.onBackPressed() }
    }
    assertEquals(listOf("inner", "on show", "inner"), log)
  }

  /** The gesture is cancelled for the handler that followed it, and the next back goes to the screen on show. */
  @Test fun coveredInTheMiddleOfAGesture() {
    show {
      PredictiveBackHandler { progress ->
        try {
          progress.collect { log += "at ${it.progress}" }
          log += "inner"
        } catch (e: CancellationException) {
          log += "cancelled"
          throw e
        }
      }
    }
    rule.runOnIdle { dispatcher.dispatchOnBackStarted(BackEventCompat(0f, 0f, 0f, BackEventCompat.EDGE_LEFT)) }
    rule.runOnIdle { dispatcher.dispatchOnBackProgressed(BackEventCompat(9f, 0f, 0.5f, BackEventCompat.EDGE_LEFT)) }
    rule.waitForIdle()
    assertEquals("at 0.5", log.last())
    cover(true)
    assertEquals("cancelled", log.last())
    log.clear()
    back()
    assertEquals(listOf("on show"), log)
  }
}

@Composable
private fun Beside(onCompose: () -> Unit, onLeave: () -> Unit) {
  SideEffect(onCompose)
  val leave by rememberUpdatedState(onLeave)
  DisposableEffect(Unit) { onDispose { leave() } }
}
