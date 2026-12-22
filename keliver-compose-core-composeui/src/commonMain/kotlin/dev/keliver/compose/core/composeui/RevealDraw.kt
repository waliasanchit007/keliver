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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlin.time.TimeSource

/*
 * NF5 B4b (docs/SHOW_BEFORE_COMPUTE.md 3.2, 3.5, docs/nf5-b4/DESIGN.md): what the container needs to DRAW the reveal the
 * state machine holds: which entry is on screen and whether it is inert, the fingers, the default indicator, and the clock (the
 * limits pause while the host's lifecycle is below STARTED: read in the container's loop, no public API). Nothing here is reachable by a user until B4c sends a tap.
 */

/** What the container puts on screen: the entry at [index] (or none, -1), and whether it is an inert shell under a reveal. */
internal data class RevealDisplay(val index: Int, val inert: Boolean)

private val monotonicOrigin = TimeSource.Monotonic.markNow()

/** The default clock of the reveal's limits: milliseconds on the platform's monotonic clock. Tests inject their own. */
internal fun monotonicMillis(): Long = monotonicOrigin.elapsedNow().inWholeMilliseconds

/** The default indicator (3.2): a thin indeterminate bar at the top of the shell. Cosmetic; no slot until an app needs one. */
@Composable
internal fun RevealIndicator() {
  Box(Modifier.fillMaxSize().testTag(REVEAL_INDICATOR_TAG), contentAlignment = Alignment.TopStart) {
    LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
  }
}

internal const val REVEAL_INDICATOR_TAG: String = "keliver.nav.revealIndicator"

/**
 * Consumes every pointer change on the Initial pass, before any child sees it, so a finger already on something below when the
 * state became inert does not reach it either (H4). [onPress] is told when a finger goes down.
 */
internal suspend fun PointerInputScope.consumeAllPointers(onPress: () -> Unit) {
  awaitPointerEventScope {
    while (true) {
      val changes = awaitPointerEvent(PointerEventPass.Initial).changes
      if (changes.any { it.pressed && !it.previousPressed }) onPress()
      changes.forEach { it.consume() }
    }
  }
}

/**
 * The fingers of one container, for the reveal (H4): which are down, and which were down when a reveal started and so never
 * click, whatever the state becomes (a finger that went down on row B before the tap sent no event while the shell was inert,
 * and its lift would reach row B, or the hidden list's row, once the shell is live or after a cancel).
 */
internal class Fingers {
  private val down = HashSet<Long>()
  private val before = HashSet<Long>()

  /** True while some finger that was down at the tap is still down. */
  val anyBefore: Boolean get() = before.isNotEmpty()

  /**
   * One pointer event, seen on the Initial pass before any child. Consumes every change if [inert], and every change of a finger
   * that was down at the tap, until that finger lifts. [onPress] is told of a new finger while [inert].
   */
  fun onEvent(changes: List<PointerInputChange>, inert: Boolean, onPress: () -> Unit) {
    for (change in changes) {
      val id = change.id.value
      val fresh = change.pressed && !change.previousPressed
      // A finger with the id of one that lifted unseen is a new finger.
      if (fresh) before.remove(id)
      if (inert && fresh) onPress()
      if (inert || id in before) change.consume()
      if (change.pressed) {
        down.add(id)
      } else {
        down.remove(id)
        before.remove(id)
      }
    }
  }

  /** The reveal starts now: every finger down is one that never clicks. */
  fun noteTap() {
    before.addAll(down)
  }
}

/**
 * The scrim of an inert entry, a sibling layer of the container ABOVE the entries (so the entry's constraints and size are
 * the ones it had before the tap): hit-tested before the entry, so no new touch reaches it, and what it takes is consumed.
 * The indicator draws in it, over the shell.
 */
@Composable
internal fun InertLayer(
  onPress: () -> Unit,
  indicator: Boolean,
  live: Boolean = false,
  onDismiss: (() -> Boolean)? = null,
  keeper: FocusKeeper? = null,
) {
  Box(
    Modifier
      .fillMaxSize()
      .revealLoadingSemantics(live, onDismiss)
      .pointerInput(Unit) { consumeAllPointers(onPress) },
  ) {
    if (indicator) RevealIndicator()
    if (keeper != null) FocusSentinel(keeper)
  }
}
