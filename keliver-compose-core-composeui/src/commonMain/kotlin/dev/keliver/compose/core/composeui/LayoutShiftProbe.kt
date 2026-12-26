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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import kotlin.math.abs
import kotlin.math.roundToInt

/** How long after a reveal went live a node's move still counts as the shell's data filling it in (the data arrives within a second, B4's limit). */
internal const val LAYOUT_SHIFT_WINDOW_MS: Long = 1_500L

/**
 * Whether the host measures layout shift (SHOW_BEFORE_COMPUTE.md I4b, gate B-8): provided by [ProvideRevealReports]; false (the default)
 * everywhere a host does not ask, which is every release build of the templates.
 */
internal val LocalMeasureLayoutShift = staticCompositionLocalOf { false }

/** The probe the container's entries report their nodes' places to; null when nothing is measured, which costs a null check per slot. */
internal val LocalLayoutShiftProbe = staticCompositionLocalOf<LayoutShiftProbe?> { null }

/**
 * NF5 B2, I4b (docs/SHOW_BEFORE_COMPUTE.md I4b and B-8): how far a node of a revealed shell moves when the destination's data fills it
 * in. The container arms it at the tap (the shell is drawn), takes each node's place in the reveal's frame (the shell), starts the
 * window when the reveal goes live, and reports once, [LAYOUT_SHIFT_WINDOW_MS] later, the largest move of a node present in both
 * (identified by its widget, which the bind keeps) whose place in the shell was inside the first viewport: the container's own height.
 * Reported as `nav.layoutShift` with the move in dp (one decimal). A reveal that does not go live, or a finger on the container during
 * the window (a scroll moves nodes for its own reason), reports nothing: a measurement that is not one is left out.
 *
 * Measured by `onGloballyPositioned` on each widget the entry draws, so it is for a Debug build only (not benchmark: a benchmark's frame
 * and Perfetto readings must not carry it): a host asks with [ProvideRevealReports]'s `measureLayoutShift`. Places are relative to the
 * container. The window is ONE timer (`delay` for [remainingMs]), not a wait on every frame; the time it reads is the container's reveal
 * clock (a test injects it).
 */
internal class LayoutShiftProbe(private val clock: () -> Long, private val report: (kind: String, dp: String) -> Unit) {
  private enum class Phase { Idle, Shell, Data }

  private var phase = Phase.Idle
  private var kind = ""
  private val shell = HashMap<Any, Offset>()
  private var worstPx = 0f
  private var startedAt = 0L

  /** Pixels per dp and the container's height, as the container's last layout and composition saw them. */
  var density = 1f
  var viewportHeightPx = Int.MAX_VALUE

  /** True from the reveal going live until the window has been reported; the container watches it to know when to read the clock. */
  var waiting: Boolean by mutableStateOf(false)
    private set

  /** A reveal of [kind] started: the shell is on screen, and every place recorded now is its. */
  fun armShell(kind: String) {
    this.kind = kind
    phase = Phase.Shell
    shell.clear()
    worstPx = 0f
    waiting = false
  }

  /** The reveal went live: from here a node's move from its place in the shell counts. */
  fun live() {
    if (phase != Phase.Shell) return
    phase = Phase.Data
    startedAt = clock()
    worstPx = 0f
    waiting = true
  }

  /** The reveal ended some other way, or a finger touched the container: nothing is reported. */
  fun abort() {
    phase = Phase.Idle
    shell.clear()
    waiting = false
  }

  /** The window has passed: report once. Called by the container's frame loop while [waiting]. */
  fun finishIfDue() {
    if (phase != Phase.Data || clock() - startedAt < LAYOUT_SHIFT_WINDOW_MS) return
    val dp = if (density > 0f) worstPx / density else worstPx
    phase = Phase.Idle
    shell.clear()
    waiting = false
    report(kind, ((dp * 10f).roundToInt() / 10f).toString())
  }

  /** The modifier that reports a widget's place to this probe. Allocated per composition of the widget: a measuring build only. */
  fun track(widget: Any): Modifier = Modifier.onGloballyPositioned { positioned(widget, it) }

  internal fun positioned(widget: Any, coordinates: LayoutCoordinates) {
    if (phase == Phase.Idle) return
    // Relative to the container, not the root: the "first viewport" test compares a place with the container's height, and a container
    // that sits below host chrome (a top bar, a status inset) would otherwise leave the nodes near its bottom out.
    val c = container
    val at = when {
      c == null || !c.isAttached || !coordinates.isAttached -> coordinates.positionInRoot()
      // A sheet's, a dialog's, a menu's or a popup's node: the arriving data does not move it with the screen.
      !c.sharesLayoutTreeWith(coordinates) -> return
      else -> c.localPositionOf(coordinates, Offset.Zero)
    }
    positioned(widget, at)
  }

  /** The container's own coordinates (set by its `onGloballyPositioned`); a node's place is measured from its origin. */
  var container: LayoutCoordinates? = null

  /** How long the open window still has to run, in the reveal's clock (at least 1 ms): what the container's one timer waits. */
  fun remainingMs(): Long = (LAYOUT_SHIFT_WINDOW_MS - (clock() - startedAt)).coerceAtLeast(1L)

  internal fun positioned(widget: Any, at: Offset) {
    when (phase) {
      Phase.Idle -> Unit
      Phase.Shell -> shell[widget] = at
      Phase.Data -> {
        val before = shell[widget] ?: return
        if (before.y >= viewportHeightPx) return
        val move = maxOf(abs(at.x - before.x), abs(at.y - before.y))
        if (move > worstPx) worstPx = move
      }
    }
  }
}

/**
 * Whether [other] is laid out in the same tree. A window (a sheet, a dialog, a menu, a popup) has a tree of its own, and Compose
 * throws when a place in one tree is asked for in another's terms ("layouts are not part of the same hierarchy").
 */
internal fun LayoutCoordinates.sharesLayoutTreeWith(other: LayoutCoordinates): Boolean =
  findRootCoordinates() === other.findRootCoordinates()
