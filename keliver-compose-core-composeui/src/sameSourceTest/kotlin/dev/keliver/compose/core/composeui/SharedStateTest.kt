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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.core.composeui.sharedstate.guest.ColumnAndScrollable as GuestColumnAndScrollable
import dev.keliver.compose.core.composeui.sharedstate.guest.DatePickerThatMoves as GuestDatePickerThatMoves
import dev.keliver.compose.core.composeui.sharedstate.guest.DatePickerWhoseRuleChanges as GuestDatePickerWhoseRuleChanges
import dev.keliver.compose.core.composeui.sharedstate.guest.DateRangePickerWhoseRuleChanges as GuestDateRangePickerWhoseRuleChanges
import dev.keliver.compose.core.composeui.sharedstate.guest.DismissibleDrawerAndSheet as GuestDismissibleDrawerAndSheet
import dev.keliver.compose.core.composeui.sharedstate.guest.DraftScaffoldThatMoves as GuestDraftScaffoldThatMoves
import dev.keliver.compose.core.composeui.sharedstate.guest.DraftSheetThatMoves as GuestDraftSheetThatMoves
import dev.keliver.compose.core.composeui.sharedstate.guest.DrawerAndSheet as GuestDrawerAndSheet
import dev.keliver.compose.core.composeui.sharedstate.guest.DrawerInCrossfade as GuestDrawerInCrossfade
import dev.keliver.compose.core.composeui.sharedstate.guest.ListThatMoves as GuestListThatMoves
import dev.keliver.compose.core.composeui.sharedstate.guest.OwnSnackbarOnTwoHosts as GuestOwnSnackbarOnTwoHosts
import dev.keliver.compose.core.composeui.sharedstate.guest.PagerInAnimatedContent as GuestPagerInAnimatedContent
import dev.keliver.compose.core.composeui.sharedstate.guest.ScaffoldStatesThatMove as GuestScaffoldStatesThatMove
import dev.keliver.compose.core.composeui.sharedstate.guest.SheetThatChanges as GuestSheetThatChanges
import dev.keliver.compose.core.composeui.sharedstate.guest.SnackbarThatMoves as GuestSnackbarThatMoves
import dev.keliver.compose.core.composeui.sharedstate.guest.SourceOfTwoButtons as GuestSourceOfTwoButtons
import dev.keliver.compose.core.composeui.sharedstate.guest.TimeInputThenPicker as GuestTimeInputThenPicker
import dev.keliver.compose.core.composeui.sharedstate.guest.TimePickerHours as GuestTimePickerHours
import dev.keliver.compose.core.composeui.sharedstate.guest.TwoBars as GuestTwoBars
import dev.keliver.compose.core.composeui.sharedstate.guest.TwoFocusTargets as GuestTwoFocusTargets
import dev.keliver.compose.core.composeui.sharedstate.guest.TwoLists as GuestTwoLists
import dev.keliver.compose.core.composeui.sharedstate.guest.TwoPagers as GuestTwoPagers
import dev.keliver.compose.core.composeui.sharedstate.guest.TwoScrollingColumns as GuestTwoScrollingColumns
import dev.keliver.compose.core.composeui.sharedstate.guest.TwoSnackbarHosts as GuestTwoSnackbarHosts
import dev.keliver.compose.core.composeui.sharedstate.guest.TwoSwipeBoxes as GuestTwoSwipeBoxes
import dev.keliver.compose.core.composeui.sharedstate.guest.TwoTextFields as GuestTwoTextFields
import dev.keliver.compose.core.composeui.sharedstate.guest.TwoTooltips as GuestTwoTooltips
import dev.keliver.compose.core.composeui.sharedstate.native.ColumnAndScrollable as NativeColumnAndScrollable
import dev.keliver.compose.core.composeui.sharedstate.native.DatePickerThatMoves as NativeDatePickerThatMoves
import dev.keliver.compose.core.composeui.sharedstate.native.DatePickerWhoseRuleChanges as NativeDatePickerWhoseRuleChanges
import dev.keliver.compose.core.composeui.sharedstate.native.DateRangePickerWhoseRuleChanges as NativeDateRangePickerWhoseRuleChanges
import dev.keliver.compose.core.composeui.sharedstate.native.DismissibleDrawerAndSheet as NativeDismissibleDrawerAndSheet
import dev.keliver.compose.core.composeui.sharedstate.native.DraftScaffoldThatMoves as NativeDraftScaffoldThatMoves
import dev.keliver.compose.core.composeui.sharedstate.native.DraftSheetThatMoves as NativeDraftSheetThatMoves
import dev.keliver.compose.core.composeui.sharedstate.native.DrawerAndSheet as NativeDrawerAndSheet
import dev.keliver.compose.core.composeui.sharedstate.native.DrawerInCrossfade as NativeDrawerInCrossfade
import dev.keliver.compose.core.composeui.sharedstate.native.ListThatMoves as NativeListThatMoves
import dev.keliver.compose.core.composeui.sharedstate.native.OwnSnackbarOnTwoHosts as NativeOwnSnackbarOnTwoHosts
import dev.keliver.compose.core.composeui.sharedstate.native.PagerInAnimatedContent as NativePagerInAnimatedContent
import dev.keliver.compose.core.composeui.sharedstate.native.ScaffoldStatesThatMove as NativeScaffoldStatesThatMove
import dev.keliver.compose.core.composeui.sharedstate.native.SheetThatChanges as NativeSheetThatChanges
import dev.keliver.compose.core.composeui.sharedstate.native.SnackbarThatMoves as NativeSnackbarThatMoves
import dev.keliver.compose.core.composeui.sharedstate.native.SourceOfTwoButtons as NativeSourceOfTwoButtons
import dev.keliver.compose.core.composeui.sharedstate.native.TimeInputThenPicker as NativeTimeInputThenPicker
import dev.keliver.compose.core.composeui.sharedstate.native.TimePickerHours as NativeTimePickerHours
import dev.keliver.compose.core.composeui.sharedstate.native.TwoBars as NativeTwoBars
import dev.keliver.compose.core.composeui.sharedstate.native.TwoFocusTargets as NativeTwoFocusTargets
import dev.keliver.compose.core.composeui.sharedstate.native.TwoLists as NativeTwoLists
import dev.keliver.compose.core.composeui.sharedstate.native.TwoPagers as NativeTwoPagers
import dev.keliver.compose.core.composeui.sharedstate.native.TwoScrollingColumns as NativeTwoScrollingColumns
import dev.keliver.compose.core.composeui.sharedstate.native.TwoSnackbarHosts as NativeTwoSnackbarHosts
import dev.keliver.compose.core.composeui.sharedstate.native.TwoSwipeBoxes as NativeTwoSwipeBoxes
import dev.keliver.compose.core.composeui.sharedstate.native.TwoTextFields as NativeTwoTextFields
import dev.keliver.compose.core.composeui.sharedstate.native.TwoTooltips as NativeTwoTooltips
import kotlin.math.roundToInt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Design §32.1: one state that two widgets take (nested, side by side, or one after the other) is one state, as in Compose. The same
 * screen and the same steps on native Compose and on a guest; after each step both are asked what the screen reads of the state, which
 * texts are drawn, and where.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalKeliverHostFeaturesApi::class)
class SharedStateTest {
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  /** One step: the screen's own ([to]), a person's ([act]) or both. [reads]: what native Compose must read then; null where only the comparison counts. */
  private class Step(val reads: String?, val to: Int? = null, val act: ComposeUiTest.() -> Unit = {})

  private fun compare(
    native: @Composable (step: Int, read: (String) -> Unit) -> Unit,
    guest: @Composable (step: Int, read: (String) -> Unit) -> Unit,
    start: String?,
    vararg steps: Step,
  ) {
    val expected = seen(false, native, steps)
    for ((i, reads) in (listOf(start) + steps.map { it.reads }).withIndex()) {
      if (reads != null) assertEquals(reads, expected[i].first, "native Compose, the control, after step $i: $expected")
    }
    val actual = seen(true, guest, steps)
    for (i in expected.indices) assertEquals(expected[i], actual[i], "after step $i")
  }

  private fun seen(onHost: Boolean, screen: @Composable (Int, (String) -> Unit) -> Unit, steps: Array<out Step>): List<Pair<String, List<String>>> {
    val seen = mutableListOf<Pair<String, List<String>>>()
    runComposeUiTest {
      var step by mutableIntStateOf(0)
      var read = ""
      val content: @Composable () -> Unit = { screen(step) { read = it } }
      // Focus commands are sent only to a host that says it has them.
      val host = if (onHost) {
        guestOnHost { CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.FOCUS_1), content) }.also { hosts += it }
      } else {
        null
      }
      setContent {
        MaterialTheme { Box(Modifier.size(400.dp, 700.dp)) { if (host != null) host.root.Render(null) else content() } }
      }
      settle(host)
      seen += read to texts()
      for (s in steps) {
        s.to?.let { step = it }
        s.act(this)
        settle(host)
        seen += read to texts()
      }
    }
    return seen
  }

  private fun ComposeUiTest.settle(host: GuestOnHost?) {
    fun sync() = repeat(6) {
      waitForIdle()
      Snapshot.sendApplyNotifications()
      host?.pump()
    }
    sync()
    mainClock.advanceTimeBy(SETTLE_MILLIS + 100) // a resting position is reported then
    sync()
    waitForIdle()
  }

  /** Every text a person sees, where it is, and whether it has the focus. */
  private fun ComposeUiTest.texts(): List<String> {
    fun text(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.EditableText)?.text
      ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
    return onAllNodes(SemanticsMatcher("shows a text") { text(it) != null }, useUnmergedTree = true).fetchSemanticsNodes()
      .filter { it.boundsInRoot.width > 0 && it.boundsInRoot.height > 0 }
      .map { node ->
        val at = node.boundsInRoot
        val focused = if (node.config.getOrNull(SemanticsProperties.Focused) == true) " focused" else ""
        "${text(node)} at ${at.left.roundToInt()},${at.top.roundToInt()}$focused"
      }
      .sorted()
  }

  @Test fun aDrawerAndItsSheet() = compare(
    { step, read -> NativeDrawerAndSheet(step, read) },
    { step, read -> GuestDrawerAndSheet(step, read) },
    "closed: true",
    Step("closed: false", to = 1),
    Step("closed: true", to = 2),
    Step("closed: false", to = 3),
    Step("closed: true") { onRoot().performTouchInput { swipeLeft() } },
  )

  @Test fun aDismissibleDrawerAndItsSheet() = compare(
    { step, read -> NativeDismissibleDrawerAndSheet(step, read) },
    { step, read -> GuestDismissibleDrawerAndSheet(step, read) },
    "closed: true",
    Step("closed: false", to = 1),
    Step("closed: true", to = 2),
    Step("closed: false", to = 3),
  )

  /** The clock and the keyboard of one time, switched by a button: the time chosen in one is the other's. */
  @Test fun aTimeInputThatBecomesATimePicker() = compare(
    { step, read -> NativeTimeInputThenPicker(step, read) },
    { step, read -> GuestTimeInputThenPicker(step, read) },
    "10:30",
    Step("11:30") { onAllNodes(hasSetTextAction())[0].performTextReplacement("11") },
    Step("11:30", to = 1),
    Step("11:30", to = 2),
    Step("11:45") { onAllNodes(hasSetTextAction())[1].performTextReplacement("45") },
    Step("11:45", to = 3),
  )

  /** Design §45.8: `is24Hour` passed is the clock drawn; left out, the guest's clock is the one native Compose picks here. */
  @Test fun aTimePickerOf24HoursOr12() {
    for (is24Hour in listOf(true, false, null)) {
      compare(
        { _, read -> NativeTimePickerHours(is24Hour, read) },
        { _, read -> GuestTimePickerHours(is24Hour, read) },
        is24Hour?.let { "14:30 of 24: $it" },
      )
      fun picture(onHost: Boolean): ImageBitmap {
        lateinit var image: ImageBitmap
        runComposeUiTest {
          val host = if (onHost) guestOnHost { GuestTimePickerHours(is24Hour) {} }.also { hosts += it } else null
          setContent { MaterialTheme { Box(Modifier.size(400.dp, 700.dp)) { if (host != null) host.root.Render(null) else NativeTimePickerHours(is24Hour) {} } } }
          settle(host)
          image = onRoot().captureToImage()
        }
        return image
      }
      assertEquals(0, differingPixels(picture(false), picture(true), "time-picker/hours-$is24Hour-diff.png"), "is24Hour = $is24Hour: pixels that differ")
    }
  }

  @Test fun aDatePickerThatMoves() = compare(
    { step, read -> NativeDatePickerThatMoves(step, read) },
    { step, read -> GuestDatePickerThatMoves(step, read) },
    "1681257600000",
    Step("1681862400000") { onNode(day(19, "April")).performClick() },
    Step("1681862400000", to = 1),
    Step("1682467200000") { onNode(day(26, "April")).performClick() },
    Step("1682467200000", to = 2),
  )

  /**
   * The state is the one that was made in the first place: the chosen day, the month shown and the input mode stay when the picker moves,
   * and a rule that changes after that is followed.
   */
  @Test fun aDatePickerThatMovesFollowsItsNewestRule() = compare(
    { step, read -> NativeDatePickerWhoseRuleChanges(step, read) },
    { step, read -> GuestDatePickerWhoseRuleChanges(step, read) },
    "1681257600000 in 1680307200000, Picker",
    Step("1681862400000 in 1680307200000, Picker") { onNode(day(19, "April")).performClick() },
    Step("1681862400000 in 1680307200000, Picker", to = 1),
    Step("1681862400000 in 1680307200000, Picker", to = 2),
    // Refused by the rule of step 2.
    Step("1681862400000 in 1680307200000, Picker") { onNode(day(13, "April")).performClick() },
    Step("1682467200000 in 1680307200000, Picker") { onNode(day(26, "April")).performClick() },
    Step("1682467200000 in 1682899200000, Picker") { onNodeWithContentDescription("next month", substring = true, ignoreCase = true).performClick() },
    // Compose shows the chosen day's month again when the mode changes.
    Step("1682467200000 in 1680307200000, Input", to = 3),
    Step("1682467200000 in 1680307200000, Input", to = 4),
  )

  @Test fun aDateRangePickerThatMovesFollowsItsNewestRule() = compare(
    { step, read -> NativeDateRangePickerWhoseRuleChanges(step, read) },
    { step, read -> GuestDateRangePickerWhoseRuleChanges(step, read) },
    "null to null, Picker",
    Step("1681862400000 to null, Picker") { onNode(day(19, "April")).performClick() },
    Step("1681862400000 to null, Picker", to = 1),
    Step("1681862400000 to null, Picker", to = 2),
    Step("1681862400000 to null, Picker") { onNode(day(13, "April")).performClick() },
    Step("1681862400000 to 1682467200000, Picker") { onNode(day(26, "April")).performClick() },
  )

  /**
   * What the screen reads and draws after each step's [Step.millis] of frames, while an animation still runs: a guest frame for each of the
   * host's. The clock is the test's.
   */
  private class Timed(val reads: String, val to: Int? = null, val millis: Int = 500, val act: ComposeUiTest.() -> Unit = {})

  private fun compareWhileRunning(
    native: @Composable (step: Int, read: (String) -> Unit) -> Unit,
    guest: @Composable (step: Int, read: (String) -> Unit) -> Unit,
    vararg steps: Timed,
    drawn: (text: String) -> Boolean = { true },
  ) {
    fun seen(onHost: Boolean): List<Pair<String, List<String>>> {
      val seen = mutableListOf<Pair<String, List<String>>>()
      runComposeUiTest {
        var step by mutableIntStateOf(0)
        var read = ""
        val content: @Composable () -> Unit = {
          if (onHost) {
            CompositionLocalProvider(LocalHostFeatures provides setOf(KeliverHostFeatures.ANIMATED_CONTENT_1)) { guest(step) { read = it } }
          } else {
            native(step) { read = it }
          }
        }
        val host = if (onHost) guestOnHost(content = content).also { hosts += it } else null
        mainClock.autoAdvance = false
        setContent {
          MaterialTheme { Box(Modifier.size(400.dp, 700.dp)) { if (host != null) host.root.Render(null) else content() } }
        }
        fun frames(millis: Int) = repeat(millis / 16) {
          Snapshot.sendApplyNotifications()
          host?.pump(mainClock.currentTime * 1_000_000)
          mainClock.advanceTimeByFrame()
          waitForIdle()
        }
        frames(SETTLE_MILLIS.toInt() + 200)
        for (s in steps) {
          s.to?.let { step = it }
          s.act(this)
          frames(s.millis)
          seen += read to texts().map { it.substringBefore(" at") }.filter(drawn)
        }
      }
      return seen
    }
    val expected = seen(false)
    assertEquals(steps.map { it.reads }, expected.map { it.first }, "native Compose, the control: $expected")
    val actual = seen(true)
    for (i in expected.indices) assertEquals(expected[i], actual[i], "after step $i")
  }

  /**
   * Two contents take the state while the old one fades out: the new one runs the commands and says where the state is. Only the new
   * content's page is compared: in Compose the old pager stays at its page while it fades, here it goes along (design §32.1), to a page
   * the guest no longer has content for.
   */
  @Test fun aPagerInTheOldAndTheNewContentOfAnAnimatedContent() = compareWhileRunning(
    { step, read -> NativePagerInAnimatedContent(step, read) },
    { step, read -> GuestPagerInAnimatedContent(step, read) },
    Timed("page 0", to = 1),
    Timed("page 3", to = 2),
    Timed("page 4", millis = 1200) { onNodeWithTag("new").performTouchInput { swipeLeft() } },
    drawn = { it.startsWith("new") },
  )

  @Test fun aDrawerInTheOldAndTheNewContentOfACrossfade() = compareWhileRunning(
    { step, read -> NativeDrawerInCrossfade(step, read) },
    { step, read -> GuestDrawerInCrossfade(step, read) },
    Timed("closed: true", to = 1),
    Timed("closed: false", to = 2, millis = 1000),
  )

  /** A day of the calendar, in whatever order the machine's locale says it. */
  private fun day(day: Int, month: String) = SemanticsMatcher("$month $day") { node ->
    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { month in it.text && Regex("\\b$day\\b") in it.text }
  }

  /**
   * One state, and what the screen reads is Compose's. What is drawn is not: Compose moves the pager drawn last and leaves the other at the
   * page it had, on the host both follow (the pages that arrive from the guest make each pager measure again).
   */
  @Test fun twoPagersOfOneState() {
    val steps = arrayOf(
      Step(null, to = 1),
      Step(null) { onNodeWithTag("a").performTouchInput { swipeLeft() } },
      Step(null) { onNodeWithTag("b").performTouchInput { swipeRight() } },
    )
    fun pages(seen: List<Pair<String, List<String>>>) = seen.map { (read, texts) -> read to texts.map { it.substringBefore(" at") } }
    assertEquals(
      listOf("page 0" to listOf("a 0", "b 0"), "page 3" to listOf("a 0", "b 3"), "page 4" to listOf("a 0", "b 4"), "page 3" to listOf("a 0", "b 3")),
      pages(seen(false, { step, read -> NativeTwoPagers(step, read) }, steps)),
      "native Compose, the control",
    )
    assertEquals(
      listOf("page 0" to listOf("a 0", "b 0"), "page 3" to listOf("a 3", "b 3"), "page 4" to listOf("a 4", "b 4"), "page 3" to listOf("a 3", "b 3")),
      pages(seen(true, { step, read -> GuestTwoPagers(step, read) }, steps)),
    )
  }

  private fun scrollBy(tagged: String, by: Float): ComposeUiTest.() -> Unit = {
    onNode(SemanticsMatcher("scrolls $tagged") { SemanticsActions.ScrollBy in it.config && it.children.any { c -> c.config.getOrNull(SemanticsProperties.Text)?.any { t -> t.text.startsWith(tagged) } == true } })
      .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, by) }
  }

  @Test fun twoColumnsOfOneScrollState() = compare(
    { step, read -> NativeTwoScrollingColumns(step, read) },
    { step, read -> GuestTwoScrollingColumns(step, read) },
    "at 0",
    Step("at 120", to = 1),
    Step("at 200", act = scrollBy("a", 80f)),
    Step("at 150", act = scrollBy("b", -50f)),
  )

  @Test fun aColumnAndAScrollableOfOneScrollState() = compare(
    { step, read -> NativeColumnAndScrollable(step, read) },
    { step, read -> GuestColumnAndScrollable(step, read) },
    "at 0",
    Step("at 120", to = 1),
    Step(null) { onNodeWithTag("handle").performTouchInput { swipeUp(durationMillis = 1000) } },
    Step(null, act = scrollBy("a", -50f)),
  )

  @Test fun aListThatMovesKeepsItsPosition() = compare(
    { step, read -> NativeListThatMoves(step, read) },
    { step, read -> GuestListThatMoves(step, read) },
    "row 0 + 0",
    Step("row 20 + 0") { onNodeWithTag("list").performScrollToIndex(20) },
    Step("row 20 + 0", to = 1),
    Step("row 40 + 0") { onNodeWithTag("list").performScrollToIndex(40) },
    Step("row 40 + 0", to = 2),
  )

  /**
   * KNOWN DIFFERENCE (KNOWN_BUGS U90): each list has a host state of its own. Compose has no working answer here either: the state moves,
   * and the first list is not measured again for it until something else makes it.
   */
  @Test fun twoListsOfOneState() {
    val steps = arrayOf(
      Step(null) { onNodeWithTag("a").performScrollToIndex(20) },
      Step(null) { onNodeWithTag("b").performScrollToIndex(40) },
    )
    fun tops(seen: List<Pair<String, List<String>>>) = seen.map { (read, texts) -> read.substringAfter(", ") to texts.filter { it.endsWith(",0") }.map { it.substringBefore(" at") } }
    assertEquals(
      listOf("row 0" to listOf("a 0", "b 0"), "row 20" to listOf("a 0", "b 20"), "row 40" to listOf("a 40", "b 40")),
      tops(seen(false, { step, read -> NativeTwoLists(step, read) }, steps)),
      "native Compose, the control",
    )
    assertEquals(
      listOf("row 0" to listOf("a 0", "b 0"), "row 20" to listOf("a 20", "b 0"), "row 40" to listOf("a 20", "b 40")),
      tops(seen(true, { step, read -> GuestTwoLists(step, read) }, steps)),
    )
  }

  @Test fun twoBarsOfOneScrollBehavior() = compare(
    { step, read -> NativeTwoBars(step, read) },
    { step, read -> GuestTwoBars(step, read) },
    "step 0, collapsed: false",
    Step("step 0, collapsed: true") { onNodeWithTag("list").performTouchInput { swipeUp(durationMillis = 1000) } },
    Step("step 0, collapsed: false") { onNodeWithTag("list").performTouchInput { swipeDown(durationMillis = 1000) } },
  )

  @Test fun twoTooltipsOfOneState() = compare(
    { step, read -> NativeTwoTooltips(step, read) },
    { step, read -> GuestTwoTooltips(step, read) },
    "visible: false",
    Step("visible: true", to = 1),
    Step("visible: false", to = 2),
  )

  @Test fun aSnackbarStaysWhenItsHostMoves() = compare(
    { step, read -> NativeSnackbarThatMoves(step, read) },
    { step, read -> GuestSnackbarThatMoves(step, read) },
    "result: none",
    Step("result: none", to = 1),
    Step("result: none", to = 2),
    Step("result: ActionPerformed") { onNodeWithText("Undo").performClick() },
  )

  @Test fun twoSnackbarHostsShowOneSnackbar() = compare(
    { step, read -> NativeTwoSnackbarHosts(step, read) },
    { step, read -> GuestTwoSnackbarHosts(step, read) },
    "results: ",
    Step("results: ", to = 1),
    Step("results: ActionPerformed") { onAllNodesWithText("Undo")[1].performClick() },
  )

  @Test fun aSheetStateThatGoesToAnotherSheet() = compare(
    { step, read -> NativeSheetThatChanges(step, read) },
    { step, read -> GuestSheetThatChanges(step, read) },
    "visible: true",
    Step("visible: false", to = 1),
    Step("visible: true", to = 2),
  )

  private val tapOutside: ComposeUiTest.() -> Unit = { onAllNodes(isRoot()).onFirst().performTouchInput { click(Offset(2f, 2f)) } }

  /** Down by 250 px, starting on the scaffold's sheet. */
  private val dragSheetDown: ComposeUiTest.() -> Unit = {
    onNodeWithTag("sheet").performTouchInput { swipe(center, center + Offset(0f, 250f), durationMillis = 400) }
  }

  /**
   * Design §58: the guest answers `confirmValueChange` ahead. The sheet that made the state is gone from step 1 on: the answers are still
   * the guest's newest, and the guest still hears that one was used.
   */
  @Test fun aSheetThatMovesAsksWhatTheGuestSaysNow() = compare(
    { step, read -> NativeDraftSheetThatMoves(step, read) },
    { step, read -> GuestDraftSheetThatMoves(step, read) },
    "open: true, asking: false",
    Step("open: true, asking: true", act = tapOutside),
    Step("open: true, asking: false", to = 1),
    Step("open: true, asking: true", act = tapOutside),
    Step("open: true, asking: false", to = 2),
    Step("open: false, asking: false", act = tapOutside),
  )

  /** Compose asks once by itself, when it first lays this sheet out. */
  @Test fun aScaffoldsSheetThatMovesAsksWhatTheGuestSaysNow() = compare(
    { step, read -> NativeDraftScaffoldThatMoves(step, read) },
    { step, read -> GuestDraftScaffoldThatMoves(step, read) },
    "Expanded, asking: true",
    Step("Expanded, asking: false", to = 1),
    Step("Expanded, asking: true", act = dragSheetDown),
    Step("Expanded, asking: true", to = 2),
    Step("Expanded, asking: false", to = 3),
    Step("Expanded, asking: true", act = dragSheetDown),
    Step("Expanded, asking: false", to = 4),
    Step("PartiallyExpanded, asking: false", act = dragSheetDown),
  )

  @Test fun aScaffoldsSheetAndItsSnackbarMove() = compare(
    { step, read -> NativeScaffoldStatesThatMove(step, read) },
    { step, read -> GuestScaffoldStatesThatMove(step, read) },
    "PartiallyExpanded, result: none",
    Step("Expanded, result: none", to = 1),
    Step("Expanded, result: none", to = 2),
    Step("PartiallyExpanded, result: none", to = 3),
    Step("PartiallyExpanded, result: ActionPerformed") { onNodeWithText("Undo").performSemanticsAction(SemanticsActions.OnClick) },
  )

  @Test fun anOwnSnackbarOnTwoHosts() = compare(
    { step, read -> NativeOwnSnackbarOnTwoHosts(step, read) },
    { step, read -> GuestOwnSnackbarOnTwoHosts(step, read) },
    "on show: null, results: ",
    Step("on show: Tea, results: ", to = 1),
    Step("on show: null, results: ActionPerformed") { onNodeWithText("b: Bring back").performClick() },
    Step("on show: Milk, results: ActionPerformed", to = 2),
    Step("on show: Milk, results: ActionPerformed", to = 3),
    Step("on show: null, results: ActionPerformedDismissed") { onNodeWithText("b: Fine").performClick() },
  )

  @Test fun twoSwipeBoxesOfOneState() = compare(
    { step, read -> NativeTwoSwipeBoxes(step, read) },
    { step, read -> GuestTwoSwipeBoxes(step, read) },
    "Settled",
    Step("EndToStart", to = 1),
    Step("Settled", to = 2),
  )

  @Test fun oneTextInTwoFields() = compare(
    { step, read -> NativeTwoTextFields(step, read) },
    { step, read -> GuestTwoTextFields(step, read) },
    "start",
    Step("hello") { onNodeWithTag("a").performTextReplacement("hello") },
    Step("bye") { onNodeWithTag("b").performTextReplacement("bye") },
    Step("set", to = 1),
  )

  @Test fun aFocusRequesterOnTwoFields() = compare(
    { step, read -> NativeTwoFocusTargets(step, read) },
    { step, read -> GuestTwoFocusTargets(step, read) },
    "step 0",
    Step("step 1", to = 1),
  )

  @Test fun anInteractionSourceOfTwoButtonsAndAReader() = compare(
    { step, read -> NativeSourceOfTwoButtons(step, read) },
    { step, read -> GuestSourceOfTwoButtons(step, read) },
    "step 0, pressed: false",
    Step("step 0, pressed: true") { onNodeWithText("a").performTouchInput { down(center) } },
    Step("step 0, pressed: false") { onNodeWithText("a").performTouchInput { up() } },
    Step("step 0, pressed: true") { onNodeWithText("b").performTouchInput { down(center) } },
    Step("step 0, pressed: false") { onNodeWithText("b").performTouchInput { up() } },
  )
}
