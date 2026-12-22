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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A bound destination's content: a pane title (the one `keliver-nav` would put on its root), a heading, a body. */
private class TitledContent(private val title: String?, private val head: String, private val body: String) : Widget<@Composable (Modifier) -> Unit> {
  override var modifier: KeliverModifier = KeliverModifier
  override val value: @Composable (Modifier) -> Unit = { incoming ->
    val pane = if (title != null) Modifier.semantics { paneTitle = title } else Modifier
    Column(incoming.then(pane)) {
      BasicText(head, Modifier.semantics { heading() })
      BasicText(body)
    }
  }
}

/** Text fields of the list, which say whether each has focus, in [Fields.focused]. */
private class Fields(private vararg val names: String) : Widget<@Composable (Modifier) -> Unit> {
  override var modifier: KeliverModifier = KeliverModifier
  val focused = mutableMapOf<String, Boolean>()
  val requesters = names.associateWith { FocusRequester() }

  override val value: @Composable (Modifier) -> Unit = { incoming ->
    Column(incoming) {
      for (name in names) {
        var text by remember { mutableStateOf("") }
        BasicTextField(
          text,
          { text = it },
          Modifier.size(100.dp, 20.dp).focusRequester(requesters.getValue(name)).onFocusChanged { focused[name] = it.isFocused },
        )
      }
    }
  }
}

/**
 * NF5 B4e (docs/SHOW_BEFORE_COMPUTE.md 3.2 "Accessibility", I13): what a reveal is for a screen reader, a keyboard and focus, on the
 * real container, one frame at a time. The tree is the MERGED semantics tree, as TalkBack reads it. Time is `host.now`.
 */
@OptIn(ExperimentalTestApi::class)
class RevealA11yTest {
  private val box = 200.dp to 100.dp

  private fun ComposeUiTest.frame(count: Int = 1) {
    repeat(count) {
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
    }
  }

  private fun ComposeUiTest.begin(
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
    startHost(host)
    frame(2)
    return host
  }

  private fun DrawHost.tap(kind: String = "detail", entry: String? = "detail"): Int {
    val tap = container.revealTap(kind, entry)
    assertTrue(tap is RevealTap.Reveal)
    return tap.token
  }

  /** The destination's bound content, as the guest's bind frame brings it: the title, the heading, the body. */
  private fun DrawHost.bound(key: String, epoch: Int, title: String?) {
    content(key, epoch, "bound")
    val root = entry(key).content.widgets.single() as ComposeUiExtraContentEpoch
    // First in the entry, so its heading is first in traversal order.
    if (root.content.widgets.size == 1) root.content.insert(0, TitledContent(title, "$key heading", "$key body"))
  }

  /** One line per node of the merged tree that says anything (the root and bare layout nodes are left out), in traversal order. */
  private fun ComposeUiTest.tree(): List<String> {
    val lines = mutableListOf<String>()
    fun walk(node: SemanticsNode, root: Boolean) {
      val config = node.config
      val parts = mutableListOf<String>()
      config.getOrNull(SemanticsProperties.Text)?.let { parts += "text=" + it.joinToString("+") { text -> text.text } }
      config.getOrNull(SemanticsProperties.PaneTitle)?.let { parts += "pane=$it" }
      if (config.contains(SemanticsProperties.Heading)) parts += "heading"
      config.getOrNull(SemanticsProperties.ProgressBarRangeInfo)?.let { parts += "progress=${if (it == ProgressBarRangeInfo.Indeterminate) "indeterminate" else it.toString()}" }
      config.getOrNull(SemanticsProperties.LiveRegion)?.let { parts += "live=$it" }
      if (config.contains(SemanticsActions.OnClick)) parts += "click"
      if (config.contains(SemanticsActions.Dismiss)) parts += "dismiss"
      if (!root && parts.isNotEmpty()) lines += parts.joinToString(" ")
      node.children.forEach { walk(it, false) }
    }
    walk(onRoot().fetchSemanticsNode(), true)
    return lines
  }

  private val loading = "progress=indeterminate dismiss"
  private val loadingLive = "progress=indeterminate live=Polite dismiss"

  // ---- 1. While an entry is inert -------------------------------------------------------------------------------------

  @Test
  fun anAppWithoutRevealsHasTheSemanticsItHadAndTheShellOfAnUnrevealedEntryIsNotInIt() = runComposeUiTest {
    val host = begin()
    frame(5)
    assertEquals(listOf("text=list click"), tree())
    assertEquals(0, host.container.counts.framesAsked)
  }

  /** I14's two orders: in every frame of a reveal, what a screen reader reads. */
  @Test
  fun stateFirstEveryFrameOfARevealIsOneBusyNodeThenTheBoundContentWithItsPaneTitleInTheFrameItGoesLive() = runComposeUiTest {
    val host = begin()
    val table = mutableListOf(tree())
    val token = host.tap()
    frame()
    table += listOf(tree()) // the tap's frame
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2) // state first: content at epoch 1, the entry is Pending
    }
    frame()
    table += listOf(tree())
    runOnUiThread { host.bound("detail", 2, "Order 7") }
    frame()
    table += listOf(tree())
    assertEquals(listOf(listOf("text=list click"), listOf(loading), listOf(loading), live("detail", "Order 7")), table)
    assertEquals(listOf(token), host.lives)
  }

  @Test
  fun contentFirstTheBoundContentIsNotInSemanticsWhileInertAndIsThereInTheFrameItsStateIs() = runComposeUiTest {
    val host = begin()
    val table = mutableListOf(tree())
    val token = host.tap()
    frame()
    table += listOf(tree())
    runOnUiThread { host.bound("detail", 2, "Order 7") } // the content first, the state still (Prepared, 1)
    frame()
    table += listOf(tree())
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
    }
    frame()
    table += listOf(tree())
    assertEquals(listOf(listOf("text=list click"), listOf(loading), listOf(loading), live("detail", "Order 7")), table.map { it })
  }

  /** What the container placed in its last layout (as `RevealDrawTest` reads it). */
  private fun DrawHost.screen(): String {
    val index = container.counts.placedIndex
    if (index < 0) return "nothing"
    val key = (container.entries.widgets[index] as ComposeUiExtraRetainedEntry).key ?: return "nothing"
    return "$key${if (container.counts.placedInert) " (inert)" else ""}: ${probes[key]?.text}"
  }

  /** What a live bound entry says: the pane, then its heading first, then the rest. */
  private fun live(key: String, title: String) = listOf("pane=$title", "text=$key heading heading", "text=$key body", "text=bound click")

  @Test
  fun theLiveRegionStartsFiveHundredMillisecondsAfterTheTapNotAtIt() = runComposeUiTest {
    val host = begin()
    host.tap()
    frame()
    assertEquals(listOf(loading), tree(), "at the tap: busy, not yet a live region")
    host.now = 490
    frame(2)
    assertEquals(listOf(loading), tree(), "at 490 ms: silent")
    host.now = REVEAL_LIVE_REGION_DELAY_MS - 1
    frame()
    assertEquals(listOf(loading), tree())
    host.now = REVEAL_LIVE_REGION_DELAY_MS
    frame()
    assertEquals(listOf(loadingLive), tree(), "from 500 ms: polite")
  }

  @Test
  fun aRevealThatGoesLiveBeforeTheDelayNeverBecomesALiveRegion() = runComposeUiTest {
    val host = begin()
    val seen = mutableListOf<List<String>>()
    val token = host.tap()
    host.now = 150
    frame()
    seen += tree()
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.bound("detail", 2, "Order 7")
    }
    frame()
    seen += tree()
    assertTrue(seen.none { line -> line.any { it.contains("live=") } }, "$seen")
    assertEquals(live("detail", "Order 7"), seen.last())
  }

  @Test
  fun nothingIsReachableToClickWhileInertAndTheOneNodeHasNoClick() = runComposeUiTest {
    val host = begin()
    host.tap()
    host.now = 700
    frame(2)
    val nodes = tree()
    assertEquals(listOf(loadingLive), nodes)
    assertTrue(nodes.none { "click" in it })
    assertEquals(0, host.probes.getValue("list").clicks)
  }

  @Test
  fun aDeclineAndACancelReturnToTheListsNodesAlone() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    runOnUiThread { host.answers(host.decline(token, "noNavigation")) }
    frame()
    assertEquals(listOf("text=list click"), tree(), "a decline: the list, in the frame it is applied")
    val second = host.tap()
    frame()
    assertEquals(listOf(loading), tree())
    assertTrue(host.container.revealBack())
    frame()
    assertEquals(listOf("text=list click"), tree(), "a cancel")
    assertEquals(listOf(second), host.cancels)
  }

  @Test
  fun aDeclineForAnotherKindKeepsTheOneNodeUntilWhatReplacesItIsLive() = runComposeUiTest {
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
      host.declare("login", ENTRY_STATE_SHOWN, 2)
    }
    frame()
    assertEquals(listOf(loading), tree())
    runOnUiThread { host.bound("login", 2, "Sign in") }
    frame()
    assertEquals(live("login", "Sign in"), tree())
  }

  // ---- 2. The pane title, once per visit; the heading first -------------------------------------------------------------

  /** The pane titles a screen reader would announce: a title present now that was not the one present in the frame before. */
  private class Panes {
    private var last: String? = null
    val announced = mutableListOf<String>()

    fun observe(tree: List<String>) {
      val pane = tree.firstOrNull { it.startsWith("pane=") }?.removePrefix("pane=")
      if (pane != null && pane != last) announced += pane
      last = pane
    }
  }

  @Test
  fun thePaneTitleIsAnnouncedOncePerVisitAndARebindOfTheSameItemDoesNotAnnounceAgain() = runComposeUiTest {
    val host = begin()
    val panes = Panes()
    val token = host.tap()
    frame()
    panes.observe(tree())
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.bound("detail", 2, "Order 7")
    }
    frame(3)
    panes.observe(tree())
    assertEquals(listOf("Order 7"), panes.announced)
    // The guest rebinds the same item (a new epoch, its nodes and the pane kept): frames go by, nothing new is announced.
    runOnUiThread {
      host.bumpContent("detail", 3)
      host.declare("detail", ENTRY_STATE_SHOWN, 3)
    }
    repeat(3) {
      frame()
      panes.observe(tree())
    }
    assertEquals(listOf("Order 7"), panes.announced)
  }

  @Test
  fun twoRevealsInARowAnnounceTwice() = runComposeUiTest {
    val host = begin {
      it.addEntry("list", ENTRY_STATE_SHOWN, 1)
      it.content("list", 1, "list", box)
      it.addEntry("one", ENTRY_STATE_PREPARED, 1)
      it.content("one", 1, "shell one", box)
      it.addEntry("two", ENTRY_STATE_PREPARED, 1)
      it.content("two", 1, "shell two", box)
    }
    val panes = Panes()
    val first = host.tap("one", "one")
    frame()
    panes.observe(tree())
    runOnUiThread {
      host.answers(host.bind(first, "one"))
      host.declare("one", ENTRY_STATE_SHOWN, 2)
      host.bound("one", 2, "Order 1")
    }
    frame()
    panes.observe(tree())
    val second = host.tap("two", "two")
    frame()
    panes.observe(tree())
    assertEquals(listOf(loading), tree(), "the second reveal is one busy node again")
    runOnUiThread {
      host.answers(host.bind(first, "one"), host.bind(second, "two"))
      host.declare("two", ENTRY_STATE_SHOWN, 2)
      host.bound("two", 2, "Order 2")
    }
    frame()
    panes.observe(tree())
    assertEquals(listOf("Order 1", "Order 2"), panes.announced)
  }

  @Test
  fun theHeadingIsTheFirstNodeInTheLivePanesTraversalOrderAndNoNodeOfTheShellPrecedesIt() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    runOnUiThread {
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.bound("detail", 2, "Order 7")
    }
    frame()
    val nodes = tree()
    assertEquals("pane=Order 7", nodes.first())
    assertEquals("text=detail heading heading", nodes[1], "the heading is the first node under the pane")
    assertTrue(nodes.none { it.startsWith("progress=") })
  }

  // ---- 3. Focus and the keyboard ---------------------------------------------------------------------------------------

  private class Fixture(val host: DrawHost, val fields: Fields, val keyboardHides: IntArray)

  /** The list holds two text fields, `a` and `b`; focus is on [focus]. The keyboard is [keyboardOpen]; hides are counted. */
  private fun ComposeUiTest.beginWithFields(focus: String? = "b", keyboardOpen: Boolean = false): Fixture {
    val fields = Fields("a", "b")
    val hides = IntArray(1)
    val host = begin()
    runOnUiThread {
      val root = host.entry("list").content.widgets.single() as ComposeUiExtraContentEpoch
      root.content.insert(1, fields)
    }
    frame(2)
    host.container.focusKeeper!!.keyboardOpen = { keyboardOpen }
    host.container.focusKeeper!!.hideKeyboard = { hides[0]++ }
    if (focus != null) {
      runOnUiThread { fields.requesters.getValue(focus).requestFocus() }
      frame()
      assertEquals(true, fields.focused[focus], "set up: $focus has focus")
    }
    return Fixture(host, fields, hides)
  }

  @Test
  fun aFocusedFieldLosesFocusAtTheRevealAndGetsItBackInTheFrameACancelShowsTheList() = runComposeUiTest {
    val f = beginWithFields()
    val token = f.host.tap()
    frame(2)
    assertEquals(false, f.fields.focused["b"], "during the reveal nothing in the list has focus")
    assertTrue(f.fields.focused.values.none { it })
    assertTrue(f.host.container.revealBack())
    frame()
    assertEquals(listOf(token), f.host.cancels)
    assertEquals(false, f.fields.focused["a"])
    assertEquals(true, f.fields.focused["b"], "b, the field that had it, in the frame the list is drawn again")
    assertEquals(1, f.host.container.focusKeeper!!.restores)
  }

  @Test
  fun aDeclineThatReturnsToTheListGivesFocusBackToo() = runComposeUiTest {
    val f = beginWithFields("a")
    val token = f.host.tap()
    frame(2)
    assertTrue(f.fields.focused.values.none { it })
    runOnUiThread { f.host.answers(f.host.decline(token, "noNavigation")) }
    frame()
    assertEquals("a", f.fields.focused.entries.single { it.value }.key)
  }

  @Test
  fun focusIsNotGivenBackWhenTheRevealEndsWithTheDetailLiveNorWhenTheListComesBackLater() = runComposeUiTest {
    val f = beginWithFields()
    val token = f.host.tap()
    frame(2)
    runOnUiThread {
      f.host.answers(f.host.bind(token, "detail"))
      f.host.declare("detail", ENTRY_STATE_SHOWN, 2)
      f.host.bound("detail", 2, "Order 7")
    }
    frame(2)
    assertTrue(f.fields.focused.values.none { it })
    // The user goes back (the guest's own back): the list is shown again, as it ever was, with no focus.
    runOnUiThread {
      f.host.declare("detail", ENTRY_STATE_PREPARED, 3)
      f.host.declare("list", ENTRY_STATE_SHOWN, 3)
      f.host.content("list", 3, "list")
      f.host.content("detail", 3, "shell")
    }
    frame(3)
    assertEquals("list: list", f.host.screen())
    assertTrue(f.fields.focused.values.none { it })
    assertEquals(0, f.host.container.focusKeeper!!.restores)
  }

  @Test
  fun theKeyboardIsOpenedByNothingHereUnlessItWasOpen() = runComposeUiTest {
    val closed = beginWithFields(keyboardOpen = false)
    closed.host.tap()
    frame(2)
    assertTrue(closed.host.container.revealBack())
    frame()
    assertEquals(true, closed.fields.focused["b"])
    assertEquals(1, closed.keyboardHides[0], "it was closed: focus returns with the keyboard kept down")
  }

  @Test
  fun anOpenKeyboardIsLeftOpenWhenFocusComesBack() = runComposeUiTest {
    val open = beginWithFields(keyboardOpen = true)
    open.host.tap()
    frame(2)
    assertTrue(open.host.container.revealBack())
    frame()
    assertEquals(true, open.fields.focused["b"])
    assertEquals(0, open.keyboardHides[0], "it was open: left as it was")
  }

  @Test
  fun aTapWithNoFocusedFieldGivesNothingBack() = runComposeUiTest {
    val f = beginWithFields(focus = null)
    f.host.tap()
    frame(2)
    assertTrue(f.host.container.revealBack())
    frame()
    assertTrue(f.fields.focused.values.none { it })
    assertEquals(0, f.host.container.focusKeeper!!.restores)
    assertEquals(0, f.keyboardHides[0])
  }

  // ---- the escape ------------------------------------------------------------------------------------------------------

  @Test
  fun theEscapeGestureOnTheOneNodeIsTheRevealsBack() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    val dismissable = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))
    dismissable.assertCountEquals(1)
    dismissable[0].performSemanticsAction(SemanticsActions.Dismiss)
    frame()
    assertEquals(listOf(token), host.cancels)
    assertEquals(listOf("text=list click"), tree())
  }

  /** The action answers what the reveal's back answered: a stale node's escape (the reveal already ended) is not "handled". */
  @Test
  fun theEscapeActionReturnsWhatTheRevealsBackReturned() = runComposeUiTest {
    val host = begin()
    val token = host.tap()
    frame()
    val dismiss = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))[0].fetchSemanticsNode().config[SemanticsActions.Dismiss].action!!
    runOnUiThread { host.answers(host.decline(token, "noNavigation")) }
    frame()
    assertEquals(listOf("text=list click"), tree())
    var result = true
    runOnUiThread { result = dismiss() }
    assertEquals(false, result, "no reveal is outstanding: back took nothing, and the escape says so")
    assertEquals(emptyList(), host.cancels)
  }

  @Test
  fun theEscapeActionIsTrueWhenTheRevealTookIt() = runComposeUiTest {
    val host = begin()
    host.tap()
    frame()
    val dismiss = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss))[0].fetchSemanticsNode().config[SemanticsActions.Dismiss].action!!
    var result = false
    runOnUiThread { result = dismiss() }
    assertEquals(true, result)
  }

  // ---- an app without reveals: the focus bookkeeping does not exist ---------------------------------------------------------

  @Test
  fun aGuestThatCannotRevealHasNoFocusKeeperNoSentinelAndNoRequester() = runComposeUiTest {
    mainClock.autoAdvance = false
    val host = DrawHost(handlesReveals = false)
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list", box)
    startHost(host)
    frame(3)
    assertEquals(null, host.container.focusKeeper)
    // The slot made no requester: asking for one would make it, so what is pinned is the keeper's absence at every layer.
    assertEquals(listOf("text=list click"), tree())
  }
}
