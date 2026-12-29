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
package dev.keliver.compose.core.composeui

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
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

/** A guest composition whose changes travel as JSON into generated host renderers. */
@OptIn(ExperimentalTestApi::class)
internal class GuestOnHost(
  private val guestAdapter: DefaultGuestProtocolAdapter,
  private val hostAdapter: HostProtocolAdapter<@Composable (Modifier) -> Unit>,
  private val protocol: KeliverComposeHostProtocol,
  val root: ScopedChildren,
  val clock: BroadcastFrameClock,
  private val cancel: () -> Unit = {},
  private val scope: CoroutineScope? = null,
  /** Production's root (`guestOnHost(productionRoot = true)`): the container Treehouse renders, which is not core's `ScopedChildren`. */
  val productionRoot: dev.keliver.widget.compose.ComposeWidgetChildren? = null,
) {
  private val json = Json
  val wire = mutableListOf<String>()

  /**
   * Cancels the guest's composition, so its Recomposer leaves the global list a later test's
   * `framesAsked()` counts (`RetainedHostBackTest`): call it when a test is done with its guest.
   */
  fun close() {
    cancel()
    scope?.cancel()
  }

  /** Widgets created on the host, by widget tag (offset tags for dependency schemas). */
  val created = mutableMapOf<Int, Int>()

  fun pump(frameTimeNanos: Long = 0L) {
    takeBatch(frameTimeNanos)?.let(::applyBatch)
  }

  /**
   * The guest's next frame and its batch, through the wire and decoded for the host, but not
   * applied: a benchmark times [applyBatch] (the host's part) alone. Null when there is no change.
   */
  fun takeBatch(frameTimeNanos: Long = 0L): List<UiChange>? {
    clock.sendFrame(frameTimeNanos)
    val changes = guestAdapter.takeChanges()
    if (changes.isEmpty()) return null
    val text = json.encodeToString(ListSerializer(Change.serializer()), changes)
    wire += text
    val decoded = json.decodeFromString(ListSerializer(Change.serializer()), text)
    decoded.filterIsInstance<dev.keliver.protocol.Create>().forEach { created[it.tag.value] = (created[it.tag.value] ?: 0) + 1 }
    return decoded.mapNotNull { UiChange.fromProtocol(protocol, it) }
  }

  /** Applies a batch on the host, as Redwood's host does: widgets made and set, outside composition. */
  fun applyBatch(batch: List<UiChange>) {
    hostAdapter.sendChanges(batch)
  }

  /** Applies [changes] no guest composed, as a faulty one could send them (HostLimitsTest). */
  fun applyRaw(changes: List<Change>) {
    applyBatch(changes.mapNotNull { UiChange.fromProtocol(protocol, it) })
  }

  fun clickFirst(test: androidx.compose.ui.test.ComposeUiTest) {
    // The card row is the one clickable inside the guest box.
    test.onAllNodes(
      androidx.compose.ui.test.hasClickAction() and
        androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("guest")),
    ).onFirst().performClick()
    test.waitForIdle()
  }
}

/**
 * The host's events on their way to the guest: every one is recorded in [sent]; while [hold] is
 * set they wait in a queue, as they wait on the guest's thread while it composes, until [release].
 * A newer report replaces a waiting one by the rule of Treehouse's own queue (`SupersedingEvents`, internal there): it takes
 * the newest waiting report with the same key off the queue and stands last, unless an event that is never replaced (a click) was
 * sent after that one.
 */
internal class EventTap {
  val sent = mutableListOf<dev.keliver.protocol.Event>()
  var hold = false
  private val held = mutableListOf<dev.keliver.protocol.host.UiEvent>()
  internal var deliver: (dev.keliver.protocol.Event) -> Unit = {}

  internal fun send(event: dev.keliver.protocol.host.UiEvent) {
    sent += event.toProtocol()
    if (hold) wait(event) else deliver(event.toProtocol())
  }

  private fun wait(event: dev.keliver.protocol.host.UiEvent) {
    val key = event.supersedeKey
    val at = if (key == null) -1 else held.indexOfLast { it.supersedeKey == key || it.supersedeKey == null }
    val merged = if (at >= 0 && held[at].supersedeKey != null) event.superseding(held[at]) else null
    if (merged != null) held.removeAt(at)
    held += merged ?: event
  }

  /** Delivers the oldest queued event, if any, and keeps holding. */
  fun releaseOne() {
    held.removeFirstOrNull()?.let { deliver(it.toProtocol()) }
  }

  /** How many events wait. */
  val queued: Int get() = held.size

  /** Delivers the queued events, in order, and stops holding. */
  fun release() {
    hold = false
    val queued = held.toList()
    held.clear()
    queued.forEach { deliver(it.toProtocol()) }
  }
}

/**
 * The core group's dependency tag in the generated root (keliver-compose-generator/root.json, recorded
 * in root.lock.json; HostCompatibilityTest checks it against the lock) times Redwood's
 * `MAX_MEMBER_TAG`: a core widget or modifier tag on the wire is this plus its lock tag.
 */
internal const val CORE_WIRE_OFFSET = 10 * 1_000_000

@OptIn(KeliverGeneratedApi::class)
internal fun guestOnHost(
  tap: EventTap? = null,
  backDispatcher: OnBackPressedDispatcher? = null,
  /** The guest's saved state (what the host app persists across process death); RemoteObjectTest saves and restores it. */
  saveableStateRegistry: androidx.compose.runtime.saveable.SaveableStateRegistry? = null,
  /** A deliberate host bug (CorpusTest's canary); null for the real renderers. */
  fault: HostFault? = null,
  /** The host's density as `UiConfiguration.density` carries it (MS4-51b slice 2b: a per-frame lambda converts `dp` at it). */
  density: Double = 1.0,
  /** The host's configurations (ThemeSnapshotTest changes the theme through it); the default carries [density] and never changes. */
  uiConfigurations: MutableStateFlow<UiConfiguration> = MutableStateFlow(UiConfiguration(density = density)),
  /** The container is a `ComposeWidgetChildren`, as in `TreehouseContent` and `CachedFrameContent`; render it with `host.productionRoot!!.Render()`. */
  productionRoot: Boolean = false,
  /** A container that is on screen already, with another guest's widgets: this guest takes their place in its first batch, as an update in place does. */
  into: dev.keliver.widget.compose.ComposeWidgetChildren? = null,
  /** The adapter's tree weight limit (StackLevelsIosTest lifts it to measure what a stack holds). */
  maxTreeWeight: Int = dev.keliver.protocol.host.TreeWeights.forStackBytes(null),
  content: @Composable () -> Unit,
): GuestOnHost {
  // Each guest starts with no measured viewports, as a new Zipline guest does: in one JVM every
  // test's lists would otherwise share them, and a list's first window would depend on test order.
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
    saveableStateRegistry = saveableStateRegistry,
    uiConfigurations = uiConfigurations,
  )
  val root = ScopedChildren()
  val production = into ?: if (productionRoot) dev.keliver.widget.compose.ComposeWidgetChildren() else null
  val protocol = KeliverComposeHostProtocol.create(Json.Default, dev.keliver.protocol.host.ProtocolMismatchHandler.Throwing)
  val hostAdapter = HostProtocolAdapter(
    guestVersion = guestRedwoodVersion,
    container = production ?: root,
    protocol = protocol,
    // The generated root alone: no legacy keliver-material system (MS4-01), core's renderers only.
    widgetSystem = coreWidgetSystem(fault),
    eventSink = { event -> tap?.send(event) ?: guestAdapter.sendEvent(event.toProtocol()) },
    leakDetector = LeakDetector.none(),
    maxTreeWeight = maxTreeWeight,
  )
  tap?.deliver = guestAdapter::sendEvent
  // A guest that throws while it composes (PerFrameTest's debug build) is cancelled here, as its caller never gets it to close:
  // a running Recomposer would stay in Recomposer.runningRecomposers, which later tests in the JVM read (RetainedHostBackTest).
  try {
    composition.setContent(content)
  } catch (t: Throwable) {
    composition.cancel()
    throw t
  }
  val host = GuestOnHost(guestAdapter, hostAdapter, protocol, root, clock, cancel = composition::cancel, scope = scope, productionRoot = production)
  try {
    // As `TreehouseAppContent` before a guest's first batch, in the same UI task.
    into?.let { it.remove(0, it.widgets.size) }
    host.pump()
  } catch (t: Throwable) {
    host.close()
    throw t
  }
  return host
}
