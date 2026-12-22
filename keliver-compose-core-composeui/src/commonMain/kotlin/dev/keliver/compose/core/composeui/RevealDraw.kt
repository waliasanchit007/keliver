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
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
 * state machine holds: which entry is on screen and whether it is inert, the host's started signal (the limits pause while
 * stopped), the default indicator, and the clock. Nothing here is reachable by a user until B4c sends a tap.
 */

/** What the container puts on screen: the entry at [index] (or none, -1), and whether it is an inert shell under a reveal. */
internal data class RevealDisplay(val index: Int, val inert: Boolean)

private val monotonicOrigin = TimeSource.Monotonic.markNow()

/** The default clock of the reveal's limits: milliseconds on the platform's monotonic clock. Tests inject their own. */
internal fun monotonicMillis(): Long = monotonicOrigin.elapsedNow().inWholeMilliseconds

/**
 * Whether the host is started: the reveal's two limits count only then (3.2, "In the background"). A host gives it to the
 * container through [LocalHostStarted] and feeds it from the platform's own signal, through [onAndroidLifecycleEvent] on
 * Android and [onIosSceneState] on iOS (each its own seam, and its own test). Snapshot state: the container reads it in a
 * flow and asks for no frame to do so.
 */
public class HostStarted(initial: Boolean = true) {
  /** True from `ON_START` (Android) or from the scene's foreground (iOS) until the host stops. */
  public var started: Boolean by mutableStateOf(initial)
    internal set
}

/** The host's started signal for the container's reveal; null (the default) is "always started". */
public val LocalHostStarted: ProvidableCompositionLocal<HostStarted?> = compositionLocalOf { null }

/** The Android lifecycle events the reveal cares about: a host maps `androidx.lifecycle.Lifecycle.Event` to these. */
public enum class AndroidLifecycleEvent {
  /** `ON_START`. */
  OnStart,

  /** `ON_STOP`. */
  OnStop,

  /** Any other event (`ON_CREATE`, `ON_RESUME`, `ON_PAUSE`, `ON_DESTROY`): the host's frames are unchanged by it. */
  Other,
}

/**
 * Android: frames (Choreographer) stop with `ON_STOP` and resume with `ON_START`, and so do the limits. `ON_PAUSE` (a dialog or
 * the multi-window picker over the activity) does not stop them: the activity still draws.
 */
public fun HostStarted.onAndroidLifecycleEvent(event: AndroidLifecycleEvent) {
  when (event) {
    AndroidLifecycleEvent.OnStart -> started = true
    AndroidLifecycleEvent.OnStop -> started = false
    AndroidLifecycleEvent.Other -> Unit
  }
}

/** The states of an iOS scene (`UISceneActivationState`). */
public enum class IosSceneState {
  /** In the foreground and receiving events. */
  ForegroundActive,

  /** In the foreground but not receiving events (the app switcher is coming up, a system sheet): the display link still runs. */
  ForegroundInactive,

  /** Not on screen: the display link stops. */
  Background,

  /** Not connected to a display. */
  Unattached,
}

/**
 * iOS: there is no `ON_STOP`; a scene is started while it is in the foreground, active or inactive (an inactive scene still
 * draws frames, so the limits go on counting), and stopped in the background or unattached.
 */
public fun HostStarted.onIosSceneState(state: IosSceneState) {
  started = when (state) {
    IosSceneState.ForegroundActive, IosSceneState.ForegroundInactive -> true
    IosSceneState.Background, IosSceneState.Unattached -> false
  }
}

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
      if (change.pressed) down.add(id) else {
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
internal fun InertLayer(onPress: () -> Unit, indicator: Boolean) {
  Box(Modifier.fillMaxSize().pointerInput(Unit) { consumeAllPointers(onPress) }) {
    if (indicator) RevealIndicator()
  }
}
