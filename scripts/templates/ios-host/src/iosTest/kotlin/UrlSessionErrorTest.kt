package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.runBlocking

/**
 * The lookup's request keeps NSURLSession's error code (IosHttp.kt's UrlSessionError), which the first start's rule reads
 * (LookupStall.kt): a connection refused is NSURLErrorCannotConnectToHost (-1004), a stall to ask again after, on a simulator.
 */
class UrlSessionErrorTest {
  @Test
  fun aRefusedConnectionKeepsItsCodeAndIsAStall() {
    // Port 1 on the loopback: nothing listens, the connection is refused at once (no network needed, no real wait).
    val e = assertFailsWith<UrlSessionError> {
      runBlocking { sendBounded(getRequest("http://127.0.0.1:1/bundles/index.json", timeoutSeconds = 5.0), 1_000_000L, timeout = 8.seconds) }
    }
    assertEquals(NS_URL_ERROR_DOMAIN, e.domain)
    assertEquals(URL_ERROR_CANNOT_CONNECT_TO_HOST, e.code, e.message)
    assertTrue(lookupStalled(e))
  }

  @Test
  fun otherFailuresAreNotStalls() {
    assertFalse(lookupStalled(okio.IOException("not a URL")))
    assertFalse(lookupStalled(UrlSessionError(NS_URL_ERROR_DOMAIN, -1200, "TLS")))
    // No network at all (-1009) is not a stall: it is shown at once, never asked again.
    assertFalse(lookupStalled(UrlSessionError(NS_URL_ERROR_DOMAIN, URL_ERROR_NOT_CONNECTED_TO_INTERNET, "offline")))
  }
}
