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
@file:OptIn(ExperimentalKeliverBackApi::class)

package dev.keliver.compose.perframe

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.EventDelivery
import dev.keliver.compose.ExperimentalKeliverBackApi
import dev.keliver.compose.LocalKeliverScreenPresence
import dev.keliver.compose.animation.core.ReadHandle
import dev.keliver.compose.remote.RemoteObject
import dev.keliver.compose.wire.KeliverGeneratedApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The first opening of a screen (docs/COMPOSE_GENERATOR_DESIGN.md §37.6): one place in the composition that sends a per-frame
 * lambda, in a release build. A probe runs the lambda a few hundred times, so the first frame does not wait for it. It sends
 * the lambda's value at rest, and the probe runs in a later frame.
 *
 * - **What the first frame sends.** One run of the lambda gives its value at rest and the host values it reads. The form names those
 *   as inputs, and its outputs are constants. The host starts the animations at their targets, as it does for the
 *   complete form, so both draw the same picture; and it keeps their state when the form changes, so nothing jumps.
 * - **A field the host moves on its own** (a drag's offset): the same, while the host has not been given the object yet
 *   ([RemoteObject.shown]), because it will make it with the value the guest knows. A finger that comes before the form finds the
 *   place at rest; when the form comes, the host draws it at once where the finger is.
 * - **What does not wait.** A field of an object the host has already, or whose value the guest does not know, and a loop that never
 *   rests: the value at rest is not what Compose draws there. A lambda that is refused in its first run. A screen nobody sees
 *   yet (prepared): its probes are what the preparation is for. A debug build, which must refuse at the composition.
 * - **When waiting ends early.** The animation gets a new target or spec, or the lambda reads another host value: the probe runs at
 *   once, in the composition that sends the new target, so the host has the complete form for the whole movement.
 * - **Turns.** One place per frame, in the order they were composed. Those that follow a field the host moves come first, and a finger
 *   does not hold them up: they are what it moves. For the others, a frame in which the user touched something is left to that,
 *   [PATIENCE] frames at most. A place that leaves the composition leaves the queue, and its lambda is never probed.
 *
 * Only a place's FIRST lambda waits. A later instance there is probed at once: the host would otherwise go back from a form to a
 * constant while an animation runs. It is probed against the form the place sends ([PlaceForm], design §37.8), which costs a few runs.
 *
 * The place is also what [PerFrameCache] keeps a probe for, in every build: when the last place that sends a lambda leaves the
 * composition, its probe is forgotten, and with it the screen the lambda refers to.
 */
@KeliverGeneratedApi
public class PerFrameTurn internal constructor(
  /** The place's own scope: gone with the place. Null in a debug build, where nothing waits: each lambda is probed in full at once. */
  private val scope: CoroutineScope?,
) : RememberObserver {
  /** Whether this place may wait and reuse its form: not in a debug build. */
  internal val takesTurns: Boolean get() = scope != null

  /** The place left the composition, or never came into it: nothing is kept for it any more. */
  private var gone = false

  /** This place's turn has come. Snapshot state: the remembered probe reads it, so the widget that sends the form runs again. */
  private var open by mutableStateOf(false)

  /** A complete form, or a refusal, was given for this place: it never waits again. */
  internal var settled: Boolean = false
    private set

  /** The remembered probe that gave the value at rest ([PerFrameCache]). */
  internal var pending: Any? = null

  /** The host values the waiting form names, each with the value it was sent with and, for an animation, its reference. */
  private var first: List<Triple<Any, Any?, Any?>>? = null

  /** One of them is a field the host moves on its own: the lambda is for a finger, so its turn comes before an animation's. */
  private var remote = false

  private var remembered = false
  private var queued = false

  /** The form this place sends: what the next lambda here most likely has too (design §37.8). */
  internal var form: PlaceForm? = null
    private set

  /** A form of this place whose check is not finished ([Recognition.left]). */
  private var checking: Recognition? = null
  private var looking = false

  /** The keys of the last two lambdas [PerFrameCache] keeps for this place ([keyFor]). */
  private var last: Any? = null
  private var beforeLast: Any? = null

  /**
   * What [lambda] is remembered under. A place's first lambda is its own key: other places with the same instance find it. When the
   * caller comes with another one, the place gets a [PlaceLambda], and each new lambda that gives what the last one gave only takes its
   * place there: nothing is remembered, recorded or sent anew (design §37.8). Called in the composition that has [lambda].
   */
  public fun keyFor(lambda: Any): Any {
    val last = last.takeIf { takesTurns } ?: return lambda
    if (PlaceLambda.of(last) === lambda) return last
    beforeLast?.let { if (PlaceLambda.of(it) === lambda) return it }
    if (last is PlaceLambda && last.takes(lambda)) {
      last.recognition?.let { sends(it) }
      return last
    }
    return PlaceLambda(lambda)
  }

  /** The place sends [recognition]'s form: the rest of its check, if any, is done in the frames that follow. */
  internal fun sends(recognition: Recognition) {
    form = recognition.form
    checking = recognition.takeIf { it.left > 0 }
    look()
  }

  /**
   * [lambda] (a key) is kept for this place. Two are kept, for a caller that goes between two (a pressed and a released one). A caller
   * that makes a new one in each frame would otherwise push every other place's out. Counted here, in the composition, and not once
   * it is applied: a page that takes another's place is composed first, and what both send must not go with the old one.
   */
  internal fun keeps(lambda: Any) {
    if (lambda === last) return
    val old = beforeLast
    beforeLast = last
    last = lambda
    if (old === lambda) return
    PerFrameCache.hold(lambda)
    old?.let { PerFrameCache.release(it) }
  }

  /** Whether [PerFrameCache] may keep a probe for this place. */
  internal val isHere: Boolean get() = !gone

  private fun leave() {
    if (gone) return
    gone = true
    remembered = false
    checking = null
    pending = null
    first = null
    form = null
    last?.let { PerFrameCache.release(it) }
    beforeLast?.let { PerFrameCache.release(it) }
    last = null
    beforeLast = null
  }

  /** Whether a lambda that read [reads] at rest may send its value at rest now. */
  internal fun defers(reads: Map<Any, Any?>): Boolean {
    if (settled || open || PerFrameProbes.strictOverride == true || reads.isEmpty()) return false
    val sent = first
    val inputs = reads.map { (handle, target) ->
      if (!targetOf(target).isFinite()) return false
      when (handle) {
        is ReadHandle<*> -> if (handle.ref.infiniteTo != null) return false
        // What a shown object is at now only the host knows; a place that waits already has sent what the object began with.
        is RemoteRead -> if (!handle.isKnown || (sent == null && handle.obj.shown)) return false
        else -> return false
      }
      Triple(handle, (handle as? ReadHandle<*>)?.ref, target)
    }
    if (sent != null && sent != inputs) return false
    first = inputs
    remote = reads.keys.any { it is RemoteRead }
    queue()
    return true
  }

  override fun onRemembered() {
    remembered = true
    queue()
    look()
  }

  override fun onForgotten() {
    leave()
  }

  override fun onAbandoned() {
    leave()
  }

  /**
   * Starts to wait for a turn, once the composition that placed this is applied, so that places queue in the order they were
   * composed. A place with nothing to wait for (a constant block, most of them) starts no coroutine.
   */
  private fun queue() {
    if (!remembered || queued || settled || first == null || scope == null) return
    queued = true
    scope.launch { await() }
  }

  /**
   * [pending] stays: a layer block's probe is read through a second derived state, which asks for it again once this one has run
   * ([PerFrameCache.remembered] forgets it when it gives the complete form out).
   */
  internal fun settle() {
    settled = true
    first = null
  }

  /** Waits for this place's turn, in the composition's own frames. */
  private suspend fun await() {
    if (settled) return
    val clock = checkNotNull(currentCoroutineContext()[MonotonicFrameClock])
    Lane.of(clock, remote) { lane ->
      var patience = PATIENCE
      var touched = touches
      while (!settled && !open) {
        clock.withFrameNanos { frame ->
          // Written in the frame's callback, so the composition of this same frame probes.
          if (lane.isFree(frame, remote) && (remote || touches == touched || patience-- <= 0)) {
            open = true
            lane.taken = frame
          }
          touched = touches
        }
      }
    }
  }

  /** Starts to finish the check of [checking], unless this place is at it already. */
  private fun look() {
    if (!remembered || looking || checking == null || scope == null) return
    looking = true
    scope.launch {
      try {
        finishChecks()
      } finally {
        looking = false
      }
    }
  }

  /**
   * Checks what is left of this place's form, [CHECKS_PER_FRAME] runs in a frame for all places together. A form that came in this
   * very frame is left alone: a page that changes in every frame pays for the first points only, and the check goes on when it rests.
   */
  private suspend fun finishChecks() {
    val clock = checkNotNull(currentCoroutineContext()[MonotonicFrameClock])
    var seen: Recognition? = null
    var taken = 0
    while (checking != null) {
      clock.withFrameNanos { frame ->
        val now = checking
        if (now != null && now === seen && now.taken == taken) {
          if (frame != checksFrame) {
            checksFrame = frame
            checksLeft = CHECKS_PER_FRAME
          }
          if (checksLeft > 0) {
            checksLeft -= now.look(checksLeft)
            if (now.left == 0) {
              checking = null
              // The form was not this lambda's: nor will it be taken for the next one's. The probe runs again, in full.
              if (now.differed) form = null
            }
          }
        }
        seen = now
        taken = now?.taken ?: 0
      }
    }
  }

  /**
   * The places of one composition's frames that wait: a coroutine mutex is fair, so they take turns in the order they came. Those that
   * follow a field the host moves on its own have a queue of their own, which the others wait for.
   */
  private class Lane {
    private val remotes = Mutex()
    private val animated = Mutex()
    private var waiting = 0
    private var waitingRemotes = 0

    /** The last frame that was given to a place: one place has it, whichever queue it is from. */
    var taken = Long.MIN_VALUE

    fun isFree(frame: Long, remote: Boolean): Boolean = frame != taken && (remote || waitingRemotes == 0)

    companion object {
      private val lanes = HashMap<MonotonicFrameClock, Lane>()

      suspend fun of(clock: MonotonicFrameClock, remote: Boolean, turn: suspend (Lane) -> Unit) {
        val lane = lanes.getOrPut(clock) { Lane() }
        lane.waiting++
        if (remote) lane.waitingRemotes++
        try {
          (if (remote) lane.remotes else lane.animated).withLock { turn(lane) }
        } finally {
          if (remote) lane.waitingRemotes--
          if (--lane.waiting == 0) lanes.remove(clock)
        }
      }
    }
  }

  internal companion object {
    /** How many frames a place leaves to a finger that keeps moving, before it probes all the same. */
    const val PATIENCE: Int = 30

    /** How many runs of lambdas one frame spends on checks that are not finished, for all places together. */
    private const val CHECKS_PER_FRAME: Int = 60

    /** The frame [checksLeft] is for. */
    private var checksFrame = Long.MIN_VALUE
    private var checksLeft = 0

    /** The user's events since the guest started, a widget's and a modifier's alike; what the host reports of itself is not counted. */
    @OptIn(RedwoodCodegenApi::class)
    private val touches: Int get() = EventDelivery.touches
  }
}

/**
 * The [PerFrameTurn] of the place that calls this. On a [debug] host and on a screen nobody sees yet no lambda waits there; the
 * place only says how long its probes are remembered.
 */
@KeliverGeneratedApi
@Composable
public fun rememberPerFrameTurn(debug: Boolean): PerFrameTurn? {
  if (debug) return remember { PerFrameTurn(null) }
  val presence = LocalKeliverScreenPresence.current
  // Asked once, when the place is first composed, and not observed: showing a screen must not run its widgets again.
  val scope = rememberCoroutineScope()
  return remember {
    val seen = presence == null || Snapshot.withoutReadObservation { presence.isSeen }
    PerFrameTurn(scope).also { if (!seen) it.settle() }
  }
}
