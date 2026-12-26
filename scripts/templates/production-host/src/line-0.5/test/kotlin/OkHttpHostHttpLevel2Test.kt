package @@PACKAGE@@

import app.cash.zipline.loader.asZiplineHttpClient
import dev.keliver.capabilities.HOST_HTTP_MAX_TIMEOUT_SECONDS
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.capabilities.HttpPair
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.http.toHttpRequest
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * `keliver.hostHttp@2` on Android: every field of a request reaches the server, an answer comes back as it was sent, and what
 * the host cannot carry is refused, never cut or dropped (docs/DEVICE_HOST.md, "What HostHttp carries").
 */
class OkHttpHostHttpLevel2Test {
  private val server = MockWebServer()

  /** Bytes that are not text: a PNG's first ones. */
  private val png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10, 0, -1)

  @Before fun start() = server.start()

  @After fun stop() = server.close()

  private fun http(maxBodyBytes: Int = 1000, appOwnsCredentials: Boolean = false) =
    OkHttpHostHttp(OkHttpClient(), server.url("/api/"), appOwnsCredentials = appOwnsCredentials, maxBodyBytes = maxBodyBytes)

  private fun send(request: HttpRequest, http: OkHttpHostHttp = http()): HttpResponse = runBlocking { http.execute(request) }

  private fun sent(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!

  private fun answer(body: String = "", vararg headers: Pair<String, String>) {
    server.enqueue(MockResponse.Builder().code(200).body(body).apply { headers.forEach { (k, v) -> addHeader(k, v) } }.build())
  }

  private fun failure(kind: HostHttpFailureKind, block: () -> Unit): String {
    try {
      block()
    } catch (e: HostHttpFailed) {
      assertEquals(e.message, kind, e.kind)
      return "${e.message}"
    }
    fail("nothing failed")
    return ""
  }

  @Test fun aBodyOfBytesArrivesAsItWas() {
    answer()
    send(HttpRequest.of("POST", "/photos", headers = listOf("Content-Type" to "image/png"), body = png))
    val request = sent()
    assertArrayEquals(png, request.body!!.toByteArray())
    assertEquals("image/png", request.headers["Content-Type"])
  }

  @Test fun anAnswerInBytesComesBackAsItWas() {
    server.enqueue(MockResponse.Builder().code(200).body(Buffer().write(png)).build())
    val response = send(HttpRequest.of("GET", "/photos/1", wantsBytes = true))
    assertArrayEquals(png, response.bytes())
    assertEquals("", response.body)
  }

  @Test fun aTextAnswerIsReadInItsOwnCharset() {
    fun read(contentType: String, body: ByteArray): String {
      server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Type", contentType).body(Buffer().write(body)).build())
      return send(HttpRequest("GET", "/name")).also { assertNull(it.bodyBase64) }.body
    }
    assertEquals("né", read("text/plain; charset=iso-8859-1", byteArrayOf('n'.code.toByte(), -23)))
    // One that only the platform knows.
    assertEquals("5 €", read("text/plain; Charset=\"Windows-1252\"", byteArrayOf('5'.code.toByte(), ' '.code.toByte(), -128)))
    // None named, and one nobody knows: UTF-8.
    assertEquals("né", read("application/json", "né".toByteArray()))
    assertEquals("né", read("text/plain; charset=x-none", "né".toByteArray()))
    // A byte order mark is not text, and says more than the header.
    assertEquals("{}", read("application/json", byteArrayOf(-17, -69, -65) + "{}".toByteArray()))
    assertEquals("né", read("text/plain; charset=iso-8859-1", byteArrayOf(-1, -2) + "né".toByteArray(Charsets.UTF_16LE)))
  }

  @Test fun aTextBodyArrivesAsUtf8WithTheContentTypeTheGuestWrote() {
    for (contentType in listOf("application/json", "text/plain; charset=iso-8859-1", null)) {
      answer()
      send(HttpRequest("POST", "/notes", headers = contentType?.let { mapOf("content-type" to it) }.orEmpty(), body = "né"))
      val request = sent()
      assertEquals("né", request.body!!.utf8())
      // A body with no type is bytes of no type, and says so, the same on iOS.
      assertEquals(listOf(contentType ?: "application/octet-stream"), request.headers.values("Content-Type"))
    }
    answer()
    send(HttpRequest("POST", "/notes/refresh"))
    assertNull(sent().headers["Content-Type"])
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
      assertTrue(why, listOf("/a", "Zoë", "X-Name", "X Name").none { it in why })
    }
    assertEquals(0, server.requestCount)
  }

  @Test fun aServerThatIsNotThereIsOffline() {
    val http = http()
    server.close()
    val why = failure(HostHttpFailureKind.Offline) { send(HttpRequest("GET", "/secret"), http) }
    assertTrue(why, "secret" !in why && "localhost" !in why && "127.0.0.1" !in why)
  }

  @Test fun eachFailureHasItsKindAndNoneOfItsText() {
    val kinds = mapOf(
      java.net.SocketTimeoutException(URL) to HostHttpFailureKind.Timeout,
      java.io.InterruptedIOException(URL) to HostHttpFailureKind.Timeout,
      java.net.UnknownHostException(URL) to HostHttpFailureKind.Offline,
      java.net.ConnectException(URL) to HostHttpFailureKind.Offline,
      java.net.SocketException(URL) to HostHttpFailureKind.Offline,
      java.io.EOFException(URL) to HostHttpFailureKind.Offline,
      java.net.ProtocolException("unexpected end of stream on $URL") to HostHttpFailureKind.Offline,
      javax.net.ssl.SSLException(URL) to HostHttpFailureKind.Offline,
      javax.net.ssl.SSLHandshakeException(URL) to HostHttpFailureKind.Tls,
      javax.net.ssl.SSLHandshakeException(URL).initCause(java.security.cert.CertificateException(URL)) as Exception to HostHttpFailureKind.Tls,
      javax.net.ssl.SSLHandshakeException(URL).initCause(java.io.EOFException(URL)) as Exception to HostHttpFailureKind.Offline,
      javax.net.ssl.SSLPeerUnverifiedException(URL) to HostHttpFailureKind.Tls,
      java.net.UnknownServiceException(URL) to HostHttpFailureKind.Refused,
      java.io.IOException(URL) to HostHttpFailureKind.Other,
      IllegalStateException(URL) to HostHttpFailureKind.Other,
    )
    for ((thrown, kind) in kinds) {
      val failed = hostHttpFailed(thrown)
      assertEquals("$thrown", kind, failed.kind)
      assertTrue(failed.message, URL !in failed.message.orEmpty())
      assertNull(failed.cause)
    }
    val refused = HostHttpRefused("no")
    assertTrue(hostHttpFailed(refused) === refused)
  }

  @Test fun whatAnAppsInterceptorThrowsIsOther() {
    val client = OkHttpClient.Builder().addInterceptor { error("a token") }.build()
    val why = failure(HostHttpFailureKind.Other) { send(HttpRequest("GET", "/items"), OkHttpHostHttp(client, server.url("/api/"))) }
    assertEquals("HostHttp other: no answer (IllegalStateException)", why)
  }

  @Test fun aCancelledCallStopsTheRequest() {
    server.enqueue(MockResponse.Builder().code(200).headersDelay(20, TimeUnit.SECONDS).build())
    val client = OkHttpClient()
    val http = OkHttpHostHttp(client, server.url("/api/"))
    runBlocking {
      val call = CoroutineScope(Dispatchers.Default).launch { http.execute(HttpRequest("GET", "/items")) }
      sent()
      assertEquals(1, client.dispatcher.runningCallsCount())
      withTimeout(5.seconds) {
        call.cancelAndJoin()
        while (client.dispatcher.runningCallsCount() > 0) delay(10.milliseconds)
      }
    }
  }

  @Test fun anUploadMayBeSilentForLongerThanARequestWithNoBody() {
    val limits = mutableListOf<Pair<Int, Int>>()
    val client = OkHttpClient.Builder().readTimeout(7, TimeUnit.SECONDS).addInterceptor { chain ->
      limits += chain.readTimeoutMillis() to chain.writeTimeoutMillis()
      chain.proceed(chain.request())
    }.build()
    fun limitsOf(body: ByteArray?, appOwnsCredentials: Boolean = false): Pair<Int, Int> {
      answer()
      val http = OkHttpHostHttp(client, server.url("/api/"), appOwnsCredentials = appOwnsCredentials)
      send(HttpRequest.of("POST", "/photos", body = body), http)
      return limits.last()
    }
    assertEquals(30_000 to 30_000, limitsOf(null))
    assertEquals(62_000 to 30_000, limitsOf(ByteArray(1024 * 1024)))
    assertEquals(158_000 to 30_000, limitsOf(ByteArray(5 * 1024 * 1024)))
    // An app's own client keeps its own (OkHttp's 10 s to write).
    assertEquals(7_000 to 10_000, limitsOf(ByteArray(1024 * 1024), appOwnsCredentials = true))
  }

  @Test fun theHostsLimitOnTimeMayBeTenMinutesAndNoMore() {
    OkHttpHostHttp(OkHttpClient(), server.url("/api/"), timeout = HOST_HTTP_MAX_TIMEOUT_SECONDS.seconds)
    assertThrows(IllegalArgumentException::class.java) {
      OkHttpHostHttp(OkHttpClient(), server.url("/api/"), timeout = (HOST_HTTP_MAX_TIMEOUT_SECONDS + 1).seconds)
    }
  }

  /** Without an app's own client both share the host's: a guest's request may take ten minutes, and a bundle load has far less. */
  @Test fun manySlowRequestsDoNotHoldUpABundlesDownload() {
    val answered = java.util.concurrent.CountDownLatch(1)
    server.dispatcher = object : mockwebserver3.Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        if (request.url.encodedPath.startsWith("/api/")) answered.await(20, TimeUnit.SECONDS)
        return MockResponse.Builder().code(200).body("ok").build()
      }
    }
    val client = OkHttpClient()
    val http = OkHttpHostHttp(client, server.url("/api/"), timeout = HOST_HTTP_MAX_TIMEOUT_SECONDS.seconds)
    runBlocking {
      val slow = List(2 * client.dispatcher.maxRequestsPerHost) { async(Dispatchers.IO) { http.execute(HttpRequest("GET", "/report")) } }
      try {
        repeat(slow.size) { sent() } // all of them wait for their answer
        val module = withTimeout(5.seconds) { client.asZiplineHttpClient().download("${server.url("/bundles/app.zipline")}", emptyList()) }
        assertEquals("ok", module.utf8())
      } finally {
        answered.countDown()
      }
      assertEquals(setOf("ok"), slow.map { it.await().body }.toSet())
    }
  }

  @Test fun noCookieIsKeptAndTheGuestMaySendItsOwn() {
    val http = http()
    answer("", "Set-Cookie" to "sid=1; Path=/")
    assertEquals(listOf("sid=1; Path=/"), send(HttpRequest("GET", "/login"), http).headerValues("Set-Cookie"))
    sent()
    answer()
    send(HttpRequest("GET", "/me"), http)
    assertNull(sent().headers["Cookie"])
    answer()
    send(HttpRequest("GET", "/me", headers = mapOf("Cookie" to "sid=2")), http)
    assertEquals("sid=2", sent().headers["Cookie"])
  }

  @Test fun anAnswerThatTricklesInFailsAtTheLimit() {
    server.enqueue(MockResponse.Builder().code(200).body("x".repeat(30)).throttleBody(1, 100, TimeUnit.MILLISECONDS).build())
    val http = OkHttpHostHttp(OkHttpClient(), server.url("/api/"), timeout = 300.milliseconds)
    val why = failure(HostHttpFailureKind.Timeout) { send(HttpRequest("GET", "/items"), http) }
    assertEquals("HostHttp timeout: no whole answer within 300ms", why)
  }

  @Test fun repeatedQueryNamesAndHeadersAllGoOutInOrder() {
    answer()
    send(
      HttpRequest.of(
        "GET",
        "/items",
        query = listOf("tag" to "new", "page" to "1", "tag" to "sale"),
        headers = listOf("X-Tag" to "a", "x-tag" to "b"),
      ),
    )
    val request = sent()
    assertEquals("tag=new&page=1&tag=sale", request.url.encodedQuery)
    assertEquals(listOf("a", "b"), request.headers.values("X-Tag"))
  }

  @Test fun aHeaderTheHostDropsIsDroppedWhenRepeatedToo() {
    answer()
    val pairs = listOf("Cookie" to "a", "Cookie" to "b", "Host" to "elsewhere.example.com", "X-Trace" to "1")
    send(HttpRequest.of("GET", "/items", headers = pairs), http(appOwnsCredentials = true))
    val request = sent()
    assertNull(request.headers["Cookie"])
    assertEquals(server.url("/").host, request.url.host)
    assertEquals("1", request.headers["X-Trace"])
  }

  @Test fun answerHeaderNamesAreInLowerCaseAndEachCookieIsKept() {
    val cookies = listOf("a=1; Expires=Wed, 21 Oct 2026 07:28:00 GMT", "b=2")
    answer("", "ETag" to "\"1\"", "Set-Cookie" to cookies[0], "Set-Cookie" to cookies[1], "X-Tag" to "a", "x-tag" to "b")
    val response = send(HttpRequest("GET", "/items"))
    assertEquals("\"1\"", response.headers["etag"])
    assertTrue("${response.headers.keys}", response.headers.keys.all { it == it.lowercase() })
    assertEquals("a, b", response.headers["x-tag"])
    assertEquals(cookies, response.headerValues("Set-Cookie"))
  }

  @Test fun withTheAppsOwnClientNoCookieIsHandedBack() {
    answer("", "Set-Cookie" to "a=1", "Set-Cookie" to "b=2")
    val response = send(HttpRequest("GET", "/items"), http(appOwnsCredentials = true))
    assertEquals(emptyList<String>(), response.headerValues("set-cookie"))
  }

  @Test fun aBodyOverTheLimitIsRefusedBeforeAnythingIsSent() {
    val limited = http(maxBodyBytes = 10)
    for (request in listOf(HttpRequest("POST", "/notes", body = "12345678901"), HttpRequest.of("POST", "/notes", body = ByteArray(11)))) {
      assertEquals("HostHttp tooLarge: the body is 11 bytes, over the limit of 10", failure(HostHttpFailureKind.TooLarge) { send(request, limited) })
    }
    assertEquals(0, server.requestCount)
    answer()
    assertEquals(200, send(HttpRequest.of("POST", "/notes", body = ByteArray(10)), limited).status)
  }

  @Test fun anAnswerOverTheLimitIsRefusedWhetherOrNotItSaysItsSize() {
    val limited = http(maxBodyBytes = 10)
    answer("12345678901")
    server.enqueue(MockResponse.Builder().code(200).chunkedBody("12345678901", 3).build())
    repeat(2) {
      val why = failure(HostHttpFailureKind.TooLarge) { send(HttpRequest("GET", "/notes"), limited) }
      assertEquals("HostHttp tooLarge: the answer is larger than 10 bytes", why)
    }
    answer("1234567890")
    assertEquals("1234567890", send(HttpRequest("GET", "/notes"), limited).body)
  }

  @Test fun theSizeAHeadAnswerNamesIsNotItsOwn() {
    server.enqueue(MockResponse.Builder().code(200).setHeader("Content-Length", "5000").build())
    assertEquals("5000", send(HttpRequest("HEAD", "/photos/1"), http(maxBodyBytes = 10)).headers["content-length"])
  }

  @Test fun aRequestFromANewerKeliverIsRefusedAndNothingIsSent() {
    val newer = Json.decodeFromString(HttpRequest.serializer(), """{"method":"GET","path":"/items","level":4}""")
    val why = failure(HostHttpFailureKind.Refused) { send(newer) }
    assertTrue(why, "the request needs level 4 of the HTTP service, and this host has level 3" in why)
    assertEquals(0, server.requestCount)
  }

  @Test fun aRequestThatNeedsMoreThanAPrefetchGivesNeverTakesOne() {
    val prefetch = KeliverPrefetch("/items", mapOf("tag" to "new"))
    val same = HostHttpRequest("GET", "/items", query = mapOf("tag" to "new")).toHttpRequest()
    assertTrue(prefetch.matches(same, emptyMap()))
    assertTrue(!prefetch.matches(same.copy(wantsBytes = true), emptyMap()))
    assertTrue(!prefetch.matches(same.copy(repeatedQuery = listOf(HttpPair("tag", "sale"))), emptyMap()))
    assertTrue(!prefetch.matches(same.copy(repeatedHeaders = listOf(HttpPair("X-Tag", "a"))), emptyMap()))
  }

  private companion object {
    /** Stands for what an exception's own text may hold. */
    const val URL = "https://api.example.com/items/7"
  }
}
