/*
 * Copyright (C) 2026 The Keliver Authors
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
@file:OptIn(ExperimentalKeliverBackApi::class)

package dev.keliver.compose.perframe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.LocalKeliverScreenPresence
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The first opening of a screen (docs/COMPOSE_GENERATOR_DESIGN.md §37.6): one place in the composition that sends a per-frame
 * lambda, in a release build. A probe runs the lambda a few hundred times, so the first frame does not wait for it. It sends
 * the lambda's value at rest, and the probe runs in a later frame.
 *
 * - **What the first frame sends.** One run of the lambda gives its value at rest and the animations it reads. The form names those
 *   animations as inputs, and its outputs are constants. The host starts the animations at their targets, as it does for the
 *   complete form, so both draw the same picture; and it keeps their state when the form changes, so nothing jumps.
 * - **What does not wait.** A lambda that follows a field the host moves on its own (a scroll, a drag), or a loop that never
 *   rests: the value at rest is not what Compose draws there. A lambda that is refused in its first run. A screen nobody sees
 *   yet (prepared): its probes are what the preparation is for. A debug build, which must refuse at the composition.
 * - **When waiting ends early.** The animation gets a new target or spec, or the lambda reads another animation: the probe runs at
 *   once, in the composition that sends the new target, so the host has the complete form for the whole movement.
 * - **Turns.** One place per frame, in the order they were composed; a frame in which the user touched something is left to that,
 *   [PATIENCE] frames at most. A place that leaves the composition leaves the queue, and its lambda is never probed.
 *
 * Only a place's FIRST lambda waits. A later instance there is probed at once: the host would otherwise go back from a form to a
 * constant while an animation runs.
 */
@KeliverGeneratedApi
public class PerFrameTurn internal constructor() {
  /** This place's turn has come. Snapshot state: the remembered probe reads it, so the widget that sends the form runs again. */
  private var open by mutableStateOf(false)

  /** A complete form, or a refusal, was given for this place: it never waits again. */
  internal var settled: Boolean = false
    private set

  /** The remembered probe that gave the value at rest ([PerFrameCache]). */
  internal var pending: Any? = null

  /** The animations the waiting form names, each with the reference and the target it was sent with. */
  private var first: List<Triple<Any, Any?, Any?>>? = null

  /** Completed when this place starts to wait or is settled: the widget that sends the lambda may be composed after this. */
  private val known = Job()

  /** Whether a lambda that read [reads] at rest may send its value at rest now. */
  internal fun defers(reads: Map<Any, Any?>): Boolean {
    if (settled || open || PerFrameProbes.strictOverride == true || reads.isEmpty()) return false
    val inputs = reads.map { (handle, target) ->
      if (handle !is ReadHandle<*> || handle.ref.infiniteTo != null || !targetOf(target).isFinite()) return false
      Triple<Any, Any?, Any?>(handle, handle.ref, target)
    }
    val sent = first
    if (sent != null && sent != inputs) return false
    first = inputs
    known.complete()
    return true
  }

  /**
   * [pending] stays: a layer block's probe is read through a second derived state, which asks for it again once this one has run
   * ([PerFrameCache.remembered] forgets it when it gives the complete form out).
   */
  internal fun settle() {
    settled = true
    first = null
    known.complete()
  }

  /** Waits for this place's turn, in the composition's own frames. */
  internal suspend fun await() {
    known.join()
    if (settled) return
    Lane.of(checkNotNull(currentCoroutineContext()[MonotonicFrameClock])) {
      var patience = PATIENCE
      var touched = touches
      while (!settled && !open) {
        withFrameNanos {
          // Written in the frame's callback, so the composition of this same frame probes.
          if (touches == touched || patience-- <= 0) open = true
          touched = touches
        }
      }
    }
  }

  /** The places of one composition's frames that wait: a coroutine mutex is fair, so they take turns in the order they came. */
  private class Lane {
    val mutex = Mutex()
    var waiting = 0

    companion object {
      private val lanes = HashMap<MonotonicFrameClock, Lane>()

      suspend fun of(clock: MonotonicFrameClock, turn: suspend MonotonicFrameClock.() -> Unit) {
        val lane = lanes.getOrPut(clock) { Lane() }
        lane.waiting++
        try {
          lane.mutex.withLock { clock.turn() }
        } finally {
          if (--lane.waiting == 0) lanes.remove(clock)
        }
      }
    }
  }

  internal companion object {
    /** How many frames a place leaves to a finger that keeps moving, before it probes all the same. */
    const val PATIENCE: Int = 30

    /** The events a finger has caused since the guest started ([perFrameTouched]). */
    var touches: Int = 0
  }
}

/** The widget stubs' event sink says that the user touched something: the probes that wait leave this frame to it. */
@KeliverGeneratedApi
public fun perFrameTouched() {
  PerFrameTurn.touches++
}

/**
 * The [PerFrameTurn] of the place that calls this, or null where a lambda is probed at once: a [debug] host, and a screen
 * nobody sees yet.
 */
@KeliverGeneratedApi
@Composable
public fun rememberPerFrameTurn(debug: Boolean): PerFrameTurn? {
  if (debug) return null
  val presence = LocalKeliverScreenPresence.current
  // Asked once, when the place is first composed, and not observed: showing a screen must not run its widgets again.
  val turn = remember {
    val seen = presence == null || Snapshot.withoutReadObservation { presence.isSeen }
    PerFrameTurn().also { if (!seen) it.settle() }
  }
  LaunchedEffect(turn) { turn.await() }
  return turn
}
