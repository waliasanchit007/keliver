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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.AnimatedPanel as GuestAnimatedPanel
import dev.keliver.compose.core.composeui.samples.guest.FoundationPanel as GuestFoundationPanel
import dev.keliver.compose.core.composeui.samples.guest.FrameClockPanel as GuestFrameClockPanel
import dev.keliver.compose.core.composeui.samples.guest.GradientBorders as GuestGradientBorders
import dev.keliver.compose.core.composeui.samples.guest.InsertedModifierPanel as GuestInsertedModifierPanel
import dev.keliver.compose.core.composeui.samples.guest.ItemDetail as GuestItemDetail
import dev.keliver.compose.core.composeui.samples.guest.LongList as GuestLongList
import dev.keliver.compose.core.composeui.samples.guest.M3Panel as GuestM3Panel
import dev.keliver.compose.core.composeui.samples.guest.M3PanelMore as GuestM3PanelMore
import dev.keliver.compose.core.composeui.samples.guest.M3Progress as GuestM3Progress
import dev.keliver.compose.core.composeui.samples.guest.SampleCard as GuestSampleCard
import dev.keliver.compose.core.composeui.samples.guest.SampleOrders as GuestSampleOrders
import dev.keliver.compose.core.composeui.samples.native.AnimatedPanel as NativeAnimatedPanel
import dev.keliver.compose.core.composeui.samples.native.FoundationPanel as NativeFoundationPanel
import dev.keliver.compose.core.composeui.samples.native.FrameClockPanel as NativeFrameClockPanel
import dev.keliver.compose.core.composeui.samples.native.GradientBorders as NativeGradientBorders
import dev.keliver.compose.core.composeui.samples.native.InsertedModifierPanel as NativeInsertedModifierPanel
import dev.keliver.compose.core.composeui.samples.native.ItemDetail as NativeItemDetail
import dev.keliver.compose.core.composeui.samples.native.M3Panel as NativeM3Panel
import dev.keliver.compose.core.composeui.samples.native.M3PanelMore as NativeM3PanelMore
import dev.keliver.compose.core.composeui.samples.native.M3Progress as NativeM3Progress
import dev.keliver.compose.core.composeui.samples.native.SampleCard as NativeSampleCard
import dev.keliver.compose.core.composeui.samples.native.SampleOrders as NativeSampleOrders
import dev.keliver.compose.foundation.lazy.LazyListState as GuestLazyListState
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Gate A's fidelity criterion on the JVM (docs/COMPOSE_GENERATOR_DESIGN.md §16): one screen file,
 * compiled once against Compose and once against the generated guest API, renders the same pixels.
 * The guest side goes through the real protocol, as JSON, into the generated host renderers.
 *
 * Shared by jvmTest and the iOS simulator tests (Gate B part c): the same samples, the same harness
 * and the same tolerance (0 differing pixels), on desktop Skia and on iOS. `SameSourceFilesTest`
 * (JVM) checks that the two copies of each sample differ only in imports.
 *
 * The product's copy (docs/MS4_PLAN.md, MS4-01) of the prototype's test: the same samples on the
 * generated root, with no legacy keliver-material system on the host.
 */
@OptIn(ExperimentalTestApi::class)
class SameSourceTest {
  /** The MS4-16 tests' guests, closed after each test (a leaked guest breaks another class's frame checks). */
  private val m3Hosts = mutableListOf<GuestOnHost>()

  @AfterTest fun closeM3Guests() {
    m3Hosts.forEach { it.close() }
    m3Hosts.clear()
  }

  internal companion object {
    // The iOS simulator app keeps a copy in GateBSampleData; SameSourceFilesTest checks they are equal.
    const val CARD_TITLE = "A long item title that will not fit on one line"
    const val CARD_QUANTITY = "Qty 12"
    val tags = listOf("Fragile", "Bulk", "In stock", "Ships today", "Gift wrap", "Returnable")
    val options = listOf("First option", "Second option", "Third option")

    val orders = listOf(
      "Order 1042" to "Out for delivery",
      "Order 1041" to "Packed",
      "Order 1039" to "Delivered on Monday",
      "Order 1036" to "Refund in progress",
    )
  }

  /**
   * Gate B's sample: TopAppBar (slots, a `*Defaults` factory with a theme reference), LazyColumn
   * (a window, `LazyItemScope.fillParentMaxWidth`, keys), Surface with a border, Card with factory
   * colours and elevation, Image with a vector painter and a tint, Button, TextButton,
   * OutlinedButton (a factory-made border), HorizontalDivider (a snapshot and a reference).
   */
  @Test fun samePixelsForTheListingSample() = runComposeUiTest {
    val opened = mutableListOf<String>()
    val host = guestOnHost { GuestSampleOrders(orders, onBack = {}, onOpen = { opened += it }) }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            NativeSampleOrders(orders, onBack = {}, onOpen = {})
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    repeat(3) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("gate-b/orders-native.png", native)
    saveImage("gate-b/orders-guest.png", guest)
    writeArtifact("gate-b/orders-wire.json", host.wire.joinToString("\n").encodeToByteArray())
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "gate-b/orders-diff.png"), "pixels that differ between native Compose and the generated guest")

    // A generated widget's own event (not a modifier lambda): the first card's TextButton…
    onAllNodesWithText("Details").onFirst().performClick()
    waitForIdle()
    host.pump()
    assertEquals(listOf("Order 1042"), opened)
    // …and the second Card's own onClick, by a tap on its title (inside the card, not a button).
    onNodeWithText("Order 1041").performClick()
    waitForIdle()
    host.pump()
    assertEquals(listOf("Order 1042", "Order 1041"), opened)
  }

  /**
   * Review of #576, blocking 1: a gradient border of a widget (`border = BorderStroke(w, brush)` on Button, OutlinedButton, Card and
   * Surface) and the brush modifiers: the pixels equal Compose's (the border was once drawn with no colour).
   */
  @Test fun samePixelsForGradientBorders() = runComposeUiTest {
    val host = guestOnHost { GuestGradientBorders() }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 400.dp).testTag("slot")) {
          if (showGuest) Box(Modifier.testTag("guest")) { host.root.Render(null) } else NativeGradientBorders()
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    repeat(3) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("gate-b/gradient-borders-native.png", native)
    saveImage("gate-b/gradient-borders-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "gate-b/gradient-borders-diff.png"), "pixels that differ between native Compose and the generated guest")
  }

  /**
   * Gate B-d's sample, written by an agent from a spec: an item-detail screen with a top bar, a lazy
   * list (cards, equal-width stat cards, history rows with dividers), and a bottom button row.
   */
  @Test fun samePixelsForTheItemDetailSample() = runComposeUiTest {
    var reordered = 0
    var adjusted = 0
    val host = guestOnHost { GuestItemDetail(onBack = {}, onAdjust = { adjusted++ }, onReorder = { reordered++ }) }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            NativeItemDetail(onBack = {}, onAdjust = {}, onReorder = {})
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    repeat(3) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("gate-b/item-detail-native.png", native)
    saveImage("gate-b/item-detail-guest.png", guest)
    writeArtifact("gate-b/item-detail-wire.json", host.wire.joinToString("\n").encodeToByteArray())
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "gate-b/item-detail-diff.png"), "pixels that differ between native Compose and the generated guest")

    // The Button's own onClick, through the guest route.
    onNodeWithText("Reorder").performClick()
    waitForIdle()
    host.pump()
    assertEquals(1, reordered, "the guest's onReorder ran")
    assertEquals(0, adjusted, "onAdjust did not run")
  }

  /**
   * LazyColumn through the lazy-layout windowing (design §16): only a window of the items crosses;
   * a host scroll moves the guest's window and the state's mirrored fields; a guest command
   * (`scrollToItem`) scrolls the host's real state.
   */
  @Test fun lazyWindowFollowsTheHost() = runComposeUiTest {
    val state = GuestLazyListState()
    val host = guestOnHost { GuestLongList(state, count = 500) }
    setContent {
      Theme {
        Box(Modifier.size(300.dp, 400.dp)) { host.root.Render(null) }
      }
    }
    repeat(3) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    onNodeWithText("Row 0").assertExists()
    // ExtraLazyItem is the core group's widget 501, offset on the wire by the group's tag in the root.
    val items = host.created[CORE_WIRE_OFFSET + 501] ?: 0
    assertTrue(items in 10..40, "a window of the 500 items crossed, not all of them: $items")

    onNode(hasScrollToIndexAction()).performScrollToIndex(300)
    repeat(4) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    onNodeWithText("Row 300").assertExists()
    assertEquals(300, state.firstVisibleItemIndex, "the host's viewport reached the guest's state")

    CoroutineScope(Dispatchers.Unconfined + host.clock).launch { state.scrollToItem(42) }
    repeat(4) {
      host.pump()
      waitForIdle()
    }
    onNodeWithText("Row 42").assertExists()
    assertEquals(42, state.firstVisibleItemIndex, "the guest's command scrolled the host's state")
  }

  @Test fun samePixels() = runComposeUiTest {
    var opened = 0
    val host = guestOnHost { GuestSampleCard(CARD_TITLE, CARD_QUANTITY, tags) { opened++ } }
    // Both render in the same place, one after the other: a spot shadow depends on where in the
    // window it is drawn.
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.width(360.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            NativeSampleCard(CARD_TITLE, CARD_QUANTITY, tags) {}
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    waitForIdle()
    host.pump()
    waitForIdle()
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("gate-a/native.png", native)
    saveImage("gate-a/guest.png", guest)
    writeArtifact("gate-a/wire.json", host.wire.joinToString("\n").encodeToByteArray())
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    val diff = differingPixels(native, guest)
    assertEquals(0, diff, "pixels that differ between native Compose and the generated guest")

    // The modifier-event channel: a tap on the host runs the guest's clickable lambda.
    host.clickFirst(this)
    host.pump()
    assertEquals(1, opened, "the guest's clickable lambda ran")
  }

  /**
   * Gate B-e, host-side animation: `animate*AsState` as animated references, `AnimatedVisibility`
   * (its ColumnScope overload) and `animateContentSize`. Native and guest render side by side on the
   * test's clock, which the test drives frame by frame; each captured frame must be identical, and
   * nothing may cross the bridge while the host animates.
   */
  @Test fun hostAnimationMatchesNativeFrameByFrame() = runComposeUiTest {
    mainClock.autoAdvance = false
    var nativeExpanded by mutableStateOf(false)
    val guestExpanded = mutableStateOf(false)
    val host = guestOnHost { GuestAnimatedPanel(guestExpanded.value) }
    setContent {
      Theme {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { NativeAnimatedPanel(nativeExpanded) }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { host.root.Render(null) }
        }
      }
    }
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pumpAt(host)
    }
    val frames = mutableListOf<Pair<String, Int>>()
    fun compare(label: String) {
      val native = onNodeWithTag("native").captureToImage()
      val guest = onNodeWithTag("guest").captureToImage()
      saveImage("gate-b-e/host-$label-native.png", native)
      saveImage("gate-b-e/host-$label-guest.png", guest)
      frames += label to differingPixels(native, guest, "gate-b-e/host-$label-diff.png")
    }
    compare("start")

    val crossed = animationSchedule(host, {
      nativeExpanded = true
      guestExpanded.value = true
    }, ::compare)
    writeArtifact("gate-b-e/host-frames.txt", frames.joinToString("\n") { "${it.first}: ${it.second}" }.encodeToByteArray())
    assertEquals(frames.map { it.first to 0 }, frames, "pixels that differ between native Compose and the guest, by frame")
    assertEquals(0, crossed, "change batches that crossed the bridge while the host animated")
    assertTrue(host.wire.any { "\"param\":\"alpha\"" in it }, "an animated reference travelled")
  }

  /**
   * The bridge assertion above can fail: the same schedule, with the same frame times, run on a
   * guest-clock animation (Animatable) sends a change batch for each frame it pumps.
   */
  @Test fun theBridgeAssertionCatchesAGuestClockAnimation() = runComposeUiTest {
    mainClock.autoAdvance = false
    val guestExpanded = mutableStateOf(false)
    val host = guestOnHost { GuestFrameClockPanel(guestExpanded.value) }
    setContent { Theme { host.root.Render(null) } }
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pumpAt(host)
    }
    val crossed = animationSchedule(host, { guestExpanded.value = true }) {}
    assertTrue(crossed >= 5, "a guest-clock animation sends a batch per pumped frame: $crossed")
  }

  /**
   * A modifier inserted ahead of an animated one mid-animation: the host's animation state must
   * survive the chain's new shape (native Compose's animate*AsState is not in the chain at all).
   */
  @Test fun aModifierInsertedAheadOfAnAnimatedOneKeepsItsAnimation() = runComposeUiTest {
    mainClock.autoAdvance = false
    var nativeExpanded by mutableStateOf(false)
    var nativeInset by mutableStateOf(false)
    val guestExpanded = mutableStateOf(false)
    val guestInset = mutableStateOf(false)
    val host = guestOnHost { GuestInsertedModifierPanel(guestExpanded.value, guestInset.value) }
    setContent {
      Theme {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { NativeInsertedModifierPanel(nativeExpanded, nativeInset) }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { host.root.Render(null) }
        }
      }
    }
    repeat(3) {
      mainClock.advanceTimeByFrame()
      pumpAt(host)
    }
    val frames = mutableListOf<Pair<String, Int>>()
    fun compare(label: String) {
      frames += label to differingPixels(
        onNodeWithTag("native").captureToImage(),
        onNodeWithTag("guest").captureToImage(),
        "gate-b-e/inserted-$label-diff.png",
      )
    }
    nativeExpanded = true
    guestExpanded.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    mainClock.advanceTimeBy(160)
    pumpAt(host)
    compare("160ms")
    // Mid-animation: padding goes in ahead of alpha.
    nativeInset = true
    guestInset.value = true
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    var elapsed = 160L
    for (at in listOf(192L, 240L, 304L, 400L, 2_400L)) {
      mainClock.advanceTimeBy(at - elapsed)
      elapsed = at
      pumpAt(host)
      compare("${at}ms")
    }
    assertEquals(frames.map { it.first to 0 }, frames, "pixels that differ between native Compose and the guest, by frame")
  }

  /** Pumps the guest with the test clock's own frame time, so a guest-clock animation would advance. */
  private fun ComposeUiTest.pumpAt(host: GuestOnHost) = host.pump(mainClock.currentTime * 1_000_000)

  /**
   * Flips the state, then steps frame by frame through 400 ms tweens and the springs of
   * AnimatedVisibility and animateContentSize, calling [compare] at each step. Returns how many
   * change batches crossed the bridge after the flip's own batch.
   */
  private fun ComposeUiTest.animationSchedule(host: GuestOnHost, flip: () -> Unit, compare: (String) -> Unit): Int {
    flip()
    Snapshot.sendApplyNotifications()
    pumpAt(host)
    val wireAtStart = host.wire.size
    var elapsed = 0L
    for (at in listOf(16L, 96L, 192L, 304L, 400L)) {
      mainClock.advanceTimeBy(at - elapsed)
      elapsed = at
      pumpAt(host)
      compare("${at}ms")
    }
    mainClock.advanceTimeBy(2_000)
    pumpAt(host)
    compare("end")
    return host.wire.size - wireAtStart
  }

  /**
   * Gate B-e, guest-side animation: `Animatable.animateTo` in a `LaunchedEffect`, on the guest's
   * frame clock (sent with the host's frame times). The end state must match native Compose; each
   * frame of the animation sends one change batch, which the test counts.
   */
  @Test fun guestFrameClockAnimationReachesNativeEndState() = runComposeUiTest {
    mainClock.autoAdvance = false
    var nativeExpanded by mutableStateOf(false)
    val guestExpanded = mutableStateOf(false)
    val host = guestOnHost { GuestFrameClockPanel(guestExpanded.value) }
    setContent {
      Theme {
        Row {
          Box(Modifier.size(200.dp, 240.dp).testTag("native")) { NativeFrameClockPanel(nativeExpanded) }
          Box(Modifier.size(200.dp, 240.dp).testTag("guest")) { host.root.Render(null) }
        }
      }
    }
    var now = 0L
    fun frame() {
      now += 16_000_000L
      host.pump(now)
      mainClock.advanceTimeByFrame()
    }
    repeat(3) { frame() }
    val start = differingPixels(onNodeWithTag("native").captureToImage(), onNodeWithTag("guest").captureToImage())

    nativeExpanded = true
    guestExpanded.value = true
    Snapshot.sendApplyNotifications()
    val wireAtStart = host.wire.size
    val mid = mutableListOf<Int>()
    repeat(40) { i ->
      frame()
      if (i == 10 || i == 15) mid += differingPixels(onNodeWithTag("native").captureToImage(), onNodeWithTag("guest").captureToImage())
    }
    val batches = host.wire.size - wireAtStart
    val end = differingPixels(onNodeWithTag("native").captureToImage(), onNodeWithTag("guest").captureToImage(), "gate-b-e/frameclock-end-diff.png")
    writeArtifact("gate-b-e/frameclock.txt", "start: $start\nmid (frames 11, 16, one frame of lag): $mid\nend: $end\nchange batches over 40 frames: $batches\n".encodeToByteArray())
    assertEquals(0, start, "start state")
    assertEquals(listOf(0, 0), mid, "two mid frames (the guest's value lags one frame; frames 11 and 16 still match)")
    assertEquals(0, end, "end state")
    // 400 ms at 16 ms a frame: about 25 frames of changes, one batch each.
    assertTrue(batches in 20..30, "one change batch per frame while the guest animates: $batches")
  }

  /**
   * MS4-12: the foundation names that need no host state (FlowRow/FlowColumn, BasicText, the sizing
   * modifiers, IntrinsicSize, selectable, toggleable, triStateToggleable; focusable is only
   * composed) draw the same pixels as native Compose, before and after a selectable tap, two
   * toggleable taps and a triStateToggleable tap, and two toggleable taps in one frame.
   */
  @Test fun samePixelsForTheFoundationSample() = runComposeUiTest {
    val picked = mutableListOf<Int>()
    val host = guestOnHost { GuestFoundationPanel(tags, options, onPick = { picked += it }) }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            NativeFoundationPanel(tags, options, onPick = {})
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    repeat(3) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-12/foundation-native.png", native)
    saveImage("ms4-12/foundation-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-12/foundation-diff.png"), "pixels that differ between native Compose and the generated guest")

    // The guest's own state moves on a tap, through the host's real selectable: the event reaches
    // the guest, which recomposes, and the pixels still match a native panel tapped the same way.
    onNodeWithText("Second option").performClick()
    waitForIdle()
    host.pump()
    assertEquals(listOf(1), picked)
    showGuest = false
    waitForIdle()
    onNodeWithText("Second option").performClick()
    waitForIdle()
    val nativeAfter = onNodeWithTag("slot").captureToImage()
    showGuest = true
    repeat(3) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    // The tapped native panel was rebuilt when the slot switched, so the comparison is the guest's
    // selection against a fresh native panel selected the same way.
    assertEquals(
      0,
      differingPixels(nativeAfter, onNodeWithTag("slot").captureToImage(), "ms4-12/foundation-after-diff.png"),
      "pixels that differ after selecting the second option",
    )

    // The toggles: the guest's toggleable sends a bare handle and negates its own value, and
    // triStateToggleable sends `ToggleableState` over the wire. The guest's state accumulates; the
    // native panel is rebuilt on every switch, so it replays the same taps (nodes 0 and 1 are the
    // toggleable and the triStateToggleable box; `focusable` draws nothing until it is focused,
    // and focus cannot be requested before MS4-44, so it is only composed here).
    val replay = mutableListOf<Int>()
    fun checkAfter(guestTaps: List<Int>, nativeTaps: List<Int>, label: String) {
      showGuest = true
      repeat(2) {
        waitForIdle()
        host.pump()
      }
      for (t in guestTaps) onAllNodes(isToggleable())[t].performClick()
      // All the taps reach the guest before it recomposes, as when it is busy (see below).
      waitForIdle()
      repeat(3) {
        host.pump()
        waitForIdle()
      }
      val guestImage = onNodeWithTag("slot").captureToImage()
      replay += nativeTaps
      showGuest = false
      waitForIdle()
      onNodeWithText("Second option").performClick()
      waitForIdle()
      for (t in replay) {
        onAllNodes(isToggleable())[t].performClick()
        waitForIdle()
      }
      assertEquals(
        0,
        differingPixels(onNodeWithTag("slot").captureToImage(), guestImage, "ms4-12/foundation-$label-diff.png"),
        "pixels that differ after: $label",
      )
    }
    checkAfter(listOf(0), listOf(0), "toggleable on")
    checkAfter(listOf(0), listOf(0), "toggleable off again")
    checkAfter(listOf(1), listOf(1), "triStateToggleable on")
    // The stale-value window (docs/COMPOSE_GENERATOR_DESIGN.md, MS4-12): two taps arrive before the
    // guest recomposes, so both send the negation of the value it last composed with and the second
    // is lost. Native Compose does the same within one frame. The guest ends where ONE tap leaves it.
    checkAfter(listOf(0, 0), listOf(0), "two toggleable taps before the guest recomposes")
  }

  /**
   * MS4-16: Material 3 part 1 (buttons of every kind, icon and toggle buttons, chips, cards,
   * surfaces, list items, dividers, a badge) draws the same pixels as native Compose, and a tap on
   * a button and on a chip reaches the guest. Google's material3 samples for these families join
   * this ratchet with MS4-05's second half.
   */
  @Test fun samePixelsForTheMaterial3Part1Sample() = runComposeUiTest {
    val picked = mutableListOf<String>()
    val host = guestOnHost { GuestM3Panel(onPick = { picked += it }) }.also { m3Hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            NativeM3Panel(onPick = {})
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    repeat(3) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-16/m3-native.png", native)
    saveImage("ms4-16/m3-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-16/m3-diff.png"), "pixels that differ between native Compose and the generated guest")

    onNodeWithText("Tonal").performClick()
    waitForIdle()
    host.pump()
    onNodeWithText("Filter").performClick()
    waitForIdle()
    host.pump()
    assertEquals(listOf("tonal", "filter"), picked)
  }

  /**
   * MS4-16 (review round): the Material 3 part 1 widgets the first sample does not draw (the other icon
   * buttons and toggles, elevated chips and cards, `Surface(selected)` and `Surface(checked)`, the floating
   * action buttons) and an explicit `elevatedButtonColors(containerColor = …)` draw the same pixels as native
   * Compose. A tap on an icon toggle button and on a checkable surface reaches the guest as `onCheckedChange(!old)`.
   */
  @Test fun samePixelsForTheMaterial3Part1MoreWidgetsAndToggleEvents() = runComposeUiTest {
    val picked = mutableListOf<String>()
    val host = guestOnHost { GuestM3PanelMore(onPick = { picked += it }) }.also { m3Hosts += it }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 640.dp).testTag("slot")) {
          if (showGuest) {
            Box(Modifier.testTag("guest")) { host.root.Render(null) }
          } else {
            NativeM3PanelMore(onPick = {})
          }
        }
      }
    }
    waitForIdle()
    val native = onNodeWithTag("slot").captureToImage()
    showGuest = true
    repeat(3) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guest = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-16/m3more-native.png", native)
    saveImage("ms4-16/m3more-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-16/m3more-diff.png"), "pixels that differ between native Compose and the generated guest")

    // Toggleable nodes in order: IconToggleButton, FilledTonalIconToggleButton, OutlinedIconToggleButton, Surface(checked).
    onAllNodes(isToggleable())[0].performClick()
    waitForIdle()
    host.pump()
    onAllNodes(isToggleable())[3].performClick()
    waitForIdle()
    host.pump()
    assertEquals(listOf("icon:true", "surface:true"), picked)
  }

  /**
   * MS4-16 (review round): the indeterminate progress indicators draw the same pixels as native Compose
   * when the clock is paused (both are at the first frame of their infinite transitions).
   */
  @Test fun samePixelsForTheMaterial3IndeterminateProgressUnderAPausedClock() = runComposeUiTest {
    mainClock.autoAdvance = false
    val host = guestOnHost { GuestM3Progress() }.also { m3Hosts += it }
    // 0: nothing, 1: native, 2: guest. Each indicator starts its infinite transition when it is first
    // composed, so the guest's content is delivered while nothing is shown, and both are then shown
    // for the same number of frames: they are at the same phase when captured.
    var mode by mutableStateOf(0)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 320.dp).testTag("slot")) {
          when (mode) {
            1 -> NativeM3Progress()
            2 -> Box(Modifier.testTag("guest")) { host.root.Render(null) }
          }
        }
      }
    }
    mainClock.advanceTimeByFrame()
    repeat(3) {
      host.pump()
      mainClock.advanceTimeByFrame()
    }
    mode = 1
    repeat(4) { mainClock.advanceTimeByFrame() }
    val native = onNodeWithTag("slot").captureToImage()
    mode = 0
    mainClock.advanceTimeByFrame()
    // The empty slot: two blank captures would also match at 0 differing pixels, so the native one must differ from this.
    val empty = onNodeWithTag("slot").captureToImage()
    mode = 2
    repeat(4) { mainClock.advanceTimeByFrame() }
    val guest = onNodeWithTag("slot").captureToImage()
    assertTrue(differingPixels(native, empty, "ms4-16/m3progress-vs-empty.png") > 0, "the native capture draws something (it differs from an empty slot)")
    assertTrue(differingPixels(guest, empty, "ms4-16/m3progress-guest-vs-empty.png") > 0, "the guest capture draws something (it differs from an empty slot)")
    saveImage("ms4-16/m3progress-native.png", native)
    saveImage("ms4-16/m3progress-guest.png", guest)
    assertEquals(native.width to native.height, guest.width to guest.height, "sizes")
    assertEquals(0, differingPixels(native, guest, "ms4-16/m3progress-diff.png"), "pixels that differ between native Compose and the generated guest")
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}

internal fun differingPixels(a: ImageBitmap, b: ImageBitmap, diffPath: String = "gate-a/diff.png"): Int {
  val pa = a.toPixelMap()
  val pb = b.toPixelMap()
  var n = 0
  var box = intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE, -1, -1)
  val diff = IntArray(a.width * a.height) { WHITE }
  for (y in 0 until a.height) {
    for (x in 0 until a.width) {
      if (pa[x, y] != pb[x, y]) {
        n++
        diff[y * a.width + x] = RED
        box = intArrayOf(minOf(box[0], x), minOf(box[1], y), maxOf(box[2], x), maxOf(box[3], y))
        if (n < 4) println("differs at $x,$y: ${pa[x, y]} vs ${pb[x, y]}")
      }
    }
  }
  if (n > 0) {
    println("differing box: ${box.toList()}")
    writePng(diffPath, a.width, a.height, diff)
  }
  return n
}

private const val WHITE = 0xFFFFFFFF.toInt()
private const val RED = 0xFFFF0000.toInt()

/** Writes [image] as a PNG under this platform's artifact directory (see [writeArtifact]). */
internal fun saveImage(path: String, image: ImageBitmap) {
  val pixels = image.toPixelMap()
  val w = image.width
  writePng(path, w, image.height, IntArray(w * image.height) { pixels[it % w, it / w].toArgb() })
}

/**
 * Writes [bytes] to [path] under the platform's artifact directory: `build/` on the JVM (the test's
 * working directory is the module), `build/gate-ios/` on the iOS simulator (passed in by the test task).
 * Evidence only: a platform that can't write says so and the test carries on.
 */
internal expect fun writeArtifact(path: String, bytes: ByteArray)

/** Encodes ARGB [pixels] (row-major) as a PNG and writes it with [writeArtifact]. */
internal expect fun writePng(path: String, width: Int, height: Int, pixels: IntArray)
