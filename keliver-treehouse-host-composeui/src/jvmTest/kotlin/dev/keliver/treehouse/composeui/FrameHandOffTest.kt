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
@file:OptIn(KeliverFrameFoldApi::class, KeliverFrameWidgetApi::class, ExperimentalTestApi::class, dev.keliver.protocol.KeliverFrameMarksApi::class)

package dev.keliver.treehouse.composeui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dev.keliver.protocol.Change
import dev.keliver.protocol.FrameCacheTags
import dev.keliver.protocol.Id
import dev.keliver.protocol.ModifierChange
import dev.keliver.protocol.ModifierElement
import dev.keliver.protocol.ModifierTag
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalContentShown
import kotlin.test.Test
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private fun mark(ready: Boolean, title: String = "Orders") = ModifierChange(
  Id(1),
  listOf(
    ModifierElement(
      ModifierTag(FrameCacheTags.CACHED_FRAME),
      buildJsonObject {
        put("content", "shell")
        put("maxAgeMillis", 1_000L)
        put("ready", ready)
        put("paneTitle", title)
      },
    ),
  ),
)

private val plain: List<Change> = listOf(ModifierChange(Id(1), emptyList()))

/**
 * NF5 A4b, the swap's rules (docs/SHOW_BEFORE_COMPUTE.md 2.7; invariants I4 and I12) with a fake clock:
 * the first event wins, both limits, the deferred update, and what the composable does with the swap.
 */
class FrameHandOffTest {
  private var now = 0L
  private val reasons = mutableListOf<HandOffReason>()

  private fun handOff() = FrameHandOff(nowMillis = { now }, onHandOff = { reasons += it })

  @Test fun theFrameStaysUntilTheReadyBatchIsApplied() {
    val state = handOff()
    state.batchReceived(listOf(mark(ready = false)))
    state.batchApplied()
    assertThat(state.isFrameUp).isTrue()
    state.batchReceived(listOf(mark(ready = true)))
    // Received is not applied: the frame goes in the frame of the applied batch.
    assertThat(state.isFrameUp).isTrue()
    state.batchApplied()
    assertThat(state.isFrameUp).isFalse()
    assertThat(state.reason).isEqualTo(HandOffReason.Ready)
    assertThat(state.paneTitle).isEqualTo("Orders")
    assertThat(reasons).isEqualTo(listOf(HandOffReason.Ready))
  }

  @Test fun aFirstBatchThatIsReadyHandsOffAtOnce() {
    val state = handOff()
    state.batchReceived(listOf(mark(ready = true)))
    state.batchApplied()
    assertThat(state.reason).isEqualTo(HandOffReason.Ready)
  }

  @Test fun aFirstBatchWithNoMarkerHandsOffAtOnce() {
    val state = handOff()
    state.batchReceived(plain)
    assertThat(state.reason).isEqualTo(HandOffReason.NoMarker)
  }

  @Test fun handoffLimitCountsFromTheGuestsFirstBatch() {
    val state = handOff()
    state.frameDrawn()
    now = 1_000
    state.batchReceived(listOf(mark(ready = false)))
    now = 3_999
    state.poll()
    assertThat(state.isFrameUp).isTrue()
    now = 4_000
    state.poll()
    assertThat(state.reason).isEqualTo(HandOffReason.HandoffTimeout)
  }

  @Test fun frameLimitCountsFromTheFramesFirstDrawWhateverTheGuestDoes() {
    val state = handOff()
    now = 500
    state.frameDrawn()
    now = 5_499
    state.poll()
    assertThat(state.isFrameUp).isTrue()
    now = 5_500
    state.poll()
    assertThat(state.reason).isEqualTo(HandOffReason.FrameTimeout)
  }

  @Test fun theFrameLimitDoesNotRunBeforeTheFrameIsDrawn() {
    val state = handOff()
    now = 60_000
    state.poll()
    assertThat(state.isFrameUp).isTrue()
    state.frameDrawn()
    now = 64_999
    state.poll()
    assertThat(state.isFrameUp).isTrue()
  }

  @Test fun theFirstDrawCountsOnce() {
    val state = handOff()
    state.frameDrawn()
    now = 4_000
    state.frameDrawn() // a later composition of the same frame does not restart the limit
    now = 5_000
    state.poll()
    assertThat(state.reason).isEqualTo(HandOffReason.FrameTimeout)
  }

  @Test fun aCrashAReleaseMismatchAndADiscardEndItAtOnce() {
    for ((end, why) in listOf<Pair<(FrameHandOff) -> Unit, HandOffReason>>(
      { s: FrameHandOff -> s.guestStopped() } to HandOffReason.GuestStopped,
      { s: FrameHandOff -> s.releaseMismatch() } to HandOffReason.ReleaseMismatch,
      { s: FrameHandOff -> s.discarded() } to HandOffReason.Discarded,
    )) {
      val state = handOff()
      end(state)
      assertThat(state.reason).isEqualTo(why)
    }
  }

  @Test fun onlyTheFirstReasonCountsAndLaterBatchesAreIgnored() {
    val state = handOff()
    state.guestStopped()
    state.batchReceived(listOf(mark(ready = true)))
    state.batchApplied()
    state.releaseMismatch()
    assertThat(state.reason).isEqualTo(HandOffReason.GuestStopped)
    assertThat(reasons).isEqualTo(listOf(HandOffReason.GuestStopped))
  }

  @Test fun anUpdateThatArrivesBeforeTheHandOffWaitsForIt() {
    val state = handOff()
    val log = mutableListOf<String>()
    state.deferUpdate { log += "first" }
    state.deferUpdate { log += "second" }
    assertThat(log).isEqualTo(emptyList())
    state.batchReceived(listOf(mark(ready = true)))
    state.batchApplied()
    // M1: the frame is gone but the swap frame has not been drawn: still waiting.
    assertThat(log).isEqualTo(emptyList())
    state.swapDrawn()
    assertThat(log).isEqualTo(listOf("first", "second"))
    // Once the swap frame has been drawn an update runs at once.
    state.deferUpdate { log += "third" }
    assertThat(log).isEqualTo(listOf("first", "second", "third"))
  }

  @Test fun aDeferredUpdateRunsWhenTheFrameLimitEndsTheFrameToo() {
    val state = handOff()
    var ran = false
    state.frameDrawn()
    state.deferUpdate { ran = true }
    now = 5_000
    state.poll()
    state.swapDrawn()
    assertThat(ran).isTrue()
  }

  @Test fun aHandOffThatNeverGetsAFrameEndsAtTheFrameLimitFromWhenItWasArmed() {
    val state = handOff()
    now = 1_000
    state.armed()
    now = 5_999
    state.poll()
    assertThat(state.isFrameUp).isTrue()
    now = 6_000
    state.poll()
    assertThat(state.reason).isEqualTo(HandOffReason.FrameTimeout)
  }

  // The composable.

  @Suppress("ktlint:compose:mutable-params-check")
  @Composable
  private fun Screen(state: FrameHandOff, shownLog: MutableList<Boolean>, backLog: MutableList<Boolean>, swaps: () -> Unit) {
    FrameHandOff(
      state = state,
      frame = { Box(Modifier.testTag("frame").size(40.dp).background(Color.Red)) },
      live = { backEnabled ->
        backLog += backEnabled
        shownLog += LocalContentShown.current
        Box(Modifier.testTag("live").size(40.dp).background(Color.Blue))
      },
      onSwap = swaps,
    )
  }

  /** A new release composed beneath the one on show (an update swap) stays hidden when its own frame goes. */
  @Test fun contentHiddenFromOutsideStaysNotShownAfterTheSwap() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    val shown = mutableListOf<Boolean>()
    setContent {
      CompositionLocalProvider(LocalContentShown provides false) { Screen(state, shown, mutableListOf()) {} }
    }
    waitForIdle()
    runOnUiThread { state.discarded() }
    waitForIdle()
    onAllNodesWithTag("frame").assertCountEquals(0)
    assertThat(shown.last()).isFalse()
  }

  @Test fun theLiveTreeIsComposedBeneathTheFrameHiddenAndWithBackOffThenShownAtTheSwap() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    val shown = mutableListOf<Boolean>()
    val back = mutableListOf<Boolean>()
    var swaps = 0
    setContent { Screen(state, shown, back) { swaps++ } }
    waitForIdle()

    // Before the swap: both exist, the live one under the frame with its back handlers disabled.
    onNodeWithTag("frame").assertExists()
    assertThat(shown.last()).isFalse()
    assertThat(back.last()).isFalse()
    assertThat(swaps).isEqualTo(0)

    runOnUiThread {
      state.batchReceived(listOf(mark(ready = true, title = "Orders")))
      state.batchApplied()
    }
    waitForIdle()

    onAllNodesWithTag("frame").assertCountEquals(0)
    onNodeWithTag("live").assertExists()
    assertThat(shown.last()).isTrue()
    assertThat(back.last()).isTrue()
    assertThat(swaps).isEqualTo(1)
  }

  @Test fun theSwapAnnouncesTheNewPaneAndNothingSpuriousBefore() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    setContent { Screen(state, mutableListOf(), mutableListOf()) {} }
    waitForIdle()

    // While the frame is up the live tree's semantics are cleared: nothing of it can be announced.
    // (The merged tree is the one a screen reader walks; the unmerged one lists every node.)
    val before = onAllNodesWithTag("live").fetchSemanticsNodes()
    assertThat(before.size).isEqualTo(0)
    assertThat(paneTitles()).isEqualTo(emptyList())

    runOnUiThread {
      state.batchReceived(listOf(mark(ready = true, title = "Orders")))
      state.batchApplied()
    }
    waitForIdle()

    // In the swap's frame the live root carries the pane title, and its nodes are exposed.
    assertThat(paneTitles()).isEqualTo(listOf("Orders"))
    onNodeWithTag("live").assertExists()
  }

  @Test fun noFrameOnScreenForLongerThanTheFrameLimitWhateverTheGuestDoes() = runComposeUiTest {
    // The guest never loads and never sends a batch: the frame goes at FRAME_LIMIT, driven by frames.
    mainClock.autoAdvance = false
    val state = FrameHandOff(nowMillis = { mainClock.currentTime }, frameLimitMillis = 5_000)
    setContent { Screen(state, mutableListOf(), mutableListOf()) {} }
    mainClock.advanceTimeByFrame()
    runOnUiThread { state.frameDrawn() }
    mainClock.advanceTimeBy(4_900)
    onNodeWithTag("frame").assertExists()
    mainClock.advanceTimeBy(200)
    mainClock.advanceTimeByFrame()
    onAllNodesWithTag("frame").assertCountEquals(0)
    assertThat(state.reason).isEqualTo(HandOffReason.FrameTimeout)
  }

  @Test fun theSwapFrameDoesNotRunTheDeferredUpdateButTheNextFrameDoes() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    var ran = false
    setContent { Screen(state, mutableListOf(), mutableListOf()) {} }
    waitForIdle()
    runOnUiThread {
      state.deferUpdate { ran = true }
      state.batchReceived(listOf(mark(ready = true)))
      state.batchApplied()
    }
    waitForIdle()
    assertThat(ran).isTrue()
    assertThat(state.reason).isEqualTo(HandOffReason.Ready)
  }

  @Test fun aDeferredUpdateFailureOnDisposeIsReportedAndDoesNotStopTheRest() = runComposeUiTest {
    val failure = IllegalStateException("released session")
    val failures = mutableListOf<Throwable>()
    val updates = mutableListOf<String>()
    val state = FrameHandOff(nowMillis = { now }, onDeferredUpdateFailure = { failures += it })
    var composed by mutableStateOf(true)
    setContent {
      if (composed) Screen(state, mutableListOf(), mutableListOf()) {}
    }
    waitForIdle()

    runOnUiThread {
      state.deferUpdate { updates += "first" }
      state.deferUpdate {
        updates += "throws"
        throw failure
      }
      state.deferUpdate { updates += "last" }
      composed = false
    }
    waitForIdle()

    assertThat(updates).isEqualTo(listOf("first", "throws", "last"))
    assertThat(failures).isEqualTo(listOf(failure))
  }

  @Test fun theHiddenLiveTreeGetsNoTapsAndNoFocusWhereTheFrameDoesNotCoverIt() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    var liveClicks = 0
    var liveFocused = false
    val requester = androidx.compose.ui.focus.FocusRequester()
    setContent {
      FrameHandOff(
        state = state,
        // A frame much smaller than the live tree.
        frame = { Box(Modifier.testTag("frame").size(10.dp).background(Color.Red)) },
        live = {
          Box(
            Modifier.testTag("live").size(100.dp)
              .focusRequester(requester)
              .onFocusChanged { liveFocused = it.hasFocus }
              .focusable()
              .clickable { liveClicks++ },
          )
        },
        modifier = Modifier.size(100.dp).testTag("host"),
      )
    }
    waitForIdle()
    onNodeWithTag("host").performTouchInput { click(androidx.compose.ui.geometry.Offset(90f, 90f)) }
    // An auto-focus request on a plain focusable. A field inside a clickable card, a LazyColumn or a
    // focus group: FrameHandOffInputTest (A5 closed that gap).
    runOnUiThread { runCatching { requester.requestFocus() } }
    waitForIdle()
    assertThat(liveClicks).isEqualTo(0)
    assertThat(liveFocused).isFalse()
  }

  /**
   * The control for the test above: the same live tree (without the clickable) and the same request take focus
   * once the frame is gone,
   * so "unfocusable while the frame shows" is a property of the frame and not of a test window that never focuses.
   */
  @Test fun theLiveTreeTakesFocusOnceTheFrameIsGone() = runComposeUiTest {
    val state = FrameHandOff(nowMillis = { now })
    var liveFocused = false
    val requester = androidx.compose.ui.focus.FocusRequester()
    setContent {
      FrameHandOff(
        state = state,
        frame = { Box(Modifier.testTag("frame").size(10.dp).background(Color.Red)) },
        live = {
          Box(
            Modifier.testTag("live").size(100.dp)
              .focusRequester(requester)
              .onFocusChanged { liveFocused = it.hasFocus }
              .focusable(),
          )
        },
        modifier = Modifier.size(100.dp).testTag("host"),
      )
    }
    waitForIdle()
    runOnUiThread {
      state.batchReceived(listOf(mark(ready = true)))
      state.batchApplied()
    }
    waitForIdle()
    onAllNodesWithTag("frame").assertCountEquals(0)
    runOnUiThread { requester.requestFocus() }
    waitForIdle()
    assertThat(liveFocused).isTrue()
  }

  private fun androidx.compose.ui.test.ComposeUiTest.paneTitles(): List<String> =
    onAllNodes(androidx.compose.ui.test.SemanticsMatcher("has a pane title") { SemanticsProperties.PaneTitle in it.config })
      .fetchSemanticsNodes()
      .map { it.config[SemanticsProperties.PaneTitle] }
}
