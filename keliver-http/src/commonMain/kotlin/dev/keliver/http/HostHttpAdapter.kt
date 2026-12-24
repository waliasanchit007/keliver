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
@file:OptIn(InternalKeliverGuestApi::class)

package dev.keliver.http

import app.cash.zipline.ZiplineException
import dev.keliver.capabilities.GuestHostFeatures
import dev.keliver.capabilities.HOST_HTTP_DEFAULT_TIMEOUT_SECONDS
import dev.keliver.capabilities.HOST_HTTP_FEATURE_2
import dev.keliver.capabilities.HOST_HTTP_MAX_BODY_BYTES
import dev.keliver.capabilities.HostHttp
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.capabilities.HostHttpResponse
import dev.keliver.capabilities.InternalKeliverGuestApi
import dev.keliver.capabilities.RequestTimeout
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Adapt the production Zipline service to the pure capability consumed by
 * shared guest repositories. Zipline remains at the composition-root edge.
 *
 * As [KeliverHttp] does, it throws [HostHttpFailed] when no answer came, and
 * instead of sending a request the host could not serve whole.
 */
public fun HostHttpProvider.asHostHttp(): HostHttp = HostHttp { request ->
  sendChecked(request.toHttpRequest()).toHostHttpResponse()
}

/** Every field of this request, as the Zipline service's own type. */
public fun HostHttpRequest.toHttpRequest(): HttpRequest = HttpRequest(
  method = method,
  path = path,
  query = query,
  headers = headers,
  body = body,
  bodyBase64 = bodyBase64,
  repeatedQuery = repeatedQuery,
  repeatedHeaders = repeatedHeaders,
  wantsBytes = wantsBytes,
)

/** Every field of this request, as the capability's type. */
public fun HttpRequest.toHostHttpRequest(): HostHttpRequest = HostHttpRequest(
  method = method,
  path = path,
  query = query,
  headers = headers,
  body = body,
  bodyBase64 = bodyBase64,
  repeatedQuery = repeatedQuery,
  repeatedHeaders = repeatedHeaders,
  wantsBytes = wantsBytes,
)

/** Every field of this answer, as the Zipline service's own type. */
public fun HostHttpResponse.toHttpResponse(): HttpResponse = HttpResponse(
  status = status,
  body = body,
  headers = headers,
  bodyBase64 = bodyBase64,
  repeatedHeaders = repeatedHeaders,
)

/** Every field of this answer, as the capability's type. */
public fun HttpResponse.toHostHttpResponse(): HostHttpResponse = HostHttpResponse(
  status = status,
  body = body,
  headers = headers,
  bodyBase64 = bodyBase64,
  repeatedHeaders = repeatedHeaders,
)

/**
 * The one way out of a guest: refuses, before anything is sent, what the host would drop or refuse, stops a request that
 * has had its time ([withRequestTimeout]'s, or [HOST_HTTP_DEFAULT_TIMEOUT_SECONDS]), and turns what the host threw back
 * into the [HostHttpFailed] it was.
 */
internal suspend fun HostHttpProvider.sendChecked(request: HttpRequest): HttpResponse {
  request.checkHostServes(GuestHostFeatures.source)
  request.bodyOver(HOST_HTTP_MAX_BODY_BYTES)?.let { why ->
    throw HostHttpFailed(HostHttpFailureKind.TooLarge, "the ${request.method} was not sent: $why")
  }
  val limit = currentCoroutineContext()[RequestTimeout]?.timeout ?: HOST_HTTP_DEFAULT_TIMEOUT_SECONDS.seconds
  return try {
    withTimeoutOrNull(limit) { execute(request) }
      ?: throw HostHttpFailed(HostHttpFailureKind.Timeout, "the ${request.method} got no whole answer within $limit")
  } catch (e: ZiplineException) {
    throw HostHttpFailed.fromHostMessage(e.message) ?: unnamed(e)
  }
}

/** A failure of a host that throws no [HostHttpFailed] (the 0.4 line's, or an app's own): only the thrown class is told. */
private fun unnamed(e: ZiplineException): HostHttpFailed {
  val thrown = e.message.orEmpty().lineSequence().first().substringBefore(':').takeIf { CLASS_NAME.matches(it) }
  return HostHttpFailed(HostHttpFailureKind.Other, "the host threw ${thrown ?: "an exception"}").apply { addSuppressed(e) }
}

private val CLASS_NAME = Regex("""[\w$]+(\.[\w$]+)+""")

/**
 * Level 1 is served by every host, so nothing is asked of the host for it. Without a [features] source (a unit test's
 * fake service) nothing is known of the host, and the request goes out.
 */
private fun HttpRequest.checkHostServes(features: (() -> Set<String>?)?) {
  if (level <= 1 || features == null) return
  val declared = features()
    ?: throw HostHttpFailed(
      HostHttpFailureKind.NotReady,
      "the $method was not sent: the host has not started the app yet, so it is not known whether it can serve ${needs()}",
    )
  if (HOST_HTTP_FEATURE_2 !in declared) {
    throw HostHttpFailed(
      HostHttpFailureKind.Refused,
      "the $method was not sent: it has ${needs()}, which this app's host would drop. " +
        "The host must declare $HOST_HTTP_FEATURE_2 (Keliver's hosts do from 0.5.0)",
    )
  }
}

/** What of level 2 the request uses, in words. */
private fun HttpRequest.needs(): String = listOfNotNull(
  "a body of bytes".takeIf { bodyBase64 != null },
  "a query name that comes more than once".takeIf { repeatedQuery.isNotEmpty() },
  "a header that comes more than once".takeIf { repeatedHeaders.isNotEmpty() },
  "an answer in bytes".takeIf { wantsBytes },
).joinToString(" and ")
