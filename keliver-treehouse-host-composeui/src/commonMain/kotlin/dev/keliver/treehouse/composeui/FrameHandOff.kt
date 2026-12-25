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
@file:OptIn(KeliverFrameFoldApi::class, KeliverFrameWidgetApi::class, KeliverFrameMarksApi::class)

package dev.keliver.treehouse.composeui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import dev.keliver.protocol.Change
import dev.keliver.protocol.FrameMarks
import dev.keliver.protocol.KeliverFrameMarksApi
import dev.keliver.protocol.ModifierChange
import dev.keliver.treehouse.FrameTap
import dev.keliver.treehouse.KeliverFrameFoldApi
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalContentShown
import kotlinx.coroutines.delay

/** How long after the guest's first batch the frame may stay before the guest's tree goes on top as it is (2.7). */
internal const val HANDOFF_LIMIT_MILLIS: Long = 3_000

/** How long after its first draw a frame may stay on screen, whatever the guest does (2.7, I12). */
internal const val FRAME_LIMIT_MILLIS: Long = 5_000

/** Why a cached frame left the screen (2.7). */
@KeliverFrameFoldApi
public enum class HandOffReason {
  /** The marker's `ready` became true in an applied batch. */
  Ready,

  /** [HANDOFF_LIMIT_MILLIS] after the guest's first batch: its tree as it is (`cachedFrame.handoffTimeout`). */
  HandoffTimeout,

  /** [FRAME_LIMIT_MILLIS] after the frame's first draw (`cachedFrame.frameTimeout`). */
  FrameTimeout,

  /** The guest's first batch has no marker: the release dropped the opt-in. The frame is to be deleted. */
  NoMarker,

  /** The guest crashed, or its code failed to load: the live tree shows today's unavailable. */
  GuestStopped,

  /** The code that loaded is not the release the frame was recorded from. The frame is to be deleted. */
  ReleaseMismatch,

  /** The frame could not be drawn (an unknown tag, a decode failure): it is discarded. */
  Discarded,
}

/**
 * NF5 A4b: the swap from a cached first frame to the live content (docs/SHOW_BEFORE_COMPUTE.md 2.7;
 * invariants I4, I12). It is a [FrameTap] on the live content: it watches the guest's batches for the
 * cached-frame marker, and the frame goes at the first of these (the reason is [reason]):
 *
 * | event | reason |
 * |---|---|
 * | an applied batch whose marker says `ready` | [HandOffReason.Ready] |
 * | [handoffLimitMillis] after the guest's first batch | [HandOffReason.HandoffTimeout] |
 * | [frameLimitMillis] after the frame's first draw ([frameDrawn]) | [HandOffReason.FrameTimeout] |
 * | the guest's first batch has no marker | [HandOffReason.NoMarker] |
 * | the guest crashed or its code failed ([guestStopped]) | [HandOffReason.GuestStopped] |
 * | another release loaded ([releaseMismatch]) | [HandOffReason.ReleaseMismatch] |
 * | the frame could not be drawn ([discarded]) | [HandOffReason.Discarded] |
 *
 * So the frame is on screen for at most [frameLimitMillis] after its first draw. The limits are
 * checked by [poll] (the composable [FrameHandOff] sleeps with `delay` until one is due, so they keep
 * counting while the host is stopped). **A deferred update** ([deferUpdate]):
 * under `cache-first` or `parallel` a newer release may load while the frame is up; its swap is queued
 * and runs after the swap frame has been drawn ([swapDrawn]), so the frame never hands off to an app whose release it was not
 * recorded from. UI thread only.
 *
 * @param nowMillis a monotonic clock in milliseconds.
 */
@KeliverFrameFoldApi
public class FrameHandOff(
  private val nowMillis: () -> Long,
  public val handoffLimitMillis: Long = HANDOFF_LIMIT_MILLIS,
  public val frameLimitMillis: Long = FRAME_LIMIT_MILLIS,
  /** Called once, when the frame leaves; the host counts `cachedFrame.*` records from it. */
  private val onHandOff: (HandOffReason) -> Unit = {},
  /**
   * Reports a deferred update failure; hosts can route it to their usual error reporter. By default one printed line with its
   * class only: this library cannot tell a release build, whose log must not carry an exception's own text.
   */
  private val onDeferredUpdateFailure: (Throwable) -> Unit = {
    println("FrameHandOff deferred update failed: ${it::class.simpleName}")
  },
) : FrameTap {
  /** True while the frame is on top. Starts true: a [FrameHandOff] exists for a frame that is about to be drawn. */
  public var isFrameUp: Boolean by mutableStateOf(true)
    private set

  /** Why the frame left; null while it is up. */
  public var reason: HandOffReason? by mutableStateOf(null)
    private set

  /** The marker's pane title, once the guest's batches have shown one (announced at the swap, 2.6). */
  public var paneTitle: String? by mutableStateOf(null)
    private set

  /** Counts the limits that have started, so the composable's wait is recomputed when one does. */
  private var timers: Int by mutableIntStateOf(0)

  internal val limitsStarted: Int get() = timers

  private var frameDrawnAt: Long? = null
  private var armedAt: Long? = null
  private var swapShown = false
  private var firstBatchAt: Long? = null
  private var sawFirstBatch = false
  private var readyInBatch = false
  private var deferred: MutableList<() -> Unit>? = null

  /** The frame has been drawn once: its [frameLimitMillis] starts now. Later calls change nothing. */
  public fun frameDrawn() {
    if (isFrameUp && frameDrawnAt == null) {
      frameDrawnAt = nowMillis()
      timers++
    }
  }

  override fun batchReceived(changes: List<Change>) {
    if (!isFrameUp) return
    var marked = false
    for (change in changes) {
      if (change !is ModifierChange) continue
      val mark = FrameMarks.read(change.elements)?.cachedFrame ?: continue
      marked = true
      paneTitle = mark.paneTitle
      if (mark.ready) readyInBatch = true
    }
    if (!sawFirstBatch) {
      sawFirstBatch = true
      firstBatchAt = nowMillis()
      timers++
      // Marker-less first batch: the release dropped the opt-in. (A marker in a later batch of the
      // same composition's first frame cannot happen: the first batch carries the whole first tree.)
      if (!marked) end(HandOffReason.NoMarker)
    }
  }

  override fun batchApplied() {
    if (!isFrameUp) return
    if (readyInBatch) end(HandOffReason.Ready)
  }

  /**
   * How long until the next limit is due, counting from now; null while neither limit has started
   * (nothing to wait for but an event). The composable sleeps for this long and then calls [poll].
   * Read in a composition's effect, so it also reads [timers], which changes when a limit starts.
   */
  public fun millisUntilNextLimit(): Long? {
    if (!isFrameUp) return null
    val now = nowMillis()
    val frame = (frameDrawnAt ?: armedAt)?.let { it + frameLimitMillis - now }
    val handoff = firstBatchAt?.let { it + handoffLimitMillis - now }
    val next = listOfNotNull(frame, handoff).minOrNull() ?: return null
    return next.coerceAtLeast(0)
  }

  /** Checks both limits against the clock. The composable calls it when a limit is due. */
  public fun poll() {
    if (!isFrameUp) return
    val now = nowMillis()
    val frameStart = frameDrawnAt ?: armedAt
    if (frameStart != null && now - frameStart >= frameLimitMillis) return end(HandOffReason.FrameTimeout)
    val batchStart = firstBatchAt
    if (batchStart != null && now - batchStart >= handoffLimitMillis) end(HandOffReason.HandoffTimeout)
  }

  /** The guest crashed, or the code failed to load: the frame goes, and today's unavailable shows. */
  public fun guestStopped(): Unit = end(HandOffReason.GuestStopped)

  /** `codeLoadSuccess` reported another release than the frame's (2.8): the frame goes at once. */
  public fun releaseMismatch(): Unit = end(HandOffReason.ReleaseMismatch)

  /** The frame could not be drawn. */
  public fun discarded(): Unit = end(HandOffReason.Discarded)

  /**
   * Runs [update] now if the frame is gone, otherwise when it goes (in the order deferred). The
   * template's update swap goes through this.
   */
  public fun deferUpdate(update: () -> Unit) {
    if (swapShown) return update()
    (deferred ?: mutableListOf<() -> Unit>().also { deferred = it }) += update
  }

  /**
   * The swap frame (the live tree shown, the frame gone) has been drawn: the deferred updates run now,
   * in a later frame, so the old app is on screen for one frame before a newer release replaces it (2.7).
   * The composable [FrameHandOff] calls it after one frame; a host without the composable calls it itself.
   */
  public fun swapDrawn() {
    if (isFrameUp || swapShown) return
    runDeferred()
  }

  /**
   * The composable has left the screen (the screen closed, or it went before the swap frame was drawn):
   * no frame is drawn over anything any more, so the deferred updates run now and later ones at once.
   * Without it, a composable that leaves before [swapDrawn] would hold every queued and future update
   * for good (review of #355). One [FrameHandOff] serves one composable: once released it stays so.
   */
  internal fun released() {
    if (swapShown) return
    runDeferred()
  }

  private fun runDeferred() {
    swapShown = true
    val queued = deferred
    deferred = null
    queued?.forEach { update ->
      try {
        update()
      } catch (failure: Throwable) {
        try {
          onDeferredUpdateFailure(failure)
        } catch (reportingFailure: Throwable) {
          println("FrameHandOff error reporter failed for ${failure::class.simpleName}: ${reportingFailure::class.simpleName}")
        }
      }
    }
  }

  /**
   * The composable is on screen: with no frame ever drawn (none stored, or it was never composed) the
   * [frameLimitMillis] runs from here, so a hand-off cannot hold the live tree hidden for ever (M4).
   */
  internal fun armed() {
    if (armedAt == null && isFrameUp) {
      armedAt = nowMillis()
      timers++
    }
  }

  private fun end(why: HandOffReason) {
    if (!isFrameUp) return
    isFrameUp = false
    reason = why
    onHandOff(why)
  }
}

/**
 * The cached frame over the live content (2.7). [live] is composed from the start, beneath the frame,
 * laid out but not drawn and with its semantics cleared, with [LocalContentShown] false; it is given
 * `backEnabled = false` while the frame is up (a back press goes to the activity, as on today's
 * loading screen, I3). [frame] is drawn over it until [state] says it goes; in that one frame the live
 * tree is drawn, shown (`LocalContentShown` true) and, on Android, carries its `paneTitle`, so the
 * screen reader announces the new pane (2.6). [onSwap] runs in that frame (iOS posts
 * `.screenChanged` from it). No crossfade: the swap is one frame, with both trees laid out.
 *
 * [state] is also the live content's [FrameTap] ([FrameHandOff] is one): give it to the content, next
 * to the recorder's tap (a `CompositeFrameTap`).
 */
@KeliverFrameFoldApi
@Composable
public fun FrameHandOff(
  state: FrameHandOff,
  frame: @Composable () -> Unit,
  live: @Composable (backEnabled: Boolean) -> Unit,
  modifier: Modifier = Modifier,
  onSwap: () -> Unit = { announceScreenChanged() },
) {
  val up = state.isFrameUp
  LaunchedEffect(state) { state.armed() }
  // Leaving before the swap frame was drawn must not hold the deferred updates (review of #355).
  DisposableEffect(state) { onDispose { state.released() } }
  if (up) {
    // Sleeps until a limit is due, not frame by frame (a per-frame loop would keep the screen
    // redrawing, and a test's idle check from ever settling). A limit that starts restarts the wait.
    val started = state.limitsStarted
    LaunchedEffect(state, started) {
      while (state.isFrameUp) {
        delay(state.millisUntilNextLimit() ?: break)
        state.poll()
      }
    }
  }
  val currentOnSwap by rememberUpdatedState(onSwap)
  LaunchedEffect(state, up) {
    if (!up && state.reason != null) {
      currentOnSwap()
      // Deferred updates wait for the swap frame to be drawn: the old app shows for one frame first.
      withFrameNanos { }
      state.swapDrawn()
    }
  }
  Box(modifier) {
    // "Not shown" from outside stays: the whole hand-off may be beneath another app (an update swap).
    CompositionLocalProvider(LocalContentShown provides (LocalContentShown.current && !up)) {
      val title = state.paneTitle
      Box(
        Modifier
          // Inert while hidden: alpha 0, no semantics, and no focus. `canFocus = false` alone reaches only
          // focus targets with no other focus target above them (a field in a LazyColumn or a clickable
          // Card could still take focus and open the keyboard), so the container is also a focus group
          // that focus may not enter, by a request (an auto-focus) or a move (the D-pad) alike (I3). A
          // guest dialog is another window: none of this reaches it.
          .then(
            if (up) {
              Modifier
                .graphicsLayer { alpha = 0f }
                .focusProperties {
                  canFocus = false
                  onEnter = { cancelFocusChange() }
                }
                .focusGroup()
                .clearAndSetSemantics { }
            } else {
              Modifier
            },
          )
          .semantics {
            isTraversalGroup = true
            if (!up && title != null) paneTitle = title
          },
      ) {
        live(!up)
      }
    }
    if (up) {
      // Under the frame, over the live tree: taps where the frame does not cover never reach hidden widgets.
      Box(
        Modifier.matchParentSize().pointerInput(Unit) {
          awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
          }
        },
      )
      frame()
    }
  }
}

/** Tells the platform's screen reader that the screen has changed (iOS: `.screenChanged`); nothing elsewhere. */
internal expect fun announceScreenChanged()
