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

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import dev.keliver.Modifier as KeliverModifier
import dev.keliver.compose.material3.ModalBottomSheet as GuestModalBottomSheet
import dev.keliver.compose.material3.Text as GuestText
import dev.keliver.widget.Widget
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * NF5 B2, I4b (SHOW_BEFORE_COMPUTE.md, gate B-8): the largest move of a shell's node between the reveal's frame and the data's, measured
 * by the host in a measuring build only. Time is `host.now`, set by the test; no test reads a real clock.
 */
@OptIn(ExperimentalTestApi::class)
class LayoutShiftProbeTest {
  // ---- the probe alone ----------------------------------------------------------------------------------------------------

  private class Rig(density: Float = 1f, viewport: Int = 1000) {
    var now = 0L
    val reports = mutableListOf<Pair<String, String>>()
    val probe = LayoutShiftProbe({ now }) { kind, dp -> reports += kind to dp }.also {
      it.density = density
      it.viewportHeightPx = viewport
    }
  }

  @Test
  fun theLargestMoveIsReportedOnceAfterTheWindowInDp() {
    val rig = Rig(density = 2f)
    val a = Any()
    val b = Any()
    rig.probe.armShell("order")
    rig.probe.positioned(a, Offset(0f, 10f))
    rig.probe.positioned(b, Offset(0f, 100f))
    rig.probe.live()
    rig.probe.positioned(a, Offset(0f, 12f)) // 2 px = 1 dp
    rig.probe.positioned(b, Offset(8f, 100f)) // 8 px = 4 dp
    rig.now = LAYOUT_SHIFT_WINDOW_MS - 1
    rig.probe.finishIfDue()
    assertEquals(emptyList(), rig.reports, "inside the window: nothing yet")
    rig.now = LAYOUT_SHIFT_WINDOW_MS
    rig.probe.finishIfDue()
    rig.probe.finishIfDue()
    assertEquals(listOf("order" to "4.0"), rig.reports, "once")
  }

  @Test
  fun aNodeBelowTheFirstViewportOrOnlyInOneOfTheFramesIsLeftOut() {
    val rig = Rig(viewport = 500)
    val inside = Any()
    val below = Any()
    val onlyData = Any()
    rig.probe.armShell("order")
    rig.probe.positioned(inside, Offset(0f, 10f))
    rig.probe.positioned(below, Offset(0f, 800f))
    rig.probe.live()
    rig.probe.positioned(inside, Offset(0f, 10.5f))
    rig.probe.positioned(below, Offset(0f, 900f))
    rig.probe.positioned(onlyData, Offset(0f, 300f))
    rig.now = LAYOUT_SHIFT_WINDOW_MS
    rig.probe.finishIfDue()
    assertEquals(listOf("order" to "0.5"), rig.reports)
  }

  @Test
  fun aRevealThatDoesNotGoLiveOrIsTouchedReportsNothing() {
    val rig = Rig()
    val a = Any()
    rig.probe.armShell("order")
    rig.probe.positioned(a, Offset(0f, 0f))
    rig.probe.abort()
    rig.probe.live()
    rig.now = LAYOUT_SHIFT_WINDOW_MS
    rig.probe.finishIfDue()
    assertEquals(emptyList(), rig.reports, "aborted before live")

    rig.probe.armShell("order")
    rig.probe.positioned(a, Offset(0f, 0f))
    rig.probe.live()
    rig.probe.positioned(a, Offset(0f, 40f))
    rig.probe.abort() // a finger: a scroll moves nodes for its own reason
    rig.now = 2 * LAYOUT_SHIFT_WINDOW_MS
    rig.probe.finishIfDue()
    assertEquals(emptyList(), rig.reports)
  }

  // ---- in the container ---------------------------------------------------------------------------------------------------

  /** A widget of the entry's content that a test can move; it is the same widget in the shell and in the bound screen. */
  private class Mover(private val size: Pair<Dp, Dp>) : Widget<@Composable (Modifier) -> Unit> {
    override var modifier: KeliverModifier = KeliverModifier
    var top by mutableStateOf(0.dp)
    override val value: @Composable (Modifier) -> Unit = { incoming ->
      // The offset stands for the guest's own modifiers, which come BEFORE the probe's callback in the chain `incoming` ends with.
      androidx.compose.foundation.layout.Box(Modifier.offset(y = top).then(incoming).size(size.first, size.second))
    }
  }

  private val box = 200.dp to 100.dp
  private val reports = mutableListOf<Triple<String, String, String?>>()

  private fun ComposeUiTest.frame(count: Int = 1) {
    repeat(count) {
      Snapshot.sendApplyNotifications()
      mainClock.advanceTimeByFrame()
    }
  }

  private fun ComposeUiTest.begin(
    measure: Boolean,
    containerModifier: Modifier = Modifier.size(200.dp),
    sheetIn: Pair<String, Widget<@Composable (Modifier) -> Unit>>? = null,
  ): Pair<DrawHost, Mover> {
    mainClock.autoAdvance = false
    val host = DrawHost()
    host.addEntry("list", ENTRY_STATE_SHOWN, 1)
    host.content("list", 1, "list", box)
    host.addEntry("detail", ENTRY_STATE_PREPARED, 1)
    host.content("detail", 1, "shell", box)
    val mover = Mover(box)
    (host.entry("detail").content.widgets.single() as ComposeUiExtraContentEpoch).content.insert(1, mover)
    sheetIn?.let { (key, sheet) ->
      val root = host.entry(key).content.widgets.single() as ComposeUiExtraContentEpoch
      root.content.insert(root.content.widgets.size, sheet)
    }
    startHost(host, containerModifier) { inner ->
      ProvideRevealReports(onReport = { n, k, d -> reports += Triple(n, k, d) }, measureLayoutShift = measure) { inner() }
    }
    frame(3)
    return host to mover
  }

  private fun ComposeUiTest.revealLive(host: DrawHost, mover: Mover, moveTo: Dp) {
    val tap = host.container.revealTap("detail", "detail")
    val token = (tap as RevealTap.Reveal).token
    frame(2) // the shell is drawn, in the reveal's frame
    host.now = 40
    runOnUiThread {
      mover.top = moveTo // the bound screen's layout
      host.answers(host.bind(token, "detail"))
      host.declare("detail", ENTRY_STATE_SHOWN, 2)
      host.content("detail", 2, "detail", box)
    }
    frame(3)
  }

  @Test
  fun aNodeThatMovedWhenTheDataArrivedIsReportedInDpOnceTheWindowHasPassed() = runComposeUiTest {
    val (host, mover) = begin(measure = true)
    revealLive(host, mover, moveTo = 12.dp)
    assertEquals(1, reports.count { it.first == "nav.revealLive" })
    assertEquals(0, reports.count { it.first == "nav.layoutShift" }, "the window is still open")
    host.now = 40 + LAYOUT_SHIFT_WINDOW_MS
    mainClock.advanceTimeBy(LAYOUT_SHIFT_WINDOW_MS) // the one timer
    frame(3)
    assertEquals(listOf(Triple("nav.layoutShift", "detail", "12.0")), reports.filter { it.first == "nav.layoutShift" })
    host.now += 10 * LAYOUT_SHIFT_WINDOW_MS
    mainClock.advanceTimeBy(10 * LAYOUT_SHIFT_WINDOW_MS)
    frame(3)
    assertEquals(1, reports.count { it.first == "nav.layoutShift" }, "once per reveal")
  }

  /** The "first viewport" is the container's: a container below host chrome must not leave its own bottom nodes out. */
  @Test
  fun placesAreRelativeToTheContainerNotTheRoot() = runComposeUiTest {
    val (host, mover) = begin(measure = true, containerModifier = Modifier.offset(y = 400.dp).size(200.dp))
    revealLive(host, mover, moveTo = 12.dp)
    host.now = 40 + LAYOUT_SHIFT_WINDOW_MS
    mainClock.advanceTimeBy(LAYOUT_SHIFT_WINDOW_MS)
    frame(3)
    assertEquals(
      listOf(Triple("nav.layoutShift", "detail", "12.0")),
      reports.filter { it.first == "nav.layoutShift" },
      "the node sits 400 dp down the root but at the top of the container: it counts",
    )
  }

  /**
   * A sheet, a dialog, a menu and a popup are windows with a layout tree of their own, and Compose throws when a place in one is asked
   * for in the container's terms: a Debug build of a host died as the first sheet opened (seen on an iPhone).
   */
  @Test
  fun aNodeInAnotherWindowIsLeftOutAndDoesNotThrow() = runComposeUiTest {
    lateinit var container: LayoutCoordinates
    lateinit var inside: LayoutCoordinates
    lateinit var inPopup: LayoutCoordinates
    setContent {
      androidx.compose.foundation.layout.Box(Modifier.size(200.dp).onGloballyPositioned { container = it }) {
        androidx.compose.foundation.layout.Box(Modifier.size(10.dp).onGloballyPositioned { inside = it })
        Popup { androidx.compose.foundation.layout.Box(Modifier.size(10.dp).onGloballyPositioned { inPopup = it }) }
      }
    }
    waitForIdle()
    val rig = Rig()
    rig.probe.container = container
    rig.probe.positioned("popup", inPopup) // no reveal runs: nothing to measure
    rig.probe.armShell("order")
    rig.probe.positioned("node", inside)
    rig.probe.positioned("popup", inPopup)
    rig.probe.live()
    rig.probe.positioned("node", Offset(0f, 3f))
    rig.probe.positioned("popup", Offset(0f, 90f)) // it has no place in the shell, so no move
    rig.now = LAYOUT_SHIFT_WINDOW_MS
    rig.probe.finishIfDue()
    assertEquals(listOf("order" to "3.0"), rig.reports)
  }

  /** The same through a guest's real sheet, opened by the screen that is on show and by the shell a tap reveals (whose places are measured). */
  @Test
  fun aGeneratedSheetOpensUnderAContainerThatMeasures() {
    for (entry in listOf("list", "detail")) {
      reports.clear()
      runComposeUiTest {
        val sheet = guestOnHost { GuestModalBottomSheet(onDismissRequest = {}) { GuestText("in the sheet") } }
        val widget = object : Widget<@Composable (Modifier) -> Unit> {
          override var modifier: KeliverModifier = KeliverModifier
          override val value: @Composable (Modifier) -> Unit = { incoming ->
            androidx.compose.foundation.layout.Box(incoming) { sheet.root.Render(null) }
          }
        }
        val (host, mover) = begin(measure = true, sheetIn = entry to widget)
        if (entry == "list") {
          frame(30)
          onNodeWithText("in the sheet").assertExists()
        }
        revealLive(host, mover, moveTo = 12.dp)
        if (entry == "detail") {
          frame(30)
          onNodeWithText("in the sheet").assertExists()
        }
        host.now = 40 + LAYOUT_SHIFT_WINDOW_MS
        mainClock.advanceTimeBy(LAYOUT_SHIFT_WINDOW_MS)
        frame(3)
        assertEquals(
          listOf(Triple("nav.layoutShift", "detail", "12.0")),
          reports.filter { it.first == "nav.layoutShift" },
          "a sheet in $entry: the screen's own node is measured, the sheet's are not",
        )
        sheet.close()
      }
    }
  }

  /** One timer, not a callback every frame: while the window is open the container asks for no frame of its own. */
  @Test
  fun theWindowIsOneTimerAndNotAFrameCallbackEveryFrame() = runComposeUiTest {
    val (host, mover) = begin(measure = true)
    revealLive(host, mover, moveTo = 12.dp)
    host.now = 40 + LAYOUT_SHIFT_WINDOW_MS
    // Nothing is reported by the passage of frames alone, in the window: only the timer's end reads the clock.
    frame(5)
    assertEquals(0, reports.count { it.first == "nav.layoutShift" }, "no frame loop reads the clock")
    mainClock.advanceTimeBy(LAYOUT_SHIFT_WINDOW_MS)
    frame(2)
    assertEquals(1, reports.count { it.first == "nav.layoutShift" })
  }

  @Test
  fun aNodeThatStayedReportsZero() = runComposeUiTest {
    val (host, mover) = begin(measure = true)
    revealLive(host, mover, moveTo = 0.dp)
    host.now = 40 + LAYOUT_SHIFT_WINDOW_MS
    mainClock.advanceTimeBy(LAYOUT_SHIFT_WINDOW_MS)
    frame(3)
    assertEquals(listOf(Triple("nav.layoutShift", "detail", "0.0")), reports.filter { it.first == "nav.layoutShift" })
  }

  @Test
  fun aHostThatDoesNotAskMeasuresAndReportsNothing() = runComposeUiTest {
    val (host, mover) = begin(measure = false)
    revealLive(host, mover, moveTo = 12.dp)
    host.now = 40 + LAYOUT_SHIFT_WINDOW_MS
    frame(5)
    assertEquals(0, reports.count { it.first == "nav.layoutShift" })
    assertEquals(null, host.container.shiftProbe, "no probe, so each widget carries no position callback of its own")
  }
}
