package @@PACKAGE@@

import dev.keliver.capabilities.HOST_HTTP_MAX_TIMEOUT_SECONDS
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import platform.Foundation.NSError
import platform.Foundation.NSThread
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDelegateProtocol
import platform.darwin.NSObject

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

  private fun failure(kind: HostHttpFailureKind, block: () -> Unit): String {
    val failed = assertFailsWith<HostHttpFailed> { block() }
    assertEquals(kind, failed.kind, failed.message)
    return "${failed.message}"
  }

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
      val why = failure(HostHttpFailureKind.TooLarge) { send(request, maxBodyBytes = 10) }
      assertEquals("HostHttp tooLarge: the body is 11 bytes, over the limit of 10", why)
    }
    assertTrue(server.requests.isEmpty())
  }

  @Test fun anAnswerOverTheLimitIsRefusedWhetherOrNotItSaysItsSize() {
    for (sized in listOf(true, false)) {
      answer("12345678901", sized = sized)
      val why = failure(HostHttpFailureKind.TooLarge) { send(HttpRequest("GET", "/notes"), maxBodyBytes = 10) }
      assertEquals("HostHttp tooLarge: the answer is larger than 10 bytes", why)
    }
    answer("1234567890")
    assertEquals("1234567890", send(HttpRequest("GET", "/notes"), maxBodyBytes = 10).body)
  }

  @Test fun aTextAnswerIsReadInItsOwnCharset() {
    fun read(contentType: String, body: String): String {
      answer(body, "Content-Type: $contentType")
      return send(HttpRequest("GET", "/name")).body
    }
    // The server sends UTF-8, so the two bytes of an é are two characters in a charset of one byte each.
    assertEquals("nÃ©", read("text/plain; charset=iso-8859-1", "né"))
    // One that only the platform knows.
    assertEquals("nÃ©", read("text/plain; Charset=\"Windows-1252\"", "né"))
    // None named, and one nobody knows: UTF-8.
    assertEquals("né", read("application/json", "né"))
    assertEquals("né", read("text/plain; charset=x-none", "né"))
    // A byte order mark is not text, and says more than the header.
    assertEquals("{}", read("application/json", "\uFEFF{}"))
    assertEquals("né", read("text/plain; charset=iso-8859-1", "\uFEFFné"))
    // Bytes the test's server cannot send.
    assertEquals("5 €", textIn("windows-1252", byteArrayOf('5'.code.toByte(), ' '.code.toByte(), -128)))
    assertNull(textIn("x-none", byteArrayOf(1)))
  }

  @Test fun aTextBodyArrivesAsUtf8WithTheContentTypeTheGuestWrote() {
    fun contentTypes(sent: String) = sent.substringBefore("\r\n\r\n").split("\r\n")
      .filter { it.startsWith("Content-Type:", ignoreCase = true) }.map { it.substringAfter(':').trim() }
    // One body that is not ASCII: LocalServer counts characters, so it waits its 5 s for the byte it thinks is missing.
    for ((contentType, body) in listOf("application/json" to "n", "text/plain; charset=iso-8859-1" to "né", null to "n")) {
      send(HttpRequest("POST", "/notes", headers = contentType?.let { mapOf("content-type" to it) }.orEmpty(), body = body))
      val sent = server.requests.last()
      assertEquals(body, sent.substringAfter("\r\n\r\n"))
      // A body with no type is bytes of no type, and says so, the same on Android: left alone, NSURLSession would call it
      // a form's.
      assertEquals(listOf(contentType ?: "application/octet-stream"), contentTypes(sent))
    }
    send(HttpRequest("POST", "/notes/refresh"))
    assertEquals(emptyList(), contentTypes(server.requests.last()))
  }

  @Test fun whatThePlatformsWouldEachTreatInTheirOwnWayIsRefused() {
    val refused = listOf(
      HttpRequest("GET", "/a/../b"),
      HttpRequest("G T", "/a"),
      HttpRequest("GET", "/a", headers = mapOf("X-Name" to "Zoë")),
      HttpRequest.of("GET", "/a", headers = listOf("X-Name" to "a", "X-Name" to "b\nc")),
      HttpRequest("GET", "/a", headers = mapOf("X Name" to "a")),
      HttpRequest("GET", "/a", body = "b"),
    )
    for (request in refused) {
      val why = failure(HostHttpFailureKind.Refused) { send(request) }
      assertTrue(listOf("/a", "Zoë", "X-Name", "X Name").none { it in why }, why)
    }
    assertTrue(server.requests.isEmpty())
  }

  @Test fun aServerThatIsNotThereIsOffline() {
    val gone = LocalServer().also { it.stop() }
    val http = NSURLSessionHostHttp("http://127.0.0.1:${gone.port}/api")
    val why = failure(HostHttpFailureKind.Offline) { runBlocking { http.execute(HttpRequest("GET", "/secret")) } }
    assertTrue("secret" !in why && "127.0.0.1" !in why, why)
  }

  @Test fun aConnectionLostDuringTheAnswerIsOffline() {
    server.respond = { "HTTP/1.1 200 OK\r\nContent-Length: 500\r\nConnection: close\r\n\r\nshort" }
    failure(HostHttpFailureKind.Offline) { send(HttpRequest("GET", "/items")) }
  }

  @Test fun aConnectionClosedDuringTheHandshakeIsOffline() {
    server.respondRaw = { } // closes without a word
    val http = NSURLSessionHostHttp("https://127.0.0.1:${server.port}/api")
    failure(HostHttpFailureKind.Offline) { runBlocking { http.execute(HttpRequest("GET", "/items")) } }
  }

  @Test fun eachFailureHasItsKind() {
    val kinds = mapOf(
      -1001L to HostHttpFailureKind.Timeout,
      -1003L to HostHttpFailureKind.Offline,
      -1004L to HostHttpFailureKind.Offline,
      -1005L to HostHttpFailureKind.Offline,
      -1009L to HostHttpFailureKind.Offline,
      -1020L to HostHttpFailureKind.Offline,
      -1200L to HostHttpFailureKind.Tls,
      -1202L to HostHttpFailureKind.Tls,
      -1022L to HostHttpFailureKind.Refused,
      -1011L to HostHttpFailureKind.Other,
    )
    for ((code, kind) in kinds) assertEquals(kind, urlSessionFailed("NSURLErrorDomain", code).kind, "$code")
    for (closed in listOf(-9805L, -9806L, -9816L)) {
      assertEquals(HostHttpFailureKind.Offline, urlSessionFailed("NSURLErrorDomain", -1200L, closed).kind, "$closed")
    }
    // A fatal alert, a certificate no root signed, no common cipher.
    for (refused in listOf(-9802L, -9807L, -9824L)) {
      assertEquals(HostHttpFailureKind.Tls, urlSessionFailed("NSURLErrorDomain", -1200L, refused).kind, "$refused")
    }
    assertEquals(HostHttpFailureKind.Tls, urlSessionFailed("NSURLErrorDomain", -1202L, stream = -9807L).kind)
    assertEquals(HostHttpFailureKind.Other, urlSessionFailed("another", -1001L).kind)
  }

  @Test fun anAnswerThatDoesNotComeFailsAtTheLimit() {
    server.respond = {
      NSThread.sleepForTimeInterval(2.0)
      ""
    }
    val http = NSURLSessionHostHttp("http://127.0.0.1:${server.port}/api", timeout = 300.milliseconds)
    val why = failure(HostHttpFailureKind.Timeout) { runBlocking { http.execute(HttpRequest("GET", "/items")) } }
    assertEquals("HostHttp timeout: no whole answer within 300ms", why)
  }

  @Test fun anUploadMayBeSilentForLongerThanARequestWithNoBody() {
    fun idleSeconds(body: ByteArray?) = hostHttpCall("http://127.0.0.1/api", "POST", body).timeoutInterval
    assertEquals(30.0, idleSeconds(null))
    assertEquals(62.0, idleSeconds(ByteArray(1024 * 1024)))
    assertEquals(158.0, idleSeconds(ByteArray(10 * 1024 * 1024)))
  }

  @Test fun theHostsLimitOnTimeMayBeTenMinutesAndNoMore() {
    val base = "http://127.0.0.1:${server.port}/api"
    NSURLSessionHostHttp(base, timeout = HOST_HTTP_MAX_TIMEOUT_SECONDS.seconds)
    assertFailsWith<IllegalArgumentException> { NSURLSessionHostHttp(base, timeout = (HOST_HTTP_MAX_TIMEOUT_SECONDS + 1).seconds) }
  }

  @Test fun noCookieIsKeptAndTheGuestMaySendItsOwn() {
    val http = NSURLSessionHostHttp("http://127.0.0.1:${server.port}/api")
    fun get(path: String, headers: Map<String, String> = emptyMap()) =
      runBlocking { http.execute(HttpRequest("GET", path, headers = headers)) }
    fun cookiesSent() = server.requests.last().split("\r\n").filter { it.startsWith("Cookie:", ignoreCase = true) }
    answer("", "Set-Cookie: sid=1; Path=/")
    assertEquals(listOf("sid=1; Path=/"), get("/login").headerValues("Set-Cookie"))
    get("/me")
    assertEquals(emptyList(), cookiesSent())
    get("/me", mapOf("Cookie" to "sid=2"))
    assertEquals(listOf("Cookie: sid=2"), cookiesSent())
  }

  @Test fun aCancelledCallStopsTheRequestAndLogsNothing() {
    // Far longer than the waits below: only a stopped request lets the session finish.
    server.respond = {
      NSThread.sleepForTimeInterval(20.0)
      ""
    }
    val invalidated = CompletableDeferred<Unit>()
    val session = NSURLSession.sessionWithConfiguration(
      configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration,
      delegate = object : NSObject(), NSURLSessionDelegateProtocol {
        override fun URLSession(session: NSURLSession, didBecomeInvalidWithError: NSError?) {
          invalidated.complete(Unit)
        }
      },
      delegateQueue = null,
    )
    val logged = mutableListOf<String>()
    runBlocking {
      val call = launch(Dispatchers.Default) {
        sendForAnswer(session, getRequest("http://127.0.0.1:${server.port}/api/items", 30.0), 1000) { logged += it }
      }
      withTimeout(5.seconds) { while (server.requests.isEmpty()) delay(10.milliseconds) }
      call.cancelAndJoin()
      // Invalid once every task has ended and its delegate has been told.
      session.finishTasksAndInvalidate()
      withTimeout(5.seconds) { invalidated.await() }
    }
    assertEquals(emptyList(), logged)
  }

  @Test fun theSizeAHeadAnswerNamesIsNotItsOwn() {
    server.respond = { "HTTP/1.1 200 OK\r\nContent-Length: 5000\r\nConnection: close\r\n\r\n" }
    assertEquals("5000", send(HttpRequest("HEAD", "/photos/1"), maxBodyBytes = 10).headers["content-length"])
  }

  @Test fun aRequestFromANewerKeliverIsRefusedAndNothingIsSent() {
    val newer = Json.decodeFromString(HttpRequest.serializer(), """{"method":"GET","path":"/items","level":4}""")
    val why = failure(HostHttpFailureKind.Refused) { send(newer) }
    assertTrue("the request needs level 4 of the HTTP service, and this host has level 3" in why, why)
    assertTrue(server.requests.isEmpty())
  }
}
