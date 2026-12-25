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
@file:OptIn(ExperimentalTestApi::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class, kotlinx.coroutines.DelicateCoroutinesApi::class, dev.keliver.compose.wire.KeliverGeneratedApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState as HostScrollState
import androidx.compose.foundation.gestures.animateScrollBy as hostAnimateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.foundation.ScrollState
import dev.keliver.compose.foundation.ScrollStateMembers
import dev.keliver.compose.foundation.ScrollStateWords
import dev.keliver.compose.foundation.gestures.animateScrollBy
import dev.keliver.compose.foundation.gestures.scrollBy
import dev.keliver.compose.foundation.horizontalScroll
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxSize
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.layout.width
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.remote.RemoteReport
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

/**
 * §45.9: what a screen reads of a `ScrollState` is what the host's real Compose `ScrollState` says once a scroll has settled, through the
 * real protocol (the generated stubs, JSON, the generated renderer and the modifier events). Time is never read: the script is frames.
 */
class ScrollStateReportTest {
  private var real: HostScrollState? = null

  private fun probe() {
    remoteStateProbe = { id, state -> if (id.startsWith("ss")) real = state as HostScrollState }
  }

  @AfterTest fun clear() {
    remoteStateProbe = null
  }

  private fun ComposeUiTest.show(guest: GuestOnHost) {
    setContent { Box(Modifier.size(400.dp, 300.dp)) { guest.root.Render(null) } }
  }

  private fun ComposeUiTest.sync(guest: GuestOnHost) = repeat(3) {
    Snapshot.sendApplyNotifications()
    guest.pump()
    waitForIdle()
  }

  private fun ComposeUiTest.settle(guest: GuestOnHost) {
    sync(guest)
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100)
    sync(guest)
  }

  private fun ComposeUiTest.scrollHost(guest: GuestOnHost, delta: Float) {
    runOnIdle { real!!.dispatchRawDelta(delta) }
    sync(guest)
  }

  private fun assertSame(state: ScrollState, where: String) {
    val r = real!!
    assertEquals(r.value, state.value, "$where: value")
    assertEquals(r.maxValue, state.maxValue, "$where: maxValue")
    assertEquals(r.viewportSize, state.viewportSize, "$where: viewportSize")
    assertEquals(r.canScrollForward, state.canScrollForward, "$where: canScrollForward")
    assertEquals(r.canScrollBackward, state.canScrollBackward, "$where: canScrollBackward")
    assertEquals(r.isScrollInProgress, state.isScrollInProgress, "$where: isScrollInProgress")
    assertEquals(r.lastScrolledForward, state.lastScrolledForward, "$where: lastScrolledForward")
    assertEquals(r.lastScrolledBackward, state.lastScrolledBackward, "$where: lastScrolledBackward")
  }

  /** One event per scrolled frame for the value; the flags only when one of them flips. */
  @Test fun aReportSendsOneEventPerChangedFieldAndNothingForTheRest() {
    val events = mutableListOf<Int>()
    val sent = SentScrollFields()
    val sink: (Int) -> Unit = { events += it }
    fun report(value: Int, flags: Int) = scrollStateReportWords(
      RemoteReport(
        fields = mapOf(ScrollStateMembers.VALUE to JsonPrimitive(value), ScrollStateMembers.FLAGS to JsonPrimitive(flags)),
      ),
      handle = 3,
      sent = sent,
      sink = sink,
    )
    report(10, 2)
    assertEquals(2, events.size)
    report(11, 2)
    report(12, 2)
    assertEquals(4, events.size)
    for (e in events) assertTrue(ScrollStateWords.isDirect(e) && ScrollStateWords.slotOf(e) == 3)
    assertEquals(12, ScrollStateWords.valueOf(events.last()))
    assertEquals(ScrollStateMembers.VALUE, ScrollStateWords.memberOf(events.last()))
    assertEquals(
      0xFFFFFF to (ScrollStateMembers.VIEWPORT_SIZE to 15),
      ScrollStateWords.direct(ScrollStateMembers.VIEWPORT_SIZE, Int.MAX_VALUE, 15)
        .let { ScrollStateWords.valueOf(it) to (ScrollStateWords.memberOf(it) to ScrollStateWords.slotOf(it)) },
    )
  }

  private fun column(state: ScrollState): @androidx.compose.runtime.Composable () -> Unit = {
    Column(GuestModifier.fillMaxSize().verticalScroll(state)) {
      repeat(30) { GuestText("row $it", GuestModifier.height(100.guestDp)) }
    }
  }

  @Test fun everyValueAReaderSeesEqualsComposesAfterAScroll() = runComposeUiTest {
    probe()
    lateinit var state: ScrollState
    var shadow = false
    val guest = guestOnHost {
      val s = rememberScrollState()
      state = s
      shadow = s.value > 0
      s.maxValue
      s.viewportSize
      s.canScrollForward
      s.canScrollBackward
      s.isScrollInProgress
      column(s)()
    }
    show(guest)
    settle(guest)
    assertSame(state, "at the top")
    assertEquals(false, shadow)
    scrollHost(guest, 20f)
    assertEquals(20, state.value)
    assertTrue(shadow, "the shadow shows once the column left its top")
    scrollHost(guest, 500f)
    settle(guest)
    assertSame(state, "after a scroll")
    scrollHost(guest, 100_000f)
    settle(guest)
    assertSame(state, "at the end")
    assertEquals(false, state.canScrollForward)
    guest.close()
  }

  @Test fun aScrollToInTheFirstFrameArrivesAndTheValueSaysSo() = runComposeUiTest {
    probe()
    lateinit var state: ScrollState
    val guest = guestOnHost {
      val s = rememberScrollState()
      state = s
      LaunchedEffect(Unit) { s.scrollTo(300) }
      column(s)()
    }
    show(guest)
    settle(guest)
    assertEquals(300, real!!.value)
    assertEquals(300, state.value)
    guest.close()
  }

  @Test fun aFirstReadOutsideCompositionSeesTheSettledValues() = runComposeUiTest {
    probe()
    lateinit var state: ScrollState
    val guest = guestOnHost {
      val s = rememberScrollState()
      state = s
      column(s)()
    }
    show(guest)
    settle(guest)
    // Nothing read it in composition: an unscrolled column, as a click handler would.
    assertEquals(true, state.canScrollForward)
    assertEquals(false, state.canScrollBackward)
    assertEquals(real!!.maxValue, state.maxValue)
    scrollHost(guest, 700f)
    settle(guest)
    assertSame(state, "after an unwatched scroll")
    guest.close()
  }

  @Test fun aHandlerRightAfterTheStopReadsWhereTheScrollStopped() = runComposeUiTest {
    probe()
    lateinit var state: ScrollState
    lateinit var scope: CoroutineScope
    val guest = guestOnHost {
      val s = rememberScrollState()
      state = s
      column(s)()
    }
    setContent {
      scope = rememberCoroutineScope()
      Box(Modifier.size(400.dp, 300.dp)) { guest.root.Render(null) }
    }
    settle(guest)
    lateinit var job: Job
    mainClock.autoAdvance = false
    runOnIdle { job = scope.launch { real!!.hostAnimateScrollBy(420f) } }
    var frames = 0
    while (!job.isCompleted && frames++ < 200) mainClock.advanceTimeByFrame()
    repeat(2) { mainClock.advanceTimeByFrame() }
    assertEquals(420, real!!.value)
    assertSame(state, "two frames after the stop, long before the settle")
    mainClock.autoAdvance = true
    guest.close()
  }

  /** The position travels while the scroll runs, but seldom, and the guest that reads nothing of it does nothing for it. */
  @Test fun aTwoSecondScrollNobodyReadsSendsAHandfulOfEventsAndRecomposesNothing() = runComposeUiTest {
    probe()
    lateinit var state: ScrollState
    lateinit var scope: CoroutineScope
    var compositions = 0
    val tap = EventTap()
    val guest = guestOnHost(tap) {
      val s = rememberScrollState()
      state = s
      compositions++
      column(s)()
    }
    setContent {
      scope = rememberCoroutineScope()
      Box(Modifier.size(400.dp, 300.dp)) { guest.root.Render(null) }
    }
    settle(guest)
    val events = tap.sent.size
    val batches = guest.wire.size
    val composed = compositions
    mainClock.advanceTimeBy(2000)
    sync(guest)
    assertEquals(events, tap.sent.size, "a column that does not scroll sends nothing")
    mainClock.autoAdvance = false
    val job = runOnIdle { scope.launch { real!!.hostAnimateScrollBy(2000f, tween(2000, easing = LinearEasing)) } }
    var sentAt = -1000L
    var before = tap.sent.size
    val end = mainClock.currentTime + 2000
    while (mainClock.currentTime < end) {
      mainClock.advanceTimeByFrame()
      Snapshot.sendApplyNotifications()
      guest.pump()
      if (tap.sent.size > before) {
        // Seen at the end of a frame, so up to one frame late.
        assertTrue(mainClock.currentTime - sentAt > SETTLE_MILLIS - 16, "reports ${mainClock.currentTime - sentAt} ms apart")
        sentAt = mainClock.currentTime
        before = tap.sent.size
      }
      // What a handler's first read would answer (`peek`: a read would ask the host for every frame from then on).
      val known = state.remote.peek(ScrollStateMembers.VALUE)!!.jsonPrimitive.int
      assertTrue(real!!.value - known <= SETTLE_MILLIS + 64, "a handler would read $known, the column is at ${real!!.value}")
    }
    mainClock.autoAdvance = true
    settle(guest)
    assertEquals(true, job.isCompleted)
    assertSame(state, "after the scroll")
    // Six positions on the way and the one at the end; the flags twice (a scroll began, and ended).
    assertEquals(9, tap.sent.size - events, "events of a two second scroll")
    assertEquals(batches, guest.wire.size, "the guest sent nothing back")
    assertEquals(composed, compositions, "and recomposed nothing")
    guest.close()
  }

  @Test fun scrollByAndAnimateScrollByReturnWhatComposeConsumed() = runComposeUiTest {
    probe()
    lateinit var state: ScrollState
    val guest = guestOnHost {
      val s = rememberScrollState()
      state = s
      column(s)()
    }
    show(guest)
    settle(guest)
    fun run(call: suspend () -> Float): Float {
      val d = GlobalScope.async(Dispatchers.Unconfined + guest.clock) { call() }
      repeat(300) { if (!d.isCompleted) sync(guest) }
      return d.getCompleted()
    }
    assertEquals(150f, run { state.scrollBy(150f) })
    assertEquals(150, real!!.value)
    assertEquals(150, state.value)
    assertEquals(-150f, run { state.scrollBy(-1000f) })
    assertEquals(0, state.value)
    assertEquals(300f, run { state.animateScrollBy(300f) })
    assertEquals(300, state.value)
    assertEquals(200f, run { state.scrollTo(500) })
    assertEquals(500, state.value)
    val to = GlobalScope.launch(Dispatchers.Unconfined + guest.clock) { state.animateScrollTo(100) }
    repeat(300) { if (!to.isCompleted) sync(guest) }
    assertTrue(to.isCompleted)
    assertEquals(100, real!!.value)
    guest.close()
  }

  @Test fun twoPlacesShareOneStateAsInCompose() = runComposeUiTest {
    probe()
    lateinit var state: ScrollState
    val guest = guestOnHost {
      val s = rememberScrollState()
      state = s
      s.value
      Column(GuestModifier.fillMaxSize()) {
        Column(GuestModifier.height(100.guestDp).verticalScroll(s)) { repeat(10) { GuestText("a $it", GuestModifier.height(100.guestDp)) } }
        Column(GuestModifier.height(100.guestDp).verticalScroll(s)) { repeat(10) { GuestText("b $it", GuestModifier.height(100.guestDp)) } }
      }
    }
    show(guest)
    settle(guest)
    scrollHost(guest, 250f)
    settle(guest)
    assertEquals(250, real!!.value)
    assertEquals(250, state.value)
    guest.close()
  }

  @Test fun aStateThatLeavesAndComesBackStaysWhereItWas() = runComposeUiTest {
    probe()
    lateinit var state: ScrollState
    var shown by mutableStateOf(true)
    val guest = guestOnHost {
      val s = rememberScrollState()
      state = s
      if (shown) column(s)()
    }
    show(guest)
    settle(guest)
    scrollHost(guest, 640f)
    settle(guest)
    shown = false
    settle(guest)
    real = null
    shown = true
    settle(guest)
    assertEquals(640, real!!.value, "the new host state starts where the old one was")
    assertEquals(640, state.value)
    guest.close()
  }

  /** The state moves to another place in one frame: the old place is forgotten after the new one took it. */
  private fun handover(second: @androidx.compose.runtime.Composable (ScrollState) -> Unit) = runComposeUiTest {
    probe()
    lateinit var state: ScrollState
    var other by mutableStateOf(false)
    val guest = guestOnHost {
      val s = rememberScrollState()
      state = s
      s.value
      if (other) second(s) else column(s)()
    }
    show(guest)
    settle(guest)
    scrollHost(guest, 100f)
    other = true
    settle(guest)
    val job = GlobalScope.launch(Dispatchers.Unconfined + guest.clock) { state.scrollTo(300) }
    repeat(100) { if (!job.isCompleted) sync(guest) }
    assertTrue(job.isCompleted, "scrollTo never returned")
    assertEquals(300, state.value)
    scrollHost(guest, 40f)
    settle(guest)
    assertEquals(340, state.value)
    guest.close()
  }

  @Test fun aStateSwappedBetweenAnIfAndAnElseStaysAlive() = handover { s -> column(s)() }

  @Test fun aStateThatTurnsFromVerticalToHorizontalScrollStaysAlive() = handover { s ->
    Row(GuestModifier.fillMaxSize().horizontalScroll(s)) {
      repeat(30) { GuestText("cell $it", GuestModifier.width(100.guestDp)) }
    }
  }
}
