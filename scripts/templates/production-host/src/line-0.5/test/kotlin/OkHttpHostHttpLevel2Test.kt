package @@PACKAGE@@

import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.capabilities.HttpPair
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.http.toHttpRequest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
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

  private fun failure(block: () -> Unit): String {
    try {
      block()
    } catch (e: Exception) {
      return "${e.message}"
    }
    fail("nothing was refused")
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
    val latin1 = MockResponse.Builder().code(200).addHeader("Content-Type", "text/plain; charset=iso-8859-1")
      .body(Buffer().write("né".toByteArray(Charsets.ISO_8859_1)))
    server.enqueue(latin1.build())
    val response = send(HttpRequest("GET", "/name"))
    assertEquals("né", response.body)
    assertNull(response.bodyBase64)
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
      assertEquals("HostHttp refused: the body is 11 bytes, over the limit of 10", failure { send(request, limited) })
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
      assertEquals("HostHttp: the answer is larger than 10 bytes", failure { send(HttpRequest("GET", "/notes"), limited) })
    }
    answer("1234567890")
    assertEquals("1234567890", send(HttpRequest("GET", "/notes"), limited).body)
  }

  @Test fun theSizeAHeadAnswerNamesIsNotItsOwn() {
    server.enqueue(MockResponse.Builder().code(200).setHeader("Content-Length", "5000").build())
    assertEquals("5000", send(HttpRequest("HEAD", "/photos/1"), http(maxBodyBytes = 10)).headers["content-length"])
  }

  @Test fun aRequestFromANewerKeliverIsRefusedAndNothingIsSent() {
    val newer = Json.decodeFromString(HttpRequest.serializer(), """{"method":"GET","path":"/items","level":3}""")
    val why = failure { send(newer) }
    assertTrue(why, "the request needs level 3 of the HTTP service, and this host has level 2" in why)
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
}
