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
@file:OptIn(
  ExperimentalKeliverNavKindApi::class,
  ExperimentalKeliverNavRetentionApi::class,
  ExperimentalKeliverHostFeaturesApi::class,
  RedwoodCodegenApi::class,
)

package dev.keliver.nav.testing

import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.snapshots.Snapshot
import dev.keliver.RedwoodCodegenApi
import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.KeliverHostFeatures
import dev.keliver.compose.LocalHostFeatures
import dev.keliver.compose.root.protocol.guest.KeliverComposeProtocolWidgetSystemFactory
import dev.keliver.nav.ExperimentalKeliverNavKindApi
import dev.keliver.nav.ExperimentalKeliverNavRetentionApi
import dev.keliver.nav.KeliverNavController
import dev.keliver.nav.KeliverNavEntryRetention
import dev.keliver.nav.KeliverNavHost
import dev.keliver.nav.KeliverNavKind
import dev.keliver.nav.KeliverNavKinds
import dev.keliver.nav.KeliverNavPrepare
import dev.keliver.nav.KeliverNavRetention
import dev.keliver.nav.core.CoreKeliverNavFrame
import dev.keliver.nav.rememberKeliverNavController
import dev.keliver.protocol.Change
import dev.keliver.protocol.guest.DefaultGuestProtocolAdapter
import dev.keliver.protocol.guest.ProtocolRedwoodComposition
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.ui.Cancellable
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.OnBackPressedDispatcher
import dev.keliver.ui.UiConfiguration
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent

/**
 * A guest with ONE kind on the stock core frame, driven by hand: the real guest Compose runtime and protocol (its changes
 * folded into a [GuestTree], nothing rendered), a retained container 2 as the host (so the kind is prepared, bound and
 * parked as on a device), a frame clock of its own, and time that is virtual (`advanceTimeBy` runs a coroutine's `delay`s).
 *
 * The app's screens are [fixtures]'s `home` (a route that is not the kind's, drawn as nothing: the test is about the kind)
 * and the kind; the app's capabilities are wrapped around both by `fixtures.provide`.
 */
internal class KindGuest<R : Any, A : R>(
  private val scope: TestScope,
  private val kind: KeliverNavKind<R, A>,
  fixtures: KindFixtures<R, A>,
  val log: KindCallLog,
) {
  private val clock = BroadcastFrameClock()
  private val job = Job()

  /** What the guest scope's handler (the one `StandardAppLifecycle` has) was told: an effect that threw, a capability that failed. */
  val uncaught = mutableListOf<Throwable>()
  private val handler = CoroutineExceptionHandler { _, e -> uncaught += e }
  private val guestScope = CoroutineScope(StandardTestDispatcher(scope.testScheduler) + clock + job + handler)

  /** The application's scope (a [KindEnvironment]'s): its own supervisor, so one job failing does not end the others. */
  private val appJob = SupervisorJob()
  private val appScope = CoroutineScope(StandardTestDispatcher(scope.testScheduler) + appJob + handler)

  /** The coroutines running in the app's scope now. */
  val appJobsAlive: Int get() = appJob.children.count { it.isActive }
  private var frameNanos = 0L

  private val adapter = DefaultGuestProtocolAdapter(hostVersion = hostRedwoodVersion, widgetSystemFactory = KeliverComposeProtocolWidgetSystemFactory)
  private val composition = ProtocolRedwoodComposition(
    scope = guestScope,
    guestAdapter = adapter,
    widgetVersion = UInt.MAX_VALUE,
    onBackPressedDispatcher = object : OnBackPressedDispatcher {
      override fun addCallback(onBackPressedCallback: OnBackPressedCallback): Cancellable = object : Cancellable {
        override fun cancel() = Unit
      }
    },
    saveableStateRegistry = null,
    uiConfigurations = MutableStateFlow(UiConfiguration()),
  )
  private val folder = TreeFolder()
  private lateinit var nav: KeliverNavController<R>
  private var prepareComposed = androidx.compose.runtime.mutableStateOf(false)

  /** Every batch of changes the guest sent, in order. */
  val batches = mutableListOf<List<Change>>()

  init {
    composition.setContent {
      nav = rememberKeliverNavController(fixtures.home)
      CompositionLocalProvider(
        LocalHostFeatures provides setOf(KeliverHostFeatures.NAV_RETAINED_CONTAINER_1, KeliverHostFeatures.NAV_RETAINED_CONTAINER_2),
      ) {
        fixtures.provide(KindEnvironment(log, appScope)) {
          // A route that is not the kind's draws nothing: the kind's routes never reach this lambda (the host emits their entry).
          val screen: @Composable (R) -> Unit = { }
          KeliverNavHost(nav, KeliverNavRetention(CoreKeliverNavFrame, 2), { KeliverNavEntryRetention.Retain }, KeliverNavKinds(kind), screen)
          if (prepareComposed.value) KeliverNavPrepare(nav, kind)
        }
      }
    }
    settle()
  }

  /** One guest frame, and the batch it produced folded into the tree. */
  fun frame() {
    Snapshot.sendApplyNotifications()
    scope.testScheduler.runCurrent()
    frameNanos += 16_666_667L
    clock.sendFrame(frameNanos)
    Snapshot.sendApplyNotifications()
    scope.testScheduler.runCurrent()
    val changes = adapter.takeChanges()
    if (changes.isNotEmpty()) {
      batches += changes
      folder.apply(changes)
    }
  }

  fun settle(frames: Int = 12) {
    repeat(frames) { frame() }
  }

  /** [frames] frames, each after [stepMillis] of virtual time: a `delay` loop that outlives its visit shows itself. */
  fun runFor(frames: Int, stepMillis: Long) {
    repeat(frames) {
      scope.testScheduler.advanceTimeBy(stepMillis)
      frame()
    }
  }

  /** `KeliverNavPrepare` is composed (the list screen, its data there). */
  fun prepare() {
    prepareComposed.value = true
    settle()
  }

  /** The tap on [route]: the controller navigates, the guest runs frames. */
  fun bind(route: R) {
    nav.navigate(route)
    settle()
  }

  /** Back. */
  fun pop() {
    check(nav.pop()) { "nothing to pop" }
    settle()
  }

  val tree: GuestTree get() = folder.snapshot()

  fun close() {
    composition.cancel()
    guestScope.cancel()
    appScope.cancel()
    job.cancel()
  }
}
