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

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json

/** The HTTP service's messages on the wire: what each level has, and that a level says what it needs. */
class HostHttpLevelsTest {
  /** As Zipline encodes a call: defaults written, unknown keys ignored (so an older host drops a new field silently). */
  private val wire = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
  }

  /**
   * A field added to a message without a level of its own fails here. An older host drops a field it does not know, and
   * only a level lets the guest refuse to send it. So: a new row, a new [HOST_HTTP_LEVEL] and host feature, the request's
   * `level` raised in its `init`, the guest's check (keliver-http's HostHttpAdapter.kt) and the hosts' declarations.
   */
  @Test fun everyFieldBelongsToALevel() {
    val request = mapOf(
      1 to setOf("method", "path", "query", "headers", "body"),
      2 to setOf("bodyBase64", "repeatedQuery", "repeatedHeaders", "wantsBytes", "level"),
    )
    val response = mapOf(
      1 to setOf("status", "body", "headers"),
      2 to setOf("bodyBase64", "repeatedHeaders"),
    )
    assertEquals(request.values.flatten().toSet(), HostHttpRequest.serializer().descriptor.elementNames.toSet())
    assertEquals(response.values.flatten().toSet(), HostHttpResponse.serializer().descriptor.elementNames.toSet())
    assertEquals(setOf("name", "value"), HttpPair.serializer().descriptor.elementNames.toSet())
    // Level 3 is a call of its own (HostHttpProvider.executeWithProgress), with no field.
    val withoutFields = setOf(3)
    assertEquals(HOST_HTTP_LEVEL, (request.keys + withoutFields).max())
    assertEquals("keliver.hostHttp@${request.keys.max()}", HOST_HTTP_FEATURE_2)
    assertEquals("keliver.hostHttp@$HOST_HTTP_LEVEL", HOST_HTTP_FEATURE_3)
    assertEquals("HostHttp@${request.keys.max()}", HOST_HTTP_CAPABILITY_2)
  }

  @Test fun aLevelOneRequestIsTheSameOnTheWireAsBefore() {
    assertEquals(
      """{"method":"GET","path":"/a","query":{"q":"1"},"headers":{"H":"v"},"body":null}""",
      wire.encodeToString(HostHttpRequest.serializer(), HostHttpRequest("GET", "/a", mapOf("q" to "1"), mapOf("H" to "v"))),
    )
    assertEquals(
      """{"status":200,"body":"ok","headers":{}}""",
      wire.encodeToString(HostHttpResponse.serializer(), HostHttpResponse(200, "ok")),
    )
  }

  @Test fun eachLevelTwoFieldRaisesTheLevelAndCarriesIt() {
    val plain = HostHttpRequest("GET", "/a")
    assertEquals(1, plain.level)
    val pair = listOf(HttpPair("a", "b"))
    for (request in listOf(
      plain.copy(bodyBase64 = "AA=="),
      plain.copy(repeatedQuery = pair),
      plain.copy(repeatedHeaders = pair),
      plain.copy(wantsBytes = true),
    )) {
      assertEquals(2, request.level, "$request")
      val sent = wire.encodeToString(HostHttpRequest.serializer(), request)
      assertEquals(true, """"level":2""" in sent, sent)
      assertEquals(request, wire.decodeFromString(HostHttpRequest.serializer(), sent))
    }
  }

  @Test fun aLevelNewerThanThisVersionIsKeptWhenReadSoThatAHostCanRefuseIt() {
    val read = wire.decodeFromString(
      HostHttpRequest.serializer(),
      """{"method":"GET","path":"/a","level":4,"somethingNew":true}""",
    )
    assertEquals(4, read.level)
  }

  @Test fun ofUsesTheOldFieldsUnlessANameRepeats() {
    val plain = HostHttpRequest.of("GET", "/a", listOf("x" to "1", "y" to "2"), listOf("Accept" to "text/plain"))
    assertEquals(HostHttpRequest("GET", "/a", mapOf("x" to "1", "y" to "2"), mapOf("Accept" to "text/plain")), plain)
    assertEquals(1, plain.level)

    val repeated = HostHttpRequest.of(
      "GET",
      "/a",
      query = listOf("tag" to "a", "page" to "1", "tag" to "b"),
      headers = listOf("Accept" to "text/plain", "accept" to "text/html"),
    )
    // All of them in one list, so that their order is kept.
    assertEquals(emptyMap(), repeated.query)
    assertEquals(listOf(HttpPair("tag", "a"), HttpPair("page", "1"), HttpPair("tag", "b")), repeated.repeatedQuery)
    assertEquals(emptyMap(), repeated.headers)
    assertEquals(listOf(HttpPair("Accept", "text/plain"), HttpPair("accept", "text/html")), repeated.repeatedHeaders)
  }

  @Test fun bytesTravelUnchanged() {
    val bytes = ByteArray(256) { it.toByte() }
    val request = HostHttpRequest.of("POST", "/a", body = bytes)
    val answer = HostHttpResponse(200, body = "", bodyBase64 = request.bodyBase64)
    assertContentEquals(bytes, answer.bytes())
    assertEquals("caf\u00e9", HostHttpResponse(200, body = "", bodyBase64 = "Y2Fmw6k=").text())
    assertEquals("caf\u00e9", HostHttpResponse(200, "caf\u00e9").bytes().decodeToString())
    assertFailsWith<IllegalArgumentException> { HostHttpRequest("POST", "/a", body = "text", bodyBase64 = "AA==") }
  }

  @Test fun anAnswersHeadersAreFoundWhateverTheirCase() {
    val answer = HostHttpResponse(
      200,
      "",
      headers = mapOf("content-type" to "text/plain", "set-cookie" to "a=1, b=2"),
      repeatedHeaders = listOf(HttpPair("set-cookie", "a=1"), HttpPair("set-cookie", "b=2")),
    )
    assertEquals("text/plain", answer.header("Content-Type"))
    assertEquals(listOf("text/plain"), answer.headerValues("Content-Type"))
    assertEquals(listOf("a=1", "b=2"), answer.headerValues("Set-Cookie"))
    assertNull(answer.header("ETag"))
    assertEquals(emptyList(), answer.headerValues("ETag"))
  }
}
