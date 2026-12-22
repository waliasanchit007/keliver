/*
 * Copyright (C) 2023 Square, Inc.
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
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.hostRedwoodVersion
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalKeliverHostFeaturesApi::class)
internal class RealAppLifecycleHost(
  private val appLifecycle: AppLifecycle,
  private val frameClock: FrameClock,
  private val eventPublisher: EventPublisher,
  private val codeSession: CodeSession<*>,
  private val features: Set<String> = emptySet(),
  private val hostSignals: HostSignals? = null,
) : AppLifecycle.Host {
  override val hostProtocolVersion get() = hostRedwoodVersion

  override val hostFeatures: List<String> get() = features.toList()

  /** This guest's registration with [hostSignals]; confined to the UI dispatcher. */
  private var signalsAttachment: AutoCloseable? = null

  /**
   * The guest says it wants signals (or no longer does). Called on the zipline dispatcher; the registration is made on the UI
   * dispatcher, where [HostSignals] lives, so a state replayed to a newcomer cannot race a change.
   */
  override fun hostSignalsWanted(wanted: Boolean) {
    val signals = hostSignals ?: return
    codeSession.scope.launch(codeSession.dispatchers.ui) {
      signalsAttachment?.close()
      signalsAttachment = null
      if (wanted) {
        signalsAttachment = signals.attach(
          HostSignals.Sink(
            alive = { codeSession.scope.isActive },
            send = { code -> codeSession.scope.launch(codeSession.dispatchers.zipline) { appLifecycle.hostSignal(code) } },
          ),
        )
      }
    }
  }

  override fun requestFrame() {
    frameClock.requestFrame(appLifecycle)
  }

  override fun onUnknownEvent(
    widgetTag: WidgetTag,
    tag: EventTag,
  ) {
    eventPublisher.onUnknownEvent(widgetTag, tag)
  }

  override fun onUnknownEventNode(
    id: Id,
    tag: EventTag,
  ) {
    eventPublisher.onUnknownEventNode(id, tag)
  }

  override fun handleUncaughtException(exception: Throwable) {
    codeSession.handleUncaughtException(exception)
  }

  override fun close() {
    frameClock.close()
  }
}
