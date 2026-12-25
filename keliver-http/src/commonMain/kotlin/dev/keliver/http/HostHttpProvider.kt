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

import app.cash.zipline.ZiplineService
import dev.keliver.capabilities.HOST_HTTP_DEFAULT_TIMEOUT_SECONDS
import dev.keliver.capabilities.HOST_HTTP_MAX_TIMEOUT_SECONDS
import dev.keliver.capabilities.HostHttpFailed

/**
 * The name [HostHttpProvider] is bound under, on the host and in the guest:
 * `zipline.bind<HostHttpProvider>(HOST_HTTP_SERVICE, …)` and
 * `zipline.take<HostHttpProvider>(HOST_HTTP_SERVICE)`.
 */
public const val HOST_HTTP_SERVICE: String = "HostHttp"

/**
 * Generic HTTP proxy bound by the host and called by the guest. Adopters
 * implement this once with their existing `HttpClient` (Ktor / Retrofit /
 * OkHttp / etc.) and bind a single [HOST_HTTP_SERVICE] service; guest code then
 * makes arbitrary HTTP calls through [KeliverHttp] without writing per-endpoint
 * `HostXxxProvider` ZiplineServices.
 *
 * Reference adapter (Ktor) — copy / paste into your host module. It serves
 * every field of [HttpRequest], so its host declares `keliver.hostHttp@2`
 * (`TreehouseApp.Spec.hostFeatures`):
 *
 * ```
 * private class KtorHostHttpProvider(
 *     private val client: HttpClient,
 *     private val baseUrl: String,
 * ) : HostHttpProvider {
 *     override suspend fun execute(request: HttpRequest): HttpResponse {
 *         request.servingRefusal()?.let { throw it }
 *         val rs = client.request(baseUrl + request.path) {
 *             method = HttpMethod.parse(request.method)
 *             request.queryPairs().forEach { (k, v) -> parameter(k, v) }
 *             request.headerPairs().forEach { (k, v) -> header(k, v) }
 *             request.bodyBytes()?.let { setBody(it) }
 *         }
 *         val bytes = rs.bodyAsBytes()
 *         if (bytes.size > HOST_HTTP_MAX_BODY_BYTES) throw HostHttpFailed(HostHttpFailureKind.TooLarge, "the answer is over the limit")
 *         return request.responseOf(
 *             status = rs.status.value,
 *             headers = rs.headers.entries().flatMap { (k, vs) -> vs.map { k to it } },
 *             body = bytes,
 *         )
 *     }
 * }
 * ```
 *
 * Bind it the standard way:
 *
 * ```
 * zipline.bind<HostHttpProvider>(
 *     HOST_HTTP_SERVICE,
 *     retain(KtorHostHttpProvider(httpClient, "https://api.example.com")),
 * )
 * ```
 *
 * Authentication, retries, timeouts, base URL — all configured once on the
 * host's `HttpClient` (or its interceptors / engine configuration). The wire
 * surface deliberately stays minimal. A field added to it (a cache policy) or a
 * function (a body in pieces, a request that is paused and resumed) is a new
 * level with a host feature of its own, so that a guest never sends one to a
 * host that would drop it: [executeWithProgress] is level 3.
 */
public interface HostHttpProvider : ZiplineService {
  /**
   * Execute a single HTTP request. Non-2xx responses are NOT thrown as
   * exceptions here — they come back as [HttpResponse] with the appropriate
   * [HttpResponse.status] so callers can inspect 4xx / 5xx without
   * try/catch.
   *
   * A request that gets no answer throws [HostHttpFailed] with the kind of the
   * failure. Zipline carries only an exception's text to the guest, where
   * [KeliverHttp] and [asHostHttp] read the kind back from it; any other
   * exception of a host reaches the guest as `HostHttpFailureKind.Other`.
   *
   * Cancelling the guest's coroutine cancels this one: a host then stops its
   * network call too. Keliver's hosts give a whole exchange
   * [HOST_HTTP_MAX_TIMEOUT_SECONDS] at most. A guest waits less:
   * `keliver-http` cancels after [HOST_HTTP_DEFAULT_TIMEOUT_SECONDS] unless
   * `withRequestTimeout` says otherwise, and a direct call of this function has
   * only the host's limit.
   */
  public suspend fun execute(request: HttpRequest): HttpResponse

  /**
   * As [execute], in every rule, and tells [listener] how far the request is
   * meanwhile. A guest calls it only when the app asks (`withRequestProgress`),
   * and only on a host that declares `keliver.hostHttp@3`: an older host does
   * not have it, and gets [execute].
   *
   * A host counts in its HTTP client and passes the counts on through
   * [reporting], which keeps the pace and the order and closes the listener.
   * This body does the request without a word of its progress, so a host that
   * cannot count is still right, but should then not declare the feature: a
   * guest that knows logs that no progress will come.
   */
  public suspend fun executeWithProgress(
    request: HttpRequest,
    listener: HostHttpProgressListener,
  ): HttpResponse = listener.reporting { execute(request) }
}
