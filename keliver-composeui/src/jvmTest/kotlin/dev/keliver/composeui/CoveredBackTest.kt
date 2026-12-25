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
@file:OptIn(ExperimentalTestApi::class, RedwoodCodegenApi::class)

package dev.keliver.composeui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.window.Dialog
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import dev.keliver.RedwoodCodegenApi
import kotlin.test.Test
import kotlin.test.assertEquals

/** [CoveredBack] on the navigation event dispatcher: iOS's, the desktop's and the web's, and that of newer Android activities. */
class CoveredBackTest {
  private val log = mutableListOf<String>()
  private val input = DirectNavigationEventInput()
  private val root = object : NavigationEventDispatcherOwner {
    override val navigationEventDispatcher = NavigationEventDispatcher().also { it.addInput(input) }
  }
  private var covered by mutableStateOf(false)
  private var composed = 0

  @Composable
  private fun Handler(name: String, enabled: Boolean = true) {
    SideEffect { composed++ }
    NavigationBackHandler(
      state = rememberNavigationEventState(NavigationEventInfo.None),
      isBackEnabled = enabled,
      onBackCancelled = { log += "$name cancelled" },
      onBackCompleted = { log += name },
    )
  }

  private fun ComposeUiTest.back() {
    runOnIdle { input.backCompleted() }
    waitForIdle()
  }

  private fun ComposeUiTest.cover(now: Boolean) {
    runOnIdle { covered = now }
    waitForIdle()
  }

  private fun ComposeUiTest.show(after: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    setContent {
      CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides root) {
        Handler("on show")
        CoveredBack(covered, content)
        after()
      }
    }
    waitForIdle()
  }

  /** Turned off and on where they are: a newer handler outside stays the newer one, and nothing is composed again. */
  @Test fun theHandlersKeepTheirOrderAmongAllOthers() = runComposeUiTest {
    var newer by mutableStateOf(true)
    show(after = { Handler("newer", newer) }) {
      Handler("outer")
      Handler("inner")
    }
    val before = composed
    back()
    cover(true)
    back()
    cover(false)
    back()
    assertEquals(listOf("newer", "newer", "newer"), log)
    assertEquals(before, composed, "nothing is composed again")
    log.clear()
    runOnIdle { newer = false }
    back()
    cover(true)
    back()
    cover(false)
    back()
    assertEquals(listOf("inner", "on show", "inner"), log)
  }

  @Test fun contentThatStartsCovered() = runComposeUiTest {
    covered = true
    show { Handler("inner") }
    back()
    cover(false)
    back()
    assertEquals(listOf("on show", "inner"), log)
  }

  /** Content inside covered content is covered, whatever it says of itself. */
  @Test fun coveredInCoveredContent() = runComposeUiTest {
    covered = true
    show { CoveredBack(covered = false) { Handler("inner") } }
    back()
    cover(false)
    back()
    assertEquals(listOf("on show", "inner"), log)
  }

  /** The gesture ends, either way, with the handler it began with; the backs after it are the screen's on show, then the content's again. */
  @Test fun coveredInTheMiddleOfAGesture() = runComposeUiTest {
    show { Handler("inner") }
    for ((ended, end) in listOf<Pair<String, () -> Unit>>("inner" to input::backCompleted, "inner cancelled" to input::backCancelled)) {
      log.clear()
      runOnIdle {
        input.backStarted(NavigationEvent())
        input.backProgressed(NavigationEvent(progress = 0.5f))
      }
      cover(true)
      assertEquals(emptyList(), log)
      runOnIdle(end)
      waitForIdle()
      back()
      cover(false)
      back()
      assertEquals(listOf(ended, "on show", "inner"), log)
    }
  }

  /** The windows here listen on the scene's dispatcher, and get [CoveredBack]'s child of it: a handler inside one still comes first. */
  @Test fun aHandlerInADialogComesBeforeItsDismissal() = runComposeUiTest {
    var enabled by mutableStateOf(true)
    show { Dialog(onDismissRequest = { log += "dismiss" }) { Handler("inside", enabled) } }
    back()
    runOnIdle { enabled = false }
    back()
    assertEquals(listOf("inside", "dismiss"), log)
  }

  /** The platform may dispose its dispatcher before the content leaves. */
  @Test fun coveredAfterTheDispatcherAroundIsDisposed() = runComposeUiTest {
    var there by mutableStateOf(true)
    show { if (there) Handler("inner") }
    runOnIdle { there = false }
    waitForIdle()
    runOnIdle { root.navigationEventDispatcher.dispose() }
    cover(true)
    cover(false)
  }

  @Test fun withoutADispatcher() = runComposeUiTest {
    var owners: Any? = "not composed"
    val none = (LocalNavigationEventDispatcherOwner provides root).nullableLocal()
    setContent {
      CompositionLocalProvider(none provides null) { CoveredBack(covered) { owners = LocalNavigationEventDispatcherOwner.current } }
    }
    cover(true)
    assertEquals(null, owners)
  }
}
