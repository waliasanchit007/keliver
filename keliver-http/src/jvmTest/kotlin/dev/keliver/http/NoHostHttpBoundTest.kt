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
package dev.keliver.http

import app.cash.zipline.EngineApi
import app.cash.zipline.Zipline
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking

/**
 * A request through a real Zipline to a service nobody bound: its own words and its own exception, which [sendChecked] reads. The
 * JavaScript side is a mirror that sends every call back, so the one Zipline is both the guest and the host.
 */
@OptIn(EngineApi::class)
class NoHostHttpBoundTest {
  private class Provider : HostHttpProvider {
    override suspend fun execute(request: HttpRequest): HttpResponse = HttpResponse(200, "[]")
  }

  private fun withMirror(block: suspend (Zipline) -> Unit) {
    val dispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    try {
      runBlocking(dispatcher) {
        val zipline = Zipline.create(dispatcher)
        try {
          zipline.quickJs.evaluate(
            """
            globalThis.app_cash_zipline_inboundChannel = {
              // Zipline asks the other side what it has, to say so in the message: here that is the host's own service.
              call: function(callJson) {
                return globalThis.app_cash_zipline_outboundChannel.call(callJson.replace('"zipline/guest"', '"zipline/host"'));
              },
              disconnect: function(instanceName) { return globalThis.app_cash_zipline_outboundChannel.disconnect(instanceName); }
            };
            """.trimIndent(),
          )
          block(zipline)
        } finally {
          zipline.close()
        }
      }
    } finally {
      dispatcher.close()
    }
  }

  @Test
  fun aRequestToAHostWithoutTheServiceNamesTheSetting() = withMirror { zipline ->
    val http = zipline.take<HostHttpProvider>(HOST_HTTP_SERVICE)

    val failure = assertFailsWith<HostHttpFailed> { http.sendChecked(HttpRequest("GET", "/items")) }

    assertEquals(HostHttpFailureKind.Refused, failure.kind)
    assertEquals(
      "HostHttp refused: this app's host has no HTTP service, or the service was closed. Keliver's hosts have it while " +
        "their API base is set: keliver.apiBaseUrl on Android, API_BASE_URL in HostConfig.kt on iOS",
      failure.message,
    )
  }

  /** The mirror carries a call: the failure above is the missing service's, not the mirror's. */
  @Test
  fun theSameRequestIsAnsweredOnceTheServiceIsBound() = withMirror { zipline ->
    val provider = Provider()
    zipline.bind<HostHttpProvider>(HOST_HTTP_SERVICE, provider)

    val answer = zipline.take<HostHttpProvider>(HOST_HTTP_SERVICE).sendChecked(HttpRequest("GET", "/items"))

    assertEquals(HttpResponse(200, "[]"), answer)
  }
}
