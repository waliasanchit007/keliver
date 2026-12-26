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

import dev.keliver.capabilities.HOST_HTTP_DEFAULT_TIMEOUT_SECONDS
import dev.keliver.capabilities.HOST_HTTP_MAX_BODY_BYTES
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.withRequestProgress
import dev.keliver.capabilities.withRequestTimeout
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Guest-side typed wrapper over a [HostHttpProvider]. Threads a configurable
 * [json] instance so adopters' kotlinx-serialization settings (date format,
 * polymorphic registrations, lenient parsing, etc.) apply consistently.
 *
 * Usage:
 *
 * ```
 * val http = KeliverHttp(zipline.take<HostHttpProvider>(HOST_HTTP_SERVICE))
 * val quotes: List<Quote> = http.get("/quotes", mapOf("limit" to "20"))
 * val created: Quote = http.post("/quotes", NewQuote(text = "hello"))
 * ```
 *
 * A query name or a header that comes more than once goes in a list of pairs,
 * and bytes go through [getBytes], [postBytes] and [putBytes]:
 *
 * ```
 * val tagged: List<Quote> = http.get("/quotes", listOf("tag" to "new", "tag" to "short"))
 * val photo: ByteArray = http.getBytes("/photos/1")
 * val saved: Photo = http.postBytes("/photos", png, contentType = "image/png")
 * ```
 *
 * These need a host from 0.5.0 on. On an older one the call throws
 * [HostHttpFailed] and nothing is sent, so nothing is lost silently;
 * so does a body over [HOST_HTTP_MAX_BODY_BYTES]. (One exception: a host before
 * 0.5.0 sends a text that has fewer characters than that, but more bytes.)
 *
 * A request that got no answer (no network, too slow, refused by the host)
 * throws [HostHttpFailed], whose `kind` says why. After `Offline` or `Timeout`
 * it may have reached the server all the same: a POST may have been applied.
 *
 * Each request gets [HOST_HTTP_DEFAULT_TIMEOUT_SECONDS] for its whole answer;
 * [withRequestTimeout] gives it longer or shorter, as Ktor's
 * `timeout { requestTimeoutMillis = … }` does:
 *
 * ```
 * withRequestTimeout(5.minutes) { http.postBytes<Saved>("/videos", video) }
 * ```
 *
 * A large body needs longer: 10 MiB at 1 Mbit/s takes about 84 s. Cancelling the
 * caller stops the request.
 *
 * [withRequestProgress] says how far a request is, as Ktor's `onUpload` and
 * `onDownload` do:
 *
 * ```
 * withRequestProgress(onUpload = { sent, total -> … }) { http.postBytes<Saved>("/videos", video) }
 * ```
 *
 * Non-2xx responses raise [KeliverHttpException]; the raw 4xx / 5xx body is
 * still accessible via [requestRaw] if the adopter wants to handle status
 * codes without exceptions.
 *
 * Adopter ergonomics — wrap your endpoints in plain classes that take a
 * `KeliverHttp` in their constructor, the same way Retrofit interfaces are
 * grouped per backend:
 *
 * ```
 * class QuotesApi(private val http: KeliverHttp) {
 *     suspend fun list(filter: String?): List<Quote> =
 *         http.get("/quotes", mapOf("filter" to (filter ?: "")))
 *     suspend fun create(quote: NewQuote): Quote =
 *         http.post("/quotes", quote)
 * }
 * ```
 */
public class KeliverHttp(
  public val provider: HostHttpProvider,
  public val json: Json = Json { ignoreUnknownKeys = true },
) {
  /** Sends [request] and hands back a 2xx answer; any other status throws [KeliverHttpException]. */
  @PublishedApi
  internal suspend fun send(request: HttpRequest): HttpResponse {
    val response = provider.sendChecked(request)
    if (response.status !in 200..299) {
      throw KeliverHttpException(response.status, response.text())
    }
    return response
  }

  /** Execute a GET, parse the response body as JSON of type [Res]. */
  public suspend inline fun <reified Res> get(
    path: String,
    query: Map<String, String> = emptyMap(),
    headers: Map<String, String> = emptyMap(),
  ): Res = json.decodeFromString(
    send(HttpRequest(method = "GET", path = path, query = query, headers = headers)).body,
  )

  /** [get] with a [query] whose names may come more than once: `listOf("tag" to "a", "tag" to "b")`. */
  public suspend inline fun <reified Res> get(
    path: String,
    query: List<Pair<String, String>>,
    headers: List<Pair<String, String>> = emptyList(),
  ): Res = json.decodeFromString(send(HttpRequest.of("GET", path, query, headers)).body)

  /** Execute a GET and return the response body's bytes as the server sent them: an image, a PDF, a protobuf. */
  public suspend fun getBytes(
    path: String,
    query: Map<String, String> = emptyMap(),
    headers: Map<String, String> = emptyMap(),
  ): ByteArray = send(HttpRequest(method = "GET", path = path, query = query, headers = headers, wantsBytes = true)).bytes()

  /** [getBytes] with a [query] whose names may come more than once. */
  public suspend fun getBytes(
    path: String,
    query: List<Pair<String, String>>,
    headers: List<Pair<String, String>> = emptyList(),
  ): ByteArray = send(HttpRequest.of("GET", path, query, headers, wantsBytes = true)).bytes()

  /**
   * Execute a POST with [body] JSON-encoded; parse the response as [Res].
   * Sets `Content-Type: application/json` by default; pass a `Content-Type`
   * entry in [headers] to override.
   */
  public suspend inline fun <reified Req, reified Res> post(
    path: String,
    body: Req,
    query: Map<String, String> = emptyMap(),
    headers: Map<String, String> = emptyMap(),
  ): Res = json.decodeFromString(
    send(
      HttpRequest(
        method = "POST",
        path = path,
        query = query,
        headers = withJsonContentType(headers),
        body = json.encodeToString(body),
      ),
    ).body,
  )

  /** [post] with a [query] whose names may come more than once. */
  public suspend inline fun <reified Req, reified Res> post(
    path: String,
    body: Req,
    query: List<Pair<String, String>>,
    headers: List<Pair<String, String>> = emptyList(),
  ): Res = json.decodeFromString(
    send(HttpRequest.of("POST", path, query, withJsonContentType(headers)).copy(body = json.encodeToString(body))).body,
  )

  /**
   * Execute a POST with [body]'s bytes as they are, sent as [contentType]; parse the response as JSON of type [Res]
   * ([requestRaw] with [HttpRequest.of] for an endpoint that answers anything else).
   */
  public suspend inline fun <reified Res> postBytes(
    path: String,
    body: ByteArray,
    contentType: String = "application/octet-stream",
    query: List<Pair<String, String>> = emptyList(),
    headers: List<Pair<String, String>> = emptyList(),
  ): Res = json.decodeFromString(
    send(HttpRequest.of("POST", path, query, withContentType(contentType, headers), body)).body,
  )

  /**
   * Execute a PUT with [body] JSON-encoded; parse the response as [Res].
   * Sets `Content-Type: application/json` by default; pass a `Content-Type`
   * entry in [headers] to override.
   */
  public suspend inline fun <reified Req, reified Res> put(
    path: String,
    body: Req,
    query: Map<String, String> = emptyMap(),
    headers: Map<String, String> = emptyMap(),
  ): Res = json.decodeFromString(
    send(
      HttpRequest(
        method = "PUT",
        path = path,
        query = query,
        headers = withJsonContentType(headers),
        body = json.encodeToString(body),
      ),
    ).body,
  )

  /** [put] with a [query] whose names may come more than once. */
  public suspend inline fun <reified Req, reified Res> put(
    path: String,
    body: Req,
    query: List<Pair<String, String>>,
    headers: List<Pair<String, String>> = emptyList(),
  ): Res = json.decodeFromString(
    send(HttpRequest.of("PUT", path, query, withJsonContentType(headers)).copy(body = json.encodeToString(body))).body,
  )

  /** [postBytes] with PUT. */
  public suspend inline fun <reified Res> putBytes(
    path: String,
    body: ByteArray,
    contentType: String = "application/octet-stream",
    query: List<Pair<String, String>> = emptyList(),
    headers: List<Pair<String, String>> = emptyList(),
  ): Res = json.decodeFromString(
    send(HttpRequest.of("PUT", path, query, withContentType(contentType, headers), body)).body,
  )

  /** Execute a DELETE, parse the response body as JSON of type [Res]. */
  public suspend inline fun <reified Res> delete(
    path: String,
    query: Map<String, String> = emptyMap(),
    headers: Map<String, String> = emptyMap(),
  ): Res = json.decodeFromString(
    send(HttpRequest(method = "DELETE", path = path, query = query, headers = headers)).body,
  )

  /** [delete] with a [query] whose names may come more than once: `listOf("id" to "1", "id" to "2")`. */
  public suspend inline fun <reified Res> delete(
    path: String,
    query: List<Pair<String, String>>,
    headers: List<Pair<String, String>> = emptyList(),
  ): Res = json.decodeFromString(send(HttpRequest.of("DELETE", path, query, headers)).body)

  /**
   * Execute a DELETE; ignore the response body (treat any 2xx as success,
   * throw [KeliverHttpException] on non-2xx). Use for endpoints that return
   * `204 No Content` or other empty success responses — the typed
   * [delete] would fail trying to deserialize an empty body.
   */
  public suspend fun deleteUnit(
    path: String,
    query: Map<String, String> = emptyMap(),
    headers: Map<String, String> = emptyMap(),
  ) {
    send(HttpRequest(method = "DELETE", path = path, query = query, headers = headers))
  }

  /** [deleteUnit] with a [query] whose names may come more than once. */
  public suspend fun deleteUnit(
    path: String,
    query: List<Pair<String, String>>,
    headers: List<Pair<String, String>> = emptyList(),
  ) {
    send(HttpRequest.of("DELETE", path, query, headers))
  }

  /**
   * Execute a POST with no request body; parse the response as [Res]. For
   * endpoints that don't expect a body (e.g. "create from a query parameter"
   * or fire-and-forget actions). No `Content-Type` header is set since
   * there's no body to describe.
   */
  public suspend inline fun <reified Res> postEmpty(
    path: String,
    query: Map<String, String> = emptyMap(),
    headers: Map<String, String> = emptyMap(),
  ): Res = json.decodeFromString(
    send(HttpRequest(method = "POST", path = path, query = query, headers = headers, body = null)).body,
  )

  /** Execute a PUT with no request body; parse the response as [Res]. */
  public suspend inline fun <reified Res> putEmpty(
    path: String,
    query: Map<String, String> = emptyMap(),
    headers: Map<String, String> = emptyMap(),
  ): Res = json.decodeFromString(
    send(HttpRequest(method = "PUT", path = path, query = query, headers = headers, body = null)).body,
  )

  /**
   * Raw execute — returns the full [HttpResponse] without status-code mapping
   * or body deserialization. Use this when you need to inspect non-2xx
   * responses without try/catch, a response's headers, or a body that isn't
   * JSON. [HttpRequest.of] makes a request with bytes or repeated names, for
   * any method.
   */
  public suspend fun requestRaw(request: HttpRequest): HttpResponse =
    provider.sendChecked(request)

  @PublishedApi
  internal companion object {
    /**
     * Default header map prepended (with adopter override priority) to POST
     * and PUT requests that send a JSON-encoded body.
     */
    @PublishedApi
    internal val JSON_CONTENT_TYPE: Map<String, String> =
      mapOf("Content-Type" to "application/json")

    /** [headers], with `Content-Type: application/json` unless they name one, in any case. */
    @PublishedApi
    internal fun withJsonContentType(headers: Map<String, String>): Map<String, String> =
      if (headers.keys.any { it.equals("Content-Type", ignoreCase = true) }) headers else JSON_CONTENT_TYPE + headers

    @PublishedApi
    internal fun withJsonContentType(headers: List<Pair<String, String>>): List<Pair<String, String>> =
      withContentType("application/json", headers)

    /** [headers], with `Content-Type:` [contentType] unless they name one: a caller's own is sent, and sent once. */
    @PublishedApi
    internal fun withContentType(contentType: String, headers: List<Pair<String, String>>): List<Pair<String, String>> =
      if (headers.any { it.first.equals("Content-Type", ignoreCase = true) }) headers else listOf("Content-Type" to contentType) + headers
  }
}
