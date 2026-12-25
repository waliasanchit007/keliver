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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import dev.keliver.compose.core.composeui.samples.guest.PlacedReadout as GuestPlacedReadout
import dev.keliver.compose.core.composeui.samples.guest.PositionReadout as GuestPositionReadout
import dev.keliver.compose.core.composeui.samples.guest.SizeReadout as GuestSizeReadout
import dev.keliver.compose.core.composeui.samples.guest.VisibilityReadout as GuestVisibilityReadout
import dev.keliver.compose.core.composeui.samples.native.PlacedReadout as NativePlacedReadout
import dev.keliver.compose.core.composeui.samples.native.PositionReadout as NativePositionReadout
import dev.keliver.compose.core.composeui.samples.native.SizeReadout as NativeSizeReadout
import dev.keliver.compose.core.composeui.samples.native.VisibilityReadout as NativeVisibilityReadout
import dev.keliver.compose.foundation.layout.fillMaxWidth as guestFillMaxWidth
import dev.keliver.compose.foundation.layout.height as guestHeight
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.compose.ui.Modifier as GuestModifier
import dev.keliver.compose.ui.layout.onFirstVisible as guestOnFirstVisible
import dev.keliver.compose.ui.layout.onGloballyPositioned as guestOnGloballyPositioned
import dev.keliver.compose.ui.layout.onSizeChanged as guestOnSizeChanged
import dev.keliver.compose.ui.layout.onVisibilityChanged as guestOnVisibilityChanged
import dev.keliver.compose.ui.layout.positionInRoot
import dev.keliver.compose.ui.unit.IntSize as GuestIntSize
import dev.keliver.compose.ui.unit.dp as guestDp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * MS4-46: size and position callbacks (`onSizeChanged`, `onGloballyPositioned`, `onPlaced`, `onVisibilityChanged`).
 * The real Compose modifier runs on the host and its value crosses to the guest as an event (payload words, then
 * the handle), through the real protocol as JSON. Each sample is compiled once against Compose and once against the
 * generated guest API, and draws the same pixels; and a resize reaches the guest once per layout change.
 */
@OptIn(ExperimentalTestApi::class)
class SizeCallbacksTest {
  private fun ComposeUiTest.samePixels(name: String, native: @Composable () -> Unit, guest: @Composable () -> Unit, tap: EventTap? = null): GuestOnHost {
    val host = guestOnHost(tap) { guest() }
    var showGuest by mutableStateOf(false)
    setContent {
      Theme {
        Box(Modifier.size(360.dp, 400.dp).testTag("slot")) {
          if (showGuest) Box(Modifier.testTag("guest")) { host.root.Render(null) } else native()
        }
      }
    }
    waitForIdle()
    val nativeImage = onNodeWithTag("slot").captureToImage()
    showGuest = true
    // The host lays out, reports the value, and the guest composes again with it.
    repeat(4) {
      waitForIdle()
      host.pump()
    }
    waitForIdle()
    val guestImage = onNodeWithTag("slot").captureToImage()
    saveImage("ms4-46/$name-native.png", nativeImage)
    saveImage("ms4-46/$name-guest.png", guestImage)
    writeArtifact("ms4-46/$name-wire.json", host.wire.joinToString("\n").encodeToByteArray())
    assertEquals(0, differingPixels(nativeImage, guestImage, "ms4-46/$name-diff.png"), "$name: pixels that differ between native Compose and the generated guest")
    return host
  }

  @Test fun onSizeChangedDrawsTheSameAsNative() = runComposeUiTest {
    val tap = EventTap()
    val host = samePixels("size", native = { NativeSizeReadout() }, guest = { GuestSizeReadout() }, tap = tap)
    val (w, h) = with(density) { 328.dp.roundToPx() to 48.dp.roundToPx() }
    onNode(hasText("Measured $w x $h px")).assertExists()
    // One report: one event, with two words (the width and the height) and the handle.
    assertEquals(1, tap.sent.size, "one size report: ${tap.sent}")
    assertEquals(3, tap.sent.single().args.size)
    waitForIdle()
    assertNull(host.takeBatch(), "steady once the size was applied")
    host.close()
  }

  @Test fun onGloballyPositionedSendsASnapshotThatDrawsTheSameAsNative() = runComposeUiTest {
    val tap = EventTap()
    val host = samePixels("positioned", native = { NativePositionReadout() }, guest = { GuestPositionReadout() }, tap = tap)
    // 20 words (size, three positions, three bounds) and the handle, once: the guest's recomposition (the new
    // text) gave the host a new lambda, and Compose called it again with the same coordinates, which were not resent.
    assertEquals(1, tap.sent.size, "one snapshot: ${tap.sent.size} events")
    assertEquals(21, tap.sent.single().args.size)
    val (w, h, x) = with(density) { Triple(120.dp.roundToPx(), 40.dp.roundToPx(), 24.dp.roundToPx()) }
    onNode(hasText("size ${w}x$h, root $x,", substring = true)).assertExists()
    host.close()
  }

  @Test fun onPlacedDrawsTheSameAsNative() = runComposeUiTest {
    val host = samePixels("placed", native = { NativePlacedReadout() }, guest = { GuestPlacedReadout() })
    val (x, y) = with(density) { 20.dp.roundToPx() to 64.dp.roundToPx() }
    onNode(hasText("placed at $x,$y in parent")).assertExists()
    host.close()
  }

  @Test fun onVisibilityChangedDrawsTheSameAsNative() = runComposeUiTest {
    val host = samePixels("visibility", native = { NativeVisibilityReadout() }, guest = { GuestVisibilityReadout() })
    onNode(hasText("Visible")).assertExists()
    host.close()
  }

  /**
   * The gate: a resize reaches the guest once per layout change. The host's container takes three widths; the
   * guest's box fills it, and its `onSizeChanged` lambda is called once for the first layout and once for each
   * new width. The guest recomposing (its text changes on every report, so the host's renderer recomposes and
   * hands Compose a new lambda, which Compose calls again) sends nothing more.
   */
  @Test fun aResizeReachesTheGuestOncePerLayoutChange() = runComposeUiTest {
    val tap = EventTap()
    val reports = mutableStateListOf<GuestIntSize>()
    val host = guestOnHost(tap) {
      dev.keliver.compose.foundation.layout.Column {
        dev.keliver.compose.foundation.layout.Box(GuestModifier.guestFillMaxWidth().guestHeight(40.guestDp).guestOnSizeChanged { reports += it })
        GuestText("reports: ${reports.size}")
      }
    }
    var width by mutableStateOf(200)
    setContent { Theme { Box(Modifier.width(width.dp)) { host.root.Render(null) } } }
    fun settle() {
      repeat(3) {
        waitForIdle()
        host.pump()
      }
      waitForIdle()
    }
    fun size(widthDp: Int) = with(density) { GuestIntSize(widthDp.dp.roundToPx(), 40.dp.roundToPx()) }
    settle()
    assertEquals(listOf(size(200)), reports.toList(), "the first layout")
    for (w in listOf(240, 300, 300, 180)) {
      width = w
      settle()
    }
    assertEquals(
      listOf(size(200), size(240), size(300), size(180)),
      reports.toList(),
      "once per layout change: the repeated width 300 is not a change",
    )
    assertEquals(4, tap.sent.size, "one event per report, and nothing else")
    onNode(hasText("reports: 4")).assertExists()
    assertTrue(tap.sent.all { it.tag.value == -1000 }, "every report travels on the modifier-event channel, its tag negated")
    host.close()
  }

  /**
   * The cost of a scroll: a positioned element in a scrolling column sends ONE event a frame to the guest, whatever its
   * snapshot holds. (It sent 21, one for each integer: 1,260 Zipline calls in the 60 frames of this test.)
   */
  @Test fun sixtyScrolledFramesSendOneEventEach() = runComposeUiTest {
    val tap = EventTap()
    val tops = mutableListOf<Float>()
    val host = guestOnHost(tap) {
      dev.keliver.compose.foundation.layout.Box(
        GuestModifier.guestFillMaxWidth().guestHeight(2000.guestDp).guestOnGloballyPositioned { tops += it.positionInRoot().y },
      )
    }
    val scroll = ScrollState(0)
    setContent { Theme { Box(Modifier.size(200.dp).verticalScroll(scroll)) { host.root.Render(null) } } }
    waitForIdle()
    val before = tap.sent.size
    val called = tops.size
    val frames = 60
    for (frame in 1..frames) {
      runOnIdle { scroll.dispatchRawDelta(1f) }
      waitForIdle()
    }
    println("host reports: ${tap.sent.size - before} events at the host's sink over $frames scrolled frames")
    assertEquals(frames, tops.size - called, "the guest's callback ran once a frame")
    assertEquals(-60f, tops.last(), "and has the newest position")
    assertEquals(frames, tap.sent.size - before, "events at the host's sink over $frames scrolled frames")
    host.close()
  }

  /** The guest's visibility callback across a trip out of the window and back: one report per transition. */
  @Test fun visibilityReportsEachTransitionOutOfAndBackIntoView() = runComposeUiTest {
    val reports = mutableStateListOf<Boolean>()
    val host = guestOnHost(EventTap()) {
      dev.keliver.compose.foundation.layout.Box(GuestModifier.guestFillMaxWidth().guestHeight(80.guestDp).guestOnVisibilityChanged(minDurationMs = 0, minFractionVisible = 0.5f) { reports += it })
    }
    var offset by mutableStateOf(0)
    setContent { Theme { Box(Modifier.size(200.dp).offset(y = offset.dp)) { host.root.Render(null) } } }
    fun settle() {
      repeat(3) {
        waitForIdle()
        host.pump()
      }
      waitForIdle()
    }
    settle()
    assertEquals(listOf(true), reports.toList(), "in view at first")
    offset = 5000
    settle()
    assertEquals(listOf(true, false), reports.toList(), "scrolled out of view")
    offset = 0
    settle()
    assertEquals(listOf(true, false, true), reports.toList(), "and back into view")
    // Partly in view: 60 of 80 dp is 75%, above the 50% bar; only 20 of 80 dp is not.
    offset = -20
    settle()
    assertEquals(listOf(true, false, true), reports.toList(), "still above minFractionVisible")
    offset = -60
    settle()
    assertEquals(listOf(true, false, true, false), reports.toList(), "below minFractionVisible")
    host.close()
  }

  /** `minDurationMs`: a brief visit shorter than the duration reports nothing; a stay of that long reports once. */
  @Test fun visibilityHonoursMinDurationAcrossTransitions() = runComposeUiTest {
    val reports = mutableStateListOf<Boolean>()
    val host = guestOnHost(EventTap()) {
      dev.keliver.compose.foundation.layout.Box(GuestModifier.guestFillMaxWidth().guestHeight(80.guestDp).guestOnVisibilityChanged(minDurationMs = 500, minFractionVisible = 0.5f) { reports += it })
    }
    var offset by mutableStateOf(5000)
    setContent { Theme { Box(Modifier.size(200.dp).offset(y = offset.dp)) { host.root.Render(null) } } }
    fun settle(advanceMs: Long) {
      repeat(3) {
        waitForIdle()
        mainClock.advanceTimeBy(advanceMs)
        host.pump()
      }
      waitForIdle()
    }
    settle(0)
    offset = 0
    settle(50) // in view for far less than 500 ms
    offset = 5000
    settle(0)
    assertTrue(reports.none { it }, "a visit shorter than minDurationMs reports no visibility: $reports")
    offset = 0
    settle(400) // 1200 ms in view
    assertEquals(1, reports.count { it }, "a stay longer than minDurationMs reports visible once: $reports")
    host.close()
  }

  /** `onFirstVisible`: reaches the guest once when the node comes into view, and not again when the same node returns. */
  @Test fun onFirstVisibleReachesTheGuestOnce() = runComposeUiTest {
    var firsts by mutableStateOf(0)
    val host = guestOnHost(EventTap()) {
      @Suppress("DEPRECATION")
      dev.keliver.compose.foundation.layout.Box(GuestModifier.guestFillMaxWidth().guestHeight(80.guestDp).guestOnFirstVisible(minDurationMs = 0, minFractionVisible = 0.5f) { firsts++ })
    }
    var offset by mutableStateOf(0)
    setContent { Theme { Box(Modifier.size(200.dp).offset(y = offset.dp)) { host.root.Render(null) } } }
    fun settle() {
      repeat(3) {
        waitForIdle()
        host.pump()
      }
      waitForIdle()
    }
    settle()
    assertEquals(1, firsts, "once when first in view, and not again while it stays")
    settle()
    assertEquals(1, firsts, "recomposition of the host's renderer does not repeat it")
    offset = 5000
    settle()
    assertEquals(1, firsts, "leaving view is not a report")
    offset = 0
    settle()
    // A node that stays attached reports its first visibility once; Compose repeats it only for a node that is
    // recreated (a lazy item scrolled away and composed again), which is a new node with new state.
    assertEquals(1, firsts, "the same node back in view does not report a second 'first' visibility")
    host.close()
  }

  /** The send-once cache must not outlive its receiver: a rebound sink (the guest reconnected) gets the value again. */
  @Test fun aReboundEventSinkGetsTheSameValueAgain() {
    class Owner : GeneratedWidget {
      override var modifierEventSink: ((Int) -> Unit)? = null
    }
    val owner = Owner()
    val report = HostWordsReport()
    report.owner = owner
    val first = mutableListOf<Int>()
    owner.modifierEventSink = { first += it }
    report.send(7, intArrayOf(10, 20))
    report.send(7, intArrayOf(10, 20))
    assertEquals(3, first.size, "the same value for the same handle is sent once")
    val second = mutableListOf<Int>()
    owner.modifierEventSink = { second += it }
    report.send(7, intArrayOf(10, 20))
    assertEquals(3, second.size, "a new sink has seen nothing, so the same value goes to it")
  }

  /**
   * A recycled node: the same reporter remembered by a composition that is handed another owner (the same sink
   * object, the same handle and the same words) reports again. Only rememberHostWords' own owner check can cause
   * that, so the test fails when that reset is removed.
   */
  @Test fun aReporterHandedAnotherOwnerReportsItsFirstValueAgain() = runComposeUiTest {
    class Owner : GeneratedWidget {
      override var modifierEventSink: ((Int) -> Unit)? = null
    }
    val got = mutableListOf<Int>()
    val sink: (Int) -> Unit = { got += it }
    val a = Owner().also { it.modifierEventSink = sink }
    val b = Owner().also { it.modifierEventSink = sink }
    var current by mutableStateOf(a)
    var tick by mutableStateOf(0)
    setContent {
      tick // recompose on demand without changing the owner
      rememberHostWords(current).send(7, intArrayOf(10, 20))
    }
    waitForIdle()
    assertEquals(3, got.size, "the first value: two words and the handle")
    tick++
    waitForIdle()
    assertEquals(3, got.size, "the same owner, the same value: sent once")
    current = b
    waitForIdle()
    assertEquals(6, got.size, "a node recreated at the same geometry reports its first value")
  }

  /** A node that starts out of view and comes into view reports (the first report is not swallowed by the initial state). */
  @Test fun aNodeThatStartsHiddenReportsWhenItBecomesVisible() = runComposeUiTest {
    val reports = mutableStateListOf<Boolean>()
    var firsts by mutableStateOf(0)
    val host = guestOnHost(EventTap()) {
      dev.keliver.compose.foundation.layout.Column {
        dev.keliver.compose.foundation.layout.Box(GuestModifier.guestFillMaxWidth().guestHeight(80.guestDp).guestOnVisibilityChanged(minDurationMs = 0, minFractionVisible = 0.5f) { reports += it })
        @Suppress("DEPRECATION")
        dev.keliver.compose.foundation.layout.Box(GuestModifier.guestFillMaxWidth().guestHeight(80.guestDp).guestOnFirstVisible(minDurationMs = 0, minFractionVisible = 0.5f) { firsts++ })
      }
    }
    var offset by mutableStateOf(5000)
    setContent { Theme { Box(Modifier.size(200.dp).offset(y = offset.dp)) { host.root.Render(null) } } }
    fun settle() {
      repeat(3) {
        waitForIdle()
        host.pump()
      }
      waitForIdle()
    }
    settle()
    assertTrue(reports.none { it }, "hidden at first: $reports")
    assertEquals(0, firsts, "hidden at first")
    offset = 0
    settle()
    assertEquals(true, reports.lastOrNull(), "visible once it comes into view: $reports")
    assertEquals(1, firsts, "the first visibility arrives")
    host.close()
  }

  /** Lazy-item recreation: the node leaves composition and a new one appears at the same geometry; its first callback arrives. */
  @Test fun aRecreatedNodeAtTheSameGeometryReportsAgain() = runComposeUiTest {
    var firsts by mutableStateOf(0)
    val visible = mutableStateListOf<Boolean>()
    val sizes = mutableStateListOf<GuestIntSize>()
    var present by mutableStateOf(true)
    val host = guestOnHost(EventTap()) {
      dev.keliver.compose.foundation.layout.Column {
        if (present) {
          @Suppress("DEPRECATION")
          dev.keliver.compose.foundation.layout.Box(
            GuestModifier.guestFillMaxWidth().guestHeight(80.guestDp)
              .guestOnFirstVisible(minDurationMs = 0, minFractionVisible = 0.5f) { firsts++ }
              .guestOnVisibilityChanged(minDurationMs = 0, minFractionVisible = 0.5f) { visible += it }
              .guestOnSizeChanged { sizes += it },
          )
        }
        GuestText("present: $present")
      }
    }
    setContent { Theme { Box(Modifier.size(200.dp)) { host.root.Render(null) } } }
    fun settle() {
      repeat(3) {
        waitForIdle()
        host.pump()
      }
      waitForIdle()
    }
    settle()
    assertEquals(1, firsts)
    assertEquals(listOf(true), visible.toList())
    assertEquals(1, sizes.size)
    present = false
    settle()
    present = true
    settle()
    assertEquals(2, firsts, "the new node's first visibility arrives")
    assertEquals(true, visible.lastOrNull(), "visible again: $visible")
    assertEquals(2, sizes.size, "the new node's first size arrives although the geometry is the same")
    host.close()
  }

  @Composable
  private fun Theme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF6750A4), secondaryContainer = Color(0xFFE8DEF8)), content = content)
  }
}
