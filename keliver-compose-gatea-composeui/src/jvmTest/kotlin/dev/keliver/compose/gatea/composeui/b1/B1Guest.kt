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
package dev.keliver.compose.gatea.composeui.b1

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import dev.keliver.compose.foundation.lazy.LazyWindowSizing
import dev.keliver.compose.gatea.composeui.ScopedChildren
import dev.keliver.compose.gatea.protocol.guest.KeliverComposeGateAProtocolWidgetSystemFactory
import dev.keliver.compose.gatea.protocol.host.KeliverComposeGateAHostProtocol
import dev.keliver.compose.gatea.widget.KeliverComposeGateAWidgetSystem
import dev.keliver.compose.wire.KeliverGeneratedApi
import dev.keliver.leaks.LeakDetector
import dev.keliver.nf5.b1.TaskQueue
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * NF5 B1's guest on gate A's host: the real guest Compose runtime and protocol, JSON on the wire,
 * the generated host renderers. Unlike `guestOnHost`, the guest runs on one task queue ([tasks], the
 * Zipline thread) driven step by step, with TWO frame clocks: [clock] (the main composition's) and
 * [subClock] (entries' sub-compositions, when a test forces an order between the two recomposers'
 * changes). Host events reach the guest only as tasks ([post]), as Treehouse launches each event.
 */
@OptIn(KeliverGeneratedApi::class)
internal class B1Guest(
  widgetSystem: KeliverComposeGateAWidgetSystem<@Composable (Modifier) -> Unit>,
  backDispatcher: OnBackPressedDispatcher? = null,
) {
  val tasks = TaskQueue()
  val clock = BroadcastFrameClock()
  val subClock = BroadcastFrameClock()
  private val job = Job()
  private val scope = CoroutineScope(tasks + clock + job)

  /** Where an entry's recomposer loop runs: on [clock] by default, on [subClock] when [splitClocks]. */
  var splitClocks = false

  /**
   * NF5 B1 sections: every entry composition (an entry's chrome, each of its sections) gets a frame
   * clock of its own, in creation order ([clocks]), so a test can force any order between all the
   * recomposers' changes. Takes precedence over [splitClocks].
   */
  var clockPerComposition = false
  val clocks = mutableListOf<BroadcastFrameClock>()

  fun loopScope(): CoroutineScope {
    val frameClock = when {
      clockPerComposition -> BroadcastFrameClock().also { clocks += it }
      splitClocks -> subClock
      else -> clock
    }
    return CoroutineScope(tasks + frameClock + job)
  }

  val guestAdapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = KeliverComposeGateAProtocolWidgetSystemFactory)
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
  private val protocol = KeliverComposeGateAHostProtocol.create(Json.Default, dev.keliver.protocol.host.ProtocolMismatchHandler.Throwing)

  /** Events the host sent, in order (each a task on the guest's queue). */
  val events = mutableListOf<dev.keliver.protocol.Event>()

  /** Where the host's widgets' events go first (the B1 host's dispatch); by default straight to the guest. */
  var sink: (dev.keliver.protocol.Event) -> Unit = ::post

  val hostAdapter = HostProtocolAdapter(
    guestVersion = guestRedwoodVersion,
    container = root,
    protocol = protocol,
    widgetSystem = widgetSystem,
    eventSink = { event -> sink(event.toProtocol()) },
    leakDetector = LeakDetector.none(),
  )

  /** The host widget with protocol id [id], if any. */
  @OptIn(dev.keliver.protocol.KeliverFrameMarksApi::class)
  fun widgetOf(id: dev.keliver.protocol.Id): dev.keliver.widget.Widget<*>? =
    hostAdapter.widgetsUnder(dev.keliver.protocol.Id.Root).firstOrNull { it.id == id }?.widget

  /** The wire's batches, as JSON. */
  val wire = mutableListOf<String>()

  /** The wire's batches as the guest produced them (NF5 B1 sections: a test checks for structural changes). */
  val batches = mutableListOf<List<Change>>()
  private var frameNanos = 0L

  init {
    LazyWindowSizing.forgetMeasuredViewports()
  }

  fun setContent(content: @Composable () -> Unit) {
    composition.setContent(content)
  }

  /**
   * While true, what the host sends waits in an inbox instead of the guest's queue (the bridge's
   * latency: the guest keeps composing what it already had); [releaseInbox] delivers it in order.
   */
  var inboxPaused = false
  private val inbox = mutableListOf<Runnable>()

  private fun deliver(task: Runnable) {
    if (inboxPaused) inbox += task else tasks.dispatch(kotlin.coroutines.EmptyCoroutineContext, task)
  }

  fun releaseInbox() {
    inboxPaused = false
    inbox.forEach { tasks.dispatch(kotlin.coroutines.EmptyCoroutineContext, it) }
    inbox.clear()
  }

  /** What waits in the inbox is lost (a guest that never handles it), and the inbox reopens. */
  fun dropInbox() {
    inboxPaused = false
    inbox.clear()
  }

  /** One host event, as one task on the guest's thread (Treehouse launches each event on its own). */
  fun post(event: dev.keliver.protocol.Event) {
    events += event
    deliver(Runnable { guestAdapter.sendEvent(event) })
  }

  /** Host work for the guest as one task (a back the host passed to a guest callback). */
  fun postTask(block: () -> Unit) {
    deliver(Runnable { block() })
  }

  /** The guest's own work as one task (a test's action: a ticker, a trim), never through the inbox. */
  fun guestTask(block: () -> Unit) {
    tasks.dispatch(kotlin.coroutines.EmptyCoroutineContext, Runnable { block() })
  }

  /** Several host events in ONE task (`UiEventSink.sendEvents`, 3.2): nothing on the guest's thread runs between them. */
  fun postTogether(vararg events: dev.keliver.protocol.Event) {
    this.events += events
    deliver(Runnable { events.forEach(guestAdapter::sendEvent) })
  }

  /** Runs the guest's queued tasks (events, effects), with snapshot notifications between. */
  fun runTasks() {
    var rounds = 0
    while (true) {
      check(rounds++ < 1000) { "the guest did not settle" }
      Snapshot.sendApplyNotifications()
      if (tasks.isEmpty) break
      tasks.drain()
    }
  }

  /** One guest frame on [frameClock] (the main one by default), then its tasks. */
  fun frame(frameClock: BroadcastFrameClock = clock) {
    runTasks()
    frameNanos += 16_666_667L
    frameClock.sendFrame(frameNanos)
    runTasks()
  }

  /** The changes since the last batch, through the wire, decoded for the host; null when none. */
  fun takeBatch(): List<UiChange>? {
    val changes = guestAdapter.takeChanges()
    if (changes.isEmpty()) return null
    batches += changes
    val text = Json.encodeToString(ListSerializer(Change.serializer()), changes)
    wire += text
    return Json.decodeFromString(ListSerializer(Change.serializer()), text).mapNotNull { UiChange.fromProtocol(protocol, it) }
  }

  fun applyBatch(batch: List<UiChange>) {
    hostAdapter.sendChanges(batch)
  }

  /** A frame of [frameClock], and its batch applied on the host; true if there was one. */
  fun pump(frameClock: BroadcastFrameClock = clock): Boolean {
    frame(frameClock)
    val batch = takeBatch() ?: return false
    applyBatch(batch)
    return true
  }

  /** Frames on both clocks until nothing changes (at most [max] rounds). */
  fun settle(max: Int = 20) {
    repeat(max) {
      val a = pump(clock)
      val b = if (splitClocks) pump(subClock) else false
      val c = clocks.toList().map { pump(it) }.any { it }
      if (!a && !b && !c && tasks.isEmpty && !clock.hasAwaiters && !(splitClocks && subClock.hasAwaiters) && clocks.none { it.hasAwaiters }) return
    }
  }

  fun close() {
    composition.cancel()
    scope.cancel()
  }
}
