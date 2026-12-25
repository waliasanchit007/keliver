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
@file:OptIn(InternalKeliverGuestApi::class, ExperimentalCoroutinesApi::class)

package dev.keliver.http

import dev.keliver.capabilities.GuestHostFeatures
import dev.keliver.capabilities.HOST_HTTP_FEATURE_2
import dev.keliver.capabilities.HOST_HTTP_FEATURE_3
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.capabilities.InternalKeliverGuestApi
import dev.keliver.capabilities.withRequestProgress
import dev.keliver.capabilities.withRequestTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

/** `withRequestProgress` from the app's listener to the host's counter, on the test's clock. */
class HostHttpProgressTest {
  /**
   * A host of level 3: takes [exchange] as its HTTP client, counts what crosses the bridge, and keeps the listener so that a
   * test can go on calling it.
   */
  private class Counting(
    private val exchange: suspend (HttpProgressCounter) -> Unit = {},
  ) : HostHttpProvider {
    var plain = 0
    var withProgress = 0
    val crossed = mutableListOf<HttpProgress>()
    var closed = 0
    var guests: HostHttpProgressListener? = null

    override suspend fun execute(request: HttpRequest): HttpResponse {
      plain++
      return HttpResponse(200, "1")
    }

    override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener): HttpResponse {
      withProgress++
      guests = listener
      val bridge = object : HostHttpProgressListener {
        override fun onProgress(progress: HttpProgress) {
          assertEquals(0, closed, "nothing is called on a closed service")
          crossed += progress
          listener.onProgress(progress)
        }

        override fun close() {
          closed++
        }
      }
      return bridge.reporting { counter ->
        exchange(counter)
        HttpResponse(200, "1")
      }
    }
  }

  /** What the app was told: "up" or "down", the bytes and the total. */
  private val told = mutableListOf<String>()

  private suspend fun <T> listening(block: suspend () -> T): T = withRequestProgress(
    onUpload = { sent, total -> told += "up $sent of $total" },
    onDownload = { received, total -> told += "down $received of $total" },
  ) { block() }

  private fun hostHas(vararg features: String) {
    GuestHostFeatures.source = { setOf(*features) }
  }

  @AfterTest fun noHost() {
    GuestHostFeatures.source = null
    saidNoProgress = false
    saidNotStarted = false
  }

  @Test fun theAppHearsBothWaysAndTheAnswerComes() = runTest {
    hostHas(HOST_HTTP_FEATURE_2, HOST_HTTP_FEATURE_3)
    val host = Counting { counter ->
      counter.sent(0, 300)
      delay(1.seconds)
      counter.sent(200, 300)
      delay(1.seconds)
      counter.sent(300, 300)
      delay(1.seconds)
      counter.received(0, null)
      delay(1.seconds)
      counter.received(70, -1)
    }
    assertEquals(1, listening { KeliverHttp(host).get<Int>("/n") })
    assertEquals(listOf("up 0 of 300", "up 200 of 300", "up 300 of 300", "down 70 of null"), told)
    assertEquals(1, host.closed)
    assertEquals(1, listening { host.asHostHttp().execute(HostHttpRequest("GET", "/n")) }.body.toInt())
    assertEquals(2, host.withProgress)
    assertEquals(0, host.plain)
  }

  @Test fun aRequestThatDoesNotAskIsMadeAsBefore() = runTest {
    hostHas(HOST_HTTP_FEATURE_2, HOST_HTTP_FEATURE_3)
    val host = Counting()
    KeliverHttp(host).get<Int>("/n")
    // Neither does one whose block names no listener, inside one that does.
    listening { withRequestProgress { KeliverHttp(host).get<Int>("/n") } }
    assertEquals(2 to 0, host.plain to host.withProgress)
  }

  @Test fun anOlderHostMakesTheRequestAndTheGuestSaysSoOnce() = runTest {
    hostHas(HOST_HTTP_FEATURE_2)
    val host = Counting { it.sent(1, 1) }
    assertEquals(1, listening { KeliverHttp(host).get<Int>("/n") })
    assertTrue(saidNoProgress, "one line says that no progress will come")
    assertEquals(1, listening { KeliverHttp(host).get<Int>("/n") })
    assertEquals(2 to 0, host.plain to host.withProgress)
    assertEquals(emptyList(), told)
  }

  /** Before the host has started the app nothing is known of it, and a call it may not have would fail the request. */
  @Test fun aHostNotKnownYetIsTakenForAnOlderOne() = runTest {
    GuestHostFeatures.source = { null }
    val host = Counting()
    listening { KeliverHttp(host).get<Int>("/n") }
    assertEquals(1 to 0, host.plain to host.withProgress)
    assertTrue(saidNotStarted)
    assertFalse(saidNoProgress, "the line about an older host is not used up")
    // The host has started, and it is an older one: now that is said.
    hostHas(HOST_HTTP_FEATURE_2)
    listening { KeliverHttp(host).get<Int>("/n") }
    assertTrue(saidNoProgress)
  }

  /** A provider with no word on progress, as an app's own host or a test's fake: the call's own body does the request. */
  @Test fun aProviderThatCannotCountStillAnswersAndClosesTheListener() = runTest {
    var closed = 0
    val provider = object : HostHttpProvider {
      override suspend fun execute(request: HttpRequest) = HttpResponse(200, "1")
    }
    val listener = object : HostHttpProgressListener {
      override fun onProgress(progress: HttpProgress) = error("nothing was counted")
      override fun close() {
        closed++
      }
    }
    assertEquals(200, provider.executeWithProgress(HttpRequest("GET", "/n"), listener).status)
    assertEquals(1, closed)
    assertEquals(1, listening { KeliverHttp(provider).get<Int>("/n") })
    assertEquals(emptyList(), told)
  }

  @Test fun tenReportsASecondAtMostTheNewestWinsAndTheLastIsTheTotal() = runTest {
    val times = mutableListOf<Long>()
    val clock = this
    val host = Counting { counter ->
      // 2 s of a transfer that moves every 5 ms.
      repeat(400) { at ->
        counter.sent(at * 10L, 4000)
        delay(5.milliseconds)
      }
      counter.sent(4000, 4000)
    }
    withRequestProgress(onUpload = { sent, _ ->
      told += "$sent"
      times += clock.currentTime
    }) { KeliverHttp(host).get<Int>("/n") }
    val counts = told.map { it.toLong() }
    assertEquals(counts.sorted().distinct(), counts, "in order, none twice")
    assertEquals(4000, counts.last())
    assertTrue(host.crossed.size in 19..22, "${host.crossed.size} reports in 2 s")
    assertTrue(times.dropLast(1).zipWithNext().all { (a, b) -> b - a >= 100 }, "$times")
    // The newest at the time: 200 bytes for each 100 ms, not the next of a queue.
    assertTrue(counts.dropLast(1).zipWithNext().all { (a, b) -> b - a >= 190 }, "$counts")
  }

  @Test fun aBodyThatIsSentAgainStartsAgain() = runTest {
    val host = Counting { counter ->
      for (sent in listOf(0L, 90L, 0L, 100L)) {
        counter.sent(sent, 100)
        delay(1.seconds)
      }
    }
    listening { KeliverHttp(host).get<Int>("/n") }
    assertEquals(listOf("up 0 of 100", "up 90 of 100", "up 0 of 100", "up 100 of 100"), told)
  }

  @Test fun aListenerThatThrowsDoesNotFailTheRequest() = runTest {
    val host = Counting { counter ->
      counter.sent(1, 2)
      delay(1.seconds)
      counter.sent(2, 2)
      delay(1.seconds)
      counter.received(5, 5)
    }
    val answer = withRequestProgress(
      onUpload = { _, _ -> error("the app's mistake") },
      onDownload = { received, _ -> told += "$received" },
    ) { KeliverHttp(host).get<Int>("/n") }
    assertEquals(1, answer)
    assertEquals(3, host.crossed.size)
    assertEquals(listOf("5"), told)
  }

  /** The bridge itself may fail a report, when the guest is closing: the transfer goes on. */
  @Test fun aListenerThatCannotBeReachedIsNotCalledAgain() = runTest {
    var calls = 0
    val listener = object : HostHttpProgressListener {
      override fun onProgress(progress: HttpProgress) {
        calls++
        error("the guest is gone")
      }
      override fun close() = error("the guest is gone")
    }
    val answer = listener.reporting { counter ->
      counter.sent(1, 2)
      delay(1.seconds)
      counter.sent(2, 2)
      HttpResponse(200, "1")
    }
    assertEquals(200 to 1, answer.status to calls)
  }

  @Test fun aFailureClosesTheListenerAndTellsNothingMore() = runTest {
    val host = Counting { counter ->
      counter.sent(1, 2)
      delay(10.milliseconds)
      counter.sent(2, 2)
      throw HostHttpFailed(HostHttpFailureKind.Offline, "no network")
    }
    val failed = assertFailsWith<HostHttpFailed> { listening { KeliverHttp(host).get<Int>("/n") } }
    assertEquals(HostHttpFailureKind.Offline, failed.kind)
    nothingComesAfterwards(host, listOf("up 1 of 2"))
  }

  @Test fun aCancelStopsTheTransferAndClosesTheListener() = runTest {
    var moved = 0L
    val host = Counting { counter ->
      while (true) {
        counter.sent(moved++, null)
        delay(1.seconds)
      }
    }
    val request = launch { listening { KeliverHttp(host).get<Int>("/n") } }
    advanceTimeBy(1.5.seconds)
    request.cancel()
    runCurrent()
    assertTrue(request.isCompleted)
    nothingComesAfterwards(host, listOf("up 1 of null"))
    assertEquals(2, moved)
  }

  @Test fun aTimeoutStopsTheTransferAndClosesTheListener() = runTest {
    val host = Counting { counter ->
      counter.sent(1, 2)
      delay(1.seconds)
      counter.sent(2, 2)
      delay(100.seconds)
    }
    val failed = assertFailsWith<HostHttpFailed> {
      withRequestTimeout(5.seconds) { listening { KeliverHttp(host).get<Int>("/n") } }
    }
    assertEquals(HostHttpFailureKind.Timeout, failed.kind)
    nothingComesAfterwards(host, listOf("up 1 of 2", "up 2 of 2"))
  }

  /** The service was closed once, and a report that is still under way when the request ends does not reach the app. */
  private fun TestScope.nothingComesAfterwards(host: Counting, heard: List<String>) {
    assertEquals(1, host.closed)
    assertEquals(heard, told)
    host.guests!!.onProgress(HttpProgress(sent = 99, received = 99))
    advanceTimeBy(10.seconds)
    assertEquals(heard, told)
  }
}
