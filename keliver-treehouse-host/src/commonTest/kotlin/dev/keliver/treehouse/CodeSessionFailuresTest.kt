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
@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.keliver.treehouse

import app.cash.zipline.EventListener as ZiplineEventListener
import dev.keliver.protocol.EventTag
import dev.keliver.protocol.Id
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.WidgetTag
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.protocol.host.ProtocolMismatchHandler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** Which failures of a session's coroutines are asked about at the guest's guard, which belongs to the Zipline thread. */
class CodeSessionFailuresTest {
  private val log = mutableListOf<String>()

  @Test
  fun theHostsOwnFailureOnTheUiThreadIsToldAsItIs() = failureOn({ it.ui }) {
    assertEquals(listOf("told: the host's"), log)
  }

  @Test
  fun aFailureOnTheGuestsThreadGoesToItsGuard() = failureOn({ it.zipline }) {
    assertEquals(listOf("guard: the host's", "told: the guard's"), log)
  }

  private fun failureOn(dispatcher: (TreehouseDispatchers) -> CoroutineDispatcher, assertions: () -> Unit) = runTest {
    val dispatchers = FakeDispatchers(ui = StandardTestDispatcher(testScheduler), zipline = StandardTestDispatcher(testScheduler))
    val appScope = CoroutineScope(SupervisorJob())
    val session = Session(dispatchers, appScope)
    session.scope.launch(dispatcher(dispatchers)) { throw NullPointerException("the host's") }
    runCurrent()
    assertions()
    appScope.cancel()
  }

  private inner class Session(dispatchers: TreehouseDispatchers, appScope: CoroutineScope) : CodeSession<AppService>(dispatchers, Publisher(), appScope, NoService) {
    override val hostProtocol: HostProtocol get() = error("unexpected call")
    override val guestProtocolVersion: RedwoodVersion get() = error("unexpected call")

    override fun ziplineStart() = Unit

    override fun ziplineStop() = Unit

    override fun newServiceScope(): ServiceScope<AppService> = error("unexpected call")
  }

  private object NoService : AppService {
    override val appLifecycle: AppLifecycle get() = error("unexpected call")
  }

  private inner class Publisher : EventPublisher {
    override val ziplineEventListener = ZiplineEventListener.NONE
    override val widgetProtocolMismatchHandler = ProtocolMismatchHandler.Throwing

    override fun onUnknownEvent(widgetTag: WidgetTag, tag: EventTag) = Unit

    override fun onUnknownEventNode(id: Id, tag: EventTag) = Unit

    override fun failureToTell(exception: Throwable): Throwable {
      log += "guard: ${exception.message}"
      return IllegalStateException("the guard's")
    }

    override fun onUncaughtException(exception: Throwable) {
      log += "told: ${exception.message}"
    }

    override fun close() = Unit
  }
}
