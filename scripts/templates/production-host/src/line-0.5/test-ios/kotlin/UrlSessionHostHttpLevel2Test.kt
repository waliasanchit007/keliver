package @@PACKAGE@@

import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json

/**
 * `keliver.hostHttp@2` on iOS, the same cases as the Android host's OkHttpHostHttpLevel2Test: every field of a request reaches the
 * server, an answer comes back as it was sent, and what the host cannot carry is refused, never cut or dropped
 * (docs/DEVICE_HOST.md, "What HostHttp carries").
 */
class UrlSessionHostHttpLevel2Test {
  private val server = LocalServer()

  @AfterTest fun stop() = server.stop()

  private fun send(request: HttpRequest, maxBodyBytes: Int = 1000): HttpResponse = runBlocking {
    NSURLSessionHostHttp("http://127.0.0.1:${server.port}/api", maxBodyBytes = maxBodyBytes).execute(request)
  }

  private fun answer(body: String, vararg headers: String, sized: Boolean = true) {
    val lines = headers.toList() + "Connection: close" +
      (if (sized) listOf("Content-Length: ${body.encodeToByteArray().size}") else emptyList())
    server.respond = { "HTTP/1.1 200 OK\r\n${lines.joinToString("\r\n")}\r\n\r\n$body" }
  }

  private fun failure(block: () -> Unit): String = "${assertFails { block() }.message}"

  @Test fun aBodyOfBytesArrivesAsItWas() {
    // Bytes that no text field would carry, and that the test's server, which reads text, can show.
    val bytes = byteArrayOf(1, 0, 2, 127)
    send(HttpRequest.of("POST", "/photos", headers = listOf("Content-Type" to "image/png"), body = bytes))
    val sent = server.requests.single()
    assertContentEquals(bytes, sent.substringAfter("\r\n\r\n").encodeToByteArray())
    assertTrue("Content-Type: image/png" in sent, sent)
  }

  @Test fun anAnswerInBytesComesBackAsItWas() {
    answer("n\u0000é")
    val response = send(HttpRequest.of("GET", "/photos/1", wantsBytes = true))
    assertContentEquals("n\u0000é".encodeToByteArray(), response.bytes())
    assertEquals("", response.body)
    assertEquals("n\u0000é", send(HttpRequest("GET", "/photos/1")).body)
  }

  @Test fun repeatedQueryNamesAndHeadersAllGoOutInOrder() {
    val query = listOf("tag" to "new", "page" to "1", "tag" to "sale")
    send(HttpRequest.of("GET", "/items", query = query, headers = listOf("X-Tag" to "a", "x-tag" to "b")))
    val sent = server.requests.single()
    assertTrue(sent.startsWith("GET /api/items?tag=new&page=1&tag=sale HTTP/1.1\r\n"), sent)
    // NSURLSession writes them as one line, which is the same header to a server.
    val values = sent.substringBefore("\r\n\r\n").split("\r\n").filter { it.startsWith("X-Tag:", ignoreCase = true) }
      .flatMap { it.substringAfter(':').split(',') }.map { it.trim() }
    assertEquals(listOf("a", "b"), values)
  }

  @Test fun answerHeaderNamesAreInLowerCaseAndEachCookieIsKept() {
    val cookies = listOf("a=1; Expires=Wed, 21 Oct 2026 07:28:00 GMT", "b=2")
    answer("", "ETag: \"1\"", "Set-Cookie: ${cookies[0]}", "Set-Cookie: ${cookies[1]}")
    val response = send(HttpRequest("GET", "/items"))
    assertEquals("\"1\"", response.headers["etag"])
    assertTrue(response.headers.keys.all { it == it.lowercase() }, "${response.headers.keys}")
    assertEquals(cookies, response.headerValues("Set-Cookie"))
  }

  @Test fun aBodyOverTheLimitIsRefusedBeforeAnythingIsSent() {
    for (request in listOf(HttpRequest("POST", "/notes", body = "12345678901"), HttpRequest.of("POST", "/notes", body = ByteArray(11)))) {
      val why = failure { send(request, maxBodyBytes = 10) }
      assertTrue("the body is 11 bytes, over the limit of 10" in why, why)
    }
    assertTrue(server.requests.isEmpty())
  }

  @Test fun anAnswerOverTheLimitIsRefusedWhetherOrNotItSaysItsSize() {
    for (sized in listOf(true, false)) {
      answer("12345678901", sized = sized)
      assertEquals("HostHttp: the answer is larger than 10 bytes", failure { send(HttpRequest("GET", "/notes"), maxBodyBytes = 10) })
    }
    answer("1234567890")
    assertEquals("1234567890", send(HttpRequest("GET", "/notes"), maxBodyBytes = 10).body)
  }

  @Test fun theSizeAHeadAnswerNamesIsNotItsOwn() {
    server.respond = { "HTTP/1.1 200 OK\r\nContent-Length: 5000\r\nConnection: close\r\n\r\n" }
    assertEquals("5000", send(HttpRequest("HEAD", "/photos/1"), maxBodyBytes = 10).headers["content-length"])
  }

  @Test fun aRequestFromANewerKeliverIsRefusedAndNothingIsSent() {
    val newer = Json.decodeFromString(HttpRequest.serializer(), """{"method":"GET","path":"/items","level":3}""")
    val why = failure { send(newer) }
    assertTrue("the request needs level 3 of the HTTP service, and this host has level 2" in why, why)
    assertTrue(server.requests.isEmpty())
  }
}
