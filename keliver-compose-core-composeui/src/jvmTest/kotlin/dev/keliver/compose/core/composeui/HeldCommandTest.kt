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
@file:OptIn(
  ExperimentalTestApi::class,
  dev.keliver.compose.wire.KeliverGeneratedApi::class,
  dev.keliver.RedwoodCodegenApi::class,
  dev.keliver.widget.KeliverFrameWidgetApi::class,
  dev.keliver.compose.KeliverExperimentalApi::class,
)
@file:Suppress("DEPRECATION")

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.keliver.compose.remote.RemoteCommand
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.focus.FocusRemoteMembers
import dev.keliver.compose.ui.platform.PlatformRemoteMembers
import dev.keliver.widget.compose.LocalContentShown
import hosttemplate.KeliverSwapContent
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonObject

/**
 * Commands of focus and of the keyboard wait for content on show: a new release composed hidden during an update swap, a
 * channel that moves to another widget while its command waits, and the order of held and newer commands.
 */
class HeldCommandTest {
  private val log = mutableListOf<String>()

  @AfterTest fun forget() {
    ChannelLedger.reset()
  }

  private fun wire(id: String, member: Int) = RemoteObjectWire(
    id = id,
    type = 0,
    init = JsonObject(emptyMap()),
    observed = emptyList(),
    commands = listOf(RemoteCommand(1, member, JsonObject(emptyMap()))),
  )

  /** The platform as one widget sees it: its keyboard says which widget showed it. */
  private fun platform(widget: String) = HostPlatform(
    keyboard = object : SoftwareKeyboardController {
      override fun show() {
        log += "keyboard of $widget"
      }

      override fun hide() = Unit
    },
    uriHandler = object : UriHandler {
      override fun openUri(uri: String) = Unit
    },
    clipboard = object : ClipboardManager {
      override fun setText(annotatedString: AnnotatedString) = Unit
      override fun getText(): AnnotatedString? = null
    },
    haptics = object : HapticFeedback {
      override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
    },
  )

  private class Owner : LifecycleOwner {
    override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
  }

  /** As the templates' AppContent: a hidden app's content takes no focus. */
  private fun Modifier.unfocusable(): Modifier = focusProperties {
    canFocus = false
    onEnter = { cancelFocusChange() }
  }.focusGroup()

  @Test fun aNewReleasesFocusAndKeyboardCommandsWaitForTheUpdateSwap() = runComposeUiTest {
    val focus = wire("f1", FocusRemoteMembers.RequestFocus)
    val keyboard = wire("k1", PlatformRemoteMembers.ShowKeyboard)
    val requester = FocusRequester()
    var front by mutableStateOf("old")
    var back by mutableStateOf<String?>(null)
    var focused = false
    val owner = Owner()
    setContent {
      CompositionLocalProvider(LocalLifecycleOwner provides owner) {
        Box(Modifier.size(100.dp)) {
          KeliverSwapContent(front, back) { app, hidden ->
            Box(if (hidden) Modifier.unfocusable() else Modifier) {
              if (app == "new") {
                RemoteHost(focus, requester, FocusRequesterRemote) { log += "focus done ${it.done.keys}" }
                RemoteHost(keyboard, remember { platform("new") }, PlatformCommandsRemote) { log += "keyboard done ${it.done.keys}" }
                Box(Modifier.size(10.dp).focusRequester(requester).onFocusChanged { focused = it.isFocused }.focusable())
              }
            }
          }
        }
      }
    }
    waitForIdle()
    back = "new" // loaded, composed beneath
    waitForIdle()
    assertEquals(emptyList<String>(), log, "nothing runs or is acknowledged while the release is hidden")

    front = "new"
    back = null
    waitForIdle()
    assertEquals(true, focused)
    assertEquals(listOf("focus done [1]", "keyboard of new", "keyboard done [1]"), log)
  }

  @Test fun aCommandWhoseChannelMovesWhileItWaitsRunsOnceByTheNewWidget() = runComposeUiTest {
    val wire = wire("k2", PlatformRemoteMembers.ShowKeyboard)
    var shown by mutableStateOf(false)
    var carrier by mutableStateOf("first")
    val reports = mutableListOf<Pair<String, RemoteReport>>()
    setContent {
      CompositionLocalProvider(LocalContentShown provides shown) {
        val widget = carrier
        key(widget) { RemoteHost(wire, remember { platform(widget) }, PlatformCommandsRemote) { reports += widget to it } }
      }
    }
    waitForIdle()
    carrier = "second"
    waitForIdle()
    shown = true
    waitForIdle()
    assertEquals(listOf("keyboard of second"), log)
    assertEquals(listOf("second" to setOf(1)), reports.map { it.first to it.second.done.keys })
  }

  @Test fun aCommandWhoseChannelMovesWhileItWaitsKeepsItsPlace() = runComposeUiTest {
    val older = wire("k4", PlatformRemoteMembers.ShowKeyboard)
    val newer = wire("k5", PlatformRemoteMembers.ShowKeyboard)
    var shown by mutableStateOf(false)
    var newerCame by mutableStateOf(false)
    var carrier by mutableStateOf("first")
    setContent {
      CompositionLocalProvider(LocalContentShown provides shown) {
        val widget = carrier
        key(widget) { RemoteHost(older, remember { platform("older, $widget") }, PlatformCommandsRemote) { } }
        if (newerCame) RemoteHost(newer, remember { platform("newer") }, PlatformCommandsRemote) { }
      }
    }
    waitForIdle()
    newerCame = true
    waitForIdle()
    carrier = "second" // the older command's widget leaves, and another carries its channel
    waitForIdle()
    shown = true
    waitForIdle()
    assertEquals(listOf("keyboard of older, second", "keyboard of newer"), log)
  }

  @Test fun aCommandWhoseScreenLeavesWhileItWaitsIsDropped() = runComposeUiTest {
    val wire = wire("k3", PlatformRemoteMembers.ShowKeyboard)
    var shown by mutableStateOf(false)
    var onScreen by mutableStateOf(true)
    val reports = mutableListOf<RemoteReport>()
    setContent {
      CompositionLocalProvider(LocalContentShown provides shown) {
        if (onScreen) RemoteHost(wire, remember { platform("gone") }, PlatformCommandsRemote) { reports += it }
      }
    }
    waitForIdle()
    onScreen = false
    waitForIdle()
    shown = true
    waitForIdle()
    assertEquals(emptyList<String>(), log)
    assertEquals(emptyList<RemoteReport>(), reports)
  }
}
