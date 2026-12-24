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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.down
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.moveTo
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.up
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.combinedClickable
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.material3.Button
import dev.keliver.compose.material3.Card
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.ripple
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.semantics.Role
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.nav.ExperimentalKeliverNavApi
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.core.revealsPrepared
import dev.keliver.protocol.Event
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * NF5 B4c over the REAL protocol, host and guest together (the guest's Compose runtime, keliver-nav and the generated renderers,
 * JSON on the wire): a tap on a row marked `Modifier.revealsPrepared(kind)` shows the prepared screen in the tap's own frame and
 * sends `reveal(t)` and the row's click in ONE task, in that order; every gesture that is not a click of that row sends neither.
 *
 * One host frame is [frame] and one guest frame (both recomposers, and the batch applied) is [guestFrame], each by the test
 * (`mainClock.autoAdvance = false`): the tables name what the container placed in each. Time is [now]; no test reads a real clock.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, ExperimentalKeliverNavApi::class, KeliverGeneratedApi::class)
class RevealClickTest {
  private val container2 = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2)
  private val reveal = container2 + KeliverHostFeatures.NAV_REVEAL_1
  private var now = 0L

  /** Rows of the list, each opening `Detail(id)`; the app writes nothing but Compose and the one modifier. */
  private val rows: @Composable (RevealRig) -> Unit = { rig ->
    Column {
      Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(1)) }.revealsPrepared(rig.kind)) { GuestText("row 1") }
      Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(2)) }.revealsPrepared(rig.kind)) { GuestText("row 2") }
    }
  }

  private fun ComposeUiTest.begin(r: RevealRig): RevealRig {
    r.start(this)
    r.container().revealClock = { now }
    mainClock.autoAdvance = false
    return r
  }

  private fun ComposeUiTest.frame() {
    Snapshot.sendApplyNotifications()
    mainClock.advanceTimeByFrame()
  }

  private fun ComposeUiTest.guestFrame(r: RevealRig) {
    repeat(4) {
      r.host.pump()
      r.host.entryClocks.toList().forEach { r.host.pump(it) }
    }
    frame()
  }

  private fun RevealRig.entry(state: Int) =
    container().entries.widgets.map { it as ComposeUiExtraRetainedEntry }.first { it.state == state }

  private fun RevealRig.keyOf(state: Int): String = entry(state).key!!

  /** What the container placed in its last layout, in the table's words. */
  private fun RevealRig.screen(listKey: String, detailKey: String): String {
    val c = container().counts
    val name = when (val key = placedKey()) {
      listKey -> "list"
      detailKey -> "detail"
      null -> "nothing"
      else -> "other($key)"
    }
    return name + if (c.placedInert) " (inert)" else ""
  }

  /** The key of the entry the container placed in its last layout, null if none. */
  private fun RevealRig.placedKey(): String? =
    (container().entries.widgets.getOrNull(container().counts.placedIndex) as? ComposeUiExtraRetainedEntry)?.key

  /** The event in the words of the table: `reveal` (the container's tag 5), the row's `click` (the modifier channel's tag 1000), or its tag. */
  private fun Event.name(): String = when {
    tag.value == 5 && args.size == 2 -> "reveal"
    tag.value == 1000 -> "click"
    tag.value == 2 -> "back"
    tag.value == 6 -> "cancelReveal"
    tag.value == 7 -> "revealLive"
    else -> "event${tag.value}"
  }

  /** The tasks that hold a reveal or a row's click, in words (the lazy list's own viewport and field reports are not the tests' business). */
  private fun RevealRig.tasks(): List<List<String>> =
    host.tasks.map { task -> task.map { it.name() } }
      .filter { task -> task.any { it == "reveal" || it == "click" || it.startsWith("event") && it != "event13" && it != "event14" } }

  private fun ComposeUiTest.tap(text: String) = onNodeWithText(text).performClick()

  // ---- 1. The tap, frame by frame ---------------------------------------------------------------------------------------------

  @Test
  fun aTapShowsTheShellInItsOwnFrameThenTheBoundDetailThenGoesLive() = runComposeUiTest {
    val r = begin(RevealRig(features = reveal, list = rows))
    try {
      val listKey = r.keyOf(ENTRY_STATE_SHOWN)
      val detailKey = r.keyOf(ENTRY_STATE_PREPARED)
      assertEquals("list", r.screen(listKey, detailKey))
      tap("row 1")
      // The task: reveal(1, key) then the click, in ONE task (the one-task proof is FrameTapWiringTest's, on the real Zipline service).
      assertEquals(listOf(listOf("reveal", "click")), r.tasks())
      val revealEvent = r.host.tasks.single().first()
      assertEquals(detailKey, (revealEvent.args[1] as kotlinx.serialization.json.JsonPrimitive).content, "the reveal names the kind's prepared entry")
      // Frame 1 (the tap's own host frame): the shell, inert. The guest has not answered yet.
      frame()
      assertEquals("detail (inert)", r.screen(listKey, detailKey))
      onAllNodesWithText("detail 1").assertCountEquals(0)
      // Guest frame: the click navigated, the entry is bound and the answer is in the batch of its new state; the host frame binds.
      guestFrame(r)
      assertEquals("detail", r.screen(listKey, detailKey), "live in the frame its state and content were both applied")
      onNodeWithText("detail 1").assertExists()
      assertEquals(listOf(RevealAnswer(lastRevealToken, RevealOutcome.Bind(detailKey))), r.container().revealAnswers)
      assertEquals(listOf<RevealRoute>(RevealRoute.List, RevealRoute.Detail(1)), r.nav.backstack)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun theCardWithAnOnClickRevealsTheSameWay() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Card(onClick = { rig.nav.navigate(RevealRoute.Detail(3)) }, modifier = GuestModifier.revealsPrepared(rig.kind)) { GuestText("card 3") }
        },
      ),
    )
    try {
      val listKey = r.keyOf(ENTRY_STATE_SHOWN)
      val detailKey = r.keyOf(ENTRY_STATE_PREPARED)
      tap("card 3")
      assertEquals(listOf(listOf("reveal", "click")), r.tasks().map { task -> task.map { if (it.startsWith("event")) "click" else it } })
      frame()
      assertEquals("detail (inert)", r.screen(listKey, detailKey))
      guestFrame(r)
      assertEquals("detail", r.screen(listKey, detailKey))
      onNodeWithText("detail 3").assertExists()
    } finally {
      r.host.close()
    }
  }

  @Test
  fun theModifierWorksInEitherOrderOfTheChain() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Row(GuestModifier.fillMaxWidth().height(40.dp).revealsPrepared(rig.kind).clickable { rig.nav.navigate(RevealRoute.Detail(4)) }) { GuestText("row 4") }
        },
      ),
    )
    try {
      tap("row 4")
      assertEquals(listOf(listOf("reveal", "click")), r.tasks())
    } finally {
      r.host.close()
    }
  }

  /** A row through each click of design §46: the mark wraps each one's `onClick`. */
  private val newClicks: List<Pair<String, (RevealRig) -> GuestModifier>> = listOf(
    "clickable with a label and a role" to { rig -> GuestModifier.clickable(onClickLabel = "Open", role = Role.Button) { rig.nav.navigate(RevealRoute.Detail(6)) } },
    "clickable with no ripple" to { rig -> GuestModifier.clickable(interactionSource = null, indication = null) { rig.nav.navigate(RevealRoute.Detail(6)) } },
    "clickable with a ripple" to { rig -> GuestModifier.clickable(interactionSource = null, indication = ripple(bounded = false)) { rig.nav.navigate(RevealRoute.Detail(6)) } },
    "combinedClickable with a long click" to { rig -> GuestModifier.combinedClickable(onLongClick = {}) { rig.nav.navigate(RevealRoute.Detail(6)) } },
    "combinedClickable with no ripple" to { rig -> GuestModifier.combinedClickable(interactionSource = null, indication = null) { rig.nav.navigate(RevealRoute.Detail(6)) } },
  )

  @Test
  fun aRowThroughEachNewClickRevealsTheSameWay() {
    for ((what, click) in newClicks) {
      runComposeUiTest {
        val r = begin(
          RevealRig(
            features = reveal,
            list = { rig -> Row(click(rig).fillMaxWidth().height(40.dp).revealsPrepared(rig.kind)) { GuestText("row 6") } },
          ),
        )
        try {
          val listKey = r.keyOf(ENTRY_STATE_SHOWN)
          val detailKey = r.keyOf(ENTRY_STATE_PREPARED)
          tap("row 6")
          assertEquals(listOf(listOf("reveal", "click")), r.tasks(), what)
          frame()
          assertEquals("detail (inert)", r.screen(listKey, detailKey), what)
          guestFrame(r)
          assertEquals("detail", r.screen(listKey, detailKey), what)
          onNodeWithText("detail 6").assertExists()
        } finally {
          r.host.close()
        }
      }
    }
  }

  @Test
  fun aLongPressOnACombinedRowRevealsNothing() = runComposeUiTest {
    var held = 0
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Row(
            GuestModifier.fillMaxWidth().height(40.dp)
              .combinedClickable(onLongClick = { held++ }) { rig.nav.navigate(RevealRoute.Detail(7)) }.revealsPrepared(rig.kind),
          ) { GuestText("row 7") }
        },
      ),
    )
    try {
      onNodeWithText("row 7").performTouchInput { longClick() }
      // The long press is a modifier event too (tag 1000, "click" in `name()`), sent alone: no reveal.
      assertEquals(listOf(listOf("click")), r.tasks(), "a long press reveals nothing")
      guestFrame(r)
      assertEquals(1, held)
      assertEquals(null, r.container().revealMachine.state)
    } finally {
      r.host.close()
    }
  }

  // ---- 2. What is not a click ---------------------------------------------------------------------------------------------------

  private fun ComposeUiTest.assertNothingRevealed(r: RevealRig, what: String) {
    assertEquals(emptyList(), r.tasks(), "$what: nothing was sent")
    frame()
    assertEquals(null, r.container().revealMachine.state, "$what: no reveal")
    assertEquals("list", r.screen(r.keyOf(ENTRY_STATE_SHOWN), r.keyOf(ENTRY_STATE_PREPARED)))
  }

  @Test
  fun aPressThatLeavesTheRowAndLiftsOutsideIsNotAClick() = runComposeUiTest {
    val r = begin(RevealRig(features = reveal, list = rows))
    try {
      onNodeWithText("row 1").performTouchInput {
        down(center)
        moveTo(Offset(center.x, center.y + 400f))
        up()
      }
      assertNothingRevealed(r, "a press that moved out of the row")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aDisabledRowSendsNothing() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Row(GuestModifier.fillMaxWidth().height(40.dp).clickable(enabled = false) { rig.nav.navigate(RevealRoute.Detail(5)) }.revealsPrepared(rig.kind)) { GuestText("row 5") }
        },
      ),
    )
    try {
      tap("row 5")
      assertNothingRevealed(r, "a disabled row")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aTapOnATrailingButtonInTheRowIsNotTheRowsClick() = runComposeUiTest {
    var paid = 0
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Row(GuestModifier.fillMaxWidth().height(60.dp).clickable { rig.nav.navigate(RevealRoute.Detail(6)) }.revealsPrepared(rig.kind)) {
            GuestText("row 6")
            Button(onClick = { paid++ }) { GuestText("pay") }
          }
        },
      ),
    )
    try {
      tap("pay")
      // The button's own click is an ordinary one: it reaches the guest alone, and the row's does not run.
      assertEquals(1, r.tasks().size)
      assertEquals(1, r.tasks().single().size)
      assertTrue("reveal" !in r.tasks().single())
      guestFrame(r)
      assertEquals(1, paid)
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack, "the row's click did not run")
      assertEquals(null, r.container().revealMachine.state)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun twoFingersOnTwoRowsOfOneKindRevealOneAndTheOthersClickNeverReachesTheGuest() = runComposeUiTest {
    val r = begin(RevealRig(features = reveal, list = rows))
    try {
      onNodeWithText("row 1").performTouchInput {
        down(0, center)
        // Second finger on the row below, in the same gesture and so the same frame.
        down(1, Offset(center.x, center.y + 40f * density))
        up(0)
        up(1)
      }
      assertEquals(listOf(listOf("reveal", "click")), r.tasks(), "one reveal, one click: the second finger's click never left the host")
      guestFrame(r)
      assertEquals(listOf<RevealRoute>(RevealRoute.List, RevealRoute.Detail(1)), r.nav.backstack)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun twoTapsOnTwoRowsInOneFrameRevealOnce() = runComposeUiTest {
    val r = begin(RevealRig(features = reveal, list = rows))
    try {
      tap("row 1")
      tap("row 2")
      assertEquals(listOf(listOf("reveal", "click")), r.tasks())
      guestFrame(r)
      assertEquals(listOf<RevealRoute>(RevealRoute.List, RevealRoute.Detail(1)), r.nav.backstack)
    } finally {
      r.host.close()
    }
  }

  // ---- 3. What the guest answers ------------------------------------------------------------------------------------------------

  @Test
  fun aRowWhoseClickOpensAnotherScreenIsDeclinedAndTheListNeverShowsBetween() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Login) }.revealsPrepared(rig.kind)) { GuestText("row 7") }
        },
      ),
    )
    try {
      val listKey = r.keyOf(ENTRY_STATE_SHOWN)
      val detailKey = r.keyOf(ENTRY_STATE_PREPARED)
      tap("row 7")
      frame()
      assertEquals("detail (inert)", r.screen(listKey, detailKey))
      guestFrame(r)
      assertEquals(listOf(RevealAnswer(lastRevealToken, RevealOutcome.Decline(RevealDecline.OtherKind))), r.container().revealAnswers)
      onNodeWithText("login").assertExists()
      assertTrue(r.placedKey() != listKey, "the list was not placed in the decline's frame")
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aRowWhoseClickOpensNothingIsDeclinedNoNavigationAndTheListComesBack() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { }.revealsPrepared(rig.kind)) { GuestText("row 8") }
        },
      ),
    )
    try {
      val listKey = r.keyOf(ENTRY_STATE_SHOWN)
      val detailKey = r.keyOf(ENTRY_STATE_PREPARED)
      tap("row 8")
      guestFrame(r)
      assertEquals(listOf(RevealAnswer(lastRevealToken, RevealOutcome.Decline(RevealDecline.NoNavigation))), r.container().revealAnswers)
      repeat(3) { frame() }
      assertEquals("list", r.screen(listKey, detailKey))
    } finally {
      r.host.close()
    }
  }

  // ---- 4. When the host does not reveal ---------------------------------------------------------------------------------------------

  @Test
  fun aKindThatIsNotPreparedGoesAloneAndIsCounted() = runComposeUiTest {
    val ghost = KeliverNavKind.simple<RevealRoute, RevealRoute.Detail>("ghost", { it as? RevealRoute.Detail }) { GuestText("ghost") }
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(9)) }.revealsPrepared(ghost)) { GuestText("row 9") }
        },
      ),
    )
    try {
      val effects = mutableListOf<RevealEffect>()
      r.container().revealEffectSink = { effects += it }
      tap("row 9")
      assertEquals(listOf(listOf("click")), r.tasks().map { task -> task.map { if (it.startsWith("event")) "click" else it } })
      assertEquals<List<RevealEffect>>(listOf(RevealEffect.Telemetry("nav.revealSkipped", "ghost", "notPrepared")), effects)
      assertEquals(null, r.container().revealMachine.state)
    } finally {
      r.host.close()
    }
  }

  /** What an unmarked copy of [rows] draws, to compare with the marked one on a host that cannot reveal. */
  private val plainRows: @Composable (RevealRig) -> Unit = { rig ->
    Column {
      Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(1)) }) { GuestText("row 1") }
      Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(2)) }) { GuestText("row 2") }
    }
  }

  /**
   * An app on a host that does NOT declare `keliver.nav.reveal@1` (but has the extras level that knows tag 519; an older host cannot
   * load the bundle at all). The guest sends the mark as it always does, since `revealsPrepared` is an ordinary function: ONE extra
   * element per marked row, tag 519 with the kind's id (a short string), and nothing on the entries (the kind marker, tag 520, is
   * sent only where the host declares the feature). The host draws nothing from the element and sends the click alone, as before.
   */
  @Test
  fun aHostThatDoesNotDeclareRevealGetsTheMarkOnTheRowsAndDrawsAndClicksAsBefore() {
    var plainBounds: List<androidx.compose.ui.geometry.Rect> = emptyList()
    runComposeUiTest {
      val r = RevealRig(features = container2, list = plainRows)
      r.start(this)
      mainClock.autoAdvance = false
      try {
        assertEquals(0, Regex("10000519").findAll(r.wireText()).count())
        plainBounds = listOf("row 1", "row 2").map { onNodeWithText(it).fetchSemanticsNode().boundsInRoot }
      } finally {
        r.host.close()
      }
    }
    runComposeUiTest {
      val r = RevealRig(features = container2, list = rows)
      r.start(this)
      mainClock.autoAdvance = false
      try {
        val wire = r.wireText()
        assertEquals(2, Regex("10000519").findAll(wire).count(), "one mark per marked row, nothing else")
        assertEquals(0, Regex("10000520").findAll(wire).count(), "no kind marker on the entries")
        assertEquals(plainBounds, listOf("row 1", "row 2").map { onNodeWithText(it).fetchSemanticsNode().boundsInRoot }, "draws the same")
        assertEquals(null, r.container().sendReveal)
        tap("row 1")
        assertEquals(1, r.tasks().size)
        assertEquals(1, r.tasks().single().size, "the click goes alone")
        guestFrame(r)
        assertEquals(listOf<RevealRoute>(RevealRoute.List, RevealRoute.Detail(1)), r.nav.backstack)
        assertEquals(null, r.container().revealMachine.state)
        assertEquals("detail", r.screen(r.keyOf(ENTRY_STATE_RETAINED), r.keyOf(ENTRY_STATE_SHOWN)))
      } finally {
        r.host.close()
      }
    }
  }

  /** The mark is an ordinary modifier: in a plain helper and in `remember`, a row reveals as it does with the call inline. */
  private fun GuestModifier.opensDetail(rig: RevealRig): GuestModifier = fillMaxWidth().height(40.dp).revealsPrepared(rig.kind)

  @Test
  fun aMarkBuiltInAPlainHelperReveals() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Row(GuestModifier.opensDetail(rig).clickable { rig.nav.navigate(RevealRoute.Detail(1)) }) { GuestText("helper row") }
        },
      ),
    )
    try {
      tap("helper row")
      assertEquals(listOf(listOf("reveal", "click")), r.tasks(), "the helper's mark revealed")
      guestFrame(r)
      assertEquals(RevealRoute.Detail(1), r.nav.backstack.last())
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aRememberedMarkReveals() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          val remembered = androidx.compose.runtime.remember(rig.kind) { GuestModifier.fillMaxWidth().height(40.dp).revealsPrepared(rig.kind) }
          Row(remembered.clickable { rig.nav.navigate(RevealRoute.Detail(2)) }) { GuestText("remembered row") }
        },
      ),
    )
    try {
      tap("remembered row")
      assertEquals(listOf(listOf("reveal", "click")), r.tasks(), "the remembered mark revealed")
    } finally {
      r.host.close()
    }
  }

  /**
   * An app with kinds on a host that declares reveal, whose rows carry no `revealsPrepared`: no row mark is sent (tag 519), a row's
   * click goes alone as before, and the only addition is one small kind marker on each kind's entry (tag 520), which a host reads at
   * a tap and draws nothing from.
   */
  @Test
  fun anAppWithoutTheModifierSendsNoRowMarkAndItsClickGoesAlone() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig -> Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(1)) }) { GuestText("plain 1") } },
      ),
    )
    try {
      val wire = r.wireText()
      assertFalse(wire.contains("10000519"), "no row mark")
      assertEquals(1, Regex("10000520").findAll(wire).count(), "one kind marker, on the one kind's entry")
      tap("plain 1")
      assertEquals(1, r.tasks().size)
      assertEquals(1, r.tasks().single().size)
      assertEquals(null, r.container().revealMachine.state, "nothing was revealed")
      guestFrame(r)
      assertEquals(listOf<RevealRoute>(RevealRoute.List, RevealRoute.Detail(1)), r.nav.backstack)
    } finally {
      r.host.close()
    }
  }

  /**
   * A click that arrives while an entry is inert is DROPPED: a keyboard's Enter or a screen reader's click sends no pointer event the
   * container could consume. The call is what a second marked click does (the generated lambda calls `clickWithReveal`).
   */
  @Test
  fun aClickThatArrivesWhileAnEntryIsInertIsDropped() = runComposeUiTest {
    val r = begin(RevealRig(features = reveal, list = rows))
    try {
      val effects = mutableListOf<RevealEffect>()
      r.container().revealEffectSink = { effects += it }
      tap("row 1")
      assertTrue(r.container().revealMachine.inert)
      var sent = 0
      r.container().clickWithReveal("detail") { sent++ }
      assertEquals(0, sent, "the inert click never reaches the guest")
      assertTrue(effects.any { it == RevealEffect.Telemetry("nav.revealSkipped", "detail", "outstanding") })
      assertEquals(listOf(listOf("reveal", "click")), r.tasks(), "only the first tap's task left")
      guestFrame(r)
      assertEquals(listOf<RevealRoute>(RevealRoute.List, RevealRoute.Detail(1)), r.nav.backstack)
    } finally {
      r.host.close()
    }
  }

  /** In `Cancelled` (not inert) the click still goes to the guest: H4's re-tap after a back. */
  @Test
  fun aClickInCancelledStillGoesToTheGuest() = runComposeUiTest {
    val r = begin(RevealRig(features = reveal, list = rows))
    try {
      tap("row 1")
      assertTrue(r.container().revealBack(), "the reveal took the back")
      assertTrue(r.container().revealMachine.state is RevealState.Cancelled)
      assertFalse(r.container().revealMachine.inert)
      var sent = 0
      r.container().clickWithReveal("detail") { sent++ }
      assertEquals(1, sent, "a click in Cancelled is an ordinary click")
      assertEquals(1, r.tasks().count { "reveal" in it }, "no second reveal")
    } finally {
      r.host.close()
    }
  }

  /**
   * An UNMARKED widget under the shell cannot send a click at all: its lambda is the guest's own, with no hook to drop it by, so the
   * container makes it unreachable. The list entry is not placed (no pointer event), its slot has no semantics (no screen reader or
   * switch click) and refuses focus (no keyboard Enter).
   */
  @Test
  fun anUnmarkedWidgetUnderTheShellIsUnreachable() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          Column {
            Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(1)) }.revealsPrepared(rig.kind)) { GuestText("marked") }
            Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Login) }) { GuestText("unmarked") }
          }
        },
      ),
    )
    try {
      tap("marked")
      frame()
      assertEquals(true, r.container().counts.placedInert)
      // The merged tree is what a screen reader and a switch client walk: the list's rows are not in it.
      onAllNodesWithText("unmarked").assertCountEquals(0)
      onAllNodesWithText("marked").assertCountEquals(0)
      assertEquals(1, r.tasks().size, "nothing else was sent")
    } finally {
      r.host.close()
    }
  }

  // ---- 5. A lazy list, and the newest lambda ----------------------------------------------------------------------------------------

  @Test
  fun aRowInALazyListScrolledOffAndBackStillReveals() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          LazyColumn(GuestModifier.height(200.dp)) {
            items(30) { i ->
              Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(i)) }.revealsPrepared(rig.kind)) { GuestText("item $i") }
            }
          }
        },
      ),
    )
    try {
      onNodeWithText("item 0").assertExists()
      // Scroll far down (item 0 leaves the host's composition) and back to the top, a frame after each.
      onNode(hasScrollAction()).performScrollToIndex(25)
      guestFrame(r)
      onAllNodesWithText("item 0").assertCountEquals(0)
      onNode(hasScrollAction()).performScrollToIndex(0)
      guestFrame(r)
      onNodeWithText("item 0").assertExists()
      tap("item 0")
      assertEquals(listOf(listOf("reveal", "click")), r.tasks())
      guestFrame(r)
      assertEquals(RevealRoute.Detail(0), r.nav.backstack.last())
    } finally {
      r.host.close()
    }
  }

  /**
   * B1's case, for real: a click INSIDE the detail after the bind. The detail's click lambda captured the shell's route (null) when
   * the entry was prepared and the bound route after the bind: the host must run the newest one, not the one it was wired with.
   */
  @Test
  fun aClickInsideTheDetailAfterTheBindRunsTheLambdaThatCapturedTheBoundRoute() = runComposeUiTest {
    val clicked = mutableListOf<Int?>()
    val r = begin(
      RevealRig(
        features = reveal,
        list = rows,
        detail = { _, route ->
          Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { clicked += route?.id }) { GuestText("inner ${route?.id}") }
        },
      ),
    )
    try {
      // The shell's lambda captured null: a click on it (the host cannot tap an inert shell, so call what Compose would) is not tested
      // here. After the reveal and the bind the entry's own row must run the lambda of the bound route.
      tap("row 2")
      guestFrame(r)
      repeat(3) { frame() }
      onNodeWithText("inner 2").assertExists()
      tap("inner 2")
      guestFrame(r)
      assertEquals(listOf<Int?>(2), clicked, "the lambda of the bound route (2), not the shell's (null)")
    } finally {
      r.host.close()
    }
  }

  /** A marked row INSIDE the kind's own content finds the container through the entry's slot and clicks as any marked row does. */
  @Test
  fun aMarkedRowInsideTheKindsOwnContentReachesTheGuest() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = rows,
        detail = { rig, route ->
          if (route != null) {
            Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(route.id + 10)) }.revealsPrepared(rig.kind)) {
              GuestText("next ${route.id}")
            }
          } else {
            GuestText("shell")
          }
        },
      ),
    )
    try {
      tap("row 1")
      guestFrame(r)
      repeat(3) { frame() }
      onNodeWithText("next 1").assertExists()
      val before = r.tasks().size
      tap("next 1")
      guestFrame(r)
      // Whether the host could reveal (an entry of the kind prepared again) or not, the click arrived exactly once and opened Detail(11).
      assertEquals(before + 1, r.tasks().size)
      assertEquals(1, r.tasks().drop(before).single().count { it == "click" || it.startsWith("event") })
      assertEquals(RevealRoute.Detail(11), r.nav.backstack.last())
    } finally {
      r.host.close()
    }
  }

  /** The tap on the list's row, then the kind's own content in the same stack: nothing the marked rows do disturbs the other's click. */
  @Test
  fun aSwipeOnARowOfALazyColumnScrollsAndRevealsNothing() = runComposeUiTest {
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          LazyColumn(GuestModifier.height(200.dp)) {
            items(30) { i ->
              Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(i)) }.revealsPrepared(rig.kind)) { GuestText("item $i") }
            }
          }
        },
      ),
    )
    try {
      val topBefore = onNodeWithText("item 1").fetchSemanticsNode().boundsInRoot.top
      onNodeWithText("item 1").performTouchInput { swipeUp() }
      guestFrame(r)
      assertTrue(onNodeWithText("item 1").fetchSemanticsNode().boundsInRoot.top < topBefore, "the swipe scrolled the list")
      assertEquals(emptyList(), r.tasks().filter { "reveal" in it || "click" in it }, "no click, no reveal")
      assertEquals(null, r.container().revealMachine.state)
      assertEquals(listOf<RevealRoute>(RevealRoute.List), r.nav.backstack)
    } finally {
      r.host.close()
    }
  }

  /** What a recompose of the list changes: the row's click is the NEWEST lambda, not the first (the list only recomposes; B1's real case is above). */
  @Test
  fun aRecomposedRowsClickRunsTheNewestLambda() = runComposeUiTest {
    var target by mutableStateOf(1)
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          val id = target
          Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(id)) }.revealsPrepared(rig.kind)) { GuestText("row t") }
        },
      ),
    )
    try {
      target = 2
      guestFrame(r)
      tap("row t")
      guestFrame(r)
      repeat(3) { frame() }
      assertEquals(RevealRoute.Detail(2), r.nav.backstack.last(), "the lambda of the latest composition ran, not the first")
      val screen = r.screen(r.keyOf(ENTRY_STATE_RETAINED), r.keyOf(ENTRY_STATE_SHOWN))
      assertEquals("detail", screen, "live; machine=${r.container().revealMachine.state}")
      onNodeWithText("detail 2").assertExists()
    } finally {
      r.host.close()
    }
  }

  @Test
  fun aRecomposedCardsOnClickIsTheNewestLambda() = runComposeUiTest {
    var target by mutableStateOf(1)
    val r = begin(
      RevealRig(
        features = reveal,
        list = { rig ->
          val id = target
          Card(onClick = { rig.nav.navigate(RevealRoute.Detail(id)) }, modifier = GuestModifier.revealsPrepared(rig.kind)) { GuestText("card t") }
        },
      ),
    )
    try {
      target = 2
      guestFrame(r)
      tap("card t")
      guestFrame(r)
      assertEquals(RevealRoute.Detail(2), r.nav.backstack.last())
    } finally {
      r.host.close()
    }
  }
}
