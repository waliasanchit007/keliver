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
@file:OptIn(ExperimentalCoroutinesApi::class, dev.keliver.leaks.RedwoodLeakApi::class)

package dev.keliver.treehouse

import app.cash.zipline.EventListener as ZiplineEventListener
import dev.keliver.leaks.LeakDetector
import dev.keliver.protocol.Event
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.protocol.host.ProtocolMismatchHandler
import dev.keliver.protocol.host.hostRedwoodVersion
import dev.keliver.ui.BackGestureEvent
import dev.keliver.ui.OnBackPressedCallback
import dev.keliver.ui.UiConfiguration
import kotlin.test.Test
import kotlin.test.assertEquals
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

/**
 * `keliver.backGesture@1`: what a guest that asks for the back gesture is told, through a real [TreehouseAppContent]. No 0.5.0 guest
 * asks; this is what a later bundle finds on a 0.5.0 host. Nothing runs on the guest's thread until [runCurrent], as when it is busy.
 */
class BackGestureHostTest {
  private val log = mutableListOf<String>()

  private fun event(progress: Float) = BackGestureEvent(progress, BackGestureEvent.EDGE_LEFT)

  @Test
  fun theGuestIsToldOfTheWholeGestureInOrder() = guest(asksForGestures = true) { callback, _ ->
    callback.handleOnBackStarted(event(0f))
    runCurrent()
    callback.handleOnBackProgressed(event(0.25f))
    runCurrent()
    callback.handleOnBackProgressed(event(0.5f))
    runCurrent()
    callback.handleOnBackPressed()
    runCurrent()
    assertEquals(listOf("started", "at 0.25", "at 0.5", "pressed"), log)
  }

  @Test
  fun aBusyGuestGetsTheNewestPlaceOnlyAndEachGesturesOwn() = guest(asksForGestures = true) { callback, _ ->
    callback.handleOnBackStarted(event(0f))
    for (i in 1..50) callback.handleOnBackProgressed(event(i / 100f))
    callback.handleOnBackCancelled()
    callback.handleOnBackStarted(event(0f))
    callback.handleOnBackProgressed(event(0.75f))
    callback.handleOnBackPressed()
    runCurrent()
    assertEquals(listOf("started", "at 0.5", "cancelled", "started", "at 0.75", "pressed"), log)
  }

  /** Every 0.5.0 guest, and every older one: the press alone, and nothing sent for the gesture. */
  @Test
  fun aGuestThatDidNotAskIsToldOfThePressOnly() = guest(asksForGestures = false) { callback, _ ->
    callback.handleOnBackStarted(event(0f))
    callback.handleOnBackProgressed(event(0.5f))
    callback.handleOnBackCancelled()
    callback.handleOnBackStarted(event(0f))
    callback.handleOnBackPressed()
    runCurrent()
    assertEquals(listOf("pressed"), log)
  }

  @Test
  fun aBackWithNoGestureIsThePressAlone() = guest(asksForGestures = true) { callback, _ ->
    callback.handleOnBackProgressed(event(0.5f))
    callback.handleOnBackCancelled()
    callback.handleOnBackPressed()
    runCurrent()
    assertEquals(listOf("pressed"), log)
  }

  /** Its service may be closed by then: a call to it would fail. */
  @Test
  fun aGuestThatTookItsCallbackBackHearsNoMoreOfTheGesture() = guest(asksForGestures = true) { callback, registration ->
    callback.handleOnBackStarted(event(0f))
    runCurrent()
    callback.handleOnBackProgressed(event(0.5f))
    registration.cancel()
    runCurrent()
    callback.handleOnBackCancelled()
    runCurrent()
    assertEquals(listOf("started"), log)
  }

  /** Runs [test] with the platform's callback for a guest that registered one, and the guest's registration. */
  private fun guest(
    asksForGestures: Boolean,
    test: TestScope.(callback: OnBackPressedCallback, registration: CancellableService) -> Unit,
  ) = runTest {
    lateinit var registration: CancellableService
    val ui = object : ZiplineTreehouseUi {
      override fun start(host: ZiplineTreehouseUi.Host) {
        registration = if (asksForGestures) host.addOnBackGestureCallback(callback) else host.addOnBackPressedCallback(callback)
      }

      override fun sendEvent(event: Event) = Unit
    }
    onAHost(ui) { test(it, registration) }
  }

  private val callback = object : OnBackGestureCallbackService {
    override val isEnabled = MutableStateFlow(true)

    override fun handleOnBackPressed() {
      log += "pressed"
    }

    override fun handleOnBackStarted(event: BackGestureEvent) {
      log += "started"
    }

    override fun handleOnBackProgressed(event: BackGestureEvent) {
      log += "at ${event.progress}"
    }

    override fun handleOnBackCancelled() {
      log += "cancelled"
    }
  }

}

/** Shows [ui] in a real [TreehouseAppContent] and runs [test] with the one back callback it registered with the platform. */
internal suspend fun TestScope.onAHost(ui: ZiplineTreehouseUi, test: suspend (callback: OnBackPressedCallback) -> Unit) {
  val platform = FakeOnBackPressedDispatcher(EventLog())
  val dispatchers = FakeDispatchers(ui = StandardTestDispatcher(testScheduler), zipline = StandardTestDispatcher(testScheduler))
  val appScope = CoroutineScope(dispatchers.ui)
  val updates = MutableSharedFlow<CodeSession<UiService>>()
  val codeHost = object : CodeHost<UiService>(dispatchers, appScope, EventListener.NONE, MemoryStateStore()) {
    override fun codeUpdatesFlow(eventListenerFactory: EventListener.Factory): Flow<CodeSession<UiService>> = updates
  }
  val content = TreehouseAppContent(codeHost, dispatchers, { it.ui }, LeakDetector.none())
  codeHost.start()
  runCurrent()
  content.preload(platform, MutableStateFlow(UiConfiguration()))
  updates.emit(Session(dispatchers, appScope, UiService(ui)))
  runCurrent()

  test(platform.callbacks.single())

  codeHost.stop()
  runCurrent()
  appScope.cancel()
}

private class UiService(val ui: ZiplineTreehouseUi) : AppService {
  override val appLifecycle: AppLifecycle get() = error("unused")
}

private class Session(
  dispatchers: TreehouseDispatchers,
  appScope: CoroutineScope,
  service: UiService,
) : CodeSession<UiService>(dispatchers, Publisher(), appScope, service) {
  override val hostProtocol: HostProtocol get() = error("the guest sends no changes")
  override val guestProtocolVersion: RedwoodVersion get() = hostRedwoodVersion

  override fun ziplineStart() = Unit

  override fun ziplineStop() = Unit

  override fun newServiceScope() = object : ServiceScope<UiService> {
    override fun apply(appService: UiService) = appService

    override fun close() = Unit
  }
}

private class Publisher : EventPublisher {
  override val ziplineEventListener = ZiplineEventListener.NONE
  override val widgetProtocolMismatchHandler = ProtocolMismatchHandler.Throwing

  override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = Unit

  override fun onUnknownEventNode(id: Id, tag: EventTag) = Unit

  override fun onUncaughtException(exception: Throwable) = throw exception

  override fun close() = Unit
}
