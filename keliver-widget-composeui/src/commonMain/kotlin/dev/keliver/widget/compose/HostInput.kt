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
package dev.keliver.widget.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/**
 * "A touch is down or a fling runs" for the whole content (NF5 B3b, docs/nf5-b2/DESIGN.md 3.4): the one answer the host tells its
 * guest, and the one a container reads to hold back work from a frame in which the user is touching.
 *
 * It is true while
 * - **a finger is down** on any observer ([touch]: the content's one root observer sees every pointer inside it, a nested
 *   scroll included; a popup is a window of its own the root never sees, so the generated renderers of the shipped overlays
 *   (`DropdownMenu`, `AlertDialog`, `ModalBottomSheet`, ...) add [observeHostInput] to each guest widget in their slots, as a source
 *   of its own: a touch in them is seen, a window that closes under the finger ends it; a menu's own scroll and a sheet's drag
 *   register as scroll sources while they move; the chrome Material draws around the guest's widgets, the scrim, is not seen),
 * - **a scroll container moves** (a fling is a scroll in progress: containers register with [registerScroll]), or
 * - **a finger has just lifted**: two frames after the up, so that the fling a lift starts is already running when the answer
 *   is next read (the first frame after an up is not idle).
 *
 * [onChange] is told **only when the answer changes** (never for a move), on the main thread.
 */
public class HostInput(private val onChange: (Boolean) -> Unit = {}) {
  private val touching = mutableSetOf<Any>()
  private var pointerDown by mutableStateOf(false)
  private var settling by mutableStateOf(false)
  private var settleTick by mutableIntStateOf(0)
  private val moving = mutableStateListOf<() -> Boolean>()
  private var reported = false

  /** True while a touch is down, a scroll container moves, or a finger just lifted (snapshot state: readers recompose). */
  public val active: Boolean get() = pointerDown || settling || moving.any { it() }

  /** [source] (an observer) sees a pointer pressed or not, after its event. */
  public fun touch(source: Any, pressed: Boolean) {
    val changed = if (pressed) touching.add(source) else touching.remove(source)
    if (changed) {
      pointerDown = touching.isNotEmpty()
      // The last finger lifted: the answer stays true until two frames have passed (ProvideHostInput clears it), set HERE, in
      // the event that lifts the finger, so that no moment reads "idle" between the lift and the fling it starts.
      if (!pointerDown) {
        settling = true
        settleTick++
      }
    }
    report()
  }

  /** A scroll container: [isMoving] tells whether a scroll or its fling is in progress (it reads snapshot state). Close to forget it. */
  public fun registerScroll(isMoving: () -> Boolean): AutoCloseable {
    moving += isMoving
    return AutoCloseable { moving.remove(isMoving) }
  }

  private var disposed = false

  /**
   * The content left the composition: if the last report was "active", "idle" is told now (the settle effect and the observers
   * are cancelled with the composition, so nobody else would), and nothing is reported afterwards.
   */
  internal fun dispose() {
    if (disposed) return
    disposed = true
    if (reported) {
      reported = false
      onChange(false)
    }
  }

  internal val lifts: Int get() = settleTick

  internal fun settle(on: Boolean) {
    settling = on
    report()
  }

  /** Tells [onChange] the answer if it is not the one last told. */
  internal fun report() {
    if (disposed) return
    val now = active
    if (now == reported) return
    reported = now
    onChange(now)
  }

  internal fun observeChanges(): kotlinx.coroutines.flow.Flow<Boolean> = snapshotFlow { active }
}

/** The content's [HostInput], or null where nothing observes it (the editor, a test): consumers then use what they see themselves. */
public val LocalHostInput: ProvidableCompositionLocal<HostInput?> = compositionLocalOf { null }

/**
 * Observes every pointer in the element this modifier is on as [source] of [input]: the down in the initial pass, so nothing a child
 * consumes is missed, and without consuming anything. A gesture ended by the system (a cancel) arrives, on Android, as a synthesized
 * all-pointers-up event (Compose's `onCancelPointerInput`; the JVM test engine delivers nothing for `cancel()`, so that path is
 * checked on a phone); and an observer that leaves the composition while a finger is down ends its touch.
 */
public fun Modifier.observeHostInput(input: HostInput?, source: Any = input ?: Unit): Modifier {
  if (input == null) return this
  return pointerInput(input, source) {
    try {
      awaitPointerEventScope {
        while (true) {
          val event = awaitPointerEvent(PointerEventPass.Initial)
          input.touch(source, event.changes.any { it.pressed })
        }
      }
    } finally {
      // The observer was cancelled (it left the composition) with a finger down: that touch is over for us.
      input.touch(source, false)
    }
  }
}

/**
 * Provides a [HostInput] to [content] and keeps it honest: [onChange] hears each change, and the settle after a lift runs. When
 * the content leaves the composition with the last report "active" (a rotation, the host closing the screen), [onChange] hears
 * `false` first: "down" never sticks. While active, [onStillActive] runs every [refreshEveryMillis] (the host's heartbeat, so that
 * the guest can tell a hold that goes on from an "active" whose end was lost).
 */
@Composable
public fun ProvideHostInput(
  onChange: (Boolean) -> Unit,
  onStillActive: () -> Unit = {},
  refreshEveryMillis: Long = 10_000L,
  content: @Composable (HostInput) -> Unit,
) {
  val currentOnChange by rememberUpdatedState(onChange)
  val currentStillActive by rememberUpdatedState(onStillActive)
  val currentRefreshEvery by rememberUpdatedState(refreshEveryMillis)
  val input = remember { HostInput { currentOnChange(it) } }
  DisposableEffect(input) { onDispose { input.dispose() } }
  LaunchedEffect(input) {
    snapshotFlow { input.active }.collectLatest { active ->
      if (active) {
        while (true) {
          delay(currentRefreshEvery)
          currentStillActive()
        }
      }
    }
  }
  LaunchedEffect(input) {
    // A scroll starting or ending changes `active` without a pointer event.
    input.observeChanges().collect { input.report() }
  }
  LaunchedEffect(input) {
    // After the last finger lifts: two frames in which the answer is still true, so the fling it starts has begun by then.
    // Each lift restarts the count (collectLatest), so a second lift 1 frame after the first is again 2 frames from its own.
    snapshotFlow { input.lifts }.collectLatest { lifts ->
      if (lifts > 0) {
        withFrameNanos { }
        withFrameNanos { }
        input.settle(false)
      }
    }
  }
  CompositionLocalProvider(LocalHostInput provides input) { content(input) }
}
