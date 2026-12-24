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
@file:OptIn(ExperimentalSerializationApi::class)

package dev.keliver.http

import dev.keliver.capabilities.HOST_HTTP_LEVEL
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.capabilities.HttpPair
import kotlin.io.encoding.Base64
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.EncodeDefault.Mode.NEVER
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/**
 * Wire-level HTTP request envelope passed across the Zipline boundary from
 * guest to host. The host translates this into a real network call using its
 * own `HttpClient` (Ktor / Retrofit / OkHttp / whatever the adopter wired).
 *
 * Its fields are [HostHttpRequest]'s. The first five are level 1, which every
 * host serves. The others are level 2 ([HOST_HTTP_LEVEL]): they are written
 * only when set, and [KeliverHttp] sends them only to a host that declares
 * `keliver.hostHttp@2`, because an older host would drop them without a word.
 * A field added later is a new level.
 *
 * [of] fills them from ordinary values (a list of pairs, a [ByteArray]).
 */
@Serializable
public data class HttpRequest(
  public val method: String,
  public val path: String,
  public val query: Map<String, String> = emptyMap(),
  public val headers: Map<String, String> = emptyMap(),
  /** A text body, sent as UTF-8. Null when there is none, or when it is [bodyBase64]. */
  public val body: String? = null,
  /** The body as Base64, for bytes that are not text. Never together with [body]. */
  @EncodeDefault(NEVER) public val bodyBase64: String? = null,
  /** Sent after [query], in this order; a name may come more than once. */
  @EncodeDefault(NEVER) public val repeatedQuery: List<HttpPair> = emptyList(),
  /** Sent beside [headers], in this order; a name may come more than once. */
  @EncodeDefault(NEVER) public val repeatedHeaders: List<HttpPair> = emptyList(),
  /** Asks for the answer's bytes as they are ([HttpResponse.bodyBase64]) instead of text. */
  @EncodeDefault(NEVER) public val wantsBytes: Boolean = false,
) {
  /**
   * The level a host needs to serve this request without dropping a field. It travels with the request, so that a host
   * refuses a request newer than itself ([servingRefusal]).
   */
  @EncodeDefault(NEVER)
  public var level: Int = 1
    private set

  init {
    require(body == null || bodyBase64 == null) { "An HTTP request has a text body or a Base64 body, not both" }
    if (bodyBase64 != null || repeatedQuery.isNotEmpty() || repeatedHeaders.isNotEmpty() || wantsBytes) {
      level = maxOf(level, 2)
    }
  }

  public companion object {
    /**
     * A request with bytes, or with names that come more than once; it stays a level 1 request when nothing in it
     * needs more:
     *
     * ```
     * HttpRequest.of("GET", "/items", query = listOf("tag" to "new", "tag" to "sale"))
     * HttpRequest.of("POST", "/photos", headers = listOf("Content-Type" to "image/png"), body = png)
     * ```
     */
    public fun of(
      method: String,
      path: String,
      query: List<Pair<String, String>> = emptyList(),
      headers: List<Pair<String, String>> = emptyList(),
      body: ByteArray? = null,
      wantsBytes: Boolean = false,
    ): HttpRequest = HostHttpRequest.of(method, path, query, headers, body, wantsBytes).toHttpRequest()
  }
}

/**
 * Wire-level HTTP response envelope. The host adapter populates this from the
 * underlying network call's result ([responseOf]). Non-2xx status values do
 * **not** raise an exception at this layer — adopters who want exception
 * semantics use [KeliverHttp]'s typed helpers, which translate non-2xx into
 * [KeliverHttpException].
 *
 * Header names are in lower case from Keliver's hosts, on Android and iOS
 * alike; [header] finds one whatever its case.
 *
 * Every field except [status] and [body] is default-valued.
 */
@Serializable
public data class HttpResponse(
  public val status: Int,
  /** The body as text; empty when the answer is [bodyBase64]. */
  public val body: String,
  /** One value per name: a header sent several times is joined with ", " (each `set-cookie`: [headerValues]). */
  public val headers: Map<String, String> = emptyMap(),
  /** The body's bytes as Base64, when the request asked for them ([HttpRequest.wantsBytes]); [bytes] decodes it. */
  @EncodeDefault(NEVER) public val bodyBase64: String? = null,
  /**
   * Each value of a header that came more than once and cannot be split again after joining: `set-cookie`, whose dates
   * have commas. The joined value is in [headers] too.
   */
  @EncodeDefault(NEVER) public val repeatedHeaders: List<HttpPair> = emptyList(),
) {
  /** The header called [name], in any case; null when the answer has none. */
  public fun header(name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value

  /** Every value of [name], in any case: each `set-cookie` of an answer, or the one value of another header. */
  public fun headerValues(name: String): List<String> =
    repeatedHeaders.filter { it.name.equals(name, ignoreCase = true) }.map { it.value }
      .ifEmpty { listOfNotNull(header(name)) }

  /** The body's bytes: as sent when the request asked for bytes, else [body] in UTF-8. */
  public fun bytes(): ByteArray = bodyBase64?.let { Base64.decode(it) } ?: body.encodeToByteArray()

  /** The body as text, whether it came as text or as bytes (read as UTF-8). */
  public fun text(): String = bodyBase64?.let { Base64.decode(it).decodeToString() } ?: body
}

/**
 * Thrown by [KeliverHttp] typed helpers when the underlying HTTP call returned
 * a status outside the 2xx range. Adopters who want to inspect 4xx / 5xx
 * without exceptions can use [KeliverHttp.requestRaw] and read the
 * [HttpResponse.status] field.
 */
public class KeliverHttpException(
  public val status: Int,
  public val body: String,
) : Exception("HTTP $status: ${body.take(200)}")

/**
 * The guest did not send this request, because the host could not have served it whole: the host is older than what the
 * request uses (bytes, a query name or a header that comes more than once), or the body is over the size limit. The
 * message says which.
 */
public class HostHttpNotSentException(message: String) : IllegalStateException(message)
