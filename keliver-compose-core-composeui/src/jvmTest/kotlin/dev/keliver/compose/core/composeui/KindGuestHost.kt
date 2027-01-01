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
@file:OptIn(dev.keliver.RedwoodCodegenApi::class)

package dev.keliver.compose.core.composeui

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.compose.root.protocol.host.KeliverComposeHostProtocol
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Change
import dev.keliver.protocol.Event
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.guest.guestRedwoodVersion
import dev.keliver.protocol.host.HostProtocolAdapter
import dev.keliver.protocol.host.UiChange
import dev.keliver.protocol.host.UiEvent
import dev.keliver.protocol.host.UiEventSink
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import dev.keliver.widget.EventBatch
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * NF5 B2's guest on the core container: the real guest Compose runtime and protocol, JSON on the wire, the generated host
 * renderers (`guestOnHost`'s wiring), with a frame clock for the main composition ([mainClock]) and **one of its own for
 * every entry composition** ([entryClocks], in creation order), so a test forces any order between the recomposers'
 * changes: [pump] sends one clock's frame and applies the batch it produced, on its own.
 */
@OptIn(KeliverGeneratedApi::class)
internal class KindGuestHost(backDispatcher: OnBackPressedDispatcher? = null) {
  val mainClock = BroadcastFrameClock()
  val entryClocks = mutableListOf<BroadcastFrameClock>()
  private val job = Job()

  /** What the guest scope's handler (the one `StandardAppLifecycle` has) was told. */
  val uncaught = mutableListOf<Throwable>()
  private val handler = CoroutineExceptionHandler { _, e -> uncaught += e }
  private val scope = CoroutineScope(Dispatchers.Unconfined + mainClock + job + handler)
  private var frameNanos = 0L

  /** What `LocalKeliverNavEntryLoopContext` is given: a context with a frame clock of its own (and the guest scope's handler). */
  fun entryContext(): CoroutineContext {
    val clock = BroadcastFrameClock()
    entryClocks += clock
    return Dispatchers.Unconfined + clock + job + handler
  }

  private val guestAdapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory)
  private val composition = ProtocolRedwoodComposition(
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
  private val protocol = KeliverComposeHostProtocol.create(Json.Default, dev.keliver.protocol.host.ProtocolMismatchHandler.Throwing)

  /** The batches the guest produced, each as it was sent (a test reads what travelled, and that nothing travelled). */
  val batches = mutableListOf<List<Change>>()

  /**
   * What the host sent, one entry per Zipline task, each the events of the task in the order they were handled by the guest. A sink
   * that honours [EventBatch] (as `TreehouseAppContent`'s does) makes one task of what a batch holds, so a test reads whether the
   * reveal and the click shared one, and in which order. [pumps] counts the guest's frames, to say none ran inside a task.
   */
  val tasks = mutableListOf<List<Event>>()
  var pumps = 0
    private set

  private val sink = object : UiEventSink {
    override fun sendEvent(uiEvent: UiEvent) {
      if (EventBatch.take(this, uiEvent, ::deliver)) return
      deliver(listOf(uiEvent))
    }

    private fun deliver(events: List<Any>) {
      val protocol = events.map { (it as UiEvent).toProtocol() }
      tasks += protocol
      for (event in protocol) guestAdapter.sendEvent(event)
    }
  }

  private val hostAdapter = HostProtocolAdapter(
    guestVersion = guestRedwoodVersion,
    container = root,
    protocol = protocol,
    widgetSystem = coreWidgetSystem(null),
    eventSink = sink,
    leakDetector = LeakDetector.none(),
  )

  /** An event as the host would send it, straight to the guest's widget. */
  fun toGuest(event: Event) = guestAdapter.sendEvent(event)

  fun setContent(content: @Composable () -> Unit) {
    composition.setContent(content)
  }

  /** One frame of [clock], and the batch the guest then has, applied on the host; true if there was one. */
  fun pump(clock: BroadcastFrameClock = mainClock): Boolean {
    Snapshot.sendApplyNotifications()
    frameNanos += 16_666_667L
    pumps++
    clock.sendFrame(frameNanos)
    Snapshot.sendApplyNotifications()
    return emit()
  }

  /** The batch the guest has now, with no frame: after [setContent] it is a screen's first one, as `RedwoodZiplineTreehouseUi.start` sends it. */
  fun emit(): Boolean {
    val changes = guestAdapter.takeChanges()
    if (changes.isEmpty()) return false
    batches += changes
    val text = Json.encodeToString(ListSerializer(Change.serializer()), changes)
    val decoded = Json.decodeFromString(ListSerializer(Change.serializer()), text).mapNotNull { UiChange.fromProtocol(protocol, it) }
    hostAdapter.sendChanges(decoded)
    return true
  }

  /** Frames on every clock until nothing changes (at most [max] rounds). */
  fun settle(max: Int = 12) {
    repeat(max) {
      val any = pump(mainClock) or entryClocks.toList().map { pump(it) }.any { it }
      if (!any) return
    }
  }

  fun close() {
    composition.cancel()
    scope.cancel()
    job.cancel()
  }
}
