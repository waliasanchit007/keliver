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
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.foundation.clickable
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.fillMaxWidth
import dev.keliver.compose.foundation.layout.height
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.unit.dp
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.core.revealsPrepared
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * NF5 B4f review, items 3 and 4: what an app that does NOT use the reveal pays for a host that declares it.
 *
 * - **The reveal's back is its own seam.** A host that gives the container only [LocalRevealBackDispatcher] (the 0.5 Android template)
 *   leaves NF1's host back off: a retained stack and its backs go exactly where they went with no dispatcher at all (main's), and the
 *   reveal's back works as in B4d.
 * - **An app with kinds that marks no row sends nothing of the reveal**: the bytes are those of a host that does not declare it, and
 *   the container has no reveal handle, no place of its own (`onGloballyPositioned`) and no pointer bookkeeping, until the first
 *   marked row is composed; then the wire starts on the same container, which is not made again.
 *
 * Time is injected (`revealClock`), no test reads a real clock.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class, ExperimentalKeliverNavKindApi::class, KeliverGeneratedApi::class)
class RevealStartTest {
  private val container2 = setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2)
  private val reveal = container2 + KeliverHostFeatures.NAV_REVEAL_1
  private var now = 0L

  private fun ComposeUiTest.frame() {
    Snapshot.sendApplyNotifications()
    mainClock.advanceTimeByFrame()
  }

  private fun ComposeUiTest.begin(r: RevealRig): RevealRig {
    r.start(this)
    r.container().revealClock = { now }
    mainClock.autoAdvance = false
    frame()
    frame()
    return r
  }

  private val markedRow: @Composable (RevealRig) -> Unit = { rig ->
    Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(1)) }.revealsPrepared(rig.kind)) { GuestText("row 1") }
  }

  private val plainRow: @Composable (RevealRig) -> Unit = { rig ->
    Row(GuestModifier.fillMaxWidth().height(40.dp).clickable { rig.nav.navigate(RevealRoute.Detail(1)) }) { GuestText("row 1") }
  }

  /** What an app showed the host, in one rig of its own (one `setContent` per test body). */
  private class Seen(val bytes: String, val hasHandle: Boolean, val placed: Boolean, val backAdds: Int)

  private fun seen(features: Set<String>, list: @Composable (RevealRig) -> Unit, marked: Boolean): Seen {
    var out: Seen? = null
    runComposeUiTest {
      val r = begin(RevealRig(features = features, list = list, marked = marked))
      out = Seen(r.wireText(), r.container().sendReveal != null, r.container().revealPlaced, r.container().counts.revealBackAdds)
      r.host.close()
    }
    return out!!
  }

  // ---- item 4: an app with kinds that marks no row ------------------------------------------------------------------------------

  @Test
  fun anAppWithKindsAndNoMarkedRowSendsTheBytesOfAHostThatDoesNotDeclareTheReveal() {
    val main = seen(container2, plainRow, marked = false)
    val declared = seen(reveal, plainRow, marked = false)
    assertEquals(main.bytes, declared.bytes, "the same bytes as a host that does not declare keliver.nav.reveal@1 (main's)")
    assertFalse(declared.hasHandle, "no reveal handle: the guest sent none")
    assertFalse(declared.placed, "no onGloballyPositioned: the container never asked for its place")
    assertFalse(main.placed)
    // And the reveal's wire does show up in the bytes of an app that marks a row (the comparison above would be empty otherwise).
    val marked = seen(reveal, markedRow, marked = true)
    assertTrue(marked.hasHandle && marked.placed)
    assertTrue(marked.bytes != main.bytes, "a marked row starts the wire: the bytes differ")
  }

  @Test
  fun aContainerWithNoRevealHandleAddsNoPointerBookkeeping() = runComposeUiTest {
    val r = begin(RevealRig(features = reveal, list = plainRow, marked = false))
    try {
      onNodeWithText("row 1").performClick() // an ordinary click, its fingers going through the container's pointer handler
      r.sync(this)
      frame()
      assertNull(r.container().sendReveal)
      assertEquals(0, r.container().counts.framesAsked, "no frame loop")
      assertFalse(r.container().revealPlaced)
      assertEquals(0, r.container().counts.revealBackAdds)
      assertNull(r.container().revealMachine.state)
    } finally {
      r.host.close()
    }
  }

  @Test
  fun theFirstMarkedRowStartsTheWireOnTheSameContainer() = runComposeUiTest {
    var showMarked by mutableStateOf(false)
    val r = begin(
      RevealRig(
        features = reveal,
        marked = false,
        list = { rig -> if (showMarked) markedRow(rig) else plainRow(rig) },
      ),
    )
    try {
      val container = r.container()
      assertNull(container.sendReveal)
      assertFalse(container.revealPlaced)
      val before = r.host.batches.size
      showMarked = true
      r.sync(this)
      frame()
      assertSame(container, r.container(), "the container is the same node: nothing was recreated")
      assertNotNull(r.container().sendReveal, "the reveal handle arrived with the first marked row")
      assertTrue(r.container().revealPlaced, "and the container now reads its place")
      assertTrue(r.host.batches.size > before, "in a batch of its own")
    } finally {
      r.host.close()
    }
  }

  // ---- item 3: the reveal's own back seam ------------------------------------------------------------------------------------------

  /** What a back does after the row opened the detail (a stack with the list below it), and what the dispatcher saw. */
  private class Backs(val adds: Int, val activityBacks: Int, val toGuest: Int)

  private fun backsOf(features: Set<String>, kinds: Boolean, revealBackOnly: Boolean, noLocals: Boolean): Backs {
    var out: Backs? = null
    runComposeUiTest {
      val back = DrawBack()
      val r = begin(RevealRig(features = features, kinds = kinds, list = plainRow, back = back, marked = false, revealBackOnly = revealBackOnly, noBackLocal = noLocals))
      onNodeWithText("row 1").performClick()
      r.sync(this)
      frame()
      val before = r.host.tasks.size
      runOnUiThread { back.userBack() }
      r.sync(this)
      frame()
      val sent = r.host.tasks.drop(before).sumOf { task -> task.count { it.tag.value == 2 } }
      out = Backs(back.adds, back.activityBacks, sent)
      r.host.close()
    }
    return out!!
  }

  @Test
  fun anAppWithARetainedStackAndNoKindsGoesBackWhereItWentOnMain() {
    // main: the container was given no dispatcher at all (the 0.5 templates left LocalHostBackDispatcher null).
    val onMain = backsOf(container2, kinds = false, revealBackOnly = false, noLocals = true)
    val seam = backsOf(reveal, kinds = false, revealBackOnly = true, noLocals = false)
    assertEquals(onMain.adds, seam.adds, "the container adds nothing to the dispatcher")
    assertEquals(0, seam.adds)
    assertEquals(onMain.activityBacks, seam.activityBacks, "the same backs reach the activity")
    assertEquals(onMain.toGuest, seam.toGuest, "and the same go to the guest")
  }

  @Test
  fun anAppWithKindsAndNoMarkedRowGoesBackWhereItWentOnMain() {
    val onMain = backsOf(container2, kinds = true, revealBackOnly = false, noLocals = true)
    val seam = backsOf(reveal, kinds = true, revealBackOnly = true, noLocals = false)
    assertEquals(onMain.adds, seam.adds)
    assertEquals(0, seam.adds, "nothing is added to the activity's dispatcher by an app that marks no row")
    assertEquals(onMain.activityBacks, seam.activityBacks)
    assertEquals(onMain.toGuest, seam.toGuest)
  }

  @Test
  fun theRevealsBackWorksOnItsOwnLocalAsInB4d() = runComposeUiTest {
    val back = DrawBack()
    val r = begin(RevealRig(features = reveal, list = markedRow, back = back, revealBackOnly = true))
    try {
      assertEquals(0, back.adds, "before a tap nothing is registered")
      onNodeWithText("row 1").performClick()
      frame()
      assertEquals(1, back.adds, "the tap registered the reveal's callback, and only it (NF1's host back is off)")
      assertEquals(1, back.callbacks.size)
      runOnUiThread { back.userBack() }
      frame()
      val state = r.container().revealMachine.state
      assertTrue(state is RevealState.Cancelled || state == null, "the reveal took the back: $state")
      assertEquals(0, back.activityBacks, "and it did not reach the activity")
    } finally {
      r.host.close()
    }
  }
}
