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

import dev.keliver.capabilities.HOST_HTTP_LEVEL
import dev.keliver.capabilities.HOST_HTTP_MAX_BODY_BYTES
import dev.keliver.capabilities.HttpPair
import kotlin.io.encoding.Base64

// What a host's HostHttpProvider needs to serve every field of a request, and to answer as Keliver's own hosts do.

/** Every query parameter to send, in order: [HttpRequest.query], then [HttpRequest.repeatedQuery]. */
public fun HttpRequest.queryPairs(): List<Pair<String, String>> = query.toList() + repeatedQuery.toPairs()

/** Every header to send, in order: [HttpRequest.headers], then [HttpRequest.repeatedHeaders]. */
public fun HttpRequest.headerPairs(): List<Pair<String, String>> = headers.toList() + repeatedHeaders.toPairs()

/** The body's bytes, whether it is text (UTF-8) or Base64; null when the request has none. */
public fun HttpRequest.bodyBytes(): ByteArray? =
  bodyBase64?.let { Base64.decode(it) } ?: body?.encodeToByteArray()

/**
 * Why this host must not serve the request; null when it may. Call it before anything else: a request newer than the
 * host has fields the host never saw, and a body over [maxBodyBytes] is not sent. [maxBodyBytes] may be lower than
 * [HOST_HTTP_MAX_BODY_BYTES], never higher.
 */
public fun HttpRequest.servingRefusal(maxBodyBytes: Int = HOST_HTTP_MAX_BODY_BYTES): String? {
  if (level > HOST_HTTP_LEVEL) {
    return "the request needs level $level of the HTTP service, and this host has level $HOST_HTTP_LEVEL"
  }
  return bodyOver(minOf(maxBodyBytes, HOST_HTTP_MAX_BODY_BYTES))
}

/**
 * The answer to this request, in the form it asked for: the bytes when it [wantsBytes][HttpRequest.wantsBytes], else
 * [text] (UTF-8 unless the host reads the answer's charset itself). [headers] is one pair per header line; names go out
 * in lower case, a name's values are joined with ", ", and each `set-cookie` is also kept on its own.
 */
public fun HttpRequest.responseOf(
  status: Int,
  headers: List<Pair<String, String>>,
  body: ByteArray,
  text: () -> String = { body.decodeToString() },
): HttpResponse {
  val byName = headers.groupBy({ it.first.lowercase() }, { it.second })
  return HttpResponse(
    status = status,
    body = if (wantsBytes) "" else text(),
    headers = byName.mapValues { (_, values) -> values.joinToString(", ") },
    bodyBase64 = if (wantsBytes) Base64.encode(body) else null,
    repeatedHeaders = byName[SET_COOKIE].orEmpty().takeIf { it.size > 1 }.orEmpty().map { HttpPair(SET_COOKIE, it) },
  )
}

/**
 * The cookies of a `Set-Cookie` value that a platform joined with commas (iOS's `NSHTTPURLResponse` does). A comma
 * separates two cookies only when a cookie's `name=` follows it, so the comma of an `Expires` date does not.
 */
public fun splitSetCookie(joined: String): List<String> = joined.split(BETWEEN_COOKIES)

/** Says so when the request's body is over [limit] bytes; null when it is not. */
internal fun HttpRequest.bodyOver(limit: Int): String? {
  val text = body
  val size = when {
    bodyBase64 != null -> bodyBase64.length / 4L * 3 - bodyBase64.takeLast(2).count { it == '=' }
    text == null -> 0L
    // A UTF-16 unit is at most three bytes of UTF-8, so a small body is never encoded just to be measured.
    text.length * 3L <= limit -> 0L
    else -> text.encodeToByteArray().size.toLong()
  }
  return if (size > limit) "the body is $size bytes, over the limit of $limit" else null
}

private fun List<HttpPair>.toPairs(): List<Pair<String, String>> = map { it.name to it.value }

private const val SET_COOKIE = "set-cookie"
private val BETWEEN_COOKIES = Regex(""",\s*(?=[!#$%&'*+.^_`|~0-9A-Za-z-]+=)""")
