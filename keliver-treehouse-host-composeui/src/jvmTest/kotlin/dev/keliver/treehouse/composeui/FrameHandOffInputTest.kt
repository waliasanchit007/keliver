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
@file:OptIn(KeliverFrameFoldApi::class, ExperimentalTestApi::class, ExperimentalKeliverBackApi::class, dev.keliver.protocol.KeliverFrameMarksApi::class)

package dev.keliver.treehouse.composeui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.protocol.FrameCacheTags
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.ModifierTag
import dev.keliver.treehouse.KeliverFrameFoldApi
import kotlin.test.Test
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * NF5 A5, precondition 2 (docs/SHOW_BEFORE_COMPUTE.md I3, 2.6): input before take-over. While the frame
 * is up nothing beneath it takes focus (so no keyboard opens, whatever focus group the field sits in)
 * and a back press goes to the activity, not to the hidden guest; at the swap both come back. And the
 * review of #355: a composable that leaves before the swap frame holds no deferred update.
 */
class FrameHandOffInputTest {
  private var now = 0L
  private val platform = FakePlatformBackDispatcher()

  private fun ready() = listOf(
    ModifierChange(
      Id(1),
      listOf(
        ModifierElement(
          ModifierTag(FrameCacheTags.CACHED_FRAME),
          buildJsonObject {
            put("content", "whole")
            put("maxAgeMillis", 1_000L)
            put("ready", true)
          },
        ),
      ),
    ),
  )

  private fun FrameHandOff.swap() {
    batchReceived(ready())
    batchApplied()
  }

  /** Three fields that `canFocus = false` on the live container alone did not reach (2.7, A4b). */
  @Composable
  private fun NestedFields(requesters: List<FocusRequester>, focused: BooleanArray) {
    Box(Modifier.size(300.dp)) {
      // In a clickable card: the card is a focus target above the field.
      Box(Modifier.size(100.dp).clickable {}) {
        Field(requesters[0]) { focused[0] = it }
      }
      // In a lazy list (a focus group).
      LazyColumn(Modifier.size(100.dp)) {
        item { Field(requesters[1]) { focused[1] = it } }
      }
      // In an explicit focus group.
      Box(Modifier.size(100.dp).focusGroup()) {
        Field(requesters[2]) { focused[2] = it }
      }
    }
  }

  @Composable
  private fun Field(requester: FocusRequester, onFocus: (Boolean) -> Unit) {
    BasicTextField(
      value = "",
      onValueChange = {},
      modifier = Modifier.size(20.dp).focusRequester(requester).onFocusChanged { onFocus(it.isFocused) },
    )
  }

  @Test fun noFieldBeneathTheFrameTakesFocusWhateverItsFocusGroupAndEachCanAfterTheSwap() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    val requesters = List(3) { FocusRequester() }
    val focused = BooleanArray(3)
    setContent {
      FrameHandOff(state = state, frame = { Box(Modifier.size(10.dp)) }, live = { NestedFields(requesters, focused) })
    }
    waitForIdle()

    // An auto-focus request on each field, and a D-pad move into the tree: no focus, so no keyboard.
    for (requester in requesters) {
      runOnUiThread { runCatching { requester.requestFocus() } }
      waitForIdle()
    }
    assertThat(focused.toList()).isEqualTo(listOf(false, false, false))

    runOnUiThread { state.swap() }
    waitForIdle()
    for ((i, requester) in requesters.withIndex()) {
      runOnUiThread { requester.requestFocus() }
      waitForIdle()
      assertThat(focused[i]).isTrue()
    }
  }

  @Test fun dPadCannotMoveFromTheFrameIntoTheHiddenLiveTreeButCanAfterTheSwap() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    val frameRequester = FocusRequester()
    val liveRequester = FocusRequester()
    val requesters = List(4) { FocusRequester() }
    val focused = BooleanArray(4)
    lateinit var moveFocus: (FocusDirection) -> Boolean
    setContent {
      val focusManager = LocalFocusManager.current
      moveFocus = { focusManager.moveFocus(it) }
      FrameHandOff(
        state = state,
        frame = {
          Box(Modifier.size(300.dp)) {
            Box(Modifier.align(Alignment.Center).size(20.dp).focusRequester(frameRequester).focusable())
          }
        },
        live = {
          Box(Modifier.size(300.dp)) {
            Box(Modifier.align(Alignment.Center).size(20.dp).focusRequester(liveRequester).focusable())
            Box(Modifier.align(Alignment.TopCenter).size(50.dp)) { Field(requesters[0]) { focused[0] = it } }
            Box(Modifier.align(Alignment.BottomCenter).size(50.dp)) { Field(requesters[1]) { focused[1] = it } }
            Box(Modifier.align(Alignment.CenterStart).size(50.dp)) { Field(requesters[2]) { focused[2] = it } }
            Box(Modifier.align(Alignment.CenterEnd).size(50.dp)) { Field(requesters[3]) { focused[3] = it } }
          }
        },
      )
    }
    waitForIdle()

    var frameFocused = false
    runOnUiThread { frameFocused = frameRequester.requestFocus() }
    waitForIdle()
    assertThat(frameFocused).isTrue()

    val directions = listOf(
      FocusDirection.Up to 0,
      FocusDirection.Down to 1,
      FocusDirection.Left to 2,
      FocusDirection.Right to 3,
    )
    for ((direction, _) in directions) {
      var moved = true
      runOnUiThread { moved = moveFocus(direction) }
      waitForIdle()
      assertThat(moved).isFalse()
      assertThat(focused.toList()).isEqualTo(listOf(false, false, false, false))
    }

    runOnUiThread { state.swap() }
    waitForIdle()

    for ((direction, target) in directions) {
      var originFocused = false
      var moved = false
      runOnUiThread {
        originFocused = liveRequester.requestFocus()
        moved = moveFocus(direction)
      }
      waitForIdle()
      assertThat(originFocused).isTrue()
      assertThat(moved).isTrue()
      assertThat(focused.toList()).isEqualTo(List(4) { it == target })
    }
  }

  @Test fun aBackPressWhileTheFrameIsUpGoesToTheActivityThenToTheGuestAfterTheSwap() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    val guest = FakeApp("guest", platform.received)
    setContent {
      CompositionLocalProvider(LocalDesktopBackDispatcher provides platform) {
        FrameHandOff(
          state = state,
          frame = { Box(Modifier.size(10.dp)) },
          live = { backEnabled ->
            TreehouseContent(
              treehouseApp = guest,
              widgetSystem = NoWidgets,
              contentSource = { error("the fake content never asks for a UI") },
              backEnabled = backEnabled,
            )
          },
        )
      }
    }
    waitForIdle()
    // The hidden guest registers its back handler as Treehouse does when its code runs.
    guest.guestRegistersBackHandler()

    platform.back()
    runOnUiThread { state.swap() }
    waitForIdle()
    platform.back()

    assertThat(platform.received).containsExactly("activity", "guest")
  }

  @Test fun aComposableThatLeavesBeforeTheSwapFrameHoldsNoDeferredUpdate() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    val log = mutableListOf<String>()
    var composed by mutableStateOf(true)
    setContent {
      if (composed) FrameHandOff(state = state, frame = { Box(Modifier.size(10.dp)) }, live = { Box(Modifier.size(10.dp)) })
    }
    waitForIdle()
    runOnUiThread {
      state.deferUpdate { log += "queued" }
      // The frame goes and the composable leaves in the same frame: its swap effect never runs.
      state.swap()
      composed = false
    }
    waitForIdle()
    assertThat(log).containsExactly("queued")
    runOnUiThread { state.deferUpdate { log += "later" } }
    assertThat(log).containsExactly("queued", "later")
  }

  @Test fun aComposableThatLeavesWhileTheFrameIsUpReleasesTheUpdatesToo() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    var ran = false
    var composed by mutableStateOf(true)
    setContent {
      if (composed) FrameHandOff(state = state, frame = { Box(Modifier.size(10.dp)) }, live = { Box(Modifier.size(10.dp)) })
    }
    waitForIdle()
    runOnUiThread { state.deferUpdate { ran = true } }
    assertThat(ran).isFalse()
    runOnUiThread { composed = false }
    waitForIdle()
    // Nothing is drawn over the old app any more: the update swap may run.
    assertThat(ran).isTrue()
    assertThat(state.isFrameUp).isTrue() // no reason is invented for a frame that simply left
  }
}
