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

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.core.composeui.samples.guest.LongList as GuestLongList
import dev.keliver.compose.core.composeui.samples.guest.LongRow as GuestLongRow
import dev.keliver.compose.foundation.horizontalScroll
import dev.keliver.compose.foundation.layout.Column
import dev.keliver.compose.foundation.layout.Row
import dev.keliver.compose.foundation.layout.size
import dev.keliver.compose.foundation.lazy.LazyColumn
import dev.keliver.compose.foundation.lazy.LazyListState as GuestLazyListState
import dev.keliver.compose.foundation.lazy.grid.GridCells
import dev.keliver.compose.foundation.lazy.grid.LazyVerticalGrid
import dev.keliver.compose.foundation.lazy.grid.rememberLazyGridState
import dev.keliver.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import dev.keliver.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import dev.keliver.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import dev.keliver.compose.foundation.pager.HorizontalPager
import dev.keliver.compose.foundation.pager.rememberPagerState
import dev.keliver.compose.foundation.rememberScrollState
import dev.keliver.compose.foundation.verticalScroll
import dev.keliver.compose.material3.DatePicker as GuestDatePicker
import dev.keliver.compose.material3.DateRangePicker as GuestDateRangePicker
import dev.keliver.compose.material3.DismissibleDrawerSheet
import dev.keliver.compose.material3.DismissibleNavigationDrawer
import dev.keliver.compose.material3.DrawerValue as GuestDrawerValue
import dev.keliver.compose.material3.ModalDrawerSheet
import dev.keliver.compose.material3.ModalNavigationDrawer
import dev.keliver.compose.material3.SnackbarHost
import dev.keliver.compose.material3.SnackbarHostState as GuestSnackbarHostState
import dev.keliver.compose.material3.SwipeToDismissBox
import dev.keliver.compose.material3.SwipeToDismissBoxValue as GuestSwipeValue
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.material3.TimePicker as GuestTimePicker
import dev.keliver.compose.material3.WideNavigationRail
import dev.keliver.compose.material3.WideNavigationRailValue as GuestRailValue
import dev.keliver.compose.material3.carousel.HorizontalUncontainedCarousel
import dev.keliver.compose.material3.carousel.rememberCarouselState
import dev.keliver.compose.material3.pulltorefresh.PullToRefreshBox
import dev.keliver.compose.material3.pulltorefresh.rememberPullToRefreshState as guestPullState
import dev.keliver.compose.material3.rememberDatePickerState as guestDatePickerState
import dev.keliver.compose.material3.rememberDateRangePickerState as guestDateRangePickerState
import dev.keliver.compose.material3.rememberDrawerState as guestDrawerState
import dev.keliver.compose.material3.rememberSwipeToDismissBoxState as guestSwipeState
import dev.keliver.compose.material3.rememberTimePickerState as guestTimePickerState
import dev.keliver.compose.material3.rememberWideNavigationRailState as guestRailState
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.text.LinkAnnotation
import dev.keliver.compose.ui.text.SpanStyle as GuestSpanStyle
import dev.keliver.compose.ui.text.buildAnnotatedString
import dev.keliver.compose.ui.text.font.FontWeight as GuestFontWeight
import dev.keliver.compose.ui.text.withLink
import dev.keliver.compose.ui.text.withStyle
import dev.keliver.compose.ui.unit.dp as guestDp
import dev.keliver.compose.wire.AnnotatedStringWire
import dev.keliver.widget.FrameOrigin
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.TextLines
import dev.keliver.widget.compose.FrameListening
import dev.keliver.widget.compose.LocalFrameListening
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive

/**
 * NF5 A4a (docs/SHOW_BEFORE_COMPUTE.md 2.3, condition 5, and 5.2): the generated renderers are the
 * recorder's `FrameOrigin` and `TextLines`. Per scroller of the generated groups (`LazyColumn`,
 * `LazyRow`, a `verticalScroll` and a `horizontalScroll` modifier), scrolled by one pixel is not at
 * its origin, and back at 0 is; a position the guest set is not at the origin either. A drawn text
 * reports the lines it laid out, and nothing it has not laid out.
 */
@OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class, RedwoodCodegenApi::class)
class FrameHooksTest {
  // A guest's recomposer would outlive its test and show as pending work to a later test's frame checks.
  private val hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeGuests() {
    hosts.forEach { it.close() }
    hosts.clear()
  }

  private fun ComposeUiTest.show(content: @Composable () -> Unit): GuestOnHost {
    val host = guestOnHost { content() }.also { hosts += it }
    // Lazy rows register only while a recorder listens to the content.
    val listener = Listener()
    setContent { Listened(listener) { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { host.root.Render(null) } } } }
    settle(host)
    return host
  }

  private fun ComposeUiTest.settle(host: GuestOnHost) {
    repeat(4) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
  }

  private fun GuestOnHost.rootWidget() = root.widgets.single() as FrameReporting

  /** A recorder that listens until [stop]: what `TreehouseContent` provides while its observer is unfinished. */
  private class Listener {
    var on = true
    val listening = FrameListening { on }
  }

  @Composable
  private fun Listened(listener: Listener, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalFrameListening provides listener.listening) { content() }
  }

  private fun ComposeUiTest.scrollBy(x: Float, y: Float) {
    onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(x, y) }
    waitForIdle()
  }

  private fun assertOneStep(host: GuestOnHost, test: ComposeUiTest, x: Float, y: Float, what: String) {
    val origin: FrameOrigin = host.rootWidget()
    assertTrue(origin.atOrigin, "$what: at its origin before anything")
    test.scrollBy(x, y)
    assertFalse(origin.atOrigin, "$what: scrolled by a pixel blocks the write")
    test.scrollBy(-x, -y)
    assertTrue(origin.atOrigin, "$what: back at 0 is at its origin again")
  }

  @Test fun aLazyColumnScrolledByAPixel() = runComposeUiTest {
    val host = show { GuestLongList(GuestLazyListState(), count = 100) }
    assertOneStep(host, this, 0f, 1f, "LazyColumn")
  }

  @Test fun aLazyRowScrolledByAPixel() = runComposeUiTest {
    val host = show { GuestLongRow(GuestLazyListState(), count = 100) }
    assertOneStep(host, this, 1f, 0f, "LazyRow")
  }

  @Test fun aVerticalScrollModifierScrolledByAPixel() = runComposeUiTest {
    val host = show {
      Column(GuestModifier.size(200.guestDp, 100.guestDp).verticalScroll(rememberScrollState())) {
        repeat(20) { GuestText("line $it") }
      }
    }
    assertOneStep(host, this, 0f, 1f, "verticalScroll")
  }

  @Test fun aHorizontalScrollModifierScrolledByAPixel() = runComposeUiTest {
    val host = show {
      Row(GuestModifier.size(100.guestDp, 100.guestDp).horizontalScroll(rememberScrollState())) {
        repeat(20) { GuestText("column $it") }
      }
    }
    assertOneStep(host, this, 1f, 0f, "horizontalScroll")
  }

  /** MS4-36 slice 2: FrameOrigin on the grids and the pagers (a pixel off the first item or page blocks the write). */
  @Test fun aLazyGridScrolledByAPixel() = runComposeUiTest {
    val host = show {
      LazyVerticalGrid(GridCells.Fixed(2), GuestModifier.size(200.guestDp, 100.guestDp), state = rememberLazyGridState()) {
        items(40) { GuestText("cell $it") }
      }
    }
    assertOneStep(host, this, 0f, 1f, "LazyVerticalGrid")
  }

  @Test fun aPagerDraggedAwayFromItsFirstPage() = runComposeUiTest {
    val host = show {
      HorizontalPager(rememberPagerState { 3 }, GuestModifier.size(200.guestDp, 100.guestDp)) { page -> GuestText("page $page") }
    }
    assertOneStep(host, this, 50f, 0f, "HorizontalPager")
  }

  @Test fun aStaggeredGridScrolledByAPixel() = runComposeUiTest {
    val host = show {
      LazyVerticalStaggeredGrid(StaggeredGridCells.Fixed(2), GuestModifier.size(200.guestDp, 100.guestDp), state = rememberLazyStaggeredGridState()) {
        items(40) { GuestText("cell $it") }
      }
    }
    assertOneStep(host, this, 0f, 1f, "LazyVerticalStaggeredGrid")
  }

  /**
   * A carousel exposes no offset (its pager state is internal), so its origin is `currentItem == 0` when it is not
   * scrolling: moved items away blocks the write, and back at item 0 replays. A carousel left a part of an item off
   * item 0 (a fling stopped by a tap) still reads as at its origin: docs/KNOWN_BUGS.md, U72.
   */
  @Test fun aCarouselMovedAwayFromItsFirstItem() = runComposeUiTest {
    val host = show {
      HorizontalUncontainedCarousel(rememberCarouselState { 20 }, itemWidth = 120.guestDp, modifier = GuestModifier.size(200.guestDp, 100.guestDp)) { i ->
        GuestText("item $i")
      }
    }
    assertOneStep(host, this, 500f, 0f, "HorizontalUncontainedCarousel")
  }

  @Test fun aCarouselTheGuestStartedAtItemOneIsNotTheOrigin() = runComposeUiTest {
    val host = show {
      HorizontalUncontainedCarousel(rememberCarouselState(initialItem = 1) { 20 }, itemWidth = 120.guestDp, modifier = GuestModifier.size(200.guestDp, 100.guestDp)) { i ->
        GuestText("item $i")
      }
    }
    assertFalse(host.rootWidget().atOrigin, "a carousel the guest started at item 1")
  }

  @Test fun aPositionTheGuestSetIsNotTheOrigin() = runComposeUiTest {
    val lazy = show { GuestLongList(GuestLazyListState(firstVisibleItemIndex = 3), count = 100) }
    assertFalse(lazy.rootWidget().atOrigin, "a lazy list the guest started at item 3")

    val scroll = show {
      Column(GuestModifier.size(200.guestDp, 100.guestDp).verticalScroll(rememberScrollState(initial = 30))) {
        repeat(20) { GuestText("line $it") }
      }
    }
    assertFalse(scroll.rootWidget().atOrigin, "a scroll state the guest started at 30")
  }

  @Test fun aWidgetWithNoScrollerIsAtItsOrigin() = runComposeUiTest {
    val host = show { Column { GuestText("nothing scrolls here") } }
    assertTrue(host.rootWidget().atOrigin)
  }

  @Test fun aScrollerLeavingTheTreeIsForgotten() = runComposeUiTest {
    var scrollable by mutableStateOf(true)
    val host = show {
      val modifier = if (scrollable) GuestModifier.size(200.guestDp, 100.guestDp).verticalScroll(rememberScrollState(initial = 30)) else GuestModifier.size(200.guestDp, 100.guestDp)
      Column(modifier) { repeat(20) { GuestText("line $it") } }
    }
    assertFalse(host.rootWidget().atOrigin)

    scrollable = false
    settle(host)

    assertTrue(host.rootWidget().atOrigin, "the modifier is gone, so is its state")
  }

  @Test fun aDrawnTextReportsItsLinesAndNothingItHasNotLaidOut() = runComposeUiTest {
    val text = ComposeUiGenText1()
    text.text("The quick brown fox jumps over the lazy dog and keeps running through the field")
    var width by mutableStateOf(120.dp)
    val listener = Listener()
    setContent { Listened(listener) { Box(Modifier.size(width, 200.dp)) { text.value(Modifier) } } }
    waitForIdle()

    val lines = (text as TextLines).lines(1)
    assertNotNull(lines)
    assertEquals(1, lines.size, "one string")
    val laidOut = lines.single()
    assertTrue(laidOut.size >= 3, "a narrow box wraps: $laidOut")
    for (line in laidOut) {
      assertTrue(line.characterCount > 0 && line.widthPx > 0f, "$line")
      assertTrue(line.placeholderChars in 1..line.characterCount, "$line")
    }
    assertEquals(
      text.run { "The quick brown fox jumps over the lazy dog and keeps running through the field".length },
      laidOut.sumOf { it.characterCount },
      "the lines hold every character",
    )

    // A text the widget now holds but has not laid out yet: no answer, so the write is blocked.
    runOnIdle { text.text("Another text") }
    assertNull((text as TextLines).lines(1), "the layout is of another string")
    waitForIdle()
    assertEquals(1, (text as TextLines).lines(1)!!.single().size)

    // A property it does not draw as text (there is none on Text), and a tag it does not have.
    assertNull((text as TextLines).lines(99))
  }

  @Test fun aTextWithNoListeningRecorderPassesNoOnTextLayout() = runComposeUiTest {
    // No LocalFrameListening: an app that does not record keeps Compose's fast text path.
    val text = ComposeUiGenText1()
    text.text("nobody listens")
    setContent { Box(Modifier.size(200.dp, 100.dp)) { text.value(Modifier) } }
    waitForIdle()
    assertNull(text.frameHooks, "no hooks were even allocated: nothing was hooked")
    // U82: the renderer alone answers a text with no hooks as one not in the composition (its own line lengths, nothing
    // measured or kept). That is safe only because a recorder that was never told about a listening
    // (FrameObserver.listeningProvided) refuses every text: FrameRecorderTest.shellWithoutAListeningBlocks.
    assertEquals(0f, (text as TextLines).lines(1)!!.single().single().widthPx, "and nothing was kept")

    // A recorder that has already finished is as good as none for a text that composes after it.
    val finished = ComposeUiGenText1()
    finished.text("too late")
    val listener = Listener().also { it.on = false }
    setContent { Listened(listener) { Box(Modifier.size(200.dp, 100.dp)) { finished.value(Modifier) } } }
    waitForIdle()
    assertNull(finished.frameHooks)
  }

  @Test fun theKeptLayoutIsDroppedOnceTheRecorderIsDone() = runComposeUiTest {
    val text = ComposeUiGenText1()
    text.text("a text the recorder is done with")
    var width by mutableStateOf(200.dp)
    val listener = Listener()
    setContent { Listened(listener) { Box(Modifier.size(width, 100.dp)) { text.value(Modifier) } } }
    waitForIdle()
    assertNotNull((text as TextLines).lines(1), "kept while the recorder listens")

    // `TreehouseContent` runs this from the observer's `onFinished`.
    listener.on = false
    listener.listening.releaseAll()
    assertEquals(0f, (text as TextLines).lines(1)!!.single().single().widthPx, "released: no measured layout is kept")

    // A layout after that keeps nothing (the text was composed hooked, and checks the listening).
    width = 150.dp
    waitForIdle()
    assertEquals(0f, (text as TextLines).lines(1)!!.single().single().widthPx, "nothing is kept once the recorder is done")
  }

  @Test fun aTextThatLeavesTheCompositionLetsItsLayoutGoWhileTheRecorderStillListens() = runComposeUiTest {
    val text = ComposeUiGenText1()
    text.text("a row scrolled away")
    var shown by mutableStateOf(true)
    val listener = Listener()
    setContent { Listened(listener) { Box(Modifier.size(200.dp, 100.dp)) { if (shown) text.value(Modifier) } } }
    waitForIdle()
    assertNotNull((text as TextLines).lines(1), "kept while shown")

    shown = false
    waitForIdle()
    // U82: it keeps no measured layout; it is out of the composition, so it draws nothing: its own line lengths.
    assertEquals(0f, (text as TextLines).lines(1)!!.single().single().widthPx, "a disposed text keeps no layout")
    listener.listening.releaseAll()
  }

  /**
   * U82: a text the host never composes in a state (a placeholder under a floating label, hidden `AnimatedVisibility` content)
   * answers with its own line lengths; once it composes and lays out, its layout answers (no stale placeholder).
   */
  @Test fun aTextHiddenThenShownIsMeasuredOnceShown() = runComposeUiTest {
    val text = ComposeUiGenText1()
    text.text("shown later")
    var shown by mutableStateOf(false)
    val listener = Listener()
    setContent { Listened(listener) { Box(Modifier.size(200.dp, 100.dp)) { if (shown) text.value(Modifier) } } }
    waitForIdle()
    val hidden = (text as TextLines).lines(1)!!.single().single()
    assertEquals("shown later".length, hidden.characterCount, "never composed: its own line length")
    assertEquals(0f, hidden.widthPx, "and no measured width")

    shown = true
    waitForIdle()
    val measured = (text as TextLines).lines(1)!!.single().single()
    assertTrue(measured.widthPx > 0f, "composed and laid out: the layout answers, not the earlier lengths: $measured")
    listener.listening.releaseAll()
  }

  /** U82, fail closed: a text that composed (it is drawn) and whose layout has not arrived blocks the write. */
  @Test fun aComposedTextWithNoLayoutYetStillBlocks() {
    val hooks = FrameHooks()
    assertEquals(1, hooks.drawnLines("not composed")!!.size, "not in the composition: own lengths")
    hooks.composed("drawn")
    assertNull(hooks.drawnLines("drawn"), "composed, no layout reported: blocked")
    assertNull(hooks.drawnLines(null), "no text: blocked")
    hooks.dispose()
    assertNotNull(hooks.drawnLines("drawn"), "it left the composition: not drawn")
  }

  @Test fun aLazyListReportsTheRowsTheHostLaidOutNotTheWindowTheGuestComposed() = runComposeUiTest {
    val host = show { GuestLongList(GuestLazyListState(), count = 100) }
    val list = host.root.widgets.single() as ComposeUiGenLazyColumn1
    val tag = lazyTag(list)
    val window = list.content.widgets.size
    val laidOut = list.laidOutItems(tag)
    assertNotNull(laidOut)
    // 400 dp of 40 dp rows: about ten, and the guest's window reaches past them.
    assertEquals(0, laidOut.first)
    assertTrue(laidOut.last in 8..11, "the rows in view: $laidOut")
    assertTrue(window > laidOut.last + 1, "the guest composed $window rows, more than the ${laidOut.last + 1} in view")
    assertNull(list.laidOutItems(tag + 1000), "a tag that is no lazy group of this widget")
  }

  @Test fun aWindowThatStartsBelowRowZeroWhileTheHostSitsAtItemZero() = runComposeUiTest {
    val host = show { GuestLongList(GuestLazyListState(), count = 100) }
    val list = host.root.widgets.single() as ComposeUiGenLazyColumn1
    val tag = lazyTag(list)
    val inView = list.laidOutItems(tag)!!.last // host items 0..inView

    // The guest's window starts at item 3 (three placeholders ahead of it): host item 3 is its row 0.
    runOnIdle { list.contentBefore(3) }
    waitForIdle()
    assertEquals(0..(list.laidOutItems(tag)!!.last), list.laidOutItems(tag), "from row 0")
    assertTrue(list.laidOutItems(tag)!!.last in 0..inView, "fewer guest rows: three of the host's items are placeholders now")

    // Placeholders only: the host shows no row of the window at all.
    runOnIdle { list.contentBefore(1000) }
    waitForIdle()
    assertEquals(IntRange.EMPTY, list.laidOutItems(tag))
  }

  @Test fun aListOfOnlyTheLaidOutRowsShowsThemWhereTheLiveListDid() = runComposeUiTest {
    // The hand-off: the replayed list holds the rows the host laid out and no more (the fold drops the
    // rest); its first rows must sit where the live list's did, side by side in one window.
    val live = guestOnHost { GuestLongList(GuestLazyListState(), count = 100) }.also { hosts += it }
    // The same window as a replay would hold it: only the rows in view (here, ten of the 40 dp rows).
    val replayed = guestOnHost { GuestLongList(GuestLazyListState(), count = 10) }.also { hosts += it }
    val listener = Listener()
    setContent {
      Listened(listener) {
        MaterialTheme {
          androidx.compose.foundation.layout.Row {
            Box(Modifier.size(300.dp, 400.dp)) { live.root.Render(null) }
            Box(Modifier.size(300.dp, 400.dp)) { replayed.root.Render(null) }
          }
        }
      }
    }
    settle(live)
    settle(replayed)
    val list = live.root.widgets.single() as ComposeUiGenLazyColumn1
    val shown = list.laidOutItems(lazyTag(list))!!.last + 1
    assertTrue(shown in 9..11, "rows in view: $shown")

    // Row i of the live list (first in tree order) and of the replayed one (second): same top.
    for (i in 0 until minOf(shown, 10)) {
      val tops = onAllNodesWithText("Row $i").fetchSemanticsNodes().map { it.boundsInRoot.top }
      assertEquals(2, tops.size, "Row $i in both lists")
      assertEquals(tops[0], tops[1], "Row $i sits where the live list had it")
    }
  }

  /** The children tag of the list's rows: the one tag the widget answers for. */
  private fun lazyTag(list: ComposeUiGenLazyColumn1): Int =
    (1..200).first { list.laidOutItems(it) != null }

  @Test fun aScrollerThatIsMovingIsNotAtItsOrigin() = runComposeUiTest {
    val state = ScrollState(0)
    val hooks = FrameHooks()
    hooks.registerScroll(state)
    var scope: kotlinx.coroutines.CoroutineScope? = null
    setContent { scope = androidx.compose.runtime.rememberCoroutineScope() }
    waitForIdle()
    assertTrue(hooks.atOrigin)

    // A scroll that has started and not moved a pixel yet (an animated one's first frame, or a fling).
    val job = scope!!.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
      state.scroll { kotlinx.coroutines.awaitCancellation() }
    }
    assertEquals(0, state.value)
    assertFalse(hooks.atOrigin, "still at 0, but moving")
    job.cancel()
    waitForIdle()
    assertTrue(hooks.atOrigin)
  }

  @Test fun aPlainGuestScrollCommandInTheReadyBatchIsNotTheOrigin() = runComposeUiTest { scrollCommand(animated = false) }

  @Test fun anAnimatedGuestScrollCommandInTheReadyBatchIsNotTheOrigin() = runComposeUiTest { scrollCommand(animated = true) }

  /** The batch that carries a scroll command reaches the host; the watch asks two frames after it. */
  private fun ComposeUiTest.scrollCommand(animated: Boolean) {
    val guestState = GuestLazyListState()
    var go by mutableStateOf(false)
    val host = show {
      androidx.compose.runtime.LaunchedEffect(go) {
        if (go) if (animated) guestState.animateScrollToItem(50) else guestState.scrollToItem(50)
      }
      GuestLongList(guestState, count = 100)
    }
    assertTrue(host.rootWidget().atOrigin, "before the command")
    mainClock.autoAdvance = false
    go = true
    Snapshot.sendApplyNotifications()
    // The first batch the guest sends after that carries the command; the host applies it, and the
    // watch asks two frames later.
    val batch = (1..5).firstNotNullOfOrNull { host.takeBatch() }
    assertNotNull(batch, "the command batch")
    host.applyBatch(batch)
    repeat(2) { mainClock.advanceTimeByFrame() }
    assertFalse(host.rootWidget().atOrigin, "animated=$animated: the list is on its way away from its origin")
  }

  @Test fun aTextAndAListChangedInTheReadyBatchHoldTheirNewValuesTwoFramesLater() = runComposeUiTest {
    var title by mutableStateOf("first")
    var rows by mutableStateOf(2)
    val listener = Listener()
    // Two roots: a text and a list, both generated renderers.
    val host = guestOnHost {
      GuestText(title)
      GuestLongList(GuestLazyListState(), count = rows)
    }.also { hosts += it }
    setContent { Listened(listener) { MaterialTheme { Box(Modifier.size(300.dp, 400.dp)) { host.root.Render(null) } } } }
    settle(host)
    val text = host.root.widgets[0] as ComposeUiGenText1
    val list = host.root.widgets[1] as ComposeUiGenLazyColumn1
    val tag = lazyTag(list)
    assertEquals("first".length, (text as TextLines).lines(1)!!.single().sumOf { it.characterCount })
    assertEquals(0..1, list.laidOutItems(tag))

    // The ready batch: a new text and many more rows. The watch waits two frames, then asks.
    mainClock.autoAdvance = false
    title = "the second title is longer"
    rows = 100
    Snapshot.sendApplyNotifications()
    host.pump()
    repeat(2) { mainClock.advanceTimeByFrame() }

    assertEquals("the second title is longer".length, (text as TextLines).lines(1)!!.single().sumOf { it.characterCount })
    // Before: the two rows of a two-row list. Now the list is a hundred rows long: the rows the host
    // laid out include the ones the guest's window grew by (the rest of its window follows in later batches).
    assertTrue(list.laidOutItems(tag)!!.last > 1, "the rows the new window put on screen: ${list.laidOutItems(tag)}")
  }

  /**
   * MS4-36 slice 2b: an `AnnotatedString` (a span and a link) answers for the first string of its wire, its text, from the
   * layout (as a plain String's), and for each other string (a kind, a link target: a `Shell` frame replaces every string of the
   * value, in document order) with its own line lengths. So `Shell` gets one answer per string it replaces.
   */
  @Test fun anAnnotatedTextReportsItsLaidOutLinesAndOwnLengthsForTheRestOfItsWire() = runComposeUiTest {
    val sentence = "Read the quick brown fox and the terms or conditions before it jumps over the lazy dog"
    val host = show {
      GuestText(
        buildAnnotatedString {
          append("Read the quick brown fox and the ")
          withStyle(GuestSpanStyle(fontWeight = GuestFontWeight.Bold)) { append("terms") }
          append(" or ")
          withLink(LinkAnnotation.Url("https://example.test/terms")) { append("conditions") }
          append(" before it jumps over the lazy dog")
        },
        modifier = GuestModifier.size(120.guestDp, 200.guestDp),
      )
    }
    val text = host.root.widgets.single() as ComposeUiGenText2
    val lines = (text as TextLines).lines(1)
    assertNotNull(lines)
    assertTrue(lines.size >= 3, "the text, a span's kind, a link's kind and its target: ${lines.size} entries")
    val laidOut = lines.first()
    assertTrue(laidOut.size >= 3, "a narrow box wraps: $laidOut")
    assertEquals(sentence.length, laidOut.sumOf { it.characterCount }, "the lines hold every character of the text")
    for (line in laidOut) assertTrue(line.placeholderChars in 1..line.characterCount, "$line")
    val rest = lines.drop(1)
    assertTrue(rest.all { entry -> entry.all { it.widthPx == 0f && it.placeholderChars == it.characterCount } }, "own line lengths: $rest")
    assertTrue(rest.any { entry -> entry.single().characterCount == "https://example.test/terms".length }, "the link target has an entry")
    assertEquals(null, (text as TextLines).lines(99), "no other property is drawn")
  }

  @Test fun anAnnotatedTextThatIsNotLaidOutOrNotAWireOfTheFormHasNoLines() {
    val hooks = FrameHooks()
    assertNull(hooks.drawnAnnotatedLines(null))
    assertNull(hooks.drawnAnnotatedLines(AnnotatedStringWire(JsonPrimitive("a bare string"))), "not [text, [annotation…]]")
    // U82: never composed (not drawn): own lengths; composed and not laid out: blocked.
    assertNotNull(hooks.drawnAnnotatedLines(AnnotatedStringWire.of("never composed", emptyList())), "not in the composition")
    hooks.composed("drawn")
    assertNull(hooks.drawnAnnotatedLines(AnnotatedStringWire.of("drawn", emptyList())), "composed, no layout")
    val text = ComposeUiGenText2()
    text.text(AnnotatedStringWire.of("never composed", emptyList()))
    assertNotNull((text as TextLines).lines(1), "no hooks: not in the composition")
  }

  /**
   * MS4-36 slice 2b, the non-null host-state handles: recorded only at their origin (docs/SHOW_BEFORE_COMPUTE.md, the product
   * groups' rules). Per widget kind, at its origin the renderer is `FrameOrigin.atOrigin`, and moved off it (by a guest command,
   * a guest preset, or the user's drag) the write is blocked.
   */
  @Test fun aClosedModalDrawerIsAtItsOriginAnOpenedOneIsNot() = runComposeUiTest {
    var open by mutableStateOf(false)
    val host = show {
      val state = guestDrawerState(GuestDrawerValue.Closed)
      androidx.compose.runtime.LaunchedEffect(open) { if (open) state.open() }
      ModalNavigationDrawer(drawerContent = { ModalDrawerSheet { GuestText("menu") } }, drawerState = state) { GuestText("page") }
    }
    assertTrue(host.rootWidget().atOrigin, "closed, at rest")
    open = true
    Snapshot.sendApplyNotifications()
    settle(host)
    assertFalse(host.rootWidget().atOrigin, "opened by the guest")
  }

  @Test fun aDrawerTheGuestStartedOpenIsNotTheOrigin() = runComposeUiTest {
    val host = show {
      ModalNavigationDrawer(drawerContent = { ModalDrawerSheet { GuestText("menu") } }, drawerState = guestDrawerState(GuestDrawerValue.Open)) { GuestText("page") }
    }
    assertFalse(host.rootWidget().atOrigin, "a preset open drawer")
  }

  @Test fun aDismissibleDrawerAndItsSheetAreAtTheOriginWhenClosedAndNotWhenOpened() = runComposeUiTest {
    var open by mutableStateOf(false)
    val drawer = show {
      val state = guestDrawerState(GuestDrawerValue.Closed)
      androidx.compose.runtime.LaunchedEffect(open) { if (open) state.open() }
      DismissibleNavigationDrawer(drawerContent = { DismissibleDrawerSheet { GuestText("menu") } }, drawerState = state) { GuestText("page") }
    }
    assertTrue(drawer.rootWidget().atOrigin)
    open = true
    Snapshot.sendApplyNotifications()
    settle(drawer)
    assertFalse(drawer.rootWidget().atOrigin)

    val sheet = show { ModalDrawerSheet(drawerState = guestDrawerState(GuestDrawerValue.Closed)) { GuestText("menu") } }
    assertTrue(sheet.rootWidget().atOrigin, "a sheet of a closed drawer")
    val openSheet = show { DismissibleDrawerSheet(drawerState = guestDrawerState(GuestDrawerValue.Open)) { GuestText("menu") } }
    assertFalse(openSheet.rootWidget().atOrigin, "a sheet of a drawer started open")
  }

  @Test fun aSwipeToDismissBoxAtRestIsAtItsOriginASwipedOrDismissedOneIsNot() = runComposeUiTest {
    val rest = show { SwipeToDismissBox(state = guestSwipeState(), backgroundContent = { GuestText("background") }) { GuestText("row") } }
    assertTrue(rest.rootWidget().atOrigin, "at rest")
    onNodeWithText("row").performTouchInput {
      down(center)
      moveBy(Offset(60f, 0f))
    }
    waitForIdle()
    assertFalse(rest.rootWidget().atOrigin, "held part way across")

    val dismissed = show {
      SwipeToDismissBox(state = guestSwipeState(GuestSwipeValue.StartToEnd), backgroundContent = { GuestText("background") }) { GuestText("row") }
    }
    assertFalse(dismissed.rootWidget().atOrigin, "a box the guest started dismissed")
  }

  @Test fun aPullToRefreshBoxThatIsNotPulledIsAtItsOriginAPulledOneIsNot() = runComposeUiTest {
    var pull by mutableStateOf(false)
    val host = show {
      val state = guestPullState()
      androidx.compose.runtime.LaunchedEffect(pull) { if (pull) state.animateToThreshold() }
      PullToRefreshBox(isRefreshing = false, onRefresh = {}, state = state) {
        LazyColumn { items(20) { GuestText("Row $it") } }
      }
    }
    assertTrue(host.rootWidget().atOrigin, "not pulled")
    pull = true
    Snapshot.sendApplyNotifications()
    settle(host)
    assertFalse(host.rootWidget().atOrigin, "pulled to its threshold by the guest")
  }

  @Test fun aSnackbarHostWithNoSnackbarIsAtItsOriginOneShowingAMessageIsNot() = runComposeUiTest {
    var show by mutableStateOf(false)
    val host = show {
      val state = remember { GuestSnackbarHostState() }
      androidx.compose.runtime.LaunchedEffect(show) { if (show) state.showSnackbar("Saved") }
      SnackbarHost(hostState = state)
    }
    assertTrue(host.rootWidget().atOrigin, "nothing showing")
    show = true
    Snapshot.sendApplyNotifications()
    settle(host)
    assertFalse(host.rootWidget().atOrigin, "a message (data) is showing")
  }

  @Test fun aCollapsedWideRailIsAtItsOriginAnExpandedOneIsNot() = runComposeUiTest {
    val collapsed = show { WideNavigationRail(state = guestRailState()) { GuestText("item") } }
    assertTrue(collapsed.rootWidget().atOrigin, "collapsed")
    val expanded = show { WideNavigationRail(state = guestRailState(GuestRailValue.Expanded)) { GuestText("item") } }
    assertFalse(expanded.rootWidget().atOrigin, "a rail the guest started expanded")
  }

  @Test fun aWideRailThatIsAnimatingIsNotAtItsOriginAndIsAgainOnceCollapsedAtRest() = runComposeUiTest {
    var expand by mutableStateOf(false)
    val host = show {
      val state = guestRailState()
      androidx.compose.runtime.LaunchedEffect(expand) { if (expand) state.expand() else state.collapse() }
      WideNavigationRail(state = state) { GuestText("item") }
    }
    settle(host)
    assertTrue(host.rootWidget().atOrigin, "collapsed, at rest")
    mainClock.autoAdvance = false
    expand = true
    Snapshot.sendApplyNotifications()
    var blockedWhileMoving = false
    repeat(8) {
      host.pump()
      mainClock.advanceTimeByFrame()
      if (!host.rootWidget().atOrigin) blockedWhileMoving = true
    }
    assertTrue(blockedWhileMoving, "expanding (animating, target expanded)")
    mainClock.autoAdvance = true
    settle(host)
    assertFalse(host.rootWidget().atOrigin, "expanded")
    expand = false
    Snapshot.sendApplyNotifications()
    settle(host)
    assertTrue(host.rootWidget().atOrigin, "collapsed again, at rest")
  }

  @Test fun aRangePickerWithNoPresetIsAtItsOriginAPresetStartDateIsNot() = runComposeUiTest {
    assertTrue(show { GuestDateRangePicker(guestDateRangePickerState()) }.rootWidget().atOrigin, "no range selected")
    assertFalse(
      show { GuestDateRangePicker(guestDateRangePickerState(initialSelectedStartDateMillis = 1_700_000_000_000L)) }.rootWidget().atOrigin,
      "a preset start date",
    )
  }

  @Test fun aPickerWithNoPresetIsAtItsOriginAPresetOneIsNot() = runComposeUiTest {
    assertTrue(show { GuestTimePicker(guestTimePickerState()) }.rootWidget().atOrigin, "a time picker at 00:00")
    assertFalse(show { GuestTimePicker(guestTimePickerState(initialHour = 9, initialMinute = 30)) }.rootWidget().atOrigin, "a preset time")
    assertTrue(show { GuestDatePicker(guestDatePickerState()) }.rootWidget().atOrigin, "no date selected")
    assertFalse(
      show { GuestDatePicker(guestDatePickerState(initialSelectedDateMillis = 1_700_000_000_000L)) }.rootWidget().atOrigin,
      "a preset date",
    )
  }

  /** U82: never composed draws nothing (own lengths); see aComposedTextWithNoLayoutYetStillBlocks for the drawn case. */
  @Test fun aTextThatWasNeverComposedAnswersWithItsOwnLengths() {
    val text = ComposeUiGenText1()
    text.text("never composed")
    assertEquals("never composed".length, (text as TextLines).lines(1)!!.single().single().characterCount)
  }

  @Test fun aStringThatIsNotDrawnAnswersWithItsOwnLineLengths() {
    val lines = plainTextLines("a description\nof two lines")
    assertEquals(1, lines.size)
    assertEquals(listOf(13, 12), lines.single().map { it.characterCount })
    assertEquals(listOf(13, 12), lines.single().map { it.placeholderChars })
    assertEquals(emptyList(), plainTextLines(null))
  }
}
