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
package dev.keliver.treehouse

import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.HostSignalCodes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * What the host tells its guest about the phone (NF5 B3b, docs/nf5-b2/DESIGN.md 3.4): a touch is down or a fling runs, the
 * system warned about memory, the app is in front or in the background. One per [TreehouseApp] ([TreehouseApp.hostSignals]);
 * a host feeds it from the places that already see these things (the content's pointer observer, the platform's memory
 * callbacks, the lifecycle it observes), and it sends to the guest **only while the guest asked for signals**
 * (`AppLifecycle.Host.hostSignalsWanted`) and **only on a change**: a fling is one message when it starts and one when it
 * ends, a tap two, a `Move` event none.
 *
 * Declare `keliver.hostSignals@1` (`TreehouseApp.Spec.hostFeatures`) only if the host feeds all three kinds. Call everything
 * here on the host's main thread. [timeSource] is the clock of the 10 s limit below; a test passes its own.
 */
@ExperimentalKeliverHostFeaturesApi
public class HostSignals(private val timeSource: TimeSource = TimeSource.Monotonic) {
  /** Where signals go: one per guest that wants them. [alive] false: the session is gone and the sink is dropped. */
  internal class Sink(val alive: () -> Boolean, val send: (Int) -> Unit)

  private val sinks = mutableListOf<Sink>()
  private var inputActive = false
  private val activeSources = mutableSetOf<Any>()
  private object DefaultSource
  private var inFront = true
  private var lastLowMemoryRead: TimeMark? = null

  /** True while a guest wants the signals (so a host may skip work that only feeds them). */
  public val wanted: Boolean get() = sinks.isNotEmpty()

  /**
   * Android from API 34, where the system no longer delivers `onTrimMemory`'s running levels: how to read
   * `ActivityManager.MemoryInfo.lowMemory`. It is read when the input turns idle (two frames after the finger lifts, and
   * after a fling), **at most once per 10 s**, and only while a guest wants signals. It is called from a frame callback on the
   * main thread, so a reader that does a binder call (`getMemoryInfo`) must **post** the call and report from there (the
   * Android template does: it answers false at once and calls [memoryPressure] from the posted block). Null (the default): never
   * read. Whoever sets it clears it only if it is still the one they set.
   */
  public var lowMemoryReader: (() -> Boolean)? = null

  /** "A touch is down or a fling runs", from the one source a host has (see the overload with a source). */
  public fun userInputActive(active: Boolean) {
    userInputActive(DefaultSource, active)
  }

  /**
   * "A touch is down or a fling runs", told by [source] (one per content: several contents of one app share this object):
   * the guest hears "active" while ANY source is active and "idle" when the last one is not. Sent when the combined answer
   * changes, never otherwise. When it turns false the memory reading above may follow. A source that goes away (its content
   * is disposed) must tell `false` first, or the answer stays "active".
   */
  public fun userInputActive(source: Any, active: Boolean) {
    if (active) activeSources += source else activeSources -= source
    val now = activeSources.isNotEmpty()
    if (inputActive == now) return
    inputActive = now
    send(if (now) HostSignalCodes.INPUT_ACTIVE else HostSignalCodes.INPUT_IDLE)
    if (!now) readLowMemory()
  }

  /**
   * The heartbeat: while some source is active the host repeats "active" now and then ([INPUT_REFRESH_EVERY]), so that the guest
   * can tell a hold that goes on from an "active" whose "idle" never came (the guest treats 30 s without a repeat as idle). Sends
   * nothing while idle.
   */
  public fun refreshInputActive() {
    if (inputActive) send(HostSignalCodes.INPUT_ACTIVE)
  }

  /** The app is in front (true) or in the background (false): sent when it changes. */
  public fun appInFront(inFront: Boolean) {
    if (this.inFront == inFront) return
    this.inFront = inFront
    send(if (inFront) HostSignalCodes.IN_FRONT else HostSignalCodes.IN_BACKGROUND)
  }

  /** The system warned about memory: iOS `didReceiveMemoryWarning`. One message per call. */
  public fun memoryPressure() {
    send(HostSignalCodes.MEMORY_PRESSURE)
  }

  /**
   * Android below API 34's `ComponentCallbacks2.onTrimMemory(level)`: a warning at `TRIM_MEMORY_RUNNING_LOW` (10) or
   * `RUNNING_CRITICAL` (15), or at `BACKGROUND` (40) and worse, which the system sends to a cached process. `UI_HIDDEN` (20)
   * only says the UI is not shown, which [appInFront] tells; `RUNNING_MODERATE` (5) is not yet a warning. From API 34 these levels
   * are not delivered to apps, so a host there sets [lowMemoryReader] instead.
   */
  public fun onTrimMemory(level: Int) {
    if (level == TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_RUNNING_CRITICAL || level >= TRIM_MEMORY_BACKGROUND) memoryPressure()
  }

  private fun readLowMemory() {
    val reader = lowMemoryReader ?: return
    if (!wanted) return
    val last = lastLowMemoryRead
    if (last != null && last.elapsedNow() < LOW_MEMORY_READ_EVERY) return
    lastLowMemoryRead = timeSource.markNow()
    if (reader()) memoryPressure()
  }

  /**
   * A guest session starts to want signals: the state a newcomer must know that is not the default (a finger already down, the
   * app in the background) is replayed, then changes follow. Closing the handle stops them.
   */
  internal fun attach(sink: Sink): AutoCloseable {
    sinks += sink
    if (inputActive) sink.send(HostSignalCodes.INPUT_ACTIVE)
    if (!inFront) sink.send(HostSignalCodes.IN_BACKGROUND)
    return AutoCloseable { sinks.remove(sink) }
  }

  private fun send(code: Int) {
    if (sinks.isEmpty()) return
    sinks.removeAll { !it.alive() }
    for (sink in sinks.toList()) sink.send(code)
  }

  public companion object {
    /** The system's levels (`ComponentCallbacks2`), as constants so the common code names them. */
    public const val TRIM_MEMORY_RUNNING_LOW: Int = 10
    public const val TRIM_MEMORY_RUNNING_CRITICAL: Int = 15
    public const val TRIM_MEMORY_BACKGROUND: Int = 40

    /** How often a host repeats "active" while a touch or a fling goes on ([refreshInputActive]); the guest gives up after 30 s without one. */
    public val INPUT_REFRESH_EVERY: kotlin.time.Duration = 10.seconds

    /** The most often `lowMemory` is read (from API 34). */
    public val LOW_MEMORY_READ_EVERY: kotlin.time.Duration = 10.seconds
  }
}
