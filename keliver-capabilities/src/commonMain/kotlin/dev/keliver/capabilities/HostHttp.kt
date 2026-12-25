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

package dev.keliver.capabilities

import kotlin.io.encoding.Base64
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.EncodeDefault.Mode.NEVER
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** Stable manifest/fidelity name for the generic HTTP capability. */
public const val HOST_HTTP_CAPABILITY: String = "HostHttp@1"

/**
 * The HTTP capability with bytes, repeated query names and repeated headers ([HOST_HTTP_LEVEL] 2). An app that cannot
 * work without them names it in `capabilities.txt`, and a host without it is not offered the bundle. An app that only
 * uses them on some screens keeps [HOST_HTTP_CAPABILITY]: such a request is then refused, with a message, by an older
 * host's guest.
 */
public const val HOST_HTTP_CAPABILITY_2: String = "HostHttp@2"

/**
 * The newest level of the HTTP service's messages in this version of Keliver:
 *
 * - 1: method, path, one value per query name and per header, a text body;
 * - 2: bytes ([HostHttpRequest.bodyBase64], [HostHttpRequest.wantsBytes]), repeated query names
 *   ([HostHttpRequest.repeatedQuery]) and repeated headers ([HostHttpRequest.repeatedHeaders]);
 * - 3: a call of its own that tells how far the request is ([withRequestProgress]), with the messages of level 2. No
 *   capability asks for it: without it the request is made all the same, and the guest logs that no progress will come.
 *
 * How it grows, so that no host and no guest ever drops a field of the other without a word:
 *
 * - a new request field is a new level, with a host feature of its own: the guest sends it only to a host that declares
 *   the feature, because an older host would drop it silently;
 * - so is a new call, which an older host does not have;
 * - a new answer field is sent only when a request field of that level asks for it, because an older guest would drop it
 *   silently. ([HostHttpResponse.repeatedHeaders] needs no asking: it repeats what [HostHttpResponse.headers] says.)
 */
public const val HOST_HTTP_LEVEL: Int = 3

/** The host feature a host of level 2 declares (`KeliverHostFeatures.HOST_HTTP_2`); level 1 has none. */
public const val HOST_HTTP_FEATURE_2: String = "keliver.hostHttp@2"

/** The host feature a host of level 3 declares beside level 2's (`KeliverHostFeatures.HOST_HTTP_3`). */
public const val HOST_HTTP_FEATURE_3: String = "keliver.hostHttp@3"

/**
 * The largest body, in bytes, that a request or an answer may have (10 MiB): a body is held whole in memory on both
 * sides, several times over. A larger one is refused with a message that names the limit. A host may set a lower limit
 * of its own.
 */
public const val HOST_HTTP_MAX_BODY_BYTES: Int = 10 * 1024 * 1024

/**
 * How long a request sent through `keliver-http` waits for its whole answer, in seconds, unless it is given longer or
 * shorter ([withRequestTimeout]): a server that sends its answer a few bytes at a time does not hold a screen for ever.
 * The request is then stopped and fails as [HostHttpFailureKind.Timeout]. It is the guest's limit, so a later bundle
 * may wait longer or shorter with the same host.
 */
public const val HOST_HTTP_DEFAULT_TIMEOUT_SECONDS: Int = 60

/**
 * The longest Keliver's hosts let a whole request take, in seconds (10 minutes), whatever the guest waits for. A host may
 * set a lower limit of its own.
 */
public const val HOST_HTTP_MAX_TIMEOUT_SECONDS: Int = 600

/**
 * Zipline-free HTTP transport used by guest repositories and presenters.
 * A request that gets no answer throws [HostHttpFailed].
 *
 * Production composition roots adapt the device-edge `HostHttpProvider`.
 * Browser preview supplies deterministic relay replay. Endpoints and DTOs stay
 * in guest Kotlin.
 */
public fun interface HostHttp {
  public suspend fun execute(request: HostHttpRequest): HostHttpResponse
}

/** One query parameter or header, where a name may come more than once. */
@Serializable
public data class HttpPair(
  public val name: String,
  public val value: String,
)

/**
 * One request. The first five fields are level 1, which every host serves; the others are level 2
 * ([HOST_HTTP_LEVEL]) and are written only when set, so a level 1 request is the same on the wire as it always was.
 * [of] fills them from ordinary values (a list of pairs, a [ByteArray]).
 */
@Serializable
public data class HostHttpRequest(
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
  /** Asks for the answer's bytes as they are ([HostHttpResponse.bodyBase64]) instead of text. */
  @EncodeDefault(NEVER) public val wantsBytes: Boolean = false,
) {
  /**
   * The level a host needs to serve this request without dropping a field. It travels with the request, so that a host
   * refuses a request newer than itself.
   */
  @EncodeDefault(NEVER)
  public var level: Int = 1
    private set

  init {
    require(method.isNotBlank()) { "HTTP method must not be blank" }
    require(path.startsWith('/')) { "HTTP path must be relative and start with '/': $path" }
    require("://" !in path) { "HTTP path must not contain a scheme or host: $path" }
    require(body == null || bodyBase64 == null) { "An HTTP request has a text body or a Base64 body, not both" }
    if (bodyBase64 != null || repeatedQuery.isNotEmpty() || repeatedHeaders.isNotEmpty() || wantsBytes) {
      level = maxOf(level, 2)
    }
  }

  public companion object {
    /**
     * A request with bytes, or with names that come more than once:
     *
     * ```
     * HostHttpRequest.of("GET", "/items", query = listOf("tag" to "new", "tag" to "sale"))
     * HostHttpRequest.of("POST", "/photos", headers = listOf("Content-Type" to "image/png"), body = png)
     * HostHttpRequest.of("GET", "/photos/1", wantsBytes = true)
     * ```
     *
     * It stays a level 1 request when nothing in it needs more.
     */
    public fun of(
      method: String,
      path: String,
      query: List<Pair<String, String>> = emptyList(),
      headers: List<Pair<String, String>> = emptyList(),
      body: ByteArray? = null,
      wantsBytes: Boolean = false,
    ): HostHttpRequest {
      val queryRepeats = query.distinctBy { it.first }.size < query.size
      val headersRepeat = headers.distinctBy { it.first.lowercase() }.size < headers.size
      return HostHttpRequest(
        method = method,
        path = path,
        query = if (queryRepeats) emptyMap() else query.toMap(),
        headers = if (headersRepeat) emptyMap() else headers.toMap(),
        bodyBase64 = body?.let { Base64.encode(it) },
        repeatedQuery = if (queryRepeats) query.toHttpPairs() else emptyList(),
        repeatedHeaders = if (headersRepeat) headers.toHttpPairs() else emptyList(),
        wantsBytes = wantsBytes,
      )
    }
  }
}

/**
 * One answer. Keliver's hosts hand over header names in lower case, on Android and iOS alike (HTTP header names have no
 * case); [header] finds one whatever its case.
 */
@Serializable
public data class HostHttpResponse(
  public val status: Int,
  /** The body as text; empty when the answer is [bodyBase64]. */
  public val body: String,
  /** One value per name: a header sent several times is joined with ", " (each `set-cookie`: [headerValues]). */
  public val headers: Map<String, String> = emptyMap(),
  /** The body's bytes as Base64, when the request asked for them ([HostHttpRequest.wantsBytes]); [bytes] decodes it. */
  @EncodeDefault(NEVER) public val bodyBase64: String? = null,
  /**
   * Each value of a header that came more than once and cannot be split again after joining: `set-cookie`, whose dates
   * have commas. The joined value is in [headers] too.
   */
  @EncodeDefault(NEVER) public val repeatedHeaders: List<HttpPair> = emptyList(),
) {
  init {
    require(status in 100..599) { "HTTP status must be in 100..599: $status" }
  }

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

private fun List<Pair<String, String>>.toHttpPairs(): List<HttpPair> = map { (name, value) -> HttpPair(name, value) }

/** Raised by browser preview when a deterministic replay cannot answer. */
public class HostHttpReplayException(
  public val reason: String,
) : Exception("HTTP replay failed: $reason")
