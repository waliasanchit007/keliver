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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner

/** One source, run on one side: [native] by Compose itself, or [guest] over its host, with the same steps and the same reading of the screen. */
@OptIn(ExperimentalTestApi::class)
internal class OneSourceRun(val test: ComposeUiTest, private val host: GuestOnHost?, private val input: DirectNavigationEventInput) {
  /** Until neither side changes any more; the guest's answers to the host's events are applied in between. */
  fun settle() {
    repeat(SETTLE_PUMPS) {
      test.waitForIdle()
      host?.pump()
    }
    test.waitForIdle()
  }

  /** Back, as a real window gives it (`WindowsAndDatesTest.pressBack`). */
  fun back() {
    test.runOnIdle { input.backCompleted() }
    settle()
  }

  fun press(button: String) {
    test.onNodeWithText(button).performSemanticsAction(SemanticsActions.OnClick)
    settle()
  }

  /** The semantics of the screen and of every window over it. */
  fun semantics(): String =
    test.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().joinToString("--\n") { SemanticsOracle.describe(it) }
}

private const val SETTLE_PUMPS = 12

/** [steps] on [native], or, where [onGuest], on [guest] over its host. */
@OptIn(ExperimentalTestApi::class)
internal fun runOneSource(
  onGuest: Boolean,
  native: @Composable () -> Unit,
  guest: @Composable () -> Unit,
  steps: OneSourceRun.() -> Unit,
) = runComposeUiTest {
  val input = DirectNavigationEventInput()
  val host = if (onGuest) guestOnHost { guest() } else null
  try {
    setContent {
      val dispatcher = checkNotNull(LocalNavigationEventDispatcherOwner.current).navigationEventDispatcher
      DisposableEffect(dispatcher) {
        dispatcher.addInput(input)
        onDispose { dispatcher.removeInput(input) }
      }
      CorpusTheme { Box(Modifier.fillMaxSize()) { if (host == null) native() else host.root.Render(null) } }
    }
    OneSourceRun(this, host, input).apply {
      settle()
      steps()
    }
  } finally {
    host?.close()
  }
}

/** What [observe] saw on each side: native Compose first, then the guest. */
internal fun <T> bothSides(
  native: @Composable () -> Unit,
  guest: @Composable () -> Unit,
  observe: OneSourceRun.() -> T,
): Pair<T, T> {
  fun on(guestSide: Boolean): T {
    var seen: Result<T>? = null
    runOneSource(guestSide, native, guest) { seen = Result.success(observe()) }
    return checkNotNull(seen).getOrThrow()
  }
  return on(false) to on(true)
}
