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
@file:OptIn(ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.treehouse

import app.cash.zipline.ZiplineApiMismatchException
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.HostSignalCodes
import dev.keliver.compose.HostSignalHub
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.serialization.json.Json

/** NF5 B3b, the guest's half of the host service: the request for signals, and what the guest does with them. */
class HostSignalsGuestTest {
  private class Host(private val mismatch: Boolean = false) : AppLifecycle.Host {
    val wanted = mutableListOf<Boolean>()
    override val hostProtocolVersion: RedwoodVersion get() = RedwoodVersion.Unknown
    override val hostFeatures: List<String> get() = emptyList()

    override fun requestFrame() {}

    override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = error("unexpected")

    override fun onUnknownEventNode(id: Id, tag: EventTag) = error("unexpected")

    override fun handleUncaughtException(exception: Throwable) = throw exception

    override fun hostSignalsWanted(wanted: Boolean) {
      if (mismatch) throw ZiplineApiMismatchException("incompatible API versions")
      this.wanted += wanted
    }
  }

  private fun lifecycle(host: Host): StandardAppLifecycle =
    StandardAppLifecycle(UnusedWidgetSystemFactory, Json, 1U).also { it.start(host) }

  private class Listener : HostSignalHub.Listener {
    val log = mutableListOf<String>()

    override fun userInputActive(active: Boolean) {
      log += "input $active"
    }

    override fun memoryPressure() {
      log += "memory"
    }

    override fun appInFront(inFront: Boolean) {
      log += "front $inFront"
    }
  }

  private val withFeature = setOf(KeliverHostFeatures.HOST_SIGNALS_1)

  @Test
  fun theHostIsAskedWhenTheFirstListenerArrivesAndWhenTheLastLeavesAndNotBefore() {
    val host = Host()
    val lifecycle = lifecycle(host)
    val hub = assertNotNull(lifecycle.hostSignalsFor(withFeature))
    assertEquals(emptyList(), host.wanted, "a guest that listens to nothing asks for nothing")
    val first = hub.listen(Listener())
    val second = hub.listen(Listener())
    assertEquals(listOf(true), host.wanted, "once, for the first")
    first.close()
    assertEquals(listOf(true), host.wanted, "one is still listening")
    second.close()
    second.close() // closing twice is harmless
    assertEquals(listOf(true, false), host.wanted)
  }

  @Test
  fun theHostsSignalsReachTheListenersByTheirCodes() {
    val lifecycle = lifecycle(Host())
    val hub = assertNotNull(lifecycle.hostSignalsFor(withFeature))
    val listener = Listener()
    hub.listen(listener)
    lifecycle.hostSignal(HostSignalCodes.INPUT_ACTIVE)
    lifecycle.hostSignal(HostSignalCodes.INPUT_IDLE)
    lifecycle.hostSignal(HostSignalCodes.MEMORY_PRESSURE)
    lifecycle.hostSignal(HostSignalCodes.IN_BACKGROUND)
    lifecycle.hostSignal(HostSignalCodes.IN_FRONT)
    lifecycle.hostSignal(99) // a newer host's code: ignored
    assertEquals(listOf("input true", "input false", "memory", "front false", "front true"), listener.log)
  }

  @Test
  fun aHostWithoutTheFeatureGivesTheGuestNoHubAndIsNeverAsked() {
    val host = Host()
    val lifecycle = lifecycle(host)
    assertNull(lifecycle.hostSignalsFor(emptySet()))
    assertEquals(emptyList(), host.wanted)
  }

  @Test
  fun aHostThatCannotTakeTheRequestIsReadAsNoSignals() {
    val lifecycle = lifecycle(Host(mismatch = true))
    val reports = mutableListOf<String>()
    lifecycle.report = { reports += it }
    val hub = assertNotNull(lifecycle.hostSignalsFor(withFeature))
    hub.listen(Listener()) // the mismatch is expected and silent: nothing stops
    assertEquals(emptyList(), reports)
  }
}
