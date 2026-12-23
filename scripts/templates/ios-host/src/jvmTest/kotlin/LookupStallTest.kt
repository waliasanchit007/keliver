package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The first start's lookup on iOS (docs/DEVICE_HOST.md, "Start policy"): which NSURLSession errors are asked again
 * ([urlErrorStalled]), which say the device is offline at once ([urlErrorOffline]), and the shared [askAgain] driven by
 * that table with an injected clock and sleep (no test reads the real one).
 */
class LookupStallTest {
  private val domain = NS_URL_ERROR_DOMAIN

  @Test
  fun `a timeout, a refused connection and a lost connection are stalls`() {
    assertTrue(urlErrorStalled(domain, -1001)) // timed out
    assertTrue(urlErrorStalled(domain, -1004)) // cannot connect to host
    assertTrue(urlErrorStalled(domain, -1005)) // network connection lost
  }

  @Test
  fun `offline, an unresolved name, TLS, ATS, a cancel and other domains are not stalls`() {
    assertFalse(urlErrorStalled(domain, -1009)) // not connected to the internet
    assertFalse(urlErrorStalled(domain, -1003)) // cannot find host
    assertFalse(urlErrorStalled(domain, -1006)) // DNS lookup failed
    for (tls in -1206L..-1200L) assertFalse(urlErrorStalled(domain, tls), "TLS $tls")
    assertFalse(urlErrorStalled(domain, -1022)) // App Transport Security
    assertFalse(urlErrorStalled(domain, -999)) // cancelled
    assertFalse(urlErrorStalled("NSPOSIXErrorDomain", -1001))
    assertFalse(urlErrorStalled(null, -1001))
  }

  @Test
  fun `the system's no-network answers are offline`() {
    assertTrue(urlErrorOffline(domain, -1009))
    assertTrue(urlErrorOffline(domain, -1018))
    assertTrue(urlErrorOffline(domain, -1019))
    assertTrue(urlErrorOffline(domain, -1020))
    assertFalse(urlErrorOffline(domain, -1001))
    assertFalse(urlErrorOffline("NSPOSIXErrorDomain", -1009))
    // The two answers never overlap: an offline device is told at once, a stalled one is asked again.
    for (code in -1210L..-990L) assertFalse(urlErrorStalled(domain, code) && urlErrorOffline(domain, code), "code $code")
  }

  /** What a request throws, as an iOS lookup sees it (the real class is IosHttp.kt's UrlSessionError). */
  private class Failed(val code: Long) : Exception("code $code")

  private class Clock(var now: Long = 0L) {
    val sleeps = mutableListOf<Long>()
    val sleep: (Long) -> Unit = { sleeps += it; now += it }
  }

  private fun ask(clock: Clock, calls: MutableList<Long>, codes: List<Long?>, nothingCached: Boolean = true, tookMillis: Long = 5_000): AskedAnswer<String> {
    var i = 0
    return askAgain(
      nothingCached, deadline = 10_000, now = { clock.now }, sleep = clock.sleep, noNetwork = { false },
      stalled = { it is Failed && urlErrorStalled(domain, it.code) },
    ) {
      calls += clock.now
      val code = codes[i++]
      if (code == null) {
        "index"
      } else {
        clock.now += tookMillis
        throw Failed(code)
      }
    }
  }

  @Test
  fun `a connect that stalls 5 s, then answers, shows the app: one more ask, a second later`() {
    val clock = Clock()
    val calls = mutableListOf<Long>()
    val answered = ask(clock, calls, listOf(-1001, null))
    assertEquals("index", answered.value)
    assertEquals(2, answered.asked)
    assertEquals(listOf(0L, 6_000L), calls)
  }

  @Test
  fun `a refused connection at once is asked at most twice more, 1 s apart, then thrown`() {
    val clock = Clock()
    val calls = mutableListOf<Long>()
    val e = assertFailsWith<Failed> { ask(clock, calls, listOf(-1004, -1004, -1004, null), tookMillis = 100) }
    assertEquals(-1004L, e.code)
    assertEquals(3, calls.size)
    assertEquals(listOf(LOOKUP_AGAIN_PAUSE_MILLIS, LOOKUP_AGAIN_PAUSE_MILLIS), clock.sleeps)
  }

  @Test
  fun `stalls of 5 s use the budget: a second ask, no third`() {
    val clock = Clock()
    val calls = mutableListOf<Long>()
    assertFailsWith<Failed> { ask(clock, calls, listOf(-1001, -1001, -1001)) }
    assertEquals(2, calls.size)
  }

  @Test
  fun `offline, TLS, ATS and a name that does not resolve are thrown at the first ask`() {
    for (code in listOf(-1009L, -1200L, -1202L, -1022L, -1003L, -1006L)) {
      val clock = Clock()
      val calls = mutableListOf<Long>()
      assertFailsWith<Failed> { ask(clock, calls, listOf(code, null)) }
      assertEquals(1, calls.size, "code $code")
      assertTrue(clock.sleeps.isEmpty(), "code $code")
    }
  }

  @Test
  fun `with something cached a stall is thrown at once, with no wait`() {
    val clock = Clock()
    val calls = mutableListOf<Long>()
    assertFailsWith<Failed> { ask(clock, calls, listOf(-1001, null), nothingCached = false) }
    assertEquals(1, calls.size)
    assertTrue(clock.sleeps.isEmpty())
    assertEquals(5_000L, clock.now) // only the first request's own time passed
  }
}
