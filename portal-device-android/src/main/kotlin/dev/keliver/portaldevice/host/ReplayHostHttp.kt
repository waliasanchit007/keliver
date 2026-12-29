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
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * HostHttp answered by the relay's recorded answers: the request goes whole, as JSON, to the relay at [server], which
 * reads every field of it. The answer comes whole too, so its progress is one count each way.
 */
internal class ReplayHostHttp(private val client: OkHttpClient, private val server: String) : HostHttpProvider {
  private val json = Json { ignoreUnknownKeys = true }

  override suspend fun execute(request: HttpRequest): HttpResponse = exchange(request, null)

  override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener): HttpResponse =
    listener.reporting { counter -> exchange(request, counter) }

  private suspend fun exchange(request: HttpRequest, counter: HttpProgressCounter?): HttpResponse {
    request.servingRefusal()?.let { throw it }
    return withContext(Dispatchers.IO) {
      val endpoint = "$server/http-replay?project=default&fixtureSet=field-researcher&session=device-android"
      val body = json.encodeToString(request).toRequestBody("application/json".toMediaType())
      client.newCall(Request.Builder().url(endpoint).post(body).build()).execute().use { response ->
        val payload = response.body.string()
        check(response.isSuccessful) { "HTTP replay ${response.code}: $payload" }
        val sent = request.bodyBytes()?.size?.toLong() ?: 0L
        counter?.sent(sent, sent)
        json.decodeFromString<HttpResponse>(payload).also {
          val received = it.bytes().size.toLong()
          counter?.received(received, received)
        }
      }
    }
  }
}
