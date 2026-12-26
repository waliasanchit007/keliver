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
@file:OptIn(KeliverGuestStateApi::class, ExperimentalCoroutinesApi::class, dev.keliver.leaks.RedwoodLeakApi::class)

package dev.keliver.treehouse

import app.cash.zipline.EventListener as ZiplineEventListener
import dev.keliver.Modifier
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.testing.WidgetValue
import dev.keliver.ui.UiConfiguration
import dev.keliver.widget.MutableListChildren
import dev.keliver.widget.SavedStateRegistry
import dev.keliver.widget.WidgetSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Treehouse's half of a guest's saved state: when the view's [GuestStateKeeper] is told, and what the guest gets and is asked. */
class GuestStateHostTest {
  private val log = mutableListOf<String>()

  /** What a guest throws when it is asked for its state. */
  private var snapshotFailure: Exception? = null

  @Test
  fun theGuestStartsWithWhatTheKeeperGivesAndAnswersWithWhatItHolds() = runTest {
    val host = Host(this)
    val view = View(Keeper(StateSnapshot("restored")))
    host.content.bind(view)
    assertEquals(emptyList(), log, "nothing before there is code")

    host.load("one")
    // Asked before the guest starts, and marked as started only once it has: a save in between keeps what it was given.
    assertEquals(listOf("starting one, started=false", "one starts with restored"), log)
    val guest = view.guestState.guest!!
    assertTrue(guest.started)
    val answer = guest.requestSnapshot()
    runCurrent()
    assertEquals("one's state", answer.await()?.content)
    host.close()
  }

  /** The keeper goes on without the state, so nothing else would learn of it: an engine can be lost by this call. */
  @Test
  fun aGuestThatFailsToSayWhatItHoldsIsAlsoToldToItsGuard() = runTest {
    val host = Host(this)
    val view = View(Keeper(null))
    host.content.bind(view)
    host.load("one")
    log.clear()
    snapshotFailure = NullPointerException()
    val answer = view.guestState.guest!!.requestSnapshot()
    runCurrent()
    assertEquals(listOf("one: caught $snapshotFailure"), log)
    assertFailsWith<NullPointerException> { answer.await() }
    host.close()
  }

  @Test
  fun codeThatIsThereAlreadyGivesTheStateAtTheBind() = runTest {
    val host = Host(this)
    host.load("one")
    host.content.bind(View(Keeper(StateSnapshot("restored"))))
    runCurrent()
    assertEquals(listOf("starting one, started=false", "one starts with restored"), log)
    host.close()
  }

  @Test
  fun newerCodeIsAnotherGuest() = runTest {
    val host = Host(this)
    host.content.bind(View(Keeper(null)))
    host.load("one")
    log.clear()
    host.load("two")
    assertEquals(listOf("stopped one", "starting two, started=false", "two starts with null"), log)
    log.clear()
    host.content.unbind()
    runCurrent()
    assertEquals(listOf("stopped two"), log)
    host.close()
  }

  @Test
  fun aPreloadedGuestCanBeAskedButNotGivenAState() = runTest {
    val host = Host(this)
    host.load("one")
    val view = View(Keeper(StateSnapshot("restored")))
    host.content.preload(view.onBackPressedDispatcher, view.uiConfiguration)
    runCurrent()
    log.clear()
    host.content.bind(view)
    runCurrent()
    val refused = "one: not restored: the content was preloaded: its guest had started before it had a view"
    assertEquals(listOf("starting one, started=true", refused), log)
    val answer = view.guestState.guest!!.requestSnapshot()
    runCurrent()
    assertEquals("one's state", answer.await()?.content)
    host.close()
  }

  private inner class Keeper(private val state: StateSnapshot?) : GuestStateKeeper {
    var guest: RunningGuest? = null

    override fun guestStarting(guest: RunningGuest): StateSnapshot? {
      this.guest = guest
      log += "starting ${guest.bundle?.sequence}, started=${guest.started}"
      return state
    }

    override fun guestStopped(guest: RunningGuest) {
      log += "stopped ${guest.bundle?.sequence}"
    }
  }

  private class View(override val guestState: Keeper) : TreehouseView<WidgetValue> {
    override val children = MutableListChildren<WidgetValue>()
    override val value: WidgetValue get() = error("unexpected call")
    override val widgetSystem = object : WidgetSystem<WidgetValue> {
      override fun apply(value: WidgetValue, element: Modifier.UnscopedElement) = Unit
    }
    override val dynamicContentWidgetFactory = FakeDynamicContentWidgetFactory()
    override val onBackPressedDispatcher = FakeOnBackPressedDispatcher(EventLog())
    override val uiConfiguration = MutableStateFlow(UiConfiguration())
    override val savedStateRegistry: SavedStateRegistry? = null
    override val readyForContent = true
    override var readyForContentChangeListener: TreehouseView.ReadyForContentChangeListener<WidgetValue>? = null
    override var saveCallback: TreehouseView.SaveCallback? = null
    override val stateSnapshotId = StateSnapshot.Id(null)
  }

  private inner class Host(private val scope: TestScope) {
    private val dispatchers = FakeDispatchers(
      ui = StandardTestDispatcher(scope.testScheduler),
      zipline = StandardTestDispatcher(scope.testScheduler),
    )
    private val appScope = CoroutineScope(dispatchers.ui)
    private val updates = MutableSharedFlow<CodeSession<GuestService>>()
    private val codeHost = object : CodeHost<GuestService>(dispatchers, appScope, EventListener.NONE, MemoryStateStore()) {
      override fun codeUpdatesFlow(eventListenerFactory: EventListener.Factory): Flow<CodeSession<GuestService>> = updates
    }
    val content = TreehouseAppContent(codeHost, dispatchers, { it.newUi() }, LeakDetector.none())

    init {
      codeHost.start()
      scope.runCurrent()
    }

    suspend fun load(name: String) {
      updates.emit(Session(name, dispatchers, appScope))
      scope.runCurrent()
    }

    fun close() {
      codeHost.stop()
      scope.runCurrent()
      appScope.cancel()
    }
  }

  private inner class Session(name: String, dispatchers: TreehouseDispatchers, appScope: CoroutineScope) : CodeSession<GuestService>(dispatchers, Publisher(name), appScope, GuestService(name)) {
    override val hostProtocol: HostProtocol get() = error("the guest sends no changes")
    override val guestProtocolVersion: RedwoodVersion get() = hostRedwoodVersion

    override fun ziplineStart() = Unit

    override fun ziplineStop() = Unit

    override fun newServiceScope() = object : ServiceScope<GuestService> {
      override fun apply(appService: GuestService) = appService

      override fun close() = Unit
    }
  }

  private inner class Publisher(private val name: String) : EventPublisher {
    override val ziplineEventListener = ZiplineEventListener.NONE
    override val widgetProtocolMismatchHandler = ProtocolMismatchHandler.Throwing
    override val guestBundle = GuestBundle(name, "digest of $name")

    override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = Unit

    override fun onUnknownEventNode(id: Id, tag: EventTag) = Unit

    override fun onUncaughtException(exception: Throwable) = throw exception

    override fun failureCaught(exception: Throwable) {
      log += "$name: caught $exception"
    }

    override fun guestStateNotRestored(reason: String) {
      log += "$name: not restored: $reason"
    }

    override fun close() = Unit
  }

  private inner class GuestService(private val name: String) : AppService {
    override val appLifecycle: AppLifecycle get() = error("unused")

    fun newUi(): ZiplineTreehouseUi = object : ZiplineTreehouseUi {
      override fun start(host: ZiplineTreehouseUi.Host) {
        log += "$name starts with ${host.stateSnapshot?.content}"
      }

      override fun snapshotState(): StateSnapshot {
        snapshotFailure?.let { throw it }
        return StateSnapshot("$name's state")
      }

      override fun sendEvent(event: Event) = Unit
    }
  }
}
