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
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import dev.keliver.widget.compose.HostInput
import dev.keliver.widget.compose.ProvideHostInput
import dev.keliver.widget.compose.observeHostInput
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NF5 B3b: "a touch is down or a fling runs", from ONE observer of the content's pointers: sent on change only (never for a move),
 * two fingers are one touch, a gesture that ends any way (an up, a cancel as all-up, the observer leaving) ends it, a fling holds it,
 * a popup's pointers count, and the two frames after a lift still read active (the fling a lift starts is running by then). The
 * clock is the compose test's own frame clock; nothing reads the real one.
 */
@OptIn(ExperimentalTestApi::class)
class HostInputTest {
  private val changes = mutableListOf<Boolean>()
  private lateinit var input: HostInput

  private fun androidx.compose.ui.test.ComposeUiTest.content(
    observed: Boolean = true,
    popup: Boolean = false,
    moving: (() -> Boolean)? = null,
  ) {
    mainClock.autoAdvance = false
    setContent {
      ProvideHostInput(onChange = { changes += it }) { host ->
        input = host
        if (moving != null) {
          androidx.compose.runtime.DisposableEffect(host) {
            val registration = host.registerScroll(moving)
            onDispose { registration.close() }
          }
        }
        Box(Modifier.fillMaxSize().then(if (observed) Modifier.observeHostInput(host) else Modifier).testTag("root")) {
          Box(Modifier.size(100.dp).testTag("child"))
          if (popup) {
            Popup(alignment = Alignment.BottomEnd) {
              Box(Modifier.size(60.dp).testTag("popup").observeHostInput(host, source = "popup"))
            }
          }
        }
      }
    }
    mainClock.advanceTimeByFrame()
  }

  private fun androidx.compose.ui.test.ComposeUiTest.frames(n: Int) = repeat(n) { mainClock.advanceTimeByFrame() }

  @Test
  fun aTapIsOneTrueAndOneFalseAndNoMoveSendsAnything() = runComposeUiTest {
    content()
    assertEquals(emptyList(), changes, "nothing at the start")
    onNodeWithTag("child").performTouchInput { down(center) }
    frames(1)
    repeat(30) { onNodeWithTag("child").performTouchInput { moveBy(Offset(1f, 0f)) } }
    frames(1)
    assertEquals(listOf(true), changes, "one change for the down, none for thirty moves")
    onNodeWithTag("child").performTouchInput { up() }
    assertTrue(input.active, "the up's own frame still reads active: the fling it may start has not begun")
    frames(1)
    assertTrue(input.active, "and the next")
    frames(3)
    assertFalse(input.active)
    assertEquals(listOf(true, false), changes)
  }

  @Test
  fun twoFingersAreOneTouchUntilTheLastLifts() = runComposeUiTest {
    content()
    onNodeWithTag("child").performTouchInput { down(0, Offset(10f, 10f)) }
    onNodeWithTag("child").performTouchInput { down(1, Offset(60f, 60f)) }
    frames(1)
    onNodeWithTag("child").performTouchInput { up(0) }
    frames(5)
    assertTrue(input.active, "one finger is still down")
    assertEquals(listOf(true), changes)
    onNodeWithTag("child").performTouchInput { up(1) }
    frames(5)
    assertEquals(listOf(true, false), changes)
  }

  @Test
  fun aTouchEndedByTheSystemOrTheObserverLeavingEndsTheTouch() = runComposeUiTest {
    // A cancelled gesture arrives as "all pointers up" (the first half); an observer that leaves the composition while a finger
    // is down gets no up at all, and must end the touch itself (the second half): without it the signal would stay true forever.
    var shown by mutableStateOf(true)
    mainClock.autoAdvance = false
    setContent {
      ProvideHostInput(onChange = { changes += it }) { host ->
        input = host
        Box(Modifier.fillMaxSize()) {
          if (shown) Box(Modifier.size(100.dp).testTag("child").observeHostInput(host))
        }
      }
    }
    mainClock.advanceTimeByFrame()
    onNodeWithTag("child").performTouchInput { down(center) }
    frames(1)
    assertEquals(listOf(true), changes)
    shown = false
    frames(6)
    assertEquals(listOf(true, false), changes, "the observer left with a finger down: the touch is over")
    assertFalse(input.active)
  }

  @Test
  fun aFlingHoldsItAndTheEndOfTheFlingEndsIt() = runComposeUiTest {
    var flinging by mutableStateOf(false)
    content(moving = { flinging })
    onNodeWithTag("child").performTouchInput { down(center) }
    frames(1)
    onNodeWithTag("child").performTouchInput { up() }
    flinging = true // the lift starts a fling in the next frame
    frames(10)
    assertTrue(input.active, "a fling is running: active, long after the two frames of the lift")
    assertEquals(listOf(true), changes)
    flinging = false
    frames(1)
    assertEquals(listOf(true, false), changes, "the fling ended")
  }

  @Test
  fun aPopupsPointersCountAndTheRootAndThePopupAreOneTouch() = runComposeUiTest {
    content(popup = true)
    onNodeWithTag("popup").performTouchInput { down(center) }
    frames(1)
    assertTrue(input.active, "a touch in the popup, which is a layer of its own the root never sees")
    assertEquals(listOf(true), changes)
    onNodeWithTag("popup").performTouchInput { up() }
    frames(6)
    assertEquals(listOf(true, false), changes)
  }

  @Test
  fun aRealCancelCallOnTheJvmEngineDeliversNothingToTheObserver() = runComposeUiTest {
    // `cancel()` is the real call; the Compose test engine on the JVM delivers NO event to pointer handlers for it (measured),
    // unlike Android, where `onCancelPointerInput` synthesizes all-pointers-up. So here a cancel alone changes nothing, and the
    // touch is ended by the content leaving (the case above) or, last, the guest's 30 s limit. The Android path is a phone check.
    content()
    onNodeWithTag("child").performTouchInput { down(center) }
    frames(1)
    onNodeWithTag("child").performTouchInput { cancel() }
    frames(6)
    assertEquals(listOf(true), changes, "the JVM engine delivers nothing for a cancel: still down as far as the observer knows")
  }

  @Test
  fun aRealLazyListFlingHoldsItPastTheLiftFramesAndItsEndEndsIt() = runComposeUiTest {
    mainClock.autoAdvance = false
    setContent {
      ProvideHostInput(onChange = { changes += it }) { host ->
        input = host
        val state = androidx.compose.foundation.lazy.rememberLazyListState()
        androidx.compose.runtime.DisposableEffect(host, state) {
          val registration = host.registerScroll { state.isScrollInProgress }
          onDispose { registration.close() }
        }
        Box(Modifier.size(200.dp).observeHostInput(host).testTag("root")) {
          androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(), state) {
            items(500) { Box(Modifier.size(50.dp)) }
          }
        }
      }
    }
    mainClock.advanceTimeByFrame()
    onNodeWithTag("root").performTouchInput { swipeUp(startY = bottom - 10f, endY = top + 10f, durationMillis = 100) }
    frames(1)
    assertTrue(input.active)
    // The lift's two frames are over; the fling the swipe's velocity started is still running: still active.
    frames(4)
    assertTrue(input.active, "a real fling outlives the two frames after the lift")
    assertEquals(listOf(true), changes, "one message from the down to the fling's end")
    frames(400)
    assertFalse(input.active, "the fling ended")
    assertEquals(listOf(true, false), changes)
  }

  @Test
  fun leavingWithAFingerDownTellsIdleAndNothingAfter() = runComposeUiTest {
    // A rotation, or the host closing the screen: the content leaves with a finger down.
    var shown by mutableStateOf(true)
    mainClock.autoAdvance = false
    setContent {
      if (shown) {
        ProvideHostInput(onChange = { changes += it }) { host ->
          input = host
          Box(Modifier.fillMaxSize().observeHostInput(host).testTag("root"))
        }
      }
    }
    mainClock.advanceTimeByFrame()
    onNodeWithTag("root").performTouchInput { down(center) }
    frames(1)
    assertEquals(listOf(true), changes)
    shown = false
    frames(6)
    assertEquals(listOf(true, false), changes, "idle is told when the content leaves: down never sticks, and no `true` comes after")
  }

  @Test
  fun leavingInTheTwoFramesAfterALiftTellsIdleToo() = runComposeUiTest {
    var shown by mutableStateOf(true)
    mainClock.autoAdvance = false
    setContent {
      if (shown) {
        ProvideHostInput(onChange = { changes += it }) { host ->
          input = host
          Box(Modifier.fillMaxSize().observeHostInput(host).testTag("root"))
        }
      }
    }
    mainClock.advanceTimeByFrame()
    onNodeWithTag("root").performTouchInput { down(center) }
    frames(1)
    onNodeWithTag("root").performTouchInput { up() }
    frames(1) // the settle effect has not finished
    assertTrue(input.active)
    shown = false
    frames(6)
    assertEquals(listOf(true, false), changes)
  }

  @Test
  fun twoContentsOfOneAppAreActiveWhileAnyOfThemIs() = runComposeUiTest {
    // What TreehouseContent does: one source per content into the app's shared tally.
    val sources = mutableSetOf<Any>()
    val told = mutableListOf<Boolean>()
    fun tell(source: Any, active: Boolean) {
      if (active) sources += source else sources -= source
      val now = sources.isNotEmpty()
      if (told.lastOrNull() != now) told += now
    }
    var showA by mutableStateOf(true)
    mainClock.autoAdvance = false
    setContent {
      Box(Modifier.fillMaxSize()) {
        if (showA) {
          ProvideHostInput(onChange = { tell("a", it) }) { host ->
            Box(Modifier.size(50.dp).observeHostInput(host).testTag("a"))
          }
        }
        ProvideHostInput(onChange = { tell("b", it) }) { host ->
          Box(Modifier.size(50.dp).observeHostInput(host).testTag("b"))
        }
      }
    }
    mainClock.advanceTimeByFrame()
    onNodeWithTag("a").performTouchInput { down(0, center) }
    onNodeWithTag("b").performTouchInput { down(1, center) }
    frames(1)
    showA = false // A leaves while B's finger is still down: B is still active
    frames(6)
    assertEquals(listOf(true), told, "A's idle did not end the app's activity")
    onNodeWithTag("b").performTouchInput {
      up(1)
      up(0) // A's finger is the test dispatcher's too: it lifts as well (B's event lists every pointer of the gesture)
    }
    frames(6)
    assertEquals(listOf(true, false), told)
  }

  @Test
  fun theHeartbeatRepeatsWhileActiveAndStopsWhenIdle() = runComposeUiTest {
    var beats = 0
    mainClock.autoAdvance = false
    setContent {
      ProvideHostInput(onChange = {}, onStillActive = { beats++ }, refreshEveryMillis = 1_000L) { host ->
        input = host
        Box(Modifier.fillMaxSize().observeHostInput(host).testTag("root"))
      }
    }
    mainClock.advanceTimeByFrame()
    onNodeWithTag("root").performTouchInput { down(center) }
    mainClock.advanceTimeBy(3_500)
    assertEquals(3, beats, "a hold with no events at all still refreshes: once per second here")
    onNodeWithTag("root").performTouchInput { up() }
    mainClock.advanceTimeBy(200)
    val atLift = beats
    mainClock.advanceTimeBy(5_000)
    assertEquals(atLift, beats, "idle: no heartbeat")
  }

  @Test
  fun withoutAnObserverNothingIsSent() = runComposeUiTest {
    content(observed = false)
    onNodeWithTag("child").performTouchInput {
      down(center)
      up()
    }
    frames(6)
    assertEquals(emptyList(), changes)
  }
}
