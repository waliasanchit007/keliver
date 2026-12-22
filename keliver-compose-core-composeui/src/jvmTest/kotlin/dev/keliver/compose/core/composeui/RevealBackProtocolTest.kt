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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.down
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.up
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.material3.IconButton
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.core.KeliverNavBackButton
import dev.keliver.nav.core.revealsPrepared
import dev.keliver.protocol.Event
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * NF5 B4d over the REAL protocol, host and guest together (the guest's Compose runtime, keliver-nav and the generated renderers,
 * JSON on the wire): back during a reveal at 0, 20, 80 and 200 ms, two backs, a back in the frame that goes live, after a decline,
 * a guest that never acks, a guest that dies, a swap, and the shell's own back button beside the same button live.
 *
 * One host frame is [frame], one guest frame (both recomposers, the batch applied, then the host's frame) is [guestFrame], each
 * by the test (`mainClock.autoAdvance = false`). Time is [now]: no test reads a real clock.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, ExperimentalKeliverNavKindApi::class, KeliverGeneratedApi::class)
class RevealBackProtocolTest {
  private val reveal = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2, KeliverHostFeatures.NAV_REVEAL_1)
  private var now = 0L
  private val box = DrawBack()
  private val guest = GuestBack()

  private val rows: @Composable (RevealRig) -> Unit = { rig ->
    Column {
      Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(1)) }.revealsPrepared(rig.kind)) { GuestText("row 1") }
      // A row whose click does not navigate: the guest declines the reveal (noNavigation).
      Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { }.revealsPrepared(rig.kind)) { GuestText("row nothing") }
    }
  }

  private fun rig(
    detail: @Composable (RevealRig, RevealRoute.Detail?) -> Unit = { _, route -> GuestText("detail ${route?.id}") },
  ) = RevealRig(features = reveal, list = rows, detail = detail, back = box).also { box.addCallback(guest.callback) }

  private fun ComposeUiTest.begin(r: RevealRig): RevealRig {
    r.start(this)
    r.container().revealClock = { now }
    mainClock.autoAdvance = false
    listKey = r.container().entries.widgets.map { it as ComposeUiExtraRetainedEntry }.first { it.state == ENTRY_STATE_SHOWN }.key!!
    return r
  }

  private fun ComposeUiTest.frame() {
    Snapshot.sendApplyNotifications()
    mainClock.advanceTimeByFrame()
  }

  /** The guest's frames, each batch applied, WITHOUT the host's frame (a batch that has landed and nothing has drawn it yet). */
  private fun ComposeUiTest.guestApplied(r: RevealRig) {
    repeat(4) {
      r.host.pump()
      r.host.entryClocks.toList().forEach { r.host.pump(it) }
    }
  }

  private fun ComposeUiTest.guestFrame(r: RevealRig) {
    guestApplied(r)
    frame()
  }

  private fun RevealRig.placedKey(): String? =
    (container().entries.widgets.getOrNull(container().counts.placedIndex) as? ComposeUiExtraRetainedEntry)?.key

  /** What the container placed in its last layout: the list, or the detail (the kind's entry), inert or live. */
  private fun RevealRig.screen(): String {
    val key = placedKey() ?: return "nothing"
    return (if (key == listKey) "list" else "detail") + if (container().counts.placedInert) " (inert)" else ""
  }

  /** The list's entry key, read when the rig starts (the entry shown then). */
  private var listKey: String = ""

  private fun Event.name(): String = when {
    tag.value == 5 && args.size == 2 -> "reveal"
    tag.value == 1000 -> "click"
    tag.value == 2 -> "back"
    tag.value == 6 -> "cancelReveal"
    tag.value == 7 -> "revealLive"
    else -> "event${tag.value}"
  }

  /** What the guest was sent, task by task (the lazy list's viewport reports are not the tests' business). */
  private fun RevealRig.tasks(): List<List<String>> =
    host.tasks.map { task -> task.map { it.name() } }.filter { task -> task.any { it == "reveal" || it == "click" || it == "cancelReveal" || it == "revealLive" || it == "back" } }

  private fun ComposeUiTest.assertNoDetail() {
    onAllNodesWithText("detail 1").assertCountEquals(0)
  }

  private fun ComposeUiTest.tapRow(text: String = "row 1") = onNodeWithText(text).performClick()

  // ---- back at each moment -------------------------------------------------------------------------------------------------

  @Test
  fun backAt0_20_80And200MsAfterTheTapTheListIsDrawnTheGuestIsToldOnceAndEndsOnTheList() {
    for (at in listOf(0L, 20L, 80L, 200L)) {
      val local = GuestBack()
      runComposeUiTest {
        val b = DrawBack()
        b.addCallback(local.callback)
        val r = begin(RevealRig(features = reveal, list = rows, back = b))
        try {
          now = 0
          tapRow()
          assertEquals(1, b.callbacks.size - 1, "back at $at ms: the reveal's callback is registered by the tap itself")
          frame()
          assertEquals("detail (inert)", r.screen())
          now = at
          runOnUiThread { b.userBack() }
          frame()
          assertEquals("list", r.screen(), "back at $at ms: the list, live, in the next frame")
          assertNoDetail()
          assertEquals(listOf(listOf("reveal", "click"), listOf("cancelReveal")), r.tasks(), "back at $at ms: the guest got the click, then the cancel")
          assertEquals(0, local.presses, "back at $at ms: the guest's own callback never saw it")
          assertEquals(0, b.activityBacks, "back at $at ms: the app is still open")
          // The guest catches up: the click navigated, the cancel undid it and acked. The list is on screen in every frame.
          repeat(3) {
            guestFrame(r)
            assertEquals("list", r.screen())
            assertNoDetail()
          }
          assertNull(r.container().revealMachine.state, "back at $at ms: the ack ended it")
          assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack, "back at $at ms: the guest's stack ends on the list")
          assertTrue(b.callbacks.size == 1 && b.callbacks.single() === local.callback, "back at $at ms: nothing of the reveal is left")
        } finally {
          r.host.close()
        }
      }
    }
  }

  @Test
  fun twoBacksWithin100MsTheSecondIsHeldAndGoesOnceToTheGuestsCallbackAfterTheAck() = runComposeUiTest {
    val r = begin(rig())
    try {
      tapRow()
      frame()
      now = 20
      runOnUiThread { box.userBack() }
      now = 90
      runOnUiThread { box.userBack() }
      frame()
      assertEquals(0, guest.presses, "held: the guest's callback has not seen it")
      assertEquals(listOf(listOf("reveal", "click"), listOf("cancelReveal")), r.tasks(), "and no back event went to the guest")
      repeat(3) { guestFrame(r) }
      assertNull(r.container().revealMachine.state)
      assertEquals(1, guest.presses, "after the ack it is dispatched once, as a back on the list")
      assertEquals(0, box.activityBacks)
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack, "the guest popped nothing it should not have")
      repeat(2) { guestFrame(r) }
      assertEquals(1, guest.presses)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aHeldBackGoesToTheActivityWhenTheGuestsCallbackIsDisabled() = runComposeUiTest {
    val disabled = DrawBack()
    val off = GuestBack(enabled = false)
    disabled.addCallback(off.callback)
    val r = begin(RevealRig(features = reveal, list = rows, back = disabled))
    try {
      tapRow()
      frame()
      runOnUiThread { disabled.userBack() }
      runOnUiThread { disabled.userBack() }
      repeat(3) { guestFrame(r) }
      assertEquals(0, off.presses)
      assertEquals(1, disabled.activityBacks, "the list has nothing to pop: the activity, once")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun backInTheFrameThatGoesLiveIsTheRevealsWhenTheBatchHasNotBeenDrawnAndTheStacksAfter() = runComposeUiTest {
    // The bind and its content applied, the host's frame not yet run: the user left before seeing the detail.
    run {
      val r = begin(rig())
      try {
        tapRow()
        frame()
        guestApplied(r)
        runOnUiThread { box.userBack() }
        frame()
        assertEquals("list", r.screen())
        assertNoDetail()
        assertTrue(r.tasks().contains(listOf("cancelReveal")))
        repeat(3) { guestFrame(r) }
        assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack)
        assertNoDetail()
      } finally {
        r.host.close()
      }
    }
  }

  @Test
  fun backAfterTheDetailIsLiveIsTheRetainedBackAsBeforeAndTheRevealIsOver() = runComposeUiTest {
    val local = DrawBack()
    val r = begin(RevealRig(features = reveal, list = rows, back = local))
    try {
      tapRow()
      frame()
      guestFrame(r)
      assertEquals("detail", r.screen())
      assertNull(r.container().revealMachine.state)
      frame()
      val adds = local.adds
      runOnUiThread { local.userBack() }
      frame()
      assertEquals("list", r.screen(), "the retained stack went back on the host, in the frame of the press")
      assertTrue(r.tasks().none { it == listOf("cancelReveal") }, "no cancel: the reveal was over")
      assertEquals(0, local.activityBacks)
      assertTrue(local.adds >= adds)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun backAfterADeclineIsTheActivitysAndNothingIsLeftBehind() = runComposeUiTest {
    val r = begin(rig())
    try {
      tapRow("row nothing")
      frame()
      assertEquals("detail (inert)", r.screen())
      repeat(2) { guestFrame(r) }
      assertEquals("list", r.screen())
      assertNull(r.container().revealMachine.state)
      assertTrue(box.callbacks.single() === guest.callback, "the callback went with the decline")
      runOnUiThread { box.userBack() }
      assertEquals(1, guest.presses, "an ordinary back, the guest's own callback first")
      assertTrue(r.tasks().none { it == listOf("cancelReveal") })
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aGuestSlowerThanCancelLimitHasTheHeldBackReleasedOnceAndNoFrameDrawsTheDetail() = runComposeUiTest {
    val r = begin(rig())
    try {
      tapRow()
      frame()
      now = 20
      runOnUiThread { box.userBack() }
      now = 300
      runOnUiThread { box.userBack() }
      frame()
      assertEquals(0, guest.presses)
      now = 20 + CANCEL_LIMIT_MS
      frame()
      assertEquals(1, guest.presses, "at the limit the held back goes on, once")
      assertTrue(box.callbacks.single() === guest.callback, "and the reveal's callback is gone")
      assertEquals("list", r.screen())
      // The guest answers at 2 s: the ack arrives, the list stays, nothing is dispatched again, the detail was never drawn.
      now = 2_000
      repeat(3) {
        guestFrame(r)
        assertEquals("list", r.screen())
        assertNoDetail()
      }
      assertEquals(1, guest.presses)
      assertEquals(0, box.activityBacks)
      assertNull(r.container().revealMachine.state)
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun theGuestKilledAt50MsLeavesNoShellNoHeldBackAndNoCallback() = runComposeUiTest {
    val r = begin(rig())
    try {
      tapRow()
      frame()
      now = 20
      runOnUiThread { box.userBack() }
      runOnUiThread { box.userBack() } // held
      now = 50
      r.host.close() // the guest is gone: it will never answer
      r.present = false // and the host drops its content
      frame()
      frame()
      assertTrue(box.callbacks.single() === guest.callback, "no callback left behind")
      assertEquals(0, guest.presses, "the held back died with the guest it was meant for")
      assertEquals(0, box.activityBacks)
      assertNull(r.container().revealMachine.state)
      runOnUiThread { box.userBack() }
      assertEquals(1, guest.presses, "the next back is an ordinary back")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aCodeSwapBetweenTheClickAndTheFirstCompositionLeavesNoCallbackAndTheNextBackIsOrdinary() = runComposeUiTest {
    val r = begin(rig())
    try {
      tapRow()
      assertEquals(2, box.callbacks.size, "the tap added the callback")
      r.present = false // the code swaps before any frame composes
      frame()
      frame()
      assertTrue(box.callbacks.single() === guest.callback)
      assertEquals(box.adds - 1, box.removes)
      assertNull(r.container().revealMachine.state)
      // The new code's view: no reveal, no inert shell.
      r.present = true
      frame()
      frame()
      assertFalse(r.container().revealMachine.inert)
      assertEquals("list", r.screen())
      runOnUiThread { box.userBack() }
      assertEquals(1, guest.presses)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun anAppWithoutRevealsRegistersNothingForThem() = runComposeUiTest {
    val b = DrawBack()
    val r = RevealRig(features = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2), kinds = false, back = b)
    r.start(this)
    mainClock.autoAdvance = false
    try {
      val before = b.adds
      frame()
      r.nav.navigate(RevealRoute.Detail(7))
      repeat(3) { guestFrame(r) }
      runOnUiThread { b.userBack() }
      frame()
      // Whatever the retained stack registers is as before (it adds its own callback when it can go back); the reveal adds none.
      assertFalse(r.container().revealMachine.backCallbackRegistered)
      assertTrue(b.adds - before <= 2, "only the stack's own callback")
      assertEquals(0, r.container().counts.framesAsked)
    } finally {
      r.host.close()
    }
  }

  // ---- The shell's own back button ---------------------------------------------------------------------------------------

  /** The detail screen of an app that writes `KeliverNavBackButton` where it would write `IconButton`. */
  private fun backButtonDetail(pops: IntArray, marked: Boolean = true): @Composable (RevealRig, RevealRoute.Detail?) -> Unit = { rig, route ->
    Column {
      if (marked) {
        KeliverNavBackButton(onClick = {
          pops[0]++
          rig.nav.pop()
        }) { GuestText("back button") }
      } else {
        IconButton(onClick = {
          pops[0]++
          rig.nav.pop()
        }) { GuestText("plain button") }
      }
      GuestText("detail ${route?.id}")
    }
  }

  private fun ComposeUiTest.tapButtonAtTopLeft() {
    onRoot().performTouchInput { click(Offset(24f, 24f)) }
  }

  @Test
  fun aTapOnTheShellsOwnBackButtonIsTheRevealsBackAndTheSameButtonLiveIsAnOrdinaryBack() = runComposeUiTest {
    val pops = IntArray(1)
    val r = begin(rig(backButtonDetail(pops)))
    try {
      tapRow()
      frame()
      assertEquals("detail (inert)", r.screen())
      // In the shell: the container hears the tap, the guest's onClick does not run.
      tapButtonAtTopLeft()
      frame()
      assertEquals("list", r.screen(), "the list in the next frame")
      assertEquals(0, pops[0], "the button's own click never ran in the shell")
      assertEquals(listOf(listOf("reveal", "click"), listOf("cancelReveal")), r.tasks())
      assertEquals(0, box.activityBacks)
      repeat(3) { guestFrame(r) }
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack)
      assertEquals(0, pops[0])
    } finally {
      r.host.close()
    }
    // Live: the same button is an ordinary back.
    runComposeUiTest {
      val live = IntArray(1)
      val r2 = begin(rig(backButtonDetail(live)))
      try {
        tapRow()
        frame()
        guestFrame(r2)
        assertEquals("detail", r2.screen())
        assertNull(r2.container().revealMachine.state)
        onNodeWithText("back button").performClick()
        assertEquals(1, live[0], "its own click ran")
        repeat(3) { guestFrame(r2) }
        assertEquals(listOf<RevealRoute>(RevealRoute.List), r2.nav.backstack, "an ordinary back: the guest popped")
        assertTrue(r2.tasks().none { it == listOf("cancelReveal") }, "no reveal back")
      } finally {
        r2.host.close()
      }
    }
  }

  @Test
  fun aTapOutsideTheBackButtonOrAFingerThatLeavesItIsNotTheRevealsBack() = runComposeUiTest {
    val pops = IntArray(1)
    val r = begin(rig(backButtonDetail(pops)))
    try {
      tapRow()
      frame()
      onRoot().performTouchInput { click(Offset(150f, 90f)) }
      frame()
      assertEquals("detail (inert)", r.screen(), "a tap elsewhere on the shell does nothing")
      onRoot().performTouchInput {
        down(Offset(24f, 24f))
        moveTo(Offset(150f, 90f))
        up()
      }
      frame()
      assertEquals("detail (inert)", r.screen(), "a press that leaves the button is no tap")
      assertEquals(0, pops[0])
      assertIs<RevealState.Revealed>(r.container().revealMachine.state)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun anUnmarkedButtonInTheShellIsInertLikeTheRest() = runComposeUiTest {
    val pops = IntArray(1)
    val r = begin(rig(backButtonDetail(pops, marked = false)))
    try {
      tapRow()
      frame()
      tapButtonAtTopLeft()
      frame()
      assertEquals("detail (inert)", r.screen())
      assertEquals(0, pops[0])
    } finally {
      r.host.close()
    }
  }

  @Test
  fun theMarkTravelsWhereTheHostDoesNotRevealAndIsIgnoredTheButtonBeingAnOrdinaryOne() = runComposeUiTest {
    val pops = IntArray(1)
    val r = RevealRig(
      features = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2),
      list = { rig -> GuestText("list").also { rig.nav } },
      detail = { rig, route ->
        Column {
          KeliverNavBackButton(onClick = {
            pops[0]++
            rig.nav.pop()
          }) { GuestText("back button") }
          GuestText("detail ${route?.id}")
        }
      },
      back = box,
    )
    r.start(this)
    mainClock.autoAdvance = false
    try {
      r.nav.navigate(RevealRoute.Detail(1))
      repeat(3) { guestFrame(r) }
      onNodeWithText("back button").assertExists()
      // Like `revealsPrepared`, the mark always travels (an ordinary modifier function); a host that does not reveal ignores it.
      assertTrue(r.wireText().contains("10000521"), "the mark is on the wire")
      assertNull(r.container().revealMachine.state, "and the host reveals nothing")
      onNodeWithText("back button").performClick()
      Snapshot.sendApplyNotifications()
      assertEquals(1, pops[0], "the button is an ordinary button: its own click ran")
    } finally {
      r.host.close()
    }
  }

  /** `enabled = false` is honoured: the host does not act on the mark of a disabled button. */
  @Test
  fun aDisabledMarkIsNotATarget() = runComposeUiTest {
    val r = begin(
      rig { rig, route ->
        Column {
          KeliverNavBackButton(onClick = { rig.nav.pop() }, enabled = false) { GuestText("back button") }
          GuestText("detail ${route?.id}")
        }
      },
    )
    try {
      tapRow()
      frame()
      assertEquals("detail (inert)", r.screen())
      tapButtonAtTopLeft()
      frame()
      assertEquals("detail (inert)", r.screen(), "a tap on a disabled back button is not the reveal's back")
      assertIs<RevealState.Revealed>(r.container().revealMachine.state)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aFingerThatLeavesTheButtonAndComesBackIsNoTap() = runComposeUiTest {
    val pops = IntArray(1)
    val r = begin(rig(backButtonDetail(pops)))
    try {
      tapRow()
      frame()
      onRoot().performTouchInput {
        down(Offset(24f, 24f))
        moveTo(Offset(150f, 90f))
        moveTo(Offset(24f, 24f))
        up()
      }
      frame()
      assertEquals("detail (inert)", r.screen(), "a drag that went out and came back is a drag, not a tap")
      assertIs<RevealState.Revealed>(r.container().revealMachine.state)
      // A tap with a small wobble (inside the touch slop) is a tap.
      onRoot().performTouchInput {
        down(Offset(24f, 24f))
        moveTo(Offset(26f, 25f))
        up()
      }
      frame()
      assertEquals("list", r.screen())
    } finally {
      r.host.close()
    }
  }

  // ---- Core's TopAppBar: the navigationIcon slot is back in an inert shell, nothing written by the app ---------------------------

  /** The app's ordinary `IconButton`: nothing in it is Keliver's. */
  private fun navIcon(pops: IntArray): @Composable (RevealRig) -> Unit = { rig ->
    IconButton(onClick = {
      pops[0]++
      rig.nav.pop()
    }) { GuestText("nav icon") }
  }

  private fun topBarDetail(icon: @Composable (RevealRig) -> Unit): @Composable (RevealRig, RevealRoute.Detail?) -> Unit = { rig, route ->
    Column {
      @OptIn(ExperimentalKeliverNavKindApi::class)
      dev.keliver.compose.material3.TopAppBar(title = { GuestText("title") }, navigationIcon = { icon(rig) })
      GuestText("detail ${route?.id}")
    }
  }

  @Test
  fun aTapOnTheNavigationIconOfATopAppBarIsTheRevealsBackAndLiveItIsTheAppsOwnButton() = runComposeUiTest {
    val pops = IntArray(1)
    val r = begin(rig(topBarDetail(navIcon(pops))))
    try {
      tapRow()
      frame()
      assertEquals("detail (inert)", r.screen())
      tapButtonAtTopLeft()
      frame()
      assertEquals("list", r.screen(), "the list in the next frame, decided by the host alone")
      assertEquals(0, pops[0], "the app's own click never ran in the shell")
      assertEquals(listOf(listOf("reveal", "click"), listOf("cancelReveal")), r.tasks())
      assertEquals(0, box.activityBacks)
    } finally {
      r.host.close()
    }
    runComposeUiTest {
      val live = IntArray(1)
      val r2 = begin(rig(topBarDetail(navIcon(live))))
      try {
        tapRow()
        frame()
        guestFrame(r2)
        assertEquals("detail", r2.screen())
        onNodeWithText("nav icon").performClick()
        assertEquals(1, live[0], "live: the app's ordinary button")
        repeat(3) { guestFrame(r2) }
        assertEquals(listOf<RevealRoute>(RevealRoute.List), r2.nav.backstack)
        assertTrue(r2.tasks().none { it == listOf("cancelReveal") }, "no reveal back")
      } finally {
        r2.host.close()
      }
    }
  }

  @Test
  fun aMenuIconInTheNavigationIconSlotIsBackDuringTheRevealToo() = runComposeUiTest {
    val r = begin(rig(topBarDetail { GuestText("menu") }))
    try {
      tapRow()
      frame()
      tapButtonAtTopLeft()
      frame()
      assertEquals("list", r.screen(), "whatever the slot holds, a tap on it in the shell is back to the list")
      assertEquals(listOf(listOf("reveal", "click"), listOf("cancelReveal")), r.tasks())
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aTopAppBarOutsideTheSlotIsNotBack() = runComposeUiTest {
    val r = begin(rig(topBarDetail { GuestText("menu") }))
    try {
      tapRow()
      frame()
      onRoot().performTouchInput { click(Offset(150f, 24f)) } // on the bar, not on the slot
      frame()
      assertEquals("detail (inert)", r.screen())
    } finally {
      r.host.close()
    }
  }

  // ---- A real guest BackHandler(enabled = nav.canPop) { nav.pop() }, its state travelling late as in production ------------------

  private fun ComposeUiTest.realGuest(): RevealRig {
    val r = RevealRig(features = reveal, list = rows, back = box, guestBackHandler = true)
    return begin(r).also { r.bridge.flush() }
  }

  @Test
  fun withTheListAtTheRootAHeldBackAfterTheAckReachesTheActivityAndIsNotLostInAStalePop() = runComposeUiTest {
    val r = realGuest()
    try {
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack)
      tapRow()
      guestApplied(r) // the click navigated: the guest's BackHandler is enabled now, and its state reaches the host
      r.bridge.flush()
      now = 20
      runOnUiThread { box.userBack() } // the reveal's back (the batch has landed, nothing has drawn it)
      now = 40
      runOnUiThread { box.userBack() } // held
      assertEquals(0, box.activityBacks)
      // The cancel undoes the navigation, the guest's BackHandler is disabled, the ack lands: the enabled flow has not arrived.
      guestApplied(r)
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack, "the cancel undid the navigation")
      // Frames until the host sees the ack. The guest's new back state has NOT landed at that moment (it travels on its own flow)...
      var frames = 0
      while (r.container().revealMachine.state != null && frames++ < 8) frame()
      assertNull(r.container().revealMachine.state, "the ack ended the reveal")
      assertEquals(0, box.activityBacks, "the held back did not go to the stale callback and is not yet dispatched")
      // ...and lands within a frame of it.
      r.bridge.flush()
      repeat(4) { frame() }
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack, "no stale pop() ran")
      assertEquals(1, box.activityBacks, "the held back reached the activity: the list is the root")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aBackAtTheRootOfARealGuestReachesTheActivityAndWithADetailItIsTheGuestsPop() = runComposeUiTest {
    val r = realGuest()
    try {
      runOnUiThread { box.userBack() }
      assertEquals(1, box.activityBacks, "the root: no enabled callback anywhere")
      // With a live detail the guest's BackHandler is enabled and pops.
      tapRow()
      guestFrame(r)
      r.bridge.flush()
      assertEquals(listOf<RevealRoute>(RevealRoute.List, RevealRoute.Detail(1)), r.nav.backstack)
      runOnUiThread { box.userBack() }
      guestApplied(r)
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack, "the real BackHandler popped it")
    } finally {
      r.host.close()
    }
  }
}
