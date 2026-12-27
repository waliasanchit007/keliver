package @@PACKAGE@@

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.CertificatePinner
import okhttp3.Headers.Companion.headersOf
import okhttp3.Request
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * An app's stricter connection to the bundle server (KeliverBundleHttp; docs/DEVICE_HOST.md, "Hardening the connection to the
 * bundle server"): it adds checks and takes none away. The iOS host's copy of these is BundleHttpIosTest.
 */
class BundleHttpTest {
  private val servers = mutableListOf<MockWebServer>()
  private val inUse = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
  private val next = pin(HeldCertificate.Builder().build())
  private val other = pin(HeldCertificate.Builder().build())

  /** What a phone that trusts [inUse] trusts. */
  private val trustsIt = HandshakeCertificates.Builder().addTrustedCertificate(inUse.certificate).build().trustManager

  @After fun stop() = servers.forEach { it.close() }

  private fun pin(of: HeldCertificate) = CertificatePinner.pin(of.certificate)

  private fun server(clients: HeldCertificate? = null, tls: Boolean = true) = MockWebServer().also { server ->
    if (tls) {
      val certificates = HandshakeCertificates.Builder().heldCertificate(inUse)
      clients?.let { certificates.addTrustedCertificate(it.certificate) }
      server.useHttps(certificates.build().sslSocketFactory())
      if (clients != null) server.requireClientAuth()
    }
    server.start()
    servers += server
  }

  private fun MockWebServer.answers(body: String = "bundle", code: Int = 200, vararg headers: String) =
    enqueue(MockResponse.Builder().code(code).headers(headersOf(*headers)).body(body).build())

  private fun MockWebServer.get(settings: KeliverBundleHttp, url: String = url("/bundles/index.json").toString()): String =
    settings.client(url("/")).newCall(Request.Builder().url(url).build()).execute().use { "${it.code} ${it.body.string()}" }

  private fun pinned(vararg pins: String) = KeliverBundleHttp(pins.toList(), null, null, trustsIt)

  private fun withHeaders(limitMillis: Long = 5_000, headers: () -> Map<String, String>?) = KeliverBundleHttp(emptyList(), null, headers, trustsIt, limitMillis)

  @Test fun aServerWithNoneOfThePinnedKeysIsNotReached() {
    val server = server()
    server.answers()
    val refused = assertThrows(BundleHttpRefused::class.java) { server.get(pinned(next, other)) }
    assertEquals(PIN_REFUSED, refused.message)
    assertEquals("pin-mismatch", reportReason("no-bundle", "the lookup failed and nothing is cached: ${refused.message}"))
    assertEquals("nothing was asked of it", 0, server.requestCount)
  }

  @Test fun eitherPinnedKeyWillDo() {
    val server = server()
    for (pins in listOf(arrayOf(pin(inUse), next), arrayOf(next, pin(inUse)))) {
      server.answers()
      assertEquals("200 bundle", server.get(pinned(*pins)))
    }
  }

  @Test fun aPinDoesNotStandInForThePhonesTrust() {
    val server = server()
    server.answers()
    val refused = assertThrows(IOException::class.java) { server.get(KeliverBundleHttp(listOf(pin(inUse), next))) }
    assertFalse("${refused.message}", PIN_REFUSED in refused.message.orEmpty())
    assertEquals(0, server.requestCount)
  }

  @Test fun theAppsCertificateIsShownToAServerThatAsks() {
    val app = HeldCertificate.Builder().commonName("app").build()
    val server = server(clients = app)
    server.answers()
    val keys = HandshakeCertificates.Builder().heldCertificate(app).build().keyManager
    assertEquals("200 bundle", server.get(KeliverBundleHttp(listOf(pin(inUse), next), keys, null, trustsIt)))
    assertThrows(IOException::class.java) { server.get(pinned(pin(inUse), next)) }
  }

  @Test fun theAppsHeadersGoWithEachRequestAndAreAskedForEachTime() {
    val server = server()
    var asked = 0
    val settings = withHeaders { mapOf("X-Gateway" to "token-${++asked}") }
    repeat(2) { server.answers() }
    repeat(2) { assertEquals("200 bundle", server.get(settings)) }
    assertEquals(listOf("token-1", "token-2"), List(2) { server.takeRequest(5, TimeUnit.SECONDS)!!.headers["X-Gateway"] })
  }

  @Test fun withoutTheAppsHeadersNothingIsSentAndNoValueIsTold() {
    val server = server()
    val never = java.util.concurrent.CountDownLatch(1)
    val cases = listOf(
      withHeaders { null } to "the app gave none",
      withHeaders { error("secret") } to "the app's code threw IllegalStateException",
      withHeaders(limitMillis = 50) { never.await().let { null } } to "the app gave none within 50 ms",
      withHeaders { mapOf("Range" to "secret") } to "'Range' is the host's own to set",
      withHeaders { mapOf("X-Gateway" to "secret\r\nHost: a") } to "'X-Gateway' is not a header name with a value in printable ASCII",
    )
    for ((settings, why) in cases) {
      val refused = assertThrows(BundleHttpRefused::class.java) { server.get(settings) }
      assertEquals("$BUNDLE_HEADERS_REFUSED: $why", refused.message)
      assertEquals("config", reportReason("no-bundle", refused.message!!))
    }
    assertEquals(0, server.requestCount)
  }

  @Test fun aRedirectIsNotFollowedAndAnotherOriginIsNotAsked() {
    val server = server()
    val elsewhere = server(tls = false)
    server.answers("", 302, "Location", elsewhere.url("/index.json").toString())
    val settings = withHeaders { mapOf("X-Gateway" to "token") }
    assertEquals("302 ", server.get(settings))
    assertThrows(BundleHttpRefused::class.java) { server.get(settings, elsewhere.url("/index.json").toString()) }
    assertEquals(0, elsewhere.requestCount)
  }

  /** The host's own client for manifests and modules, on top of the app's settings. */
  @Test fun theSizeLimitStays() {
    val server = server()
    val http = BoundedZiplineHttpClient(pinned(pin(inUse), next).client(server.url("/")), maxBytes = 10)
    fun load() = runBlocking { http.download(server.url("/module.zipline").toString(), emptyList()) }
    server.answers("1234567890")
    assertEquals("1234567890", load().utf8())
    server.enqueue(MockResponse.Builder().chunkedBody(Buffer().writeUtf8("12345678901"), 4).build())
    assertThrows(IOException::class.java) { load() }
  }

  @Test fun pinsAreTwoKeysWrittenAsPins() {
    assertFalse(KeliverBundleHttp().needsTls)
    assertTrue(pinned(next, other).needsTls)
    for (pins in listOf(listOf(next), listOf(next, next), listOf(next, "sha256/AAAA"), listOf(next, other.removePrefix("sha256/")), listOf(next, ""))) {
      assertThrows("$pins", IllegalArgumentException::class.java) { KeliverBundleHttp(pins) }
    }
  }

  @Test fun whichHeadersAnAppMayAdd() {
    assertNull(bundleHeadersProblem(mapOf("Authorization" to "Bearer a.b-c", "x-api-key" to "")))
    for (name in listOf("host", "Accept-Encoding", "TRANSFER-ENCODING", "", "a b", "a:")) assertNotNull(name, bundleHeadersProblem(mapOf(name to "v")))
    assertFalse("secret" in bundleHeadersProblem(mapOf("a" to "secret\n"))!!)
  }
}
