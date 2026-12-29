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
package dev.keliver.portaldevice.host

import dev.keliver.capabilities.HOST_HTTP_MAX_BODY_BYTES
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient

/** The relay's replay serves a guest as a scaffolded host's HostHttp does. */
class ReplayHostHttpTest {
  private val server = MockWebServer()
  private val client = OkHttpClient()
  private val items = HttpRequest("GET", "/items")

  @BeforeTest fun start() = server.start()

  @AfterTest fun stop() = server.close()

  private fun http() = ReplayHostHttp(client, "http://127.0.0.1:${server.port}")

  @Test
  fun theRelayGetsTheWholeRequestAndItsAnswerComesBack() {
    val recorded = HttpResponse(status = 404, body = "né", headers = mapOf("x-page" to "2"))
    server.enqueue(MockResponse.Builder().code(200).body(Json.encodeToString(recorded)).build())
    val request = HttpRequest("PUT", "/items/1", mapOf("q" to "a b"), mapOf("X-Name" to "n"), body = "né")

    assertEquals(recorded, runBlocking { http().execute(request) })

    val sent = assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
    assertEquals("POST", sent.method)
    assertEquals("/http-replay?project=default&fixtureSet=field-researcher&session=device-android", sent.target)
    assertEquals("application/json", sent.headers["Content-Type"])
    assertEquals(request, Json.decodeFromString<HttpRequest>(assertNotNull(sent.body).utf8()))
  }

  @Test
  fun aRelayThatIsNotThereIsOffline() {
    val http = http()
    server.close()
    val failed = assertFailsWith<HostHttpFailed> { runBlocking { http.execute(items) } }
    assertEquals(HostHttpFailureKind.Offline, failed.kind)
  }

  @Test
  fun aCancelledCallStopsTheRequest() {
    server.enqueue(MockResponse.Builder().code(200).headersDelay(20, TimeUnit.SECONDS).build())
    val http = http()
    runBlocking {
      val call = CoroutineScope(Dispatchers.Default).launch { http.execute(items) }
      assertNotNull(server.takeRequest(5, TimeUnit.SECONDS))
      assertEquals(1, client.dispatcher.runningCallsCount())
      withTimeout(5.seconds) {
        call.cancelAndJoin()
        while (client.dispatcher.runningCallsCount() > 0) delay(10.milliseconds)
      }
    }
  }

  @Test
  fun anAnswerOverTheLimitIsTooLarge() {
    val body = "x".repeat(HOST_HTTP_MAX_BODY_BYTES)
    server.enqueue(MockResponse.Builder().code(200).body(Json.encodeToString(HttpResponse(status = 200, body = body))).build())
    val failed = assertFailsWith<HostHttpFailed> { runBlocking { http().execute(items) } }
    assertEquals(HostHttpFailureKind.TooLarge, failed.kind)
  }
}
