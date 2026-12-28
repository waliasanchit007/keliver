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
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.capabilities.HttpPair
import kotlin.io.encoding.Base64
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

// What a host's HostHttpProvider needs to serve every field of a request, and to answer as Keliver's own hosts do.

/** Every query parameter to send, in order: [HttpRequest.query], then [HttpRequest.repeatedQuery]. */
public fun HttpRequest.queryPairs(): List<Pair<String, String>> = query.toList() + repeatedQuery.toPairs()

/** Every header to send, in order: [HttpRequest.headers], then [HttpRequest.repeatedHeaders]. */
public fun HttpRequest.headerPairs(): List<Pair<String, String>> = headers.toList() + repeatedHeaders.toPairs()

/** The body's bytes, whether it is text (UTF-8) or Base64; null when the request has none. */
public fun HttpRequest.bodyBytes(): ByteArray? =
  bodyBase64?.let { Base64.decode(it) } ?: body?.encodeToByteArray()

/**
 * Why this host must not serve the request, for the host to throw; null when it may. Call it before anything else. It
 * refuses what the platforms' HTTP clients would each treat in their own way, so that a request is the same on all of them:
 *
 * - a request newer than the host, which has fields the host never saw;
 * - a body over [maxBodyBytes], which may be lower than [HOST_HTTP_MAX_BODY_BYTES], never higher;
 * - a path with `.` or `..` segments or a backslash, or a method that is not one;
 * - a header whose name is not a token, or whose value has anything but printable ASCII and tabs (percent-encode the rest);
 * - a GET or a HEAD with a body.
 */
public fun HttpRequest.servingRefusal(maxBodyBytes: Int = HOST_HTTP_MAX_BODY_BYTES): HostHttpFailed? {
  if (level > HOST_HTTP_LEVEL) {
    return refused("the request needs level $level of the HTTP service, and this host has level $HOST_HTTP_LEVEL")
  }
  bodyOver(minOf(maxBodyBytes, HOST_HTTP_MAX_BODY_BYTES))?.let { return HostHttpFailed(HostHttpFailureKind.TooLarge, it) }
  return when {
    // "..;x" and ".;x" too: a server that drops what follows a ';' reads them as ".." and ".".
    path.split('/').any { it == "." || it == ".." || it.startsWith(".;") || it.startsWith("..;") || '\\' in it } ->
      refused("the path is not a plain relative path under the API base")
    !METHOD.matches(method) -> refused("the method is not an HTTP method")
    headerPairs().any { (name, value) -> !TOKEN.matches(name) || value.any { it != '\t' && it !in ' '..'~' } } ->
      refused("a header's name is not a token, or its value has a character that is not printable ASCII")
    (body != null || bodyBase64 != null) && method.uppercase() in BODILESS ->
      refused("a ${method.uppercase()} has no body")
    else -> null
  }
}

/**
 * How long a host lets a request with a body of [bodyBytes] bytes go with nothing moving, for its HTTP client's idle limit:
 * 30 s, and for a body the time its last part takes at 32 KiB per second. A phone's system takes up to 4 MiB of a body
 * from the client at once and sends it by itself, so an upload on a slow network ends in a silence that is none. So it is
 * 30 s with no body and 158 s at most.
 */
public fun hostHttpIdleTimeout(bodyBytes: Int): Duration =
  30.seconds + (minOf(bodyBytes, SEND_BUFFER_BYTES) * 1000L / SLOWEST_UPLOAD_BYTES_PER_SECOND).milliseconds

/**
 * The answer to this request, in the form it asked for: the bytes when it [wantsBytes][HttpRequest.wantsBytes], else text.
 * [headers] is one pair per header line; names go out in lower case, a name's values are joined with ", ", and each
 * `set-cookie` is also kept on its own.
 *
 * The text is read in the charset of the byte order mark it begins with, which is dropped; else in the one its
 * `Content-Type` names; else as UTF-8. UTF-8, UTF-16 and ISO-8859-1 are read here; [decode] gives the platform's reading
 * of any other charset, or null when it does not know the charset or the bytes are not in it, and they are read as UTF-8.
 */
public fun HttpRequest.responseOf(
  status: Int,
  headers: List<Pair<String, String>>,
  body: ByteArray,
  decode: (charset: String, bytes: ByteArray) -> String? = { _, _ -> null },
): HttpResponse {
  val byName = headers.groupBy({ it.first.lowercase() }, { it.second })
  return HttpResponse(
    status = status,
    body = if (wantsBytes) "" else textOf(body, byName["content-type"]?.last(), decode),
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

/**
 * As [bodyOver], for a guest: encoding a text only to measure it holds its screen, for a second at 10 MiB on a fast Mac. So
 * a text is refused here when its length alone is over the limit (each UTF-16 unit is a byte at least), and one that only its
 * characters of more than a byte take over it is refused by the host, with the same kind. A host before 0.5.0 sends it.
 */
internal fun HttpRequest.bodySurelyOver(limit: Int): String? {
  val text = body ?: return bodyOver(limit)
  return if (text.length > limit) "the body is at least ${text.length} bytes, over the limit of $limit" else null
}

private fun refused(why: String) = HostHttpFailed(HostHttpFailureKind.Refused, why)

private fun textOf(bytes: ByteArray, contentType: String?, decode: (String, ByteArray) -> String?): String {
  when {
    bytes.beginsWith(0xEF, 0xBB, 0xBF) -> return bytes.decodeToString(startIndex = 3)
    bytes.beginsWith(0xFE, 0xFF) -> return bytes.utf16(from = 2, high = 0)
    bytes.beginsWith(0xFF, 0xFE) -> return bytes.utf16(from = 2, high = 1)
  }
  return when (val charset = contentType?.let { CHARSET.find(it) }?.groupValues?.get(1)?.lowercase()) {
    null, "utf-8", "utf8", "us-ascii" -> bytes.decodeToString()
    "iso-8859-1", "latin1" -> CharArray(bytes.size) { (bytes[it].toInt() and 0xFF).toChar() }.concatToString()
    "utf-16", "utf-16be" -> bytes.utf16(from = 0, high = 0)
    "utf-16le" -> bytes.utf16(from = 0, high = 1)
    else -> decode(charset, bytes) ?: bytes.decodeToString()
  }
}

private fun ByteArray.beginsWith(vararg mark: Int) =
  size >= mark.size && mark.indices.all { this[it] == mark[it].toByte() }

/** [high] is where a pair's high byte is, 0 or 1. An odd last byte is no character. */
private fun ByteArray.utf16(from: Int, high: Int): String {
  val units = CharArray((size - from) / 2) {
    val at = from + it * 2
    ((this[at + high].toInt() and 0xFF shl 8) or (this[at + 1 - high].toInt() and 0xFF)).toChar()
  }
  return units.concatToString() + if ((size - from) % 2 == 1) "\uFFFD" else ""
}

private fun List<HttpPair>.toPairs(): List<Pair<String, String>> = map { it.name to it.value }

private const val SEND_BUFFER_BYTES = 4 * 1024 * 1024
private const val SLOWEST_UPLOAD_BYTES_PER_SECOND = 32 * 1024

private const val SET_COOKIE = "set-cookie"
private val BETWEEN_COOKIES = Regex(""",\s*(?=[!#$%&'*+.^_`|~0-9A-Za-z-]+=)""")
private val TOKEN = Regex("""[!#$%&'*+.^_`|~0-9A-Za-z-]+""")
private val METHOD = Regex("""[A-Za-z]{1,16}""")
private val BODILESS = setOf("GET", "HEAD")

/** The charset a `Content-Type` names, without its quotes. */
private val CHARSET = Regex(""";\s*charset\s*=\s*["']?([^"';\s]+)""", RegexOption.IGNORE_CASE)
