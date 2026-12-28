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
package dev.keliver.compose

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The numbers the host sends the guest for its signals (NF5 B3b, docs/nf5-b2/DESIGN.md 3.4): `AppLifecycle.hostSignal(code)`.
 * One number each, so a new signal is a new number and not a new Zipline method.
 */
public object HostSignalCodes {
  /** A touch is down or a fling runs. */
  public const val INPUT_ACTIVE: Int = 1

  /** No touch is down and no fling runs. */
  public const val INPUT_IDLE: Int = 2

  /** The system warned about memory. Sent once per warning. */
  public const val MEMORY_PRESSURE: Int = 3

  /** The app is in front. */
  public const val IN_FRONT: Int = 4

  /** The app went to the background. */
  public const val IN_BACKGROUND: Int = 5
}

/**
 * Where a guest listens for the host's signals ([HostSignalCodes]): one per host session, provided as [LocalHostSignals]
 * to the whole UI by a Treehouse guest whose host declares [KeliverHostFeatures.HOST_SIGNALS_1].
 *
 * **The host sends only while someone listens.** [onWantedChanged] runs when the first listener arrives (true) and when the
 * last one leaves (false): the guest's lifecycle tells its host, which sends nothing while it is false. A guest that
 * listens to nothing therefore costs the host nothing and receives nothing.
 */
@ExperimentalKeliverHostFeaturesApi
public class HostSignalHub(private val onWantedChanged: (Boolean) -> Unit = {}) {
  /**
   * What a guest does with each signal; called on the guest's main thread, idempotent, may repeat. Each does nothing by default:
   * a listener has only those it needs, and a signal added later does not break it.
   */
  public interface Listener {
    public fun userInputActive(active: Boolean) {}

    public fun memoryPressure() {}

    public fun appInFront(inFront: Boolean) {}
  }

  private val listeners = mutableListOf<Listener>()

  /** True while at least one listener is registered. */
  public val wanted: Boolean get() = listeners.isNotEmpty()

  /** Registers [listener] until the returned handle is closed (closing twice is harmless). */
  public fun listen(listener: Listener): AutoCloseable {
    val wasWanted = wanted
    listeners += listener
    if (!wasWanted) onWantedChanged(true)
    var open = true
    return AutoCloseable {
      if (!open) return@AutoCloseable
      open = false
      listeners.remove(listener)
      if (!wanted) onWantedChanged(false)
    }
  }

  /** The host's signal [code] ([HostSignalCodes]) reaches every listener. An unknown code is ignored (a newer host). */
  public fun dispatch(code: Int) {
    for (listener in listeners.toList()) {
      when (code) {
        HostSignalCodes.INPUT_ACTIVE -> listener.userInputActive(true)
        HostSignalCodes.INPUT_IDLE -> listener.userInputActive(false)
        HostSignalCodes.MEMORY_PRESSURE -> listener.memoryPressure()
        HostSignalCodes.IN_FRONT -> listener.appInFront(true)
        HostSignalCodes.IN_BACKGROUND -> listener.appInFront(false)
      }
    }
  }
}

/** The guest's [HostSignalHub], or null where the host does not send signals (any composition not bound to a host that declares the feature). */
@ExperimentalKeliverHostFeaturesApi
public val LocalHostSignals: ProvidableCompositionLocal<HostSignalHub?> = staticCompositionLocalOf { null }
