/*
 * Copyright (C) 2027 Keliver contributors.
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

import app.cash.zipline.ZiplineApiMismatchException
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.protocol.host.hostRedwoodVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/** Which guest the host asks for a file of the bundle, and what it does while there is none (docs/COMPOSE_GENERATOR_DESIGN.md §61). */
class GuestFilesTest {
  private val guestFiles = GuestFiles()

  @Test
  fun theRunningGuestAnswersAndAFileItDoesNotHaveIsNull() = runTest {
    val session = session()
    guestFiles.started(session, guest { if (it == "aa") "the file" else null })
    assertEquals("the file", guestFiles.read("aa"))
    assertNull(guestFiles.read("bb"))
  }

  @Test
  fun aQuestionAskedBeforeTheCodeRunsWaitsForIt() = runTest {
    val answer = async { guestFiles.read("aa") }
    advanceUntilIdle()
    assertTrue(answer.isActive, "no guest yet")
    guestFiles.started(session(), guest { "the file" })
    assertEquals("the file", answer.await())
  }

  @Test
  fun aGuestThatEndsBeforeItAnswersLeavesTheQuestionToTheNextOne() = runTest {
    val first = session()
    var askedTheFirst = 0
    guestFiles.started(
      first,
      guest {
        askedTheFirst++
        "from the first"
      },
    )
    first.stop() // Before the question: its scope ends, and no answer can come.
    advanceUntilIdle()
    val answer = async { guestFiles.read("aa") }
    advanceUntilIdle()
    assertTrue(answer.isActive, "asked once, not in a loop, and waiting for the next guest")
    guestFiles.started(session(), guest { "from the second" })
    assertEquals("from the second", answer.await())
    assertEquals(0, askedTheFirst)
  }

  @Test
  fun aGuestOlderThanTheQuestionHasNoFiles() = runTest {
    guestFiles.started(session(), guest { throw ZiplineApiMismatchException("no such method (incompatible API versions?)") })
    assertNull(guestFiles.read("aa"))
  }

  @Test
  fun aStoppedGuestIsNotAskedAndOneThatStopsLateDoesNotTakeTheNextOneAway() = runTest {
    val first = session()
    val second = session()
    guestFiles.started(first, guest { "from the first" })
    guestFiles.started(second, guest { "from the second" })
    guestFiles.stopped(first)
    assertEquals("from the second", guestFiles.read("aa"))
    guestFiles.stopped(second)
    val answer = async { guestFiles.read("aa") }
    advanceUntilIdle()
    assertTrue(answer.isActive)
    answer.cancel()
  }

  @Test
  fun aGuestThatFailsHereFailsAsInAnyOtherCall() = runTest {
    val session = session()
    guestFiles.started(session, guest { error("the guest's own failure") })
    val answer = async { guestFiles.read("aa") }
    advanceUntilIdle()
    assertEquals(listOf<String?>("the guest's own failure"), session.failures.toList())
    assertTrue(session.ended, "as after any failure in the guest")
    assertTrue(answer.isActive, "the next code load can still answer")
    answer.cancel()
  }

  private fun guest(file: (String) -> String?) = object : AppLifecycle {
    override val guestProtocolVersion: RedwoodVersion get() = hostRedwoodVersion

    override fun start(host: AppLifecycle.Host) {}

    override fun sendFrame(timeNanos: Long) {}

    override fun bundledFile(sha256: String): String? = file(sha256)
  }

  private fun TestScope.session() = Session(FakeDispatchers(this), backgroundScope)

  private class Session(
    dispatchers: TreehouseDispatchers,
    appScope: CoroutineScope,
    val failures: MutableList<String?> = mutableListOf(),
  ) : CodeSession<FakeAppService>(dispatchers, Failures(failures), appScope, FakeAppService("app", EventLog())) {
    var ended = false

    override val hostProtocol: HostProtocol get() = error("not used")
    override val guestProtocolVersion: RedwoodVersion get() = hostRedwoodVersion

    override fun ziplineStart() {}

    override fun ziplineStop() {
      ended = true
    }

    override fun newServiceScope(): ServiceScope<FakeAppService> = error("not used")
  }

  private class Failures(private val messages: MutableList<String?>) : EventPublisher by FakeEventPublisher() {
    override fun onUncaughtException(exception: Throwable) {
      messages += exception.message
    }
  }
}
