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
package dev.keliver.nav

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What the host tells the guest, for the idle policy (NF5 B3, docs/SHOW_BEFORE_COMPUTE.md 3.5). **The host half is not
 * wired yet**: these are the three functions its events will call, and until then a test or a hand-written bridge does.
 * A [KeliverNavIdle] is one. Every call is cheap and idempotent, on the guest's main thread.
 */
@ExperimentalKeliverNavKindApi
public interface KeliverNavHostSignals {
  /**
   * "User input active": true on touch-down, and **true for as long as a touch is down or a fling runs** (the host sends
   * false only when the finger is up and no fling is running). While true, no preparation call starts.
   */
  public fun userInputActive(active: Boolean)

  /** The system warned about memory (Android `onTrimMemory` at `RUNNING_LOW` or above; iOS `didReceiveMemoryWarning`). */
  public fun memoryPressure()

  /** The app is in front (true) or went to the background (false). */
  public fun appInFront(inFront: Boolean)
}

/**
 * The idle policy (NF5 B3, decision 16): a [KeliverNavPreparationGate] that lets a kind be prepared only while the app is
 * idle. Install it, and the kinds that [KeliverNavPrepare] declares are prepared; without it they behave as before.
 *
 * ```
 * controller.preparationGate = KeliverNavIdle(ready = { orders.isNotEmpty() })   // the list's data is there
 * ```
 *
 * **Open** only when all of these hold:
 * - the screen is `ready` (the first screen has its data; [ready] is read in a snapshot, so a change of what it reads is
 *   noticed). **A parameter** because nothing in the controller knows when an app's first screen has its data;
 * - the app is in front, and the system has not warned about memory since it last came to the front;
 * - no touch is down and no fling runs ([userInputActive]), and
 * - nothing has happened for [quietMillis]: no input, and no change to snapshot state in the guest (a scroll, an
 *   animation, a data batch; **not** the preparation's own work). The quiet period starts at the finger-up and
 *   restarts at each such change.
 *
 * **It never polls.** Its answer is snapshot state, written by a timer (`delay`, on the guest's dispatcher: a test's
 * virtual clock) that is started only when input ends or something changes, so a closed gate asks the driver for no
 * frame; the driver is woken by the write. **Nothing new starts after a touch-down**, however long the finger stays; a
 * call that already runs finishes (it cannot be interrupted), the calls done are kept, and the rest follows after the
 * next quiet period.
 *
 * **Preparing again.** With this gate installed, a kind whose entry was dropped while [KeliverNavPrepare] is still
 * composed and its screen is in front (a tap during the preparation, a park check that found a leak, `discard`) is
 * prepared again at the next quiet period, except a kind that was too slow ([KeliverNavListener.prepareTooSlow]). **At
 * most [maxReprepares] times in a row**: the count restarts when a park of the kind passes its check, so a kind that
 * leaks at every park is prepared again [maxReprepares] times and then left to open inline
 * ([KeliverNavListener.reprepareStopped]; every one is [KeliverNavListener.preparedAgain]).
 *
 * **Memory and background.** [memoryPressure] and [appInFront]`(false)` drop every prepared and parked kind
 * ([KeliverNavController.discardAll]); nothing is prepared until the app is in front again.
 *
 * **Order.** When two kinds wait, the one whose [KeliverNavPrepare] was composed first is prepared first; at most two
 * kinds are prepared at once.
 *
 * One instance per controller (the last controller it is set on is the one it drops entries of).
 */
@ExperimentalKeliverNavKindApi
public class KeliverNavIdle(
  private val ready: () -> Boolean,
  /** The quiet period after the finger is up or something changed, in ms of the guest's clock. */
  public val quietMillis: Long = 300L,
  /** How many times in a row a dropped kind is prepared again; 0: never. */
  public val maxReprepares: Int = 3,
) : KeliverNavPreparationGate,
  KeliverNavHostSignals {
  init {
    require(quietMillis >= 0) { "quietMillis must not be negative: $quietMillis" }
    require(maxReprepares >= 0) { "maxReprepares must not be negative: $maxReprepares" }
  }

  private val inputState = mutableStateOf(false)
  private val frontState = mutableStateOf(true)
  private val pressureState = mutableStateOf(false)

  /** True once the quiet period has passed with nothing happening; written only by the timer. */
  private val quietState = mutableStateOf(false)
  private var inputActive by inputState
  private var inFront by frontState
  private var pressured by pressureState
  private var quiet by quietState

  private var scope: CoroutineScope? = null
  private var timer: Job? = null
  private var discardAll: ((KeliverNavDiscardReason) -> Unit)? = null

  /** Frames asked and calls refused are the driver's; this is how many times the timer was started (a test's count). */
  internal var timersStarted: Int = 0
    private set

  override fun maySpendCall(kind: KeliverNavKind<*, *>, callIndex: Int): Boolean =
    inFront && !pressured && !inputActive && quiet && ready()

  override fun userInputActive(active: Boolean) {
    if (inputActive == active) return
    inputActive = active
    restartTimer()
  }

  override fun memoryPressure() {
    pressured = true
    restartTimer()
    discardAll?.invoke(KeliverNavDiscardReason.MemoryPressure)
  }

  override fun appInFront(inFront: Boolean) {
    if (this.inFront == inFront) return
    this.inFront = inFront
    if (inFront) {
      pressured = false
    } else {
      discardAll?.invoke(KeliverNavDiscardReason.Background)
    }
    restartTimer()
  }

  /** Something in the guest changed (the driver's apply observer calls this, never for the preparation's own writes). */
  internal fun guestChanged() {
    restartTimer()
  }

  /** The state objects only this gate writes: a change that is only these is not "something happened". */
  internal fun ownStates(): List<Any> = listOf(inputState, frontState, pressureState, quietState)

  private fun restartTimer() {
    timer?.cancel()
    timer = null
    quiet = false
    val s = scope ?: return
    if (inputActive || !inFront || pressured) return
    timersStarted++
    timer = s.launch {
      delay(quietMillis)
      quiet = true
    }
  }

  /** The driver starts the gate on its scope (while its host is composed) and stops it when the host leaves. */
  internal fun start(scope: CoroutineScope) {
    this.scope = scope
    restartTimer()
  }

  internal fun stop() {
    timer?.cancel()
    timer = null
    scope = null
    quiet = false
  }

  internal fun attach(discardAll: (KeliverNavDiscardReason) -> Unit) {
    this.discardAll = discardAll
  }
}
