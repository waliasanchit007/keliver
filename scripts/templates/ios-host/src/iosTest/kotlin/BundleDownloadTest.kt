package @@PACKAGE@@

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.ByteString.Companion.encodeUtf8
import okio.IOException
import platform.Foundation.NSHTTPCookie
import platform.Foundation.NSHTTPCookieDomain
import platform.Foundation.NSHTTPCookieName
import platform.Foundation.NSHTTPCookiePath
import platform.Foundation.NSHTTPCookieStorage
import platform.Foundation.NSHTTPCookieValue

/**
 * The bundle server decides what Zipline's downloads receive, and Zipline checks a file only once all
 * of it is in memory: an answer past the limit is refused while it arrives, counted after gzip
 * (IosHttp.kt), and a download that is given up ends its connection. The Android host's twin is
 * BundleDownloadsTest.
 */
class BundleDownloadTest {
  private val server = LocalServer()
  private val url = "http://127.0.0.1:${server.port}/bundles/v1/main.zipline"

  @AfterTest fun stop() = server.stop()

  private fun client(maxBytes: Long) = NSURLSessionZiplineHttpClient(maxBytes = maxBytes)

  private fun answer(headers: String, body: ByteArray): (LocalServer.Connection) -> Unit = { connection ->
    connection.write("HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Length: ${body.size}\r\n$headers\r\n".encodeToByteArray())
    connection.write(body)
  }

  @Test
  fun aSmallAnswerThatInflatesPastTheLimitIsRefused() {
    val bomb = gzipOfZeros(4 shl 20)
    assertTrue(bomb.size < 64 * 1024, "${bomb.size}")
    server.respondRaw = answer("Content-Encoding: gzip\r\n", bomb)
    val e = assertFailsWith<IOException> { runBlocking { client(1L shl 20).download(url, emptyList()) } }
    assertTrue("larger than ${1 shl 20} bytes" in e.message!!, e.message)
    assertEquals("too-large", reportReason("fell-back", e.message!!))
  }

  @Test
  fun anEndlessAnswerIsRefusedAtTheLimit() {
    server.respondRaw = { connection ->
      connection.write("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n".encodeToByteArray())
      while (connection.write(ByteArray(64 * 1024))) Unit
    }
    val e = assertFailsWith<IOException> { runBlocking { client(1L shl 20).download(url, emptyList()) } }
    assertTrue("larger than" in e.message!!, e.message)
  }

  @Test
  fun aFileUpToTheLimitArrivesWholeAndGzipIsUndone() {
    server.respondRaw = answer("Content-Encoding: gzip\r\n", gzipOfZeros(1 shl 20))
    assertEquals(1 shl 20, runBlocking { client(1L shl 20).download(url, emptyList()) }.size)
  }

  /** Each file is within its own limit; what one load may hold in memory is not theirs to share out. */
  @Test
  fun theFilesOfOneLoadAreBoundedTogether() {
    val size = 6 shl 20
    assertTrue(size < MAX_DOWNLOAD_BYTES && 2 * size < MAX_LOAD_BYTES && 3 * size > MAX_LOAD_BYTES)
    server.respondRaw = answer("Content-Encoding: gzip\r\n", gzipOfZeros(size))
    val pinned = ManifestPinningHttpClient(client(MAX_DOWNLOAD_BYTES), "https://cdn.example/v1/manifest.zipline.json", null)
    fun module() = runCatching { runBlocking { pinned.download(url, emptyList()).size } }
    repeat(2) { assertEquals(size, module().getOrThrow()) }
    val message = module().exceptionOrNull()?.message.orEmpty()
    assertTrue("larger than $MAX_LOAD_BYTES bytes together" in message, message)
    assertEquals("too-large", reportReason("fell-back", message))
    // The next load counts from nothing.
    pinned.pin("https://cdn.example/v2/manifest.zipline.json", null)
    assertEquals(size, module().getOrThrow())
  }

  @Test
  fun anHttpErrorIsAFailure() {
    server.respond = { "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n" }
    val e = assertFailsWith<IOException> { runBlocking { client(1024).download(url, emptyList()) } }
    assertTrue("HTTP 404" in e.message!!, e.message)
  }

  /** A download sends none of the app's cookies, keeps none of the server's, and answers nothing from a disk cache. */
  @Test
  fun aDownloadSharesNoCookieAndNoCacheWithTheApp() {
    val app = NSHTTPCookieStorage.sharedHTTPCookieStorage
    val cookie = NSHTTPCookie.cookieWithProperties(
      mapOf(NSHTTPCookieName to "app", NSHTTPCookieValue to "session", NSHTTPCookieDomain to "127.0.0.1", NSHTTPCookiePath to "/"),
    )!!
    app.setCookie(cookie)
    fun kept() = app.cookies.orEmpty().map { (it as NSHTTPCookie).name }
    assertTrue("app" in kept())
    try {
      server.respond = {
        "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\nCache-Control: public, max-age=600\r\nSet-Cookie: server=1; Path=/\r\n\r\nok"
      }
      repeat(2) { assertEquals("ok", runBlocking { NSURLSessionZiplineHttpClient().download(url, emptyList()) }.utf8()) }
      assertEquals(2, server.requests.size, "the second answer came from a cache")
      assertTrue(server.requests.none { "\ncookie:" in it.lowercase() }, "a cookie was sent: ${server.requests}")
      assertTrue("server" !in kept(), "the server's cookie was kept: ${kept()}")
    } finally {
      app.deleteCookie(cookie)
    }
  }

  /** The 0.4 line's parser calls itself once per level: parsed, these would end the test process. */
  @Test
  fun anIndexOrAManifestNestedTooDeepIsRefusedUnparsed() {
    val deep = "[".repeat(500_000)
    assertEquals("malformed", reportReason("no-bundle", pickFromIndex(deep, emptyList()).exceptionOrNull()!!.message!!))
    assertEquals(null, indexStartPolicy(deep, "stable"))
    val body = deep.encodeUtf8()
    server.respondRaw = answer("", body.toByteArray())
    val pinned = ManifestPinningHttpClient(client(1L shl 20), url, null)
    val e = assertFailsWith<IOException> { runBlocking { pinned.download(url, emptyList()) } }
    assertEquals("malformed", reportReason("fell-back", e.message!!))
  }

  /** ManifestPinningHttpClient's time limit cancels the download: the connection must end with it. */
  @Test
  fun aDownloadGivenUpClosesItsConnection() {
    val answering = CompletableDeferred<Unit>()
    val hungUp = CompletableDeferred<Boolean>()
    server.respondRaw = { connection ->
      connection.write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\nx".encodeToByteArray())
      answering.complete(Unit)
      hungUp.complete(connection.awaitHangUp())
    }
    runBlocking {
      val download = async(Dispatchers.Default) { client(1L shl 20).download(url, emptyList()) }
      withTimeout(30.seconds) { answering.await() }
      download.cancelAndJoin()
      assertTrue(withTimeout(30.seconds) { hungUp.await() }, "the connection stayed open")
    }
  }

  /**
   * [size] zero bytes as gzip, about a thousandth of the size: one literal 0, then copies of 258 bytes
   * from one byte back (fixed Huffman codes: 11000101 for the length, 00000 for the distance).
   */
  private fun gzipOfZeros(size: Int): ByteArray {
    val out = ArrayList<Byte>()
    listOf(0x1f, 0x8b, 8, 0, 0, 0, 0, 0, 0, 0xff).forEach { out += it.toByte() }
    var bits = 0
    var count = 0
    fun bit(b: Int) {
      bits = bits or (b shl count)
      if (++count == 8) {
        out += bits.toByte()
        bits = 0
        count = 0
      }
    }
    fun code(value: Int, length: Int) = (length - 1 downTo 0).forEach { bit((value shr it) and 1) }
    bit(1); bit(1); bit(0) // the last block, fixed codes
    var left = size
    // Literals until what is left is a whole number of copies.
    do {
      code(0x30, 8)
      left--
    } while (left % 258 != 0)
    repeat(left / 258) {
      code(0xc5, 8)
      code(0, 5)
    }
    code(0, 7) // the end of the block
    while (count != 0) bit(0)
    var crc = -1
    repeat(size) {
      var c = crc and 0xff
      repeat(8) { c = if (c and 1 != 0) (c ushr 1) xor 0xEDB88320.toInt() else c ushr 1 }
      crc = (crc ushr 8) xor c
    }
    crc = crc.inv()
    for (word in listOf(crc, size)) for (shift in listOf(0, 8, 16, 24)) out += (word ushr shift).toByte()
    return out.toByteArray()
  }
}
