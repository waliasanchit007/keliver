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
package dev.keliver.http.fixtures

import dev.drewhamilton.poko.Poko
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.capabilities.HostHttpResponse
import dev.keliver.capabilities.HttpPair
import kotlin.io.encoding.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

// The public value types below are Poko classes, not data classes: they have value
// equality, hashCode and toString, but no `copy` or `componentN`. A later field can then
// be added with a default value, and the old constructor kept as a secondary one,
// without breaking binary compatibility (a data class's `copy` signature can't be kept).

/** The on-disk HTTP fixture set (`formatVersion` 1), as reviewed into an app repository. */
@Serializable
@Poko
public class HttpFixtureSet(
  public val formatVersion: Int,
  /**
   * ISO-8601 instant. Date rules are the caller's: this module has no clock, and
   * [HttpFixtureMatcher] neither parses [recordedAt] nor [expiresAt] nor refuses an
   * expired set.
   */
  public val recordedAt: String,
  /** ISO-8601 instant after which the caller should refuse the set; see [recordedAt]. */
  public val expiresAt: String? = null,
  /** Header names that take part in matching, compared lower-cased. */
  public val matchHeaders: List<String> = listOf("accept", "content-type"),
  public val entries: List<HttpFixtureEntry>,
  /**
   * Keys redacted beyond the built-in pattern when the set was recorded (the relay's
   * `additionalSensitiveKeys`), compared lower-cased. [HttpFixtureMatcher] redacts a live
   * request with them too, so a value recorded as `<redacted>` under one of them matches,
   * and refuses a set where one is left unredacted. Absent in older files: empty.
   */
  public val redactedKeys: List<String> = emptyList(),
)

/**
 * One recorded exchange. Entries with the same normalised request replay in file order;
 * `reuse = true` (only allowed on the last of them) repeats that response once the
 * sequence reaches it.
 */
@Serializable
@Poko
public class HttpFixtureEntry(
  public val request: HostHttpRequest,
  public val response: HostHttpResponse,
  public val reuse: Boolean = false,
)

/** The outcome of [HttpFixtureMatcher.select]. */
public sealed interface HttpFixtureSelection {
  /** Serve [response]; the caller stores [nextIndex] as the cursor for this request key. */
  @Poko
  public class Match(
    public val response: HostHttpResponse,
    public val nextIndex: Int,
  ) : HttpFixtureSelection

  /** No outbound call is ever made: answer with [HttpFixtureMatcher.MISS_STATUS] and [reason]. */
  @Poko
  public class Miss(public val reason: String) : HttpFixtureSelection
}

/**
 * The exact-match rules, identical wherever fixtures replay (relay preview or a debug host).
 *
 * A request matches on its normalised key: upper-cased method, path, query sorted by key
 * (a repeated key's values in the order sent), the lower-cased [HttpFixtureSet.matchHeaders]
 * only, and the body. Sensitive query values and JSON keys (the built-in pattern plus
 * [HttpFixtureSet.redactedKeys]) are redacted exactly as recording redacted them, and a
 * JSON text body is compared re-encoded (whitespace ignored, key order kept); any other
 * body, bytes ([HostHttpRequest.bodyBase64]) included, is compared byte for byte and is
 * never redacted. A body of bytes never matches a text one.
 *
 * Construction validates the set and throws [IllegalArgumentException] on a bad one:
 * `formatVersion` 1, at least one entry, unique and non-sensitive match headers, relative
 * request paths, no [HttpFixtureRedaction.sensitiveHeaders] in a request or a response,
 * sensitive query values and JSON keys (at any depth) already redacted, no form-encoded
 * request body with a sensitive key ([HttpFixtureRedaction.sensitiveFormKey]), bodies of at most
 * [MAX_BODY_BYTES] bytes, text without control characters other than tab, LF and CR, bytes in
 * valid Base64 that do not hide text with one of those sensitive keys, and
 * `reuse = true` only on the last of a request's duplicates. It does not check the dates.
 *
 * Stateless: the caller owns cursors (per session, per [requestKey]) and passes the index.
 */
public class HttpFixtureMatcher(set: HttpFixtureSet) {
  private val matchHeaders: List<String> = set.matchHeaders.map { it.lowercase() }
  private val redactedKeys: Set<String> = set.redactedKeys.mapTo(LinkedHashSet()) { it.lowercase() }
  private val entriesByKey: Map<String, List<HttpFixtureEntry>>

  init {
    validate(set)
    // Each entry's key is computed once, after its entry has passed validation.
    entriesByKey = set.entries.groupBy { requestKey(it.request) }
    entriesByKey.values.forEach { entries ->
      require(entries.dropLast(1).none { it.reuse }) {
        "reuse=true is allowed only on the final duplicate request"
      }
    }
  }

  /**
   * The key two requests must share to match, for keying the caller's cursors.
   *
   * Opaque: compare keys for equality and nothing else. Its content (today the normalised
   * request, redacted) is not part of the API and may change in any release, for example
   * to a digest, so don't parse it, show it or store it across versions.
   */
  public fun requestKey(request: HostHttpRequest): String {
    val headers = request.allHeaders().groupBy({ it.name.lowercase() }, { it.value })
    val query = request.allQuery().map { (key, value) ->
      key to if (HttpFixtureRedaction.isSensitiveKey(key, redactedKeys)) REDACTED else value
    }
    val body = request.body?.let { HttpFixtureRedaction.redactJson(it, redactedKeys) }.orEmpty()
    return buildString {
      append(request.method.uppercase())
      append('\n')
      append(request.path)
      append('\n')
      // The sort is stable: a name's own values keep the order they were sent in.
      append(query.sortedBy { it.first }.joinToString("&") { "${it.first}=${it.second}" })
      append('\n')
      append(matchHeaders.sorted().joinToString("&") { "$it=${headers[it].orEmpty().joinToString(", ")}" })
      append('\n')
      append(body)
      request.bodyBase64?.let {
        append("\nbytes ")
        append(it)
      }
    }
  }

  /**
   * The response at cursor [index] for [request]'s key, or a miss. It comes in the form the
   * request asked for ([HostHttpRequest.wantsBytes]), whichever way the fixture holds the body.
   */
  public fun select(request: HostHttpRequest, index: Int): HttpFixtureSelection {
    val candidates = entriesByKey[requestKey(request)]
      ?: return HttpFixtureSelection.Miss("no matching request")
    val entry = candidates.getOrNull(index)
      ?: candidates.lastOrNull()?.takeIf { it.reuse }
      ?: return HttpFixtureSelection.Miss("matching response sequence exhausted")
    return HttpFixtureSelection.Match(
      entry.response.inFormOf(request),
      if (entry.reuse) index else index + 1,
    )
  }

  private fun validate(set: HttpFixtureSet) {
    require(set.formatVersion == 1) { "unsupported formatVersion ${set.formatVersion}" }
    require(set.entries.isNotEmpty()) { "fixture set has no entries" }
    require(matchHeaders.distinct().size == matchHeaders.size) { "matchHeaders must be unique" }
    require(matchHeaders.none { it in HttpFixtureRedaction.sensitiveHeaders }) {
      "sensitive headers cannot participate in matching"
    }
    require(redactedKeys.none { it.isBlank() }) { "redactedKeys must not be blank" }
    set.entries.forEach { validateEntry(it, redactedKeys) }
  }

  public companion object {
    /** The status a replay miss answers with ("424-style"). */
    public const val MISS_STATUS: Int = 424

    /** Largest request or response body a fixture may hold, in bytes (1 MiB; a text body counts in UTF-8). */
    public const val MAX_BODY_BYTES: Int = 1024 * 1024

    /** True when [request]'s body, text or bytes, is over [MAX_BODY_BYTES], so that no fixture can match it. */
    public fun isBodyTooLarge(request: HostHttpRequest): Boolean =
      (request.body?.let(::utf8Length) ?: 0) > MAX_BODY_BYTES ||
        (request.bodyBase64?.let(::base64Length) ?: 0) > MAX_BODY_BYTES
  }
}

/** Redaction rules shared by recording and matching: a key matches if either side redacts it. */
public object HttpFixtureRedaction {
  /** Headers that never appear in a fixture and never participate in matching. */
  public val sensitiveHeaders: Set<String> = setOf(
    "authorization",
    "proxy-authorization",
    "cookie",
    "set-cookie",
    "x-api-key",
    "x-auth-token",
  )

  private val sensitiveKeys = Regex(
    "(?:^|[_-])(token|secret|password|session|authorization|api[_-]?key|email|phone|account|card|ssn|dob)(?:$|[_-])",
    RegexOption.IGNORE_CASE,
  )

  /**
   * True when [key] (a query key or a JSON object key) names a sensitive value: it
   * matches the built-in pattern, or it is one of [additionalKeys]. Both sides are
   * compared lower-cased, so `"Nickname"` matches `setOf("nickname")` and the reverse.
   */
  public fun isSensitiveKey(key: String, additionalKeys: Set<String> = emptySet()): Boolean =
    isSensitive(key, additionalKeys.lowercased())

  /**
   * [body] with every sensitive JSON key's value replaced, at any depth (inside nested
   * objects and arrays), and re-encoded without insignificant whitespace. Any other body
   * — one that isn't a JSON object or array, a bare JSON literal such as `42` or `OK`
   * included — is returned unchanged: it has no keys, so it is neither redacted nor
   * normalised, and it replays and matches byte for byte.
   */
  public fun redactJson(body: String, additionalKeys: Set<String> = emptySet()): String {
    val element = jsonContainer(body) ?: return body
    val additional = additionalKeys.lowercased()

    fun redact(value: JsonElement): JsonElement = when (value) {
      is JsonObject -> JsonObject(
        value.mapValues { (key, child) ->
          if (isSensitive(key, additional)) JsonPrimitive(REDACTED) else redact(child)
        },
      )
      is JsonArray -> JsonArray(value.map(::redact))
      is JsonPrimitive -> value
    }

    return Json.encodeToString(JsonElement.serializer(), redact(element))
  }

  /**
   * True when [body] is a JSON object or array: the only bodies [redactJson] redacts and
   * normalises. A bare token that a lenient reader would take for a JSON literal
   * (`a=1&password=x`, `OK`) is not one, so a recorder can use this to refuse a body it
   * has no way to redact.
   */
  public fun isJsonContainer(body: String): Boolean = jsonContainer(body) != null

  /**
   * The first sensitive key of [body] read as an `application/x-www-form-urlencoded`
   * body, or null when it has none or is not one. [body] is read as a form when
   * [contentType] names that media type, or when it has a form's shape: no whitespace
   * inside, at least one `=`, and not a JSON object or array. Keys are percent-decoded
   * (`+` is a space) and are also checked part by part (`user[password]`, `user.password`).
   *
   * A form body is never redacted, so a fixture can't hold one with a sensitive key:
   * recording refuses it and [HttpFixtureMatcher] refuses a set whose request has one.
   */
  public fun sensitiveFormKey(
    body: String,
    contentType: String? = null,
    additionalKeys: Set<String> = emptySet(),
  ): String? {
    val text = body.trim()
    val declared = contentType?.substringBefore(';')?.trim()
      .equals(FORM_MEDIA_TYPE, ignoreCase = true)
    val shaped = '=' in text && text.none { it.isWhitespace() } && text.first() != '{' && text.first() != '['
    if (!declared && !shaped) return null
    val additional = additionalKeys.lowercased()
    for (pair in text.split('&')) {
      val key = formDecode(pair.substringBefore('='))
      if (key.isEmpty()) continue
      if (isSensitive(key, additional)) return key
      if (key.split('[', ']', '.').any { it.isNotEmpty() && isSensitive(it, additional) }) return key
    }
    return null
  }

  private fun isSensitive(key: String, lowercasedAdditional: Set<String>): Boolean =
    key.lowercase() in lowercasedAdditional || sensitiveKeys.containsMatchIn(key)

  private fun Set<String>.lowercased(): Set<String> =
    if (all { it == it.lowercase() }) this else mapTo(HashSet()) { it.lowercase() }
}

private const val REDACTED = "<redacted>"

private const val FORM_MEDIA_TYPE = "application/x-www-form-urlencoded"

/** A form key or value decoded: `+` is a space, `%XX` a UTF-8 byte; a malformed escape stays as written. */
private fun formDecode(text: String): String {
  if ('%' !in text && '+' !in text) return text
  val utf8 = text.replace('+', ' ').encodeToByteArray()
  val out = ByteArray(utf8.size)
  var n = 0
  var i = 0
  while (i < utf8.size) {
    val hex = if (utf8[i] == '%'.code.toByte() && i + 2 < utf8.size) {
      "${utf8[i + 1].toInt().toChar()}${utf8[i + 2].toInt().toChar()}".toIntOrNull(16)
    } else {
      null
    }
    if (hex != null) {
      out[n++] = hex.toByte()
      i += 3
    } else {
      out[n++] = utf8[i++]
    }
  }
  return out.decodeToString(0, n)
}

/**
 * [body] parsed, when it is a JSON object or array. Only a body whose first
 * non-whitespace character is `{` or `[` is parsed at all: kotlinx's tree parser also
 * reads any bare token without whitespace or JSON punctuation (`a=1&b=2`, `OK`) as a
 * literal, and a primitive is not-JSON here (re-encoding it would only drop its
 * surrounding whitespace, a recorded `OK\n` replaying as `OK`). Skipping the parse also
 * keeps large text and HTML bodies cheap.
 */
private fun jsonContainer(body: String): JsonElement? {
  val first = body.firstOrNull { !it.isWhitespace() }
  if (first != '{' && first != '[') return null
  return runCatching { Json.parseToJsonElement(body) }.getOrNull()
    ?.takeIf { it is JsonObject || it is JsonArray }
}

/**
 * [body]'s UTF-8 length, without allocating. A lone surrogate counts as U+FFFD's three
 * bytes, the most any platform's [String.encodeToByteArray] writes for it.
 */
private fun utf8Length(body: String): Int {
  var bytes = 0
  var i = 0
  while (i < body.length) {
    val c = body[i]
    bytes += when {
      c.code < 0x80 -> 1
      c.code < 0x800 -> 2
      c.isHighSurrogate() && i + 1 < body.length && body[i + 1].isLowSurrogate() -> {
        i++
        4
      }
      else -> 3
    }
    i++
  }
  return bytes
}

private fun validateEntry(entry: HttpFixtureEntry, redactedKeys: Set<String>) {
  val request = entry.request
  // HostHttpRequest's own init refuses these paths first (also when a fixture file is
  // decoded); the fixture rule is kept here so it doesn't rest on that class alone.
  require(request.path.startsWith('/') && "://" !in request.path) {
    "request path must be relative: ${request.path}"
  }
  val response = entry.response
  validateHeaders(request.allHeaders(), "request")
  validateHeaders(response.headers.toHttpPairs() + response.repeatedHeaders, "response")
  request.allQuery().forEach { (key, value) ->
    require(!HttpFixtureRedaction.isSensitiveKey(key, redactedKeys) || value == REDACTED) {
      "sensitive query key '$key' must be redacted"
    }
  }
  request.body?.let { body ->
    validateBody(body, "request", redactedKeys)
    validateForm(body, request, redactedKeys)
  }
  request.bodyBase64?.let { encoded ->
    validateBytes(encoded, "request", redactedKeys)?.let { validateForm(it, request, redactedKeys) }
  }
  validateBody(response.body, "response", redactedKeys)
  response.bodyBase64?.let {
    require(response.body.isEmpty()) { "response has a text body and a Base64 body" }
    validateBytes(it, "response", redactedKeys)
  }
}

private fun validateHeaders(headers: List<HttpPair>, scope: String) {
  val sensitive = headers.firstOrNull { it.name.lowercase() in HttpFixtureRedaction.sensitiveHeaders }?.name
  require(sensitive == null) { "$scope contains forbidden header '$sensitive'" }
}

private fun validateForm(body: String, request: HostHttpRequest, redactedKeys: Set<String>) {
  val contentType = request.allHeaders().firstOrNull { it.name.equals("content-type", ignoreCase = true) }?.value
  val formKey = HttpFixtureRedaction.sensitiveFormKey(body, contentType, redactedKeys)
  require(formKey == null) {
    "form-encoded request body has sensitive key '$formKey' (form bodies are not redacted)"
  }
}

/** Returns the text the bytes are, if they are text: a sensitive value must not pass because it is in Base64. */
private fun validateBytes(encoded: String, scope: String, redactedKeys: Set<String>): String? {
  require(base64Length(encoded) <= HttpFixtureMatcher.MAX_BODY_BYTES) { "$scope body exceeds 1 MiB" }
  val bytes = requireNotNull(runCatching { Base64.decode(encoded) }.getOrNull()) { "$scope body is not valid Base64" }
  val text = runCatching { bytes.decodeToString(throwOnInvalidSequence = true) }.getOrNull() ?: return null
  jsonContainer(text)?.let { requireNoSensitiveJson(it, redactedKeys) }
  return text
}

/** The number of bytes [encoded] holds, without decoding it. */
private fun base64Length(encoded: String): Int =
  encoded.length / 4 * 3 - encoded.takeLast(2).count { it == '=' }

private fun Map<String, String>.toHttpPairs(): List<HttpPair> = map { (name, value) -> HttpPair(name, value) }

private fun HostHttpRequest.allHeaders(): List<HttpPair> = headers.toHttpPairs() + repeatedHeaders

private fun HostHttpRequest.allQuery(): List<HttpPair> = query.toHttpPairs() + repeatedQuery

/** Bytes to a request that asked for bytes, text to one that did not, as a host answers. */
private fun HostHttpResponse.inFormOf(request: HostHttpRequest): HostHttpResponse = when {
  request.wantsBytes == (bodyBase64 != null) -> this
  request.wantsBytes -> copy(body = "", bodyBase64 = Base64.encode(bytes()))
  else -> copy(body = text(), bodyBase64 = null)
}

private fun validateBody(body: String, scope: String, redactedKeys: Set<String>) {
  require(utf8Length(body) <= HttpFixtureMatcher.MAX_BODY_BYTES) {
    "$scope body exceeds 1 MiB"
  }
  require(body.none { it.code < 0x20 && it != '\t' && it != '\n' && it != '\r' }) {
    "$scope body contains unsupported control characters"
  }
  val element = jsonContainer(body) ?: return
  requireNoSensitiveJson(element, redactedKeys)
}

private fun requireNoSensitiveJson(element: JsonElement, redactedKeys: Set<String>) {
  when (element) {
    is JsonObject -> element.forEach { (key, value) ->
      if (HttpFixtureRedaction.isSensitiveKey(key, redactedKeys)) {
        require(value is JsonPrimitive && value.content == REDACTED) {
          "sensitive JSON key '$key' must be redacted"
        }
      }
      requireNoSensitiveJson(value, redactedKeys)
    }
    is JsonArray -> element.forEach { requireNoSensitiveJson(it, redactedKeys) }
    is JsonPrimitive -> Unit
  }
}
