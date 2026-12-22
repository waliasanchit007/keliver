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

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.down
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.up
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * NF5 B4b (docs/SHOW_BEFORE_COMPUTE.md 3.2, 3.5, I4b, I12, I13, I14): the real container draws the reveal the state machine
 * holds, and takes its input. Every test drives the machine directly (nothing sends a tap yet: that is B4c), one frame at a
 * time (`mainClock.autoAdvance = false`: the reveal loop asks for frames, which `waitForIdle` would run forever), and reads
 * what the container placed in the frame from its counters: [DrawHost.screen]. Time is `host.now`, set by the test; no test
 * reads a real clock.
 */
@OptIn(ExperimentalTestApi::class)
class RevealDrawTest {
  private val box = 200.dp to 100.dp

  /** One host frame: the guest's applied changes noticed, the loop's callback, recomposition, layout. */
  private fun ComposeUiTest.frame(count: Int = 1) {
    repeat(count) {
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
    }
  }

  /** What the container placed in its last layout, and what that entry's content says: the table's cells. */
  private fun DrawHost.screen(): String {
    val index = container.counts.placedIndex
    if (index < 0) return "nothing"
    val key = (container.entries.widgets[index] as ComposeUiExtraRetainedEntry).key ?: return "nothing"
    return "$key${if (container.counts.placedInert) " (inert)" else ""}: ${probes[key]?.text}"
  }

  /** `list` shown at epoch 1, `detail` prepared as a shell at epoch 1 (as keliver-nav declares them), started and drawn. */
  private fun ComposeUiTest.begin(
    owner: TestLifecycle? = null,
    containerModifier: Modifier = Modifier.size(200.dp),
    content: (DrawHost) -> Unit = {
      it.addEntry("list", ENTRY_STATE_SHOWN, 1)
      it.content("list", 1, "list", box)
      it.addEntry("detail", ENTRY_STATE_PREPARED, 1)
      it.content("detail", 1, "shell", box)
    },
  ): DrawHost {
    mainClock.autoAdvance = false
    val host = DrawHost()
    content(host)
    // No owner given: the test scene's own, which is started (what an ordinary host's is).
    startHost(host, containerModifier) { inner ->
      if (owner == null) inner() else CompositionLocalProvider(LocalLifecycleOwner provides owner) { inner() }
    }
    frame(2)
    return host
  }

  private fun DrawHost.tap(kind: String = "detail", entry: String? = "detail"): Int {
    val tap = container.revealTap(kind, entry)
    assertIs<RevealTap.Reveal>(tap)
    return tap.token
  }

  // ---- 1. Drawing -----------------------------------------------------------------------------------------------------

  @Test
  fun anUnrevealedPreparedEntryIsNeverPlacedDrawnHitTestedOrInSemantics() = runComposeUiTest {
    val host = begin()
    frame(5)
    val shell = host.probes.getValue("detail")
    assertEquals("list: list", host.screen())
    assertEquals(0, shell.placements, "a Prepared entry is never placed")
    assertTrue(shell.measures > 0, "but it is measured while idle, as before")
    onAllNodesWithText("shell").assertCountEquals(0)
    onRoot().performTouchInput { click(Offset(100f, 20f)) }
    assertEquals(0, shell.rawEvents, "and no pointer is aimed at it")
    assertEquals(1, host.probes.getValue("list").clicks)
    assertEquals(0, host.container.counts.framesAsked, "with no reveal the container asks for no frame")
  }

  @Test
  fun aRevealedPreparedEntryIsPlacedInertAboveTheEntryShownAtTheTapAndTheRevealsFrameOnlyPlacesIt() = runComposeUiTest {
    val host = begin()
    val shell = host.probes.getValue("detail")
    val measuresBefore = shell.measures
    host.tap()
    frame()
    assertEquals("detail (inert): shell", host.screen())
    assertTrue(shell.placements > 0)
    assertEquals(measuresBefore, shell.measures, "measured while idle: the reveal's frame only places it")
    onAllNodesWithText("shell").assertCountEquals(0) // an inert entry is not in semantics (B4e adds its one node)
    onAllNodesWithText("list").assertCountEquals(0)
  }

  /** I14's two orders, frame by frame: what is on screen in every frame; the list is in none of the frames after the tap. */
  @Test
  fun stateFirstTheShellStaysInertUntilTheContentLandsThenTheDetailIsLiveInThatFrame() = runComposeUiTest {
    val host = begin()
    val table = mutableListOf(host.screen())
    val token = host.tap()
    frame()
    table += host.screen() // the tap's frame
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2) // the state first: content still at epoch 1, so the entry is Pending
    }
    frame()
    table += host.screen()
    assertEquals(EffectiveState.Pending, host.effectiveOf("detail"))
    assertTrue(host.lives.isEmpty())
    runOnUiThread { host.content("detail", 2, "bound") } // the content lands
    frame()
    table += host.screen()
    assertEquals(listOf("list: list", "detail (inert): shell", "detail (inert): shell", "detail: bound"), table)
    assertEquals(listOf(token), host.lives, "revealLive is sent for the token, in the frame it went live")
    assertNull(host.container.revealMachine.state)
    onAllNodesWithText("bound").assertCountEquals(1)
  }

  @Test
  fun contentFirstTheBoundContentShowsInertFromTheFrameItIsAppliedThenLiveInTheFrameItsStateIs() = runComposeUiTest {
    val host = begin()
    val table = mutableListOf(host.screen())
    val token = host.tap()
    frame()
    table += host.screen()
    runOnUiThread { host.content("detail", 2, "bound") } // the content first: the state is still (Prepared, 1)
    frame()
    table += host.screen()
    assertTrue(host.lives.isEmpty())
    onAllNodesWithText("bound").assertCountEquals(0)
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
    }
    frame()
    table += host.screen()
    assertEquals(listOf("list: list", "detail (inert): shell", "detail (inert): bound", "detail: bound"), table)
    assertEquals(listOf(token), host.lives)
    onAllNodesWithText("bound").assertCountEquals(1)
  }

  /**
   * What the CONTAINER does to a shell's nodes when it goes live: it keeps them (the same composed nodes, so the remembered state
   * inside them survives) and does not move them, at two container sizes. That a shell's own layout is stable between the
   * shell and the bound content is I4b proper, and `assertShellLayoutStable`'s; this pins the container's half of it.
   */
  @Test
  fun theContainerKeepsTheEntrysNodesAndTheirRememberedStateAndPlacesThemWhereTheyWereWhenTheShellGoesLiveAtTwoSizes() {
    for (containerSize in listOf(200.dp, 320.dp)) {
      runComposeUiTest {
        val host = begin(containerModifier = Modifier.size(containerSize)) {
          it.addEntry("list", ENTRY_STATE_SHOWN, 1)
          it.content("list", 1, "list", box)
          it.addEntry("detail", ENTRY_STATE_PREPARED, 1)
          it.rows("detail", 1, listOf("one", "two", "three"))
        }
        val names = listOf("one", "two", "three")
        val probes = names.map { host.probes.getValue(it) }
        val root = host.entry("detail").content.widgets.single()
        val token = host.tap()
        frame()
        assertEquals("detail (inert)", host.screen().substringBefore(":"))
        val shell = probes.map { assertNotNull(it.bounds) }
        assertEquals(listOf(1, 1, 1), probes.map { it.rememberInits }, "remembered once, as a Prepared entry's nodes are composed once")
        runOnUiThread {
          host.answers(host.bind(token, "detail"))
          host.declare("detail", ENTRY_STATE_SHOWN, 2)
          host.bumpContent("detail", 2)
          names.forEach { host.probes.getValue(it).text = "$it bound" }
        }
        frame(2)
        assertEquals("detail", host.screen().substringBefore(":"), "live ($containerSize)")
        assertSame(root, host.entry("detail").content.widgets.single())
        names.forEachIndexed { i, name -> assertSame(probes[i], host.probes.getValue(name)) }
        assertEquals(listOf(1, 1, 1), probes.map { it.rememberInits }, "no node was recreated: the remembered state survived ($containerSize)")
        val live = probes.map { assertNotNull(it.bounds) }
        for (i in names.indices) {
          for ((a, b) in listOf(shell[i].left to live[i].left, shell[i].top to live[i].top, shell[i].right to live[i].right, shell[i].bottom to live[i].bottom)) {
            val moved = with(density) { abs(a - b).toDp() }
            assertTrue(moved.value <= 0.5f, "${names[i]} moved by $moved at container $containerSize: from ${shell[i]} to ${live[i]}")
          }
        }
      }
    }
  }

  @Test
  fun aDeclineOfNoNavigationShowsTheListInTheFrameItIsApplied() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    runOnUiThread { host.answers(host.decline(token, "noNavigation")) }
    frame()
    assertEquals("list: list", host.screen())
    assertNull(host.container.revealMachine.state)
    assertTrue(host.effects.contains(RevealEffect.Telemetry("nav.revealDeclined", "detail", "noNavigation")))
  }

  @Test
  fun aDeclineForAnotherKindKeepsTheShellUntilWhatReplacesItIsEffectiveSoNoListFrameShowsBetween() = runComposeUiTest {
    val host = begin {
      it.addEntry("list", ENTRY_STATE_SHOWN, 1)
      it.content("list", 1, "list", box)
      it.addEntry("detail", ENTRY_STATE_PREPARED, 1)
      it.content("detail", 1, "shell", box)
      it.addEntry("login", ENTRY_STATE_PREPARED, 1)
      it.content("login", 1, "login shell", box)
    }
    val table = mutableListOf<String>()
    val token = host.tap()
    frame()
    table += host.screen()
    // The guest binds the login (its state first, content to follow) and declines the token as otherKind.
    runOnUiThread {
      host.answers(host.decline(token, "otherKind"))
      host.declare("login", ENTRY_STATE_SHOWN, 2)
    }
    frame()
    table += host.screen()
    runOnUiThread { host.content("login", 2, "login") }
    frame()
    table += host.screen()
    assertEquals(listOf("detail (inert): shell", "detail (inert): shell", "login: login"), table)
    assertNull(host.container.revealMachine.state)
  }

  @Test
  fun cancelledDrawsTheEntryShownAtTheTapWhateverTheGuestDeclaresShownMeanwhile() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    assertTrue(host.container.revealBack(), "the reveal takes the back")
    frame()
    assertEquals("list: list", host.screen())
    assertEquals(listOf(token), host.cancels)
    // The guest's click ran first and declared the detail Shown, with its content (the shell's, bound): not drawn.
    runOnUiThread {
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "bound")
    }
    frame()
    assertEquals("list: list", host.screen())
    assertIs<RevealState.Cancelled>(host.container.revealMachine.state)
    // The ack: the cancel parked it again; Cancelled ends once the host has applied that, and the list stays.
    runOnUiThread {
      host.declare("detail", ENTRY_STATE_PREPARED, 3)
      host.content("detail", 3, "shell")
      host.declare("list", ENTRY_STATE_SHOWN, 3)
      host.content("list", 3, "list")
      host.ack(token, "detail" to 3)
    }
    frame()
    assertNull(host.container.revealMachine.state)
    assertEquals("list: list", host.screen())
  }

  @Test
  fun aRevealOverridesPendingForItsOwnEntryOnly() = runComposeUiTest {
    val host = begin {
      it.addEntry("list", ENTRY_STATE_SHOWN, 1)
      it.content("list", 1, "list", box)
      it.addEntry("detail", ENTRY_STATE_PREPARED, 1)
      it.content("detail", 1, "shell", box)
    }
    // Another entry of the stack is Pending (its state is ahead of its content): it is drawn by nobody, under a reveal or not.
    host.addEntry("other", ENTRY_STATE_RETAINED, 2)
    host.content("other", 1, "other", box)
    frame()
    assertEquals(EffectiveState.Pending, host.effectiveOf("other"))
    val token = host.tap()
    frame()
    assertEquals("detail (inert): shell", host.screen())
    runOnUiThread { host.answers(host.decline(token, "noNavigation")) }
    frame()
    assertEquals("list: list", host.screen(), "the list, not the Pending entry")
  }

  @Test
  fun theEntryRemovedByTheGuestDuringARevealShowsTheListInThatFrameWithTheTokenStillOutstanding() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    val table = mutableListOf(host.screen())
    runOnUiThread { host.removeEntry("detail") }
    frame()
    table += host.screen()
    assertEquals(listOf("detail (inert): shell", "list: list"), table)
    assertEquals(token, host.container.revealMachine.state?.token, "still outstanding, answered or limited later")
    assertTrue(host.container.revealBack())
    frame()
    assertEquals("list: list", host.screen())
    assertIs<RevealState.Cancelled>(host.container.revealMachine.state)
  }

  @Test
  fun anUnrelatedBatchDuringARevealChangesNothingOnScreenAndNothingIsSent() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    runOnUiThread {
      host.probes.getValue("list").text = "list 2" // a ticker, an analytics recomposition, a change below
      host.addEntry("extra", ENTRY_STATE_RETAINED, 1)
      host.content("extra", 1, "extra")
    }
    frame(3)
    assertEquals("detail (inert): shell", host.screen())
    assertEquals(token, host.container.revealMachine.state?.token)
    assertTrue(host.cancels.isEmpty() && host.lives.isEmpty())
  }

  @Test
  fun twoRevealsInARowEachDrawsItsOwnShellAndTheSecondNeverSeesTheFirstsState() = runComposeUiTest {
    val host = begin {
      it.addEntry("list", ENTRY_STATE_SHOWN, 1)
      it.content("list", 1, "list", box)
      it.addEntry("one", ENTRY_STATE_PREPARED, 1)
      it.content("one", 1, "shell one", box)
      it.addEntry("two", ENTRY_STATE_PREPARED, 1)
      it.content("two", 1, "shell two", box)
    }
    val first = host.tap("one", "one")
    frame()
    assertEquals("one (inert): shell one", host.screen())
    runOnUiThread {
      host.answers(host.bind(first, "one"))
      host.declare("one", ENTRY_STATE_SHOWN, 2)
      host.content("one", 2, "one bound")
    }
    frame()
    assertEquals("one: one bound", host.screen())
    assertNull(host.container.revealMachine.state)
    val second = host.tap("two", "two")
    assertEquals(first + 1, second)
    frame()
    assertEquals("two (inert): shell two", host.screen())
    runOnUiThread {
      host.answers(host.bind(first, "one"), host.bind(second, "two"))
      host.declare("two", ENTRY_STATE_SHOWN, 2)
      host.content("two", 2, "two bound")
    }
    frame()
    assertEquals("two: two bound", host.screen())
    assertEquals(listOf(first, second), host.lives)
  }

  // ---- 2. Input -------------------------------------------------------------------------------------------------------

  @Test
  fun tapsScrollsAndLongPressesOnTheShellReachNoHandlerAndTheLiveEntryTakesInputAgain() = runComposeUiTest {
    val host = begin()
    val shell = host.probes.getValue("detail")
    val token = host.tap()
    frame()
    onRoot().performTouchInput { click(Offset(100f, 20f)) }
    onRoot().performTouchInput { swipeUp() }
    onRoot().performTouchInput { longClick(Offset(100f, 20f)) }
    assertEquals(0, shell.clicks, "a tap on the shell reaches no handler")
    assertEquals(0, shell.longClicks, "nor a long press")
    assertEquals(0, shell.rawEvents, "nor does any pointer event")
    assertEquals(0, host.probes.getValue("list").rawEvents, "nothing reached the list either")
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "bound")
    }
    frame()
    onRoot().performTouchInput { click(Offset(100f, 20f)) }
    assertEquals(1, shell.clicks, "the first live frame takes input again")
  }

  @Test
  fun aFingerThatWasDownOnTheShellThroughTheChangeOfStateDoesNotClick() = runComposeUiTest {
    val host = begin()
    val detail = host.probes.getValue("detail")
    val token = host.tap()
    frame()
    onRoot().performTouchInput { down(Offset(100f, 20f)) }
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "bound")
    }
    frame() // live now, with the finger still down
    onRoot().performTouchInput { up() }
    assertEquals(0, detail.clicks, "the finger went down on the shell: it never clicks the live entry")
    onRoot().performTouchInput { click(Offset(100f, 20f)) }
    assertEquals(1, detail.clicks)
  }

  @Test
  fun aSecondFingerOnTheRowBelowInTheFrameOfTheClickReachesNothingAndNeitherDoesATapAfterIt() = runComposeUiTest {
    val host = begin {
      it.addEntry("list", ENTRY_STATE_SHOWN, 1)
      it.rows("list", 1, listOf("rowA", "rowB"))
      it.addEntry("detail", ENTRY_STATE_PREPARED, 1)
      it.content("detail", 1, "shell", box)
    }
    val rowA = host.probes.getValue("rowA")
    val rowB = host.probes.getValue("rowB")
    var token = 0
    rowA.onClick = { token = host.tap() }
    onRoot().performTouchInput { click(Offset(100f, 20f)) } // row A: the click reveals, in the input event, before any frame
    assertEquals(1, rowA.clicks)
    assertTrue(token > 0)
    // No frame has run: hit-testing still uses the list's layout, where row B is. A second finger lands on it.
    onRoot().performTouchInput { click(Offset(100f, 80f)) }
    assertEquals(0, rowB.clicks, "row B's click never reaches the guest (H4)")
    frame()
    assertEquals("detail (inert): shell", host.screen())
    onRoot().performTouchInput { click(Offset(100f, 80f)) }
    assertEquals(0, rowB.clicks)
    assertEquals(0, host.probes.getValue("detail").clicks)
  }

  /** Input follows what is DRAWN: a machine that is inert while the list shows live (its entry gone) takes clicks on the list. */
  @Test
  fun aClickOnTheListTheGuestRemovedTheRevealedEntryUnderTakesInputAtOnce() = runComposeUiTest {
    val host = begin()
    host.tap()
    frame()
    runOnUiThread { host.removeEntry("detail") }
    frame()
    assertEquals("list: list", host.screen())
    assertTrue(host.container.revealMachine.inert, "the token is still outstanding")
    onRoot().performTouchInput { click(Offset(100f, 20f)) }
    assertEquals(1, host.probes.getValue("list").clicks, "what is drawn live takes the click")
  }

  @Test
  fun aClickOnTheListADeclinedShellLeftTakesInputAtOnce() = runComposeUiTest {
    val host = begin {
      it.addEntry("list", ENTRY_STATE_SHOWN, 1)
      it.content("list", 1, "list", box)
      it.addEntry("detail", ENTRY_STATE_PREPARED, 1)
      it.content("detail", 1, "shell", box)
      it.addEntry("login", ENTRY_STATE_PREPARED, 1)
      it.content("login", 1, "login shell", box)
    }
    val token = host.tap()
    frame()
    runOnUiThread {
      host.answers(host.decline(token, "otherKind"))
      host.declare("login", ENTRY_STATE_SHOWN, 2) // its content is behind: the shell stays
    }
    frame()
    assertIs<RevealState.Declining>(host.container.revealMachine.state)
    assertEquals("detail (inert): shell", host.screen())
    runOnUiThread { host.removeEntry("detail") } // the declined entry is gone: the list is drawn
    frame()
    assertEquals("list: list", host.screen())
    assertIs<RevealState.Declining>(host.container.revealMachine.state)
    onRoot().performTouchInput { click(Offset(100f, 20f)) }
    assertEquals(1, host.probes.getValue("list").clicks)
  }

  /** The list's two rows, `rowA` and `rowB`, and the shell. */
  private fun ComposeUiTest.beginRows(): DrawHost = begin {
    it.addEntry("list", ENTRY_STATE_SHOWN, 1)
    it.rows("list", 1, listOf("rowA", "rowB"))
    it.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    it.content("detail", 1, "shell", box)
  }

  private fun ComposeUiTest.tapRowAWithAFingerOnRowBDown(host: DrawHost): Int {
    var token = 0
    host.probes.getValue("rowA").onClick = { token = host.tap() }
    onRoot().performTouchInput { down(1, Offset(100f, 80f)) } // a finger goes down on row B, and stays
    onRoot().performTouchInput { click(Offset(100f, 20f)) } // another taps row A
    assertTrue(token > 0, "the tap revealed")
    return token
  }

  @Test
  fun aFingerThatWasDownOnARowBeforeTheTapNeverClicksWhenItLiftsAfterTheShellIsLive() = runComposeUiTest {
    val host = beginRows()
    val rowB = host.probes.getValue("rowB")
    val token = tapRowAWithAFingerOnRowBDown(host)
    frame()
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "bound")
    }
    frame()
    assertEquals("detail: bound", host.screen())
    onRoot().performTouchInput { up(1) }
    assertEquals(0, rowB.clicks, "the finger that was down before the tap clicks nothing, the hidden list's row included")
    assertEquals(0, host.probes.getValue("detail").clicks)
    onRoot().performTouchInput { click(Offset(100f, 20f)) }
    assertEquals(1, host.probes.getValue("detail").clicks, "a new finger clicks as usual")
  }

  @Test
  fun aFingerThatWasDownOnARowBeforeTheTapNeverClicksWhenItLiftsAfterACancelEither() = runComposeUiTest {
    val host = beginRows()
    val rowB = host.probes.getValue("rowB")
    tapRowAWithAFingerOnRowBDown(host)
    frame()
    assertTrue(host.container.revealBack())
    frame()
    assertIs<RevealState.Cancelled>(host.container.revealMachine.state)
    assertEquals(0, host.container.counts.placedIndex, "the list is drawn") // its probes are rowA and rowB, not `list`
    assertFalse(host.container.counts.placedInert)
    onRoot().performTouchInput { up(1) }
    assertEquals(0, rowB.clicks, "the finger that was down before the tap clicks nothing in Cancelled")
    onRoot().performTouchInput { click(Offset(100f, 80f)) }
    assertEquals(1, rowB.clicks, "a new finger clicks the list as usual")
  }

  /** A guest without `reveal@1` has nothing to send: the tap starts no reveal, so nothing waits for an ack that cannot come. */
  @Test
  fun aTapOnAGuestThatCannotRevealIsSkippedAndChangesNothing() = runComposeUiTest {
    val host = DrawHost(handlesReveals = false)
    mainClock.autoAdvance = false
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list", box)
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.content("detail", 1, "shell", box)
    startHost(host)
    frame(2)
    val tap = host.container.revealTap("detail", "detail")
    assertEquals(RevealTap.Skipped("unsupported", emptyList()), tap)
    frame(2)
    assertNull(host.container.revealMachine.state)
    assertEquals("list: list", host.screen())
    assertTrue(host.effects.isEmpty())
    assertEquals(0, host.container.counts.framesAsked)
    onRoot().performTouchInput { click(Offset(100f, 20f)) }
    assertEquals(1, host.probes.getValue("list").clicks)
  }

  /** The layer is a sibling of the entries: an entry that wraps its content keeps its size and its constraints while inert. */
  @Test
  fun theLayerOverTheShellLeavesTheSizeOfAnEntryThatWrapsItsContentAndItsConstraintsAsTheyWere() = runComposeUiTest {
    mainClock.autoAdvance = false
    var size = androidx.compose.ui.unit.IntSize.Zero
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list") // no size: it wraps its text
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.content("detail", 1, "shell")
    val loose = Modifier.sizeIn(maxWidth = 300.dp, maxHeight = 300.dp).onGloballyPositioned { size = it.size }
    startHost(host, loose)
    frame(2)
    val shell = host.probes.getValue("detail")
    val idleConstraints = shell.lastConstraints
    val token = host.tap()
    frame(2)
    assertEquals("detail (inert): shell", host.screen())
    assertTrue(size.width in 1 until 300 && size.height in 1 until 300, "the container wraps the shell ($size): the layer asks nothing of it")
    assertEquals(idleConstraints, shell.lastConstraints, "the entry's constraints are those it was measured with while idle")
    val inertSize = size
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "shell")
    }
    frame(2)
    assertEquals("detail: shell", host.screen())
    assertEquals(inertSize, size, "and its size does not change at the moment it goes live")
  }

  @Test
  fun aPressOnTheShellShowsTheIndicatorAtOnce() = runComposeUiTest {
    val host = begin()
    host.tap()
    frame()
    assertFalse(host.container.indicatorShown)
    onRoot().performTouchInput { down(Offset(100f, 20f)) }
    frame()
    assertTrue(host.container.indicatorShown)
  }

  // ---- 3. The indicator -----------------------------------------------------------------------------------------------

  @Test
  fun theIndicatorShowsFromThreeHundredMillisecondsBeforeTheLimitAndNotBefore() = runComposeUiTest {
    val host = begin()
    host.tap()
    host.now = 699
    frame()
    assertFalse(host.container.indicatorShown)
    host.now = 700
    frame()
    assertTrue(host.container.indicatorShown, "REVEAL_LIMIT less 300 ms")
  }

  // ---- 4. The resolve loop and its limits -----------------------------------------------------------------------------

  @Test
  fun framesAreAskedForOnlyWhileARevealIsOutstanding() = runComposeUiTest {
    val host = begin()
    frame(10)
    assertEquals(0, host.container.counts.framesAsked, "idle: none")
    val token = host.tap()
    frame(5)
    val during = host.container.counts.framesAsked
    assertTrue(during >= 5, "a frame is asked for each frame of the reveal ($during)")
    runOnUiThread { host.answers(host.decline(token, "noNavigation")) }
    frame(2)
    val after = host.container.counts.framesAsked
    frame(10)
    assertEquals(after, host.container.counts.framesAsked, "none once the token ended")
  }

  @Test
  fun revealLimitComesFromTheInjectedClockAndCancelLimitReleasesBackButKeepsTheListUntilTheAck() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    host.now = REVEAL_LIMIT_MS - 1
    frame(3)
    assertEquals("detail (inert): shell", host.screen())
    assertTrue(host.cancels.isEmpty())
    host.now = REVEAL_LIMIT_MS
    frame()
    assertEquals("list: list", host.screen(), "at the limit the list is drawn at once")
    assertEquals(listOf(token), host.cancels, "and cancelReveal is sent")
    assertTrue(host.effects.contains(RevealEffect.Telemetry("nav.revealTimeout", "detail", "Revealed")))
    host.now = REVEAL_LIMIT_MS + CANCEL_LIMIT_MS - 1
    frame()
    assertFalse(host.effects.contains(RevealEffect.RemoveBackCallback))
    host.now = REVEAL_LIMIT_MS + CANCEL_LIMIT_MS
    frame()
    assertTrue(host.effects.contains(RevealEffect.RemoveBackCallback), "CANCEL_LIMIT releases back")
    assertEquals("list: list", host.screen(), "but the list stays until the ack (N3)")
    runOnUiThread { host.ack(token) }
    frame()
    assertNull(host.container.revealMachine.state)
  }

  /** The spec accepts the list staying until an ack that may never come; it does not accept a frame every vsync for it. */
  @Test
  fun onceCancelLimitReleasedItTheLoopAsksForNoMoreFramesAndALateAckOrAnEntryChangeStillEndsIt() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    host.now = REVEAL_LIMIT_MS
    frame(2)
    host.now = REVEAL_LIMIT_MS + CANCEL_LIMIT_MS
    frame(2)
    val state = host.container.revealMachine.state
    assertTrue(state is RevealState.Cancelled && state.released, "released: back is let go, the list stays ($state, asked ${host.container.counts.framesAsked})")
    val asked = host.container.counts.framesAsked
    frame(60) // a second of frames, and no ack
    assertEquals(asked, host.container.counts.framesAsked, "no frame is asked for after the release")
    assertEquals("list: list", host.screen())
    // An ack that lists an entry the host has not reached: not over yet.
    runOnUiThread { host.ack(token, "detail" to 3) }
    frame(2)
    assertIs<RevealState.Cancelled>(host.container.revealMachine.state)
    assertEquals(asked, host.container.counts.framesAsked)
    // The entry reaches that epoch: the change alone resolves it.
    runOnUiThread {
      host.declare("detail", ENTRY_STATE_PREPARED, 3)
      host.content("detail", 3, "shell")
    }
    frame(2)
    assertNull(host.container.revealMachine.state, "the entries changed: it resolves again, and ends")
    assertEquals(asked, host.container.counts.framesAsked)
  }

  @Test
  fun aLateAckAloneEndsAReleasedCancelledReveal() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    host.now = REVEAL_LIMIT_MS
    frame(2)
    host.now = REVEAL_LIMIT_MS + CANCEL_LIMIT_MS
    frame(2)
    val state = host.container.revealMachine.state
    assertTrue(state is RevealState.Cancelled && state.released)
    runOnUiThread { host.ack(token) }
    frame(2)
    assertNull(host.container.revealMachine.state)
  }

  @Test
  fun theFramesTimeIsNotTheLimitsTimeOnlyTheInjectedClockIs() = runComposeUiTest {
    val host = begin()
    host.tap()
    frame(120) // two seconds of frames, the injected clock never moved
    assertEquals("detail (inert): shell", host.screen())
    assertTrue(host.cancels.isEmpty())
  }

  @Test
  fun stopAndStartPauseBothLimitsThroughTheHostsLifecycleOwner() = runComposeUiTest {
    val owner = TestLifecycle()
    val host = begin(owner)
    val token = host.tap()
    frame(2)
    host.now = 200
    owner.state = Lifecycle.State.STARTED // ON_PAUSE (a dialog over the activity): it still draws, nothing changes
    frame(2)
    owner.state = Lifecycle.State.CREATED // ON_STOP
    frame(2)
    host.now = 10_200 // ten seconds away
    frame(2)
    assertEquals("detail (inert): shell", host.screen())
    assertTrue(host.cancels.isEmpty(), "no timeout while stopped")
    owner.state = Lifecycle.State.STARTED // ON_START
    frame(2)
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "bound")
    }
    frame()
    assertEquals("detail: bound", host.screen(), "the user comes back to the reveal where they left it")
    assertEquals(listOf(token), host.lives)
    assertTrue(host.effects.none { it is RevealEffect.Telemetry && it.name == "nav.revealTimeout" })
  }

  @Test
  fun theLimitsGoOnWithWhatWasLeftWhenTheHostIsStartedAgain() = runComposeUiTest {
    val owner = TestLifecycle()
    val host = begin(owner)
    host.tap()
    frame(2)
    host.now = 200
    owner.state = Lifecycle.State.CREATED
    frame(2)
    host.now = 10_200
    frame(2)
    assertTrue(host.cancels.isEmpty())
    owner.state = Lifecycle.State.RESUMED
    frame(2)
    host.now = 10_200 + REVEAL_LIMIT_MS - 200 - 1
    frame()
    assertTrue(host.cancels.isEmpty(), "800 ms of the limit were left when the scene came back")
    host.now += 1
    frame()
    assertEquals(1, host.cancels.size)
  }

  // ---- 5. Code swap ---------------------------------------------------------------------------------------------------

  @Test
  fun aResetLeavesNoInertShellAndNoCallbackAndANewContainerStartsWithNoReveal() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    assertEquals("detail (inert): shell", host.screen())
    runOnUiThread { host.container.resetReveal() }
    frame()
    assertEquals("list: list", host.screen())
    assertNull(host.container.revealMachine.state)
    assertFalse(host.container.revealMachine.backCallbackRegistered)
    assertTrue(host.effects.contains(RevealEffect.RemoveBackCallback))
    // A new container (a new view, new code) starts with no reveal, and a token the process already handed out is never reused:
    // a guest's late answer to the old one is never read as the new one's.
    val fresh = DrawHost()
    assertFalse(fresh.container.revealMachine.inert, "no reveal until a tap")
    val next = fresh.container.revealTap("detail", "detail")
    assertEquals(token + 1, assertIs<RevealTap.Reveal>(next).token)
  }
}

/** A host's lifecycle owner, resumed, that a test moves. */
internal class TestLifecycle : LifecycleOwner {
  private val registry = LifecycleRegistry.createUnsafe(this).also { it.currentState = Lifecycle.State.RESUMED }
  override val lifecycle: Lifecycle get() = registry
  var state: Lifecycle.State
    get() = registry.currentState
    set(value) {
      registry.currentState = value
    }
}
