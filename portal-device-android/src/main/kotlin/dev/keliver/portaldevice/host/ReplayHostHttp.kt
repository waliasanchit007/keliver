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

import dev.keliver.http.HostHttpProgressListener
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpProgressCounter
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.http.bodyBytes
import dev.keliver.http.reporting
import dev.keliver.http.servingRefusal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

/**
 * HostHttp answered by the relay's recorded answers: the request goes whole, as JSON, to the relay at [server], which
 * reads every field of it. The answer comes whole too, so its progress is one count each way.
 *
 * A scaffolded host's own HostHttp carries the JSON there and back, so failures, cancelling, and the limits on time and
 * size are that host's. The size counted is the JSON's: a body of bytes is a third larger in it, as Base64.
 */
internal class ReplayHostHttp(client: OkHttpClient, server: String) : HostHttpProvider {
  private val relay = OkHttpHostHttp(client, server.toHttpUrl())
  private val json = Json { ignoreUnknownKeys = true }

  override suspend fun execute(request: HttpRequest): HttpResponse = exchange(request, null)

  override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener): HttpResponse =
    listener.reporting { counter -> exchange(request, counter) }

  private suspend fun exchange(request: HttpRequest, counter: HttpProgressCounter?): HttpResponse {
    // The guest's own request; the relay's below is always one that may be sent.
    request.servingRefusal()?.let { throw it }
    return withContext(Dispatchers.IO) {
      val answer = relay.execute(
        HttpRequest(
          method = "POST",
          path = "/http-replay",
          query = mapOf("project" to "default", "fixtureSet" to "field-researcher", "session" to "device-android"),
          headers = mapOf("Content-Type" to "application/json"),
          body = json.encodeToString(request),
        ),
      )
      check(answer.status in 200..299) { "HTTP replay ${answer.status}: ${answer.body}" }
      val sent = request.bodyBytes()?.size?.toLong() ?: 0L
      counter?.sent(sent, sent)
      json.decodeFromString<HttpResponse>(answer.body).also {
        val received = it.bytes().size.toLong()
        counter?.received(received, received)
      }
    }
  }
}
