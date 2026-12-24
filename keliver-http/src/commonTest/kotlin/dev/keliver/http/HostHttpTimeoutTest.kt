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

package dev.keliver.http

import dev.keliver.capabilities.HOST_HTTP_MAX_BODY_BYTES
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.capabilities.withRequestTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout

/** How long a guest waits for an answer, on the test's clock. */
class HostHttpTimeoutTest {
  /** Answers after [takes], and counts the requests that were stopped before that. */
  private class Slow(private val takes: Duration) : HostHttpProvider {
    var stopped = 0

    override suspend fun execute(request: HttpRequest): HttpResponse {
      try {
        delay(takes)
      } catch (e: CancellationException) {
        stopped++
        throw e
      }
      return HttpResponse(200, "1")
    }
  }

  private suspend fun TestScope.timesOutAfter(limit: Duration, request: suspend () -> Unit) {
    val before = currentTime
    val failed = assertFailsWith<HostHttpFailed> { request() }
    assertEquals(HostHttpFailureKind.Timeout, failed.kind, failed.message)
    assertEquals("HostHttp timeout: the GET got no whole answer within $limit", failed.message)
    assertEquals(limit.inWholeMilliseconds, currentTime - before)
  }

  @Test fun aRequestWaitsSixtySecondsAndIsThenStopped() = runTest {
    val host = Slow(61.seconds)
    timesOutAfter(60.seconds) { KeliverHttp(host).get<Int>("/n") }
    timesOutAfter(60.seconds) { KeliverHttp(host).requestRaw(HttpRequest("GET", "/n")) }
    timesOutAfter(60.seconds) { host.asHostHttp().execute(HostHttpRequest("GET", "/n")) }
    assertEquals(3, host.stopped)
    assertEquals(1, KeliverHttp(Slow(59.seconds)).get<Int>("/n"))
  }

  @Test fun anAppMayGiveARequestLongerAndEachHasTheWholeOfIt() = runTest {
    val host = Slow(4.minutes)
    withRequestTimeout(5.minutes) {
      assertEquals(1, KeliverHttp(host).get<Int>("/n"))
      assertEquals(200, host.asHostHttp().execute(HostHttpRequest("GET", "/n")).status)
    }
    withRequestTimeout(Duration.INFINITE) { KeliverHttp(Slow(30.minutes)).get<Int>("/n") }
    assertEquals(0, host.stopped)
  }

  @Test fun orShorterAndTheInnermostCounts() = runTest {
    val host = Slow(61.seconds)
    withRequestTimeout(5.minutes) {
      withRequestTimeout(1.seconds) { timesOutAfter(1.seconds) { KeliverHttp(host).get<Int>("/n") } }
    }
  }

  @Test fun aHostsIdleLimitGrowsWithTheBodyUpToWhatAPhoneHoldsUnsent() {
    val limits = listOf(0, 32 * 1024, 1024 * 1024, 4 * 1024 * 1024, HOST_HTTP_MAX_BODY_BYTES).map { hostHttpIdleTimeout(it) }
    assertEquals(listOf(30.seconds, 31.seconds, 62.seconds, 158.seconds, 158.seconds), limits)
  }

  @Test fun aCallersOwnWithTimeoutEndsAsItsOwn() = runTest {
    val host = Slow(61.seconds)
    assertFailsWith<TimeoutCancellationException> { withTimeout(5.seconds) { KeliverHttp(host).get<Int>("/n") } }
    assertEquals(1, host.stopped)
  }
}
