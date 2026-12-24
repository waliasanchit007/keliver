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

import dev.keliver.capabilities.GuestHostFeatures
import dev.keliver.capabilities.HOST_HTTP_FEATURE_2
import dev.keliver.capabilities.HOST_HTTP_MAX_BODY_BYTES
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

    val query = assertFailsWith<HostHttpNotSentException> { http.get<List<Int>>("/items", listOf("tag" to "a", "tag" to "b")) }
    assertEquals(
      "HTTP GET /items was not sent: it has a query name that comes more than once, which this app's host would drop. " +
        "The host must declare keliver.hostHttp@2 (Keliver's hosts do from 0.5.0)",
      query.message,
    )
    assertContains(assertFailsWith<HostHttpNotSentException> { http.getBytes("/photo") }.message!!, "an answer in bytes")
    assertContains(
      assertFailsWith<HostHttpNotSentException> { http.requestRaw(HttpRequest.of("PUT", "/photo", body = byteArrayOf(1))) }.message!!,
      "a body of bytes",
    )
    val viaCapability = provider.asHostHttp()
    assertContains(
      assertFailsWith<HostHttpNotSentException> {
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
    val refused = assertFailsWith<HostHttpNotSentException> { KeliverHttp(provider).getBytes("/photo") }
    assertContains(refused.message!!, "has not started the app yet")
    assertEquals(emptyList(), provider.received)
  }

  @Test fun aBodyOverTheLimitIsNotSent() = runTest {
    val provider = Provider()
    val http = KeliverHttp(provider)
    // Two bytes each in UTF-8, so the limit is over at half as many characters.
    val text = "\u00e9".repeat(HOST_HTTP_MAX_BODY_BYTES / 2)
    http.requestRaw(HttpRequest("POST", "/a", body = text))
    val refused = assertFailsWith<HostHttpNotSentException> { http.requestRaw(HttpRequest("POST", "/a", body = text + "x")) }
    assertEquals("HTTP POST /a was not sent: the body is 10485761 bytes, over the limit of 10485760", refused.message)
    assertEquals(1, provider.received.size)
  }

  @Test fun aHostRefusesWhatItCannotServeWhole() {
    assertNull(HttpRequest("GET", "/a").servingRefusal())
    assertNull(everything.servingRefusal())
    val newer = wire.decodeFromString(HttpRequest.serializer(), """{"method":"GET","path":"/a","level":3,"new":1}""")
    assertEquals("the request needs level 3 of the HTTP service, and this host has level 2", newer.servingRefusal())
    // A host's own, lower limit; and none above the service's.
    assertNull(HttpRequest("POST", "/a", body = "1234").servingRefusal(maxBodyBytes = 4))
    assertEquals("the body is 5 bytes, over the limit of 4", HttpRequest("POST", "/a", body = "12345").servingRefusal(maxBodyBytes = 4))
    assertEquals("the body is 5 bytes, over the limit of 4", HttpRequest.of("POST", "/a", body = ByteArray(5)).servingRefusal(maxBodyBytes = 4))
    assertNull(HttpRequest.of("POST", "/a", body = ByteArray(4)).servingRefusal(maxBodyBytes = 4))
    val huge = HttpRequest("POST", "/a", body = "x".repeat(HOST_HTTP_MAX_BODY_BYTES + 1))
    assertEquals("the body is 10485761 bytes, over the limit of 10485760", huge.servingRefusal(maxBodyBytes = Int.MAX_VALUE))
  }

  @Test fun anAnswerIsBuiltTheSameWayOnEveryHost() {
    val headers = listOf("Content-Type" to "text/plain", "Vary" to "A", "vary" to "B", "Set-Cookie" to "a=1", "Set-Cookie" to "b=2")
    val text = HttpRequest("GET", "/a").responseOf(200, headers, "hi".encodeToByteArray())
    assertEquals("hi", text.body)
    assertNull(text.bodyBase64)
    assertEquals(mapOf("content-type" to "text/plain", "vary" to "A, B", "set-cookie" to "a=1, b=2"), text.headers)
    assertEquals(listOf("a=1", "b=2"), text.headerValues("Set-Cookie"))
    assertEquals(listOf("A, B"), text.headerValues("Vary"))

    val bytes = HttpRequest.of("GET", "/a", wantsBytes = true).responseOf(200, headers, byteArrayOf(0, -1)) { error("no text was asked for") }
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
