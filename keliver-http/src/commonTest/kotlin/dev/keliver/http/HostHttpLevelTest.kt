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
@file:OptIn(InternalKeliverGuestApi::class, ExperimentalSerializationApi::class)

package dev.keliver.http

import app.cash.zipline.ZiplineException
import dev.keliver.capabilities.GuestHostFeatures
import dev.keliver.capabilities.HOST_HTTP_FEATURE_2
import dev.keliver.capabilities.HOST_HTTP_MAX_BODY_BYTES
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.capabilities.HostHttpResponse
import dev.keliver.capabilities.HttpPair
import dev.keliver.capabilities.InternalKeliverGuestApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json

/** Bytes, repeated names and the levels: what a guest sends, what it refuses to send, and what a host makes of it. */
class HostHttpLevelTest {
  private class Provider(private val answer: (HttpRequest) -> HttpResponse = { HttpResponse(200, "[]") }) : HostHttpProvider {
    val received = mutableListOf<HttpRequest>()
    override suspend fun execute(request: HttpRequest): HttpResponse {
      received += request
      return answer(request)
    }
  }

  @AfterTest fun noHost() {
    GuestHostFeatures.source = null
  }

  private val wire = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
  }

  private val everything = HttpRequest(
    method = "POST",
    path = "/a",
    query = mapOf("q" to "1"),
    headers = mapOf("H" to "v"),
    bodyBase64 = "AAEC",
    repeatedQuery = listOf(HttpPair("tag", "a"), HttpPair("tag", "b")),
    repeatedHeaders = listOf(HttpPair("Accept", "x"), HttpPair("Accept", "y")),
    wantsBytes = true,
  )

  /** The service's messages and the capability's are the same, and converting drops nothing. */
  @Test fun theServicesMessagesAreTheCapabilitys() {
    assertEquals(
      HostHttpRequest.serializer().descriptor.elementNames.toList(),
      HttpRequest.serializer().descriptor.elementNames.toList(),
      "HttpRequest and HostHttpRequest have the same fields (and the same levels: HostHttpLevelsTest)",
    )
    assertEquals(
      HostHttpResponse.serializer().descriptor.elementNames.toList(),
      HttpResponse.serializer().descriptor.elementNames.toList(),
    )
    val sent = wire.encodeToString(HttpRequest.serializer(), everything)
    assertEquals(sent, wire.encodeToString(HostHttpRequest.serializer(), everything.toHostHttpRequest()))
    assertEquals(everything, everything.toHostHttpRequest().toHttpRequest())
    val answer = HttpResponse(200, "", mapOf("a" to "b"), "AAEC", listOf(HttpPair("set-cookie", "a=1")))
    assertEquals(answer, answer.toHostHttpResponse().toHttpResponse())
    assertEquals(
      wire.encodeToString(HttpResponse.serializer(), answer),
      wire.encodeToString(HostHttpResponse.serializer(), answer.toHostHttpResponse()),
    )
  }

  @Test fun repeatedNamesAndBytesReachTheHost() = runTest {
    GuestHostFeatures.source = { setOf(HOST_HTTP_FEATURE_2) }
    val png = byteArrayOf(-119, 80, 78, 71, 0, -1)
    val provider = Provider { request -> request.responseOf(200, emptyList(), if (request.wantsBytes) png else "[1]".encodeToByteArray()) }
    val http = KeliverHttp(provider)

    val list: List<Int> = http.get("/items", listOf("tag" to "a", "tag" to "b"))
    assertEquals(listOf(1), list)
    assertEquals(listOf("tag" to "a", "tag" to "b"), provider.received.last().queryPairs())

    assertContentEquals(png, http.getBytes("/photo"))

    http.postBytes<List<Int>>("/photo", png, contentType = "image/png")
    assertContentEquals(png, provider.received.last().bodyBytes())
    assertEquals(listOf("Content-Type" to "image/png"), provider.received.last().headerPairs())

    http.post<List<Int>, List<Int>>("/items", listOf(7), query = listOf("a" to "1", "a" to "2"))
    assertEquals("[7]", provider.received.last().body)
    assertEquals("application/json", provider.received.last().headers["Content-Type"])
  }

  /** A host built before level 2 would drop the fields and answer as if they were not there. */
  @Test fun aRequestAnOlderHostWouldDropFieldsOfIsNotSent() = runTest {
    GuestHostFeatures.source = { setOf("keliver.focus@1") }
    val provider = Provider()
    val http = KeliverHttp(provider)

    val query = assertFailsWith<HostHttpFailed> { http.get<List<Int>>("/items", listOf("tag" to "a", "tag" to "b")) }
    assertEquals(HostHttpFailureKind.Refused, query.kind)
    assertEquals(
      "HostHttp refused: the GET was not sent: it has a query name that comes more than once, which this app's host would drop. " +
        "The host must declare keliver.hostHttp@2. Keliver's hosts do from 0.5.0, while their API base is set: " +
        "keliver.apiBaseUrl on Android, API_BASE_URL in HostConfig.kt on iOS",
      query.message,
    )
    assertContains(assertFailsWith<HostHttpFailed> { http.getBytes("/photo") }.message!!, "an answer in bytes")
    assertContains(
      assertFailsWith<HostHttpFailed> { http.requestRaw(HttpRequest.of("PUT", "/photo", body = byteArrayOf(1))) }.message!!,
      "a body of bytes",
    )
    val viaCapability = provider.asHostHttp()
    assertContains(
      assertFailsWith<HostHttpFailed> {
        viaCapability.execute(HostHttpRequest.of("GET", "/items", headers = listOf("A" to "1", "a" to "2")))
      }.message!!,
      "a header that comes more than once",
    )
    assertEquals(emptyList(), provider.received)

    // What it can serve still goes out, and nothing is asked of the host for it.
    GuestHostFeatures.source = { error("a level 1 request asks for no feature") }
    http.get<List<Int>>("/items", listOf("tag" to "a", "page" to "1"))
    assertEquals(mapOf("tag" to "a", "page" to "1"), provider.received.single().query)
  }

  @Test fun beforeTheHostStartedTheAppNothingIsKnownOfItSoALevelTwoRequestIsNotSent() = runTest {
    GuestHostFeatures.source = { null }
    val provider = Provider()
    val refused = assertFailsWith<HostHttpFailed> { KeliverHttp(provider).getBytes("/photo") }
    // It can be sent later, so it is not Refused.
    assertEquals(HostHttpFailureKind.NotReady, refused.kind)
    assertContains(refused.message!!, "has not started the app yet")
    assertEquals(emptyList(), provider.received)
  }

  @Test fun aBodyOverTheLimitIsNotSent() = runTest {
    val provider = Provider()
    val http = KeliverHttp(provider)
    val text = "x".repeat(HOST_HTTP_MAX_BODY_BYTES)
    http.requestRaw(HttpRequest("POST", "/a", body = text))
    val refused = assertFailsWith<HostHttpFailed> { http.requestRaw(HttpRequest("POST", "/a", body = text + "x")) }
    assertEquals(HostHttpFailureKind.TooLarge, refused.kind)
    assertEquals(
      "HostHttp tooLarge: the POST was not sent: the body is at least 10485761 bytes, over the limit of 10485760",
      refused.message,
    )
    assertEquals(1, provider.received.size)
  }

  /** Two bytes each in UTF-8. Only encoding the text tells, which would hold the guest's screen, so the host is asked. */
  @Test fun aTextThatOnlyItsEncodingTakesOverTheLimitIsRefusedByTheHost() = runTest {
    val text = "\u00e9".repeat(HOST_HTTP_MAX_BODY_BYTES / 2)
    val provider = Provider { request -> throw ZiplineException(request.servingRefusal()!!.stackTraceToString()) }
    val refused = assertFailsWith<HostHttpFailed> {
      KeliverHttp(provider).requestRaw(HttpRequest("POST", "/a", body = text + "x"))
    }
    assertEquals(HostHttpFailureKind.TooLarge, refused.kind)
    assertEquals("HostHttp tooLarge: the body is 10485761 bytes, over the limit of 10485760", refused.message)
    assertEquals(null, HttpRequest("POST", "/a", body = text).servingRefusal())
  }

  /** As Zipline does: a host's exception reaches the guest as the text of its stack trace. */
  @Test fun whatTheHostThrewIsAFailureWithAKind() = runTest {
    suspend fun failed(thrown: String): HostHttpFailed {
      val http = KeliverHttp(Provider { throw ZiplineException(thrown) })
      val viaCapability = Provider { throw ZiplineException(thrown) }.asHostHttp()
      val failure = assertFailsWith<HostHttpFailed> { http.get<List<Int>>("/items") }
      assertEquals(failure.kind, assertFailsWith<HostHttpFailed> { viaCapability.execute(HostHttpRequest("GET", "/items")) }.kind)
      return failure
    }
    for (kind in HostHttpFailureKind.entries) {
      val failure = failed(HostHttpFailed(kind, "why").stackTraceToString())
      assertEquals(kind, failure.kind)
      assertEquals(HostHttpFailed(kind, "why").message, failure.message)
    }
    assertEquals(HostHttpFailureKind.Other, failed("x.Y: HostHttp fromLater: why\n\tat z").kind)
    // A host of the 0.4 line, or an app's own: only the class is told, as the text may hold the URL.
    val unnamed = failed("java.net.ConnectException: Failed to connect to api.example.com/1.2.3.4:443\n\tat z")
    assertEquals(HostHttpFailureKind.Other, unnamed.kind)
    assertEquals("HostHttp other: the host threw java.net.ConnectException", unnamed.message)
    assertEquals("HostHttp other: the host threw an exception", failed("api.example.com/items is gone").message)
    // No service under the name, as Zipline says it, with the exception's class or without: a host with no API base binds none.
    for (prefix in listOf("", "app.cash.zipline.ZiplineApiMismatchException: ")) {
      val unbound = failed("${prefix}no such service (service closed?)\n\tcalled service:\n\t\tHostHttp\n\tavailable services:\n\t\tstorage")
      assertEquals(HostHttpFailureKind.Refused, unbound.kind)
      assertEquals(
        "HostHttp refused: this app's host has no HTTP service, or the service was closed. Keliver's hosts have it while their API base is set: " +
          "keliver.apiBaseUrl on Android, API_BASE_URL in HostConfig.kt on iOS",
        unbound.message,
      )
    }
    // Only Zipline's exception is the host's: a fake's own error in a unit test stays what it is.
    assertFailsWith<IllegalStateException> { KeliverHttp(Provider { error("a fake's") }).get<List<Int>>("/items") }
  }

  @Test fun aCallersOwnContentTypeIsSentOnceInAnyCase() = runTest {
    GuestHostFeatures.source = { setOf(HOST_HTTP_FEATURE_2) }
    val provider = Provider()
    val http = KeliverHttp(provider)
    val own = "content-type" to "text/csv"
    http.post<Int, List<Int>>("/a", 1, headers = mapOf(own))
    http.put<Int, List<Int>>("/a", 1, headers = mapOf(own))
    http.post<Int, List<Int>>("/a", 1, query = listOf("q" to "1"), headers = listOf(own))
    http.put<Int, List<Int>>("/a", 1, query = listOf("q" to "1"), headers = listOf(own))
    http.postBytes<List<Int>>("/a", byteArrayOf(1), headers = listOf(own))
    http.putBytes<List<Int>>("/a", byteArrayOf(1), headers = listOf(own))
    assertEquals(6, provider.received.size)
    for (request in provider.received) assertEquals(listOf(own), request.headerPairs())
  }

  @Test fun aHostRefusesWhatItCannotServeWhole() {
    assertNull(HttpRequest("GET", "/a").servingRefusal())
    assertNull(everything.servingRefusal())
    val newer = wire.decodeFromString(HttpRequest.serializer(), """{"method":"GET","path":"/a","level":4,"new":1}""")
    assertEquals(
      "HostHttp refused: the request needs level 4 of the HTTP service, and this host has level 3",
      newer.servingRefusal()?.message,
    )
    // A host's own, lower limit; and none above the service's.
    assertNull(HttpRequest("POST", "/a", body = "1234").servingRefusal(maxBodyBytes = 4))
    assertNull(HttpRequest.of("POST", "/a", body = ByteArray(4)).servingRefusal(maxBodyBytes = 4))
    for (request in listOf(HttpRequest("POST", "/a", body = "12345"), HttpRequest.of("POST", "/a", body = ByteArray(5)))) {
      assertEquals("HostHttp tooLarge: the body is 5 bytes, over the limit of 4", request.servingRefusal(maxBodyBytes = 4)?.message)
    }
    val huge = HttpRequest("POST", "/a", body = "x".repeat(HOST_HTTP_MAX_BODY_BYTES + 1))
    assertEquals(
      "HostHttp tooLarge: the body is 10485761 bytes, over the limit of 10485760",
      huge.servingRefusal(maxBodyBytes = Int.MAX_VALUE)?.message,
    )
  }

  /** What Android's and iOS's HTTP clients would each treat in their own way. */
  @Test fun aHostRefusesWhatThePlatformsReadDifferently() {
    val served = listOf(
      HttpRequest("get", "a/b.c/..d"),
      HttpRequest("DELETE", "/a", body = "x"),
      HttpRequest("GET", "/a", headers = mapOf("X-Tag" to "a\tb ~", "Accept" to "")),
    )
    for (request in served) assertNull(request.servingRefusal(), "$request")

    val refused = listOf(
      // "..;x" and ".;x": a server that drops what follows a ';' reads them as ".." and ".".
      "path" to listOf("a/../b", "./a", "a\\b", "a/..;/b", "..;x/b", ".;/a", "a/.;x/b").map { HttpRequest("GET", it) },
      "method" to listOf("", "G T", "GET\n", "ABCDEFGHIJKLMNOPQ").map { HttpRequest(it, "/a") },
      "header" to listOf("X" to "Zoë", "X" to "a\nb", "X" to "a\u0000", "X" to "a\u007F", "" to "a", "X Y" to "a", "Zoë" to "a")
        .flatMap { listOf(HttpRequest("GET", "/a", headers = mapOf(it)), HttpRequest.of("GET", "/a", headers = listOf("X" to "a", it))) },
      "has no body" to listOf(
        HttpRequest("GET", "/a", body = ""),
        HttpRequest("head", "/a", body = "x"),
        HttpRequest.of("GET", "/a", body = byteArrayOf(1)),
      ),
    )
    for ((word, requests) in refused) {
      for (request in requests) {
        val why = request.servingRefusal()
        assertEquals(HostHttpFailureKind.Refused, why?.kind, "$request")
        assertContains(why?.message.orEmpty(), word)
      }
    }
  }

  @Test fun anAnswersTextIsReadInItsOwnCharset() {
    val asked = mutableListOf<String>()
    fun read(contentType: String?, vararg bytes: Int): String = HttpRequest("GET", "/a")
      .responseOf(200, listOfNotNull(contentType?.let { "Content-Type" to it }), ByteArray(bytes.size) { bytes[it].toByte() }) { charset, _ ->
        asked += charset
        "as $charset".takeIf { charset == "windows-1252" }
      }.body
    // UTF-8 unless it says otherwise.
    assertEquals("é", read(null, 0xC3, 0xA9))
    assertEquals("é", read("application/json", 0xC3, 0xA9))
    assertEquals("é", read("text/plain; charset=UTF-8", 0xC3, 0xA9))
    assertEquals("", read("text/plain; charset=utf-16"))
    // The charset it names, however it is written.
    assertEquals("é", read("text/plain; charset=iso-8859-1", 0xE9))
    assertEquals("é", read("text/plain;format=flowed; CharSet = \"ISO-8859-1\"", 0xE9))
    assertEquals("é", read("text/plain; charset=utf-16", 0x00, 0xE9))
    assertEquals("é", read("text/plain; charset=utf-16le", 0xE9, 0x00))
    // A byte order mark says more than the header, and is no text.
    assertEquals("é", read("application/json", 0xEF, 0xBB, 0xBF, 0xC3, 0xA9))
    assertEquals("é", read("text/plain; charset=iso-8859-1", 0xEF, 0xBB, 0xBF, 0xC3, 0xA9))
    assertEquals("é", read("text/plain; charset=utf-8", 0xFE, 0xFF, 0x00, 0xE9))
    assertEquals("é", read("text/plain; charset=utf-16", 0xFF, 0xFE, 0xE9, 0x00))
    assertEquals(emptyList(), asked)
    // Any other is the platform's to read; one it does not know is read as UTF-8.
    assertEquals("as windows-1252", read("text/plain; charset='Windows-1252'", 0x80))
    assertEquals("é", read("text/plain; charset=x-none", 0xC3, 0xA9))
    assertEquals(listOf("windows-1252", "x-none"), asked)
  }

  @Test fun anAnswerIsBuiltTheSameWayOnEveryHost() {
    val headers = listOf("Content-Type" to "text/plain", "Vary" to "A", "vary" to "B", "Set-Cookie" to "a=1", "Set-Cookie" to "b=2")
    val text = HttpRequest("GET", "/a").responseOf(200, headers, "hi".encodeToByteArray())
    assertEquals("hi", text.body)
    assertNull(text.bodyBase64)
    assertEquals(mapOf("content-type" to "text/plain", "vary" to "A, B", "set-cookie" to "a=1, b=2"), text.headers)
    assertEquals(listOf("a=1", "b=2"), text.headerValues("Set-Cookie"))
    assertEquals(listOf("A, B"), text.headerValues("Vary"))

    val bytes = HttpRequest.of("GET", "/a", wantsBytes = true).responseOf(200, headers, byteArrayOf(0, -1)) { _, _ -> error("no text was asked for") }
    assertEquals("", bytes.body)
    assertContentEquals(byteArrayOf(0, -1), bytes.bytes())
  }

  @Test fun aJoinedSetCookieIsSplitBetweenCookiesOnly() {
    assertEquals(
      listOf("a=1; Expires=Wed, 21 Oct 2026 07:28:00 GMT; Path=/", "b=2; Secure", "c=3"),
      splitSetCookie("a=1; Expires=Wed, 21 Oct 2026 07:28:00 GMT; Path=/, b=2; Secure,c=3"),
    )
    assertEquals(listOf("a=1"), splitSetCookie("a=1"))
  }

  @Test fun anErrorAnsweredInBytesIsReadAsText() = runTest {
    val provider = Provider { it.responseOf(404, emptyList(), "no such photo".encodeToByteArray()) }
    val error = assertFailsWith<KeliverHttpException> { KeliverHttp(provider).getBytes("/photo") }
    assertEquals("no such photo", error.body)
  }
}
