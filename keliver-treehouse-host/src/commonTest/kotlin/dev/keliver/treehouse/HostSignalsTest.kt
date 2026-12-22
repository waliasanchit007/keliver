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
package dev.keliver.treehouse

import dev.keliver.compose.ExperimentalKeliverHostFeaturesApi
import dev.keliver.compose.HostSignalCodes
import dev.keliver.protocol.RedwoodVersion
import dev.keliver.protocol.host.HostProtocol
import dev.keliver.protocol.host.hostRedwoodVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest

/**
 * NF5 B3b, the host half (docs/nf5-b2/DESIGN.md 3.4): what [HostSignals] sends, when, and to whom. Time is a [TestTimeSource];
 * nothing reads the real clock.
 */
@OptIn(ExperimentalKeliverHostFeaturesApi::class)
class HostSignalsTest {
  private val clock = TestTimeSource()

  /** What a guest receives, as the codes it gets. */
  private val received = mutableListOf<Int>()
  private val signals = HostSignals(clock)

  private fun attached(alive: () -> Boolean = { true }): AutoCloseable = signals.attach(HostSignals.Sink(alive) { received += it })

  @Test
  fun aTapIsTwoMessagesAndAFlingTwoWhateverTheFingersDoInBetween() {
    attached()
    // A tap: down, then a hundred moves (the observer reports "active" each time), then up.
    repeat(100) { signals.userInputActive(true) }
    signals.userInputActive(false)
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE, HostSignalCodes.INPUT_IDLE), received, "one for the down, one for the up")
    received.clear()
    // A fling: down, moves, the lift into a fling (still active), frames of fling (active), the end.
    repeat(60) { signals.userInputActive(true) }
    signals.userInputActive(true)
    repeat(120) { signals.userInputActive(true) }
    signals.userInputActive(false)
    repeat(5) { signals.userInputActive(false) }
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE, HostSignalCodes.INPUT_IDLE), received)
  }

  @Test
  fun severalContentsAreActiveWhileAnyOfThemIsAndIdleWhenTheLastIsNot() {
    attached()
    val a = Any()
    val b = Any()
    signals.userInputActive(a, true)
    signals.userInputActive(b, true)
    signals.userInputActive(a, false) // A's fling ended; B still flings
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE), received, "A's idle is not sent while B is active")
    signals.userInputActive(b, false)
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE, HostSignalCodes.INPUT_IDLE), received)
  }

  @Test
  fun aCodeSwapWithAFingerDownTellsTheNewGuestActiveAndAnEndedOneNothing() {
    val old = attached()
    signals.userInputActive(true)
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE), received)
    old.close() // the session is replaced
    received.clear()
    signals.userInputActive(false) // the finger lifts between the two sessions: nobody to tell
    signals.userInputActive(true) // and down again
    attached() // the new guest asks: it learns the state it missed
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE), received)
  }

  @Test
  fun theHeartbeatRepeatsActiveOnlyWhileActive() {
    attached()
    signals.refreshInputActive()
    assertEquals(emptyList(), received, "nothing while idle")
    signals.userInputActive(true)
    signals.refreshInputActive()
    signals.refreshInputActive()
    assertEquals(List(3) { HostSignalCodes.INPUT_ACTIVE }, received)
    signals.userInputActive(false)
    signals.refreshInputActive()
    assertEquals(HostSignalCodes.INPUT_IDLE, received.last())
    assertEquals(4, received.size)
  }

  @Test
  fun nothingIsSentWhileNoGuestWantsSignalsAndANewcomerLearnsTheNonDefaultState() {
    signals.userInputActive(true)
    signals.appInFront(false)
    signals.memoryPressure()
    assertEquals(emptyList(), received, "nobody asked")
    attached() // the guest asks now: what is not the default is replayed, the memory warning (an event) is not
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE, HostSignalCodes.IN_BACKGROUND), received)
  }

  @Test
  fun frontAndBackgroundAreSentOnChangeOnly() {
    attached()
    signals.appInFront(true) // already in front
    signals.appInFront(false)
    signals.appInFront(false)
    signals.appInFront(true)
    assertEquals(listOf(HostSignalCodes.IN_BACKGROUND, HostSignalCodes.IN_FRONT), received)
  }

  @Test
  fun iosSendsOneMessagePerMemoryWarning() {
    attached()
    signals.memoryPressure()
    signals.memoryPressure()
    assertEquals(listOf(HostSignalCodes.MEMORY_PRESSURE, HostSignalCodes.MEMORY_PRESSURE), received)
  }

  @Test
  fun androidBelow34SendsRunningLowRunningCriticalAndTheCachedProcessLevels() {
    attached()
    for (level in listOf(5, 10, 15, 20, 40, 60, 80)) signals.onTrimMemory(level)
    // RUNNING_MODERATE (5) is not a warning yet, UI_HIDDEN (20) only says the UI is hidden (the front/background signal tells that).
    assertEquals(List(5) { HostSignalCodes.MEMORY_PRESSURE }, received, "10, 15, 40, 60 and 80")
  }

  @Test
  fun android34ReadsLowMemoryWhenTheFingerGoesUpAtMostOncePerTenSeconds() {
    var reads = 0
    var low = false
    signals.lowMemoryReader = {
      reads++
      low
    }
    attached()
    signals.userInputActive(true)
    low = true
    signals.userInputActive(false)
    assertEquals(1, reads, "read when the finger went up")
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE, HostSignalCodes.INPUT_IDLE, HostSignalCodes.MEMORY_PRESSURE), received)

    clock += 9.seconds
    signals.userInputActive(true)
    signals.userInputActive(false)
    assertEquals(1, reads, "9 s later: not read again")
    clock += 1.seconds
    signals.userInputActive(true)
    low = false
    signals.userInputActive(false)
    assertEquals(2, reads, "10 s after the first read: read again (not low now: no warning)")
    assertEquals(1, received.count { it == HostSignalCodes.MEMORY_PRESSURE })
  }

  @Test
  fun android34DoesNotReadLowMemoryWhenNoGuestWantsSignals() {
    var reads = 0
    signals.lowMemoryReader = {
      reads++
      true
    }
    signals.userInputActive(true)
    signals.userInputActive(false)
    assertEquals(0, reads, "nobody wants it: the system is not asked")
  }

  @Test
  fun aSessionThatIsGoneIsDropped() {
    var alive = true
    attached { alive }
    signals.memoryPressure()
    alive = false
    signals.memoryPressure()
    assertEquals(1, received.size)
    assertTrue(!signals.wanted, "its sink was removed")
  }

  @Test
  fun closingTheHandleStopsTheSignals() {
    val handle = attached()
    signals.userInputActive(true)
    handle.close()
    signals.userInputActive(false)
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE), received)
  }

  // --- Over the host's service: the guest asks, and only then does anything go ---

  private class RecordingLifecycle : AppLifecycle {
    val signals = mutableListOf<Int>()
    override val guestProtocolVersion: RedwoodVersion get() = hostRedwoodVersion

    override fun start(host: AppLifecycle.Host) {}

    override fun sendFrame(timeNanos: Long) {}

    override fun hostSignal(code: Int) {
      signals += code
    }
  }

  private class NoFrames : FrameClock {
    override fun requestFrame(appLifecycle: AppLifecycle) {}

    override fun close() {}
  }

  private class Session(dispatchers: TreehouseDispatchers, appScope: CoroutineScope) : CodeSession<FakeAppService>(dispatchers, FakeEventPublisher(), appScope, FakeAppService("app", EventLog())) {
    override val hostProtocol: HostProtocol get() = error("not used")
    override val guestProtocolVersion: RedwoodVersion get() = hostRedwoodVersion

    override fun ziplineStart() {}

    override fun ziplineStop() {}

    override fun newServiceScope(): ServiceScope<FakeAppService> = error("not used")
  }

  private fun TestScope.host(guest: RecordingLifecycle, hostSignals: HostSignals?): Pair<RealAppLifecycleHost, Session> {
    val session = Session(FakeDispatchers(this), backgroundScope) // ends with the test body
    val host = RealAppLifecycleHost(guest, NoFrames(), FakeEventPublisher(), session, emptySet(), hostSignals)
    return host to session
  }

  @Test
  fun overTheHostServiceNothingGoesBeforeTheGuestAsksAndStopsWhenItStopsAsking() = runTest {
    val guest = RecordingLifecycle()
    val (host, _) = host(guest, signals)
    advanceUntilIdle() // whatever the host's start does has been done
    signals.userInputActive(true)
    advanceUntilIdle()
    signals.userInputActive(false)
    signals.memoryPressure()
    advanceUntilIdle()
    assertEquals(emptyList(), guest.signals, "the guest has not asked: not one call")

    host.hostSignalsWanted(true)
    advanceUntilIdle()
    assertEquals(emptyList(), guest.signals, "asked: the default state needs no replay")
    signals.userInputActive(true)
    signals.userInputActive(false)
    advanceUntilIdle()
    assertEquals(listOf(HostSignalCodes.INPUT_ACTIVE, HostSignalCodes.INPUT_IDLE), guest.signals)

    host.hostSignalsWanted(false)
    advanceUntilIdle()
    signals.userInputActive(true)
    signals.memoryPressure()
    advanceUntilIdle()
    assertEquals(2, guest.signals.size, "the guest stopped asking: nothing more")
  }

  @Test
  fun aHostWithoutSignalsIgnoresTheRequest() = runTest {
    val guest = RecordingLifecycle()
    val (host, _) = host(guest, hostSignals = null)
    host.hostSignalsWanted(true)
    advanceUntilIdle()
    assertEquals(emptyList(), guest.signals)
  }

  @Test
  fun aSessionThatStoppedSendsNothingAndIsForgotten() = runTest {
    val guest = RecordingLifecycle()
    val (host, session) = host(guest, signals)
    host.hostSignalsWanted(true)
    advanceUntilIdle()
    assertTrue(signals.wanted)
    session.scope.cancel()
    signals.memoryPressure()
    advanceUntilIdle()
    assertEquals(emptyList(), guest.signals)
    assertTrue(!signals.wanted, "the stopped session's sink is dropped at the next send")
  }
}
