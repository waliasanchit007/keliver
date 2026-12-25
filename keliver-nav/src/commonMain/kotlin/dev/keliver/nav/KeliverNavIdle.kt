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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.HostSignalHub
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The idle policy (NF5 B3, decision 16): a [KeliverNavPreparationGate] that lets a kind be prepared only while the app is
 * idle. Install it, and the kinds that [KeliverNavPrepare] declares are prepared; without it they behave as before.
 *
 * ```
 * controller.preparationGate = KeliverNavIdle(ready = { orders.isNotEmpty() })   // the list's data is there
 * ```
 *
 * **What holds (B3b, the host half).** On a host that declares `keliver.hostSignals@1` (the 0.5 templates), the host sends the
 * three events below, and **only while this gate is installed** (its host composition registers it, which tells the host to
 * send: an app that installs no gate is sent nothing). **On a host without the feature** the gate sees none of them: it
 * opens when the screen is `ready` and nothing in the guest changed for [quietMillis] (300), or [maxWaitMillis] (1000) at
 * most, a call may start while a finger is down, and the memory and background rules never trigger by themselves. A call is
 * about 100 ms of guest work and a tap still composes inline. The host's signals have not been measured on a phone yet (B5).
 *
 * **Open** only when all of these hold:
 * - the screen is `ready` (the first screen has its data). [ready] defaults to `{ true }`; **it must read snapshot state**
 *   (a `mutableStateOf`, a `State`), because the gate asks it in a snapshot and wakes when what it read changes. A `ready`
 *   that answers false without reading any raises the debug error of [KeliverNavPreparationGate] (it could never wake);
 * - the app is in front, and the system has not warned about memory recently (see below);
 * - no touch is down and no fling runs, and
 * - nothing has happened for [quietMillis]: no input, and no change to snapshot state in the guest (a scroll, an
 *   animation, a data batch; **not** the preparation's own work). The quiet period starts at the finger-up and
 *   restarts at each such change, **but guest changes push the opening back by at most [maxWaitMillis]**, counted from the
 *   end of the last input (or from `ready`, if later), so a guest that writes state every frame (a shimmer, a countdown, a
 *   price feed) cannot keep the gate shut. Input holds it for as long as it lasts.
 *
 * **Bounds.** A call that started before the host's "active" arrives runs to its end: one call (about 100 ms of guest work), and
 * a click that arrives meanwhile can wait behind that one call, no more. Touches in the shipped overlays (menus, dialogs, sheets)
 * are not seen by the host yet (flings in them are). A host repeats "active" every 10 s while a touch or fling goes on, and
 * this gate treats 30 s without one as idle again (a lost "idle" cannot hold preparation for ever); a scroll that never stops (an
 * auto-advancing pager) keeps the host saying "active", so nothing is prepared on such a screen. "In front" is the activity's
 * lifecycle: one of the app's own native screens on top counts as the background and drops every prepared kind.
 *
 * **It never polls.** Its answer is snapshot state written by ONE timer on the guest's dispatcher (`delay`: a test's
 * virtual clock) that measures the time since the last change, so a closed gate asks the driver for no frame; the driver
 * is woken by the write. Once the cap opened it, further guest changes do not close it until the next input.
 *
 * **Preparing again.** With this gate installed, a kind whose entry was dropped while [KeliverNavPrepare] is still
 * composed is prepared again at the next quiet period, while: the screen that composed it is `Visible`, no entry of the kind
 * is on the controller's stack, the kind is not marked too slow ([KeliverNavListener.prepareTooSlow] with `marked`: two preparations in a row had a call over twice the limit; one slow preparation is dropped and prepared again) and the app did not
 * [KeliverNavController.discard] it (**that is not undone until the screen that asked for it is entered again**).
 * The bound: **only a park that leaked** ([KeliverNavDropReason.LeakedPark]) counts, at most [maxReprepares] in a row
 * (a park that passes its check starts over); a drop for memory, the background, `discard` or the host leaving never counts.
 * Taps that drop the entry are counted apart, at most [maxTapReprepares] in a row, started over by a successful bind. Past a
 * bound the kind opens inline ([KeliverNavListener.reprepareStopped]; every re-preparation is [KeliverNavListener.preparedAgain]).
 *
 * **Memory and background.** A memory warning drops every prepared and parked kind ([KeliverNavController.discardAll]) and
 * holds preparation for [memoryHoldMillis] (60 s), restarted by each new warning, or until the next return to the front,
 * whichever comes first. The background drops everything too and nothing is prepared until the app is in front again.
 * The return to the front also forgets which kinds were too slow ([KeliverNavListener.prepareTooSlow]).
 *
 * **Order.** When two kinds wait, the one whose [KeliverNavPrepare] was composed first is prepared first; at most two
 * kinds are prepared at once.
 *
 * **One gate may serve several controllers** (one per tab): drops go to each of them, and each host takes only itself away
 * when it leaves. Setting another gate on a controller detaches this one from it.
 */
@ExperimentalKeliverNavApi
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
public class KeliverNavIdle(
  private val ready: () -> Boolean = { true },
  /** The quiet period after the finger is up or something changed, in ms of the guest's clock. */
  public val quietMillis: Long = 300L,
  /** How many leaked parks in a row a kind is prepared again after; 0: never. */
  public val maxReprepares: Int = 3,
  /** The longest guest changes can push the opening back, counted from the end of the last input or from `ready`. */
  public val maxWaitMillis: Long = 1_000L,
  /** How long a memory warning holds preparation, restarted by each new warning, or until the next return to the front. */
  public val memoryHoldMillis: Long = 60_000L,
  /** How many taps in a row that dropped the kind's entry it is prepared again after (a successful bind starts over). */
  public val maxTapReprepares: Int = 10,
) : KeliverNavPreparationGate {
  init {
    require(quietMillis >= 0) { "quietMillis must not be negative: $quietMillis" }
    require(maxReprepares >= 0) { "maxReprepares must not be negative: $maxReprepares" }
    require(maxWaitMillis >= 0) { "maxWaitMillis must not be negative: $maxWaitMillis" }
    require(memoryHoldMillis >= 0) { "memoryHoldMillis must not be negative: $memoryHoldMillis" }
    require(maxTapReprepares >= 0) { "maxTapReprepares must not be negative: $maxTapReprepares" }
  }

  private val inputState = mutableStateOf(false)
  private val frontState = mutableStateOf(true)
  private val pressureState = mutableStateOf(false)

  /** True once the quiet period (or the cap) has passed; written only by the timer. */
  private val quietState = mutableStateOf(false)
  private var inputActive by inputState
  private var inFront by frontState
  private var pressured by pressureState
  private var quiet by quietState

  /** The time source the timer measures with: a test's virtual clock (set before the first use). */
  internal var timeSource: TimeSource = TimeSource.Monotonic

  private var anchor: TimeMark? = null
  private var lastChange: TimeMark? = null
  private var pressureMark: TimeMark? = null

  /** The cap opened the gate: guest changes leave it open until the next input. */
  private var capped = false

  /** The host's signals ([HostSignalHub]): registered while a host runs this gate, which is what makes the host send them. */
  private var signalHandle: AutoCloseable? = null

  @OptIn(ExperimentalKeliverHostFeaturesApi::class)
  private val signalListener = object : HostSignalHub.Listener {
    override fun userInputActive(active: Boolean) = this@KeliverNavIdle.userInputActive(active)

    override fun memoryPressure() = this@KeliverNavIdle.memoryPressure()

    override fun appInFront(inFront: Boolean) = this@KeliverNavIdle.appInFront(inFront)
  }

  /** Debug and tests: whether this gate listens to a host's signals now. */
  internal val listeningToHost: Boolean get() = signalHandle != null

  private class Host(
    val scope: CoroutineScope,
    val ownWrites: () -> Boolean,
    val discardAll: (KeliverNavDiscardReason) -> Unit,
    val returnedToFront: () -> Unit,
  )

  private val hosts = mutableListOf<Host>()
  private var observer: ObserverHandle? = null

  /** The hosts' scope the timer, the ready watcher and the memory hold run on: the first host's. */
  private var runner: CoroutineScope? = null
  private var timer: Job? = null
  private var readyJob: Job? = null
  private var holdJob: Job? = null

  /** How many timers were started (a test counts them: one per quiet period, not one per change). */
  internal var timersStarted: Int = 0
    private set

  /** Debug and tests: the hosts that run this gate, whether its apply observer is registered, whether a timer runs. */
  internal val hostCount: Int get() = hosts.size
  internal val observerRegistered: Boolean get() = observer != null
  internal val timerRunning: Boolean get() = timer != null || readyJob != null || holdJob != null

  /** True when the last `ready` answer was false and read no snapshot state (the controller reports it in debug). */
  internal var readyAnsweredBlind: Boolean = false
    private set

  override fun maySpendCall(kind: KeliverNavKind<*, *>, callIndex: Int): Boolean {
    readyAnsweredBlind = false
    if (!(inFront && !pressured && !inputActive && quiet)) return false
    var reads = 0
    val answer = Snapshot.observe(readObserver = { reads++ }) { ready() }
    if (!answer && reads == 0) readyAnsweredBlind = true
    return answer
  }

  // --- The host's events (B3b sends them; internal until then) ---

  /**
   * "User input active": true on touch-down, and **true for as long as a touch is down or a fling runs** (the host sends
   * false only when the finger is up and no fling is running). While true, no preparation call starts.
   */
  internal fun userInputActive(active: Boolean) {
    if (active) startInputWatchdog() else stopInputWatchdog()
    if (inputActive == active) return
    inputActive = active
    if (active) closeGate() else reanchor()
  }

  /**
   * The last resort against an "active" whose "idle" never came (a lost message, a host that went wrong): after
   * [inputStaleMillis] (30 s) without a new "active" the gate treats input as idle again. The host repeats "active" every 10 s
   * while a touch or fling goes on (`HostSignals.refreshInputActive`), so a real hold of two minutes keeps refreshing this and
   * still holds; a host that does not repeat would lose a hold longer than 30 s, which only starts preparing a little early.
   */
  private fun startInputWatchdog() {
    stopInputWatchdog()
    val s = runner ?: return
    inputWatchdog = s.launch {
      delay(inputStaleMillis.milliseconds)
      inputWatchdog = null
      if (inputActive) {
        inputActive = false
        reanchor()
      }
    }
  }

  private fun stopInputWatchdog() {
    inputWatchdog?.cancel()
    inputWatchdog = null
  }

  private var inputWatchdog: Job? = null

  /** The time without a new "active" after which input counts as idle again (tests advance their virtual clock past it). */
  internal var inputStaleMillis: Long = 30_000L

  /** The system warned about memory (Android: see DESIGN.md 3.4; iOS `didReceiveMemoryWarning`). */
  internal fun memoryPressure() {
    discardEverywhere(KeliverNavDiscardReason.MemoryPressure)
    pressured = true
    pressureMark = markNow()
    closeGate()
    startHold()
  }

  /** The app is in front (true) or went to the background (false). */
  internal fun appInFront(inFront: Boolean) {
    if (this.inFront == inFront) return
    this.inFront = inFront
    if (inFront) {
      // The next return to the front ends a memory hold.
      pressured = false
      holdJob?.cancel()
      holdJob = null
      // Before the wait starts over: what was marked too slow gets another chance at its end.
      hosts.toList().forEach { it.returnedToFront() }
      reanchor()
    } else {
      discardEverywhere(KeliverNavDiscardReason.Background)
      closeGate()
    }
  }

  // --- The driver's side (internal) ---

  /** Something in the guest changed (the apply observer calls this, never for a host's own writes). */
  internal fun guestChanged() {
    if (inputActive || !inFront || pressured || capped) return
    lastChange = markNow()
    if (quiet) {
      // Open by a quiet period: closing it starts the next wait, bounded again.
      quiet = false
      anchor = lastChange
      startTimer()
    } else if (timer == null) {
      startTimer()
    }
  }

  /**
   * A call over twice the limit dropped its entry (a busy moment): the quiet period starts over from now, so the second
   * try waits for the next one. The controller's own write, so [guestChanged] is not called for it; this is.
   */
  internal fun slowCallDropped() {
    if (inputActive || !inFront || pressured) return
    reanchor()
  }

  private fun markNow(): TimeMark = timeSource.markNow()

  private fun canRun(): Boolean = !inputActive && inFront && !pressured

  /** The wait starts over from now: the end of an input, the return to the front, `ready`, the end of a memory hold. */
  private fun reanchor() {
    val now = markNow()
    anchor = now
    lastChange = now
    capped = false
    quiet = false
    startTimer()
  }

  private fun closeGate() {
    timer?.cancel()
    timer = null
    capped = false
    quiet = false
  }

  /** ONE timer: it measures the time since the last change and the cap, so a change only moves `lastChange`. */
  private fun startTimer() {
    timer?.cancel()
    timer = null
    val s = runner ?: return
    if (!canRun()) return
    timersStarted++
    timer = s.launch {
      while (true) {
        val sinceAnchor = anchor!!.elapsedNow()
        if (sinceAnchor >= maxWaitMillis.milliseconds) {
          capped = true
          break
        }
        val sinceChange = lastChange!!.elapsedNow()
        if (sinceChange >= quietMillis.milliseconds) break
        delay(minOf(quietMillis.milliseconds - sinceChange, maxWaitMillis.milliseconds - sinceAnchor))
      }
      quiet = true
      timer = null
    }
  }

  private fun startHold() {
    holdJob?.cancel()
    holdJob = null
    val s = runner ?: return
    val mark = pressureMark ?: return
    holdJob = s.launch {
      val left = memoryHoldMillis.milliseconds - mark.elapsedNow()
      if (left.isPositive()) delay(left)
      pressured = false
      holdJob = null
      reanchor()
    }
  }

  /** The state objects only this gate writes: a change that is only these is not "something happened". */
  private fun ownStates(): List<Any> = listOf(inputState, frontState, pressureState, quietState)

  private fun rebind() {
    timer?.cancel()
    timer = null
    readyJob?.cancel()
    readyJob = null
    holdJob?.cancel()
    holdJob = null
    inputWatchdog?.cancel()
    inputWatchdog = null
    quiet = false
    val s = hosts.firstOrNull()?.scope
    runner = s
    if (s != null && inputActive) startInputWatchdog()
    if (s == null) return
    val now = markNow()
    anchor = now
    lastChange = now
    capped = false
    // The cap is counted from `ready`, if later than the last input: each time it turns true, the wait starts over.
    // The timer runs from the start either way, so that a `ready` that never reads state is found out when it is asked.
    startTimer()
    readyJob = s.launch {
      var wasReady: Boolean? = null
      snapshotFlow { ready() }.collect {
        if (it && wasReady == false) reanchor()
        wasReady = it
      }
    }
    if (pressured) startHold()
  }

  /**
   * A host starts the gate on its [scope] (while it is composed); [ownWrites] tells whether that host's controller is
   * applying writes of its own (a call, a re-preparation), which are not "something happened". [returnedToFront] is
   * called at each return to the front.
   */
  internal fun start(
    scope: CoroutineScope,
    ownWrites: () -> Boolean,
    discardAll: (KeliverNavDiscardReason) -> Unit,
    signals: HostSignalHub? = null,
    returnedToFront: () -> Unit = {},
  ) {
    hosts += Host(scope, ownWrites, discardAll, returnedToFront)
    // B3b: listening is what tells the host to send. One registration for all the hosts that share this gate.
    if (signals != null && signalHandle == null) signalHandle = signals.listen(signalListener)
    if (observer == null) {
      val own = ownStates()
      observer = Snapshot.registerApplyObserver { changed, _ ->
        if (hosts.none { it.ownWrites() } && changed.any { it !in own }) guestChanged()
      }
    }
    if (runner == null) rebind()
  }

  /** A host leaves: only its own scope goes; the gate keeps running for the others. */
  internal fun stop(scope: CoroutineScope) {
    hosts.removeAll { it.scope === scope }
    if (hosts.isEmpty()) {
      signalHandle?.close()
      signalHandle = null
      observer?.dispose()
      observer = null
      rebind() // runner = null: nothing runs
    } else if (runner === scope) {
      rebind()
    }
  }

  private fun discardEverywhere(reason: KeliverNavDiscardReason) {
    hosts.toList().forEach { it.discardAll(reason) }
  }
}
