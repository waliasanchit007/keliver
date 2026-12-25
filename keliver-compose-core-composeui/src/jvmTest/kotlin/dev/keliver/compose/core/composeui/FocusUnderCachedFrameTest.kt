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
  ExperimentalKeliverHostFeaturesApi::class,
  dev.keliver.compose.wire.KeliverGeneratedApi::class,
  dev.keliver.treehouse.KeliverFrameFoldApi::class,
  dev.keliver.RedwoodCodegenApi::class,
  dev.keliver.widget.KeliverFrameWidgetApi::class,
)

package dev.keliver.compose.core.composeui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.foundation.focusable as guestFocusable
import dev.keliver.compose.foundation.layout.Box as GuestBox
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.size as guestSize
import dev.keliver.compose.material3.Text
import dev.keliver.compose.remote.RemoteCommand
import dev.keliver.compose.remote.RemoteObjectWire
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.focus.FocusRemoteMembers
import dev.keliver.compose.ui.focus.FocusRequester as GuestFocusRequester
import dev.keliver.compose.ui.focus.focusRequester as guestFocusRequester
import dev.keliver.compose.ui.focus.onFocusChanged as guestOnFocusChanged
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.treehouse.composeui.FrameHandOff
import dev.keliver.widget.compose.LocalContentShown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/**
 * A focus command that arrives under a cached frame (a sign-in screen's `LaunchedEffect`): the hidden live tree refuses
 * focus, so the command waits for the content to be shown, runs once, and is acknowledged only then.
 */
class FocusUnderCachedFrameTest {
  @Test fun theCommandIsNeitherRunNorAcknowledgedUntilTheContentIsShownAndThenRunsOnce() = runComposeUiTest {
    val wire = RemoteObjectWire(
      id = "f1",
      type = 0,
      init = JsonObject(emptyMap()),
      observed = emptyList(),
      commands = listOf(RemoteCommand(1, FocusRemoteMembers.RequestFocus, JsonObject(emptyMap()))),
    )
    val requester = FocusRequester()
    var shown by mutableStateOf(false)
    var focused = false
    var gained = 0
    val reports = mutableListOf<RemoteReport>()
    setContent {
      Box(Modifier.size(20.dp)) {
        CompositionLocalProvider(LocalContentShown provides shown) {
          RemoteHost(wire, requester, FocusRequesterRemote) { reports += it }
        }
        Box(
          Modifier
            .size(10.dp)
            .focusRequester(requester)
            .onFocusChanged {
              if (it.isFocused && !focused) gained++
              focused = it.isFocused
            }
            .focusable(),
        )
      }
    }
    waitForIdle()
    assertEquals(emptyList<RemoteReport>(), reports, "nothing is acknowledged while the content is hidden")
    assertEquals(0, gained, "and nothing ran")

    shown = true
    waitForIdle()
    assertEquals(1, gained)
    assertEquals(listOf(setOf(1)), reports.map { it.done.keys })

    // Hidden and shown again: a command that ran is not run again.
    shown = false
    waitForIdle()
    shown = true
    waitForIdle()
    assertEquals(1, reports.size)
  }

  /** A command of a second requester that comes with the hand-off's own batch of updates: the older one must not win. */
  @Test fun aCommandThatArrivesAsTheContentIsShownRunsAfterTheHeldOnes() = runComposeUiTest {
    val log = mutableListOf<String>()
    val dispatcher = object : RemoteDispatcher<String>, WaitsForShownContent {
      override fun read(state: String, member: Int): JsonElement? = null
      override suspend fun invoke(state: String, member: Int, args: JsonObject, reportFailure: (String) -> Unit): JsonElement {
        log += state
        return JsonNull
      }
    }
    fun wire(id: String) = RemoteObjectWire(
      id = id,
      type = 0,
      init = JsonObject(emptyMap()),
      observed = emptyList(),
      commands = listOf(RemoteCommand(1, FocusRemoteMembers.RequestFocus, JsonObject(emptyMap()))),
    )
    var shown by mutableStateOf(false)
    var newer by mutableStateOf(false)
    setContent {
      CompositionLocalProvider(LocalContentShown provides shown) {
        RemoteHost(wire("o1"), "older", dispatcher) {}
        if (newer) RemoteHost(wire("o2"), "newer", dispatcher) {}
      }
    }
    waitForIdle()
    Snapshot.withMutableSnapshot {
      shown = true
      newer = true
    }
    waitForIdle()
    assertEquals(listOf("older", "newer"), log)
  }

  private fun ComposeUiTest.sync(host: GuestOnHost) {
    repeat(5) {
      Snapshot.sendApplyNotifications()
      host.pump()
      waitForIdle()
    }
  }

  @Suppress("ktlint:compose:mutable-params-check")
  @Composable
  private fun SignIn(log: MutableList<String>) {
    val requester = remember { GuestFocusRequester() }
    var state by remember { mutableStateOf("idle") }
    // Two commands, in this order: a capture that ran before its request would capture nothing.
    LaunchedEffect(Unit) {
      requester.requestFocus()
      requester.captureFocus()
    }
    Column {
      GuestBox(
        dev.keliver.compose.ui.Modifier
          .guestSize(40.guestDp)
          .guestFocusRequester(requester)
          .guestOnFocusChanged {
            state = if (it.isCaptured) {
              "captured"
            } else if (it.isFocused) {
              "focused"
            } else {
              "idle"
            }
            log += state
          }
          .guestFocusable(),
      )
      Text("state: $state")
    }
  }

  @Test fun aLaunchedEffectsRequestUnderACachedFrameMovesTheFocusAtTheHandOff() = runComposeUiTest {
    val log = mutableListOf<String>()
    val host = guestOnHost {
      CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.FOCUS_1)) { SignIn(log) }
    }
    // A constant clock: no limit of the hand-off ever elapses, the test ends the frame itself.
    val handOff = FrameHandOff(nowMillis = { 0L })
    setContent {
      FrameHandOff(
        state = handOff,
        frame = {},
        live = { Box(Modifier.size(300.dp)) { host.root.Render(null) } },
        onSwap = {},
      )
    }
    sync(host)
    assertEquals(emptyList<String>(), log.filter { it != "idle" }, "the hidden tree takes no focus")

    handOff.discarded()
    sync(host)
    onNodeWithText("state: captured").assertExists()
    host.close()
  }
}
