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
@file:OptIn(RedwoodCodegenApi::class)

package dev.keliver.compose.bench

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.bench.b1.coreRootSystem
import dev.keliver.compose.core.composeui.ScopedChildren
import dev.keliver.compose.foundation.lazy.LazyWindowSizing
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.UiChange
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/*
 * The benchmarks' guest on the core group's host: `GuestOnHost`, `EventTap` and `guestOnHost` of
 * keliver-compose-core-composeui's sameSourceTest (GuestHost.kt), cut to what CachedFrameReplayBenchmark and
 * RetainedBackFrameBenchmark use (no fault injection, saved state, density or production root).
 */

/** A guest composition whose changes travel as JSON into the generated host renderers. */
internal class GuestOnHost(
  private val guestAdapter: DefaultGuestProtocolAdapter,
  private val hostAdapter: HostProtocolAdapter<@Composable (Modifier) -> Unit>,
  private val protocol: KeliverComposeHostProtocol,
  val root: ScopedChildren,
  val clock: BroadcastFrameClock,
  private val cancel: () -> Unit = {},
  private val scope: CoroutineScope? = null,
) {
  private val json = Json
  val wire = mutableListOf<String>()

  /** Cancels the guest's composition, so its Recomposer leaves the global list: call it when a test is done with its guest. */
  fun close() {
    cancel()
    scope?.cancel()
  }

  fun pump(frameTimeNanos: Long = 0L) {
    takeBatch(frameTimeNanos)?.let(::applyBatch)
  }

  /** The guest's next frame and its batch, through the wire and decoded for the host, but not applied. Null when there is no change. */
  fun takeBatch(frameTimeNanos: Long = 0L): List<UiChange>? {
    clock.sendFrame(frameTimeNanos)
    val changes = guestAdapter.takeChanges()
    if (changes.isEmpty()) return null
    val text = json.encodeToString(ListSerializer(Change.serializer()), changes)
    wire += text
    val decoded = json.decodeFromString(ListSerializer(Change.serializer()), text)
    return decoded.mapNotNull { UiChange.fromProtocol(protocol, it) }
  }

  /** Applies a batch on the host, as Redwood's host does: widgets made and set, outside composition. */
  fun applyBatch(batch: List<UiChange>) {
    hostAdapter.sendChanges(batch)
  }
}

/**
 * The host's events on their way to the guest: every one is recorded in [sent]; while [hold] is
 * set they wait in a queue, as they wait on the guest's thread while it composes, until [release].
 */
internal class EventTap {
  val sent = mutableListOf<dev.keliver.protocol.Event>()
  var hold = false
  private val held = mutableListOf<dev.keliver.protocol.Event>()
  internal var deliver: (dev.keliver.protocol.Event) -> Unit = {}

  internal fun send(event: dev.keliver.protocol.Event) {
    sent += event
    if (hold) held += event else deliver(event)
  }

  /** Delivers the queued events, in order, and stops holding. */
  fun release() {
    hold = false
    val queued = held.toList()
    held.clear()
    queued.forEach(deliver)
  }
}

@OptIn(KeliverGeneratedApi::class)
internal fun guestOnHost(
  tap: EventTap? = null,
  backDispatcher: OnBackPressedDispatcher? = null,
  content: @Composable () -> Unit,
): GuestOnHost {
  // Each guest starts with no measured viewports, as a new Zipline guest does.
  LazyWindowSizing.forgetMeasuredViewports()
  val guestAdapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory)
  val clock = BroadcastFrameClock()
  val scope = CoroutineScope(Dispatchers.Unconfined + clock)
  val composition = ProtocolRedwoodComposition(
    scope = scope,
    guestAdapter = guestAdapter,
    widgetVersion = UInt.MAX_VALUE,
    onBackPressedDispatcher = backDispatcher ?: object : OnBackPressedDispatcher {
      override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable = object : Cancellable {
        override fun cancel() = Unit
      }
    },
    saveableStateRegistry = null,
    uiConfigurations = MutableStateFlow(UiConfiguration()),
  )
  val root = ScopedChildren()
  val protocol = KeliverComposeHostProtocol.create(Json.Default, dev.keliver.protocol.host.ProtocolMismatchHandler.Throwing)
  val hostAdapter = HostProtocolAdapter(
    guestVersion = guestRedwoodVersion,
    container = root,
    protocol = protocol,
    widgetSystem = coreRootSystem(),
    eventSink = { event -> tap?.send(event.toProtocol()) ?: guestAdapter.sendEvent(event.toProtocol()) },
    leakDetector = LeakDetector.none(),
  )
  tap?.deliver = guestAdapter::sendEvent
  // A guest that throws while it composes is cancelled here, as its caller never gets it to close.
  try {
    composition.setContent(content)
  } catch (t: Throwable) {
    composition.cancel()
    throw t
  }
  val host = GuestOnHost(guestAdapter, hostAdapter, protocol, root, clock, cancel = composition::cancel, scope = scope)
  try {
    host.pump()
  } catch (t: Throwable) {
    host.close()
    throw t
  }
  return host
}
