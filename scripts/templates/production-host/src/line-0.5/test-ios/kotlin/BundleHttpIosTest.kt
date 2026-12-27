@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package @@PACKAGE@@

import kotlin.concurrent.Volatile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointed
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.toCPointer
import kotlinx.cinterop.toLong
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import platform.CoreFoundation.CFArrayAppendValue
import platform.CoreFoundation.CFArrayCreateMutable
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFArrayRefVar
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFDictionaryGetValue
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.kCFTypeArrayCallBacks
import platform.CoreFoundation.kCFTypeDictionaryKeyCallBacks
import platform.CoreFoundation.kCFTypeDictionaryValueCallBacks
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSThread
import platform.Security.SSLClose
import platform.Security.SSLConnectionType
import platform.Security.SSLCreateContext
import platform.Security.SSLHandshake
import platform.Security.SSLProtocolSide
import platform.Security.SSLRead
import platform.Security.SSLSetCertificate
import platform.Security.SSLSetConnection
import platform.Security.SSLSetIOFuncs
import platform.Security.SSLWrite
import platform.Security.SecIdentityRef
import platform.Security.SecPKCS12Import
import platform.Security.errSSLClosedAbort
import platform.Security.errSecSuccess
import platform.Security.kSecImportExportPassphrase
import platform.Security.kSecImportItemIdentity
import platform.posix.AF_INET
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_NOSIGPIPE
import platform.posix.SO_RCVTIMEO
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.getsockname
import platform.posix.listen
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.size_tVar
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import platform.posix.timeval

/**
 * An app's stricter connection to the bundle server on a simulator (KeliverBundleHttp; docs/DEVICE_HOST.md, "Hardening the
 * connection to the bundle server"), as the Android host's BundleHttpTest: it adds checks and takes none away.
 */
class BundleHttpIosTest {
  private val plain = LocalServer()

  @AfterTest fun stop() = plain.stop()

  private fun pinned(vararg pins: String) = KeliverBundleHttp(pins.toList(), null, null, trusted = { true })

  private fun withHeaders(limit: Duration = 5.seconds, headers: KeliverBundleHeaders) =
    KeliverBundleHttp(emptyList(), null, headers, trusted = { true }, headersContext = Dispatchers.Default, headersLimit = limit)

  private fun KeliverBundleHttp.at(base: String) = BundleAccess(this, BundleServer.parse(base)!!)

  /** The lookup's call, or a manifest's and a module's. */
  private fun get(settings: KeliverBundleHttp, base: String, url: String = "$base/index.json", maxBytes: Long = 100, asFile: Boolean = false): String = runBlocking {
    val access = settings.at(base)
    if (asFile) {
      NSURLSessionZiplineHttpClient(maxBytes = maxBytes, access = access).download(url, emptyList()).utf8()
    } else {
      sendBounded(NSURLRequest(uRL = NSURL(string = url)), maxBytes, 20.seconds, access).second.utf8()
    }
  }

  @Test fun aServerWithNoneOfThePinnedKeysIsNotReached() {
    val server = TlsServer()
    for (asFile in listOf(false, true)) {
      val refused = assertFailsWith<BundleHttpRefused> { get(pinned(NEXT, OTHER), server.base, asFile = asFile) }
      assertEquals(PIN_REFUSED, refused.message)
      assertEquals("pin-mismatch", reportReason("no-bundle", "the lookup failed and nothing is cached ${refused.message}"))
    }
    assertEquals(0, server.requests, "nothing was asked of it")
  }

  @Test fun eitherPinnedKeyWillDo() {
    val server = TlsServer()
    for (pins in listOf(arrayOf(IN_USE, NEXT), arrayOf(NEXT, IN_USE))) {
      for (asFile in listOf(false, true)) assertEquals("ok", get(pinned(*pins), server.base, asFile = asFile))
    }
    assertEquals(4, server.requests)
  }

  @Test fun aPinDoesNotStandInForThePhonesTrust() {
    val server = TlsServer()
    val refused = assertFailsWith<BundleHttpRefused> { get(KeliverBundleHttp(listOf(IN_USE, NEXT)), server.base) }
    assertFalse(PIN_REFUSED in refused.message.orEmpty(), "${refused.message}")
    assertEquals(0, server.requests)
  }

  @Test fun theAppsHeadersGoWithEachRequest() {
    var asked = 0
    val settings = withHeaders { done -> done(mapOf("X-Gateway" to "token-${++asked}")) }
    val base = "http://127.0.0.1:${plain.port}"
    assertEquals("ok", get(settings, base))
    assertEquals("ok", get(settings, base, asFile = true))
    assertEquals(listOf("token-1", "token-2"), plain.requests.map { Regex("(?i)x-gateway: (\\S+)").find(it)!!.groupValues[1] })
  }

  @Test fun withoutTheAppsHeadersNothingIsSentAndNoValueIsTold() {
    val cases = listOf(
      withHeaders { done -> done(null) },
      withHeaders { error("secret") },
      withHeaders(limit = 50.milliseconds) { },
      withHeaders { done -> done(mapOf("Range" to "secret")) },
      withHeaders { done -> done(mapOf("X-Gateway" to "secret\r\nHost: a")) },
    )
    for (settings in cases) {
      val refused = assertFailsWith<BundleHttpRefused> { get(settings, "http://127.0.0.1:${plain.port}") }.message!!
      assertTrue(refused.startsWith(BUNDLE_HEADERS_REFUSED) && "secret" !in refused, refused)
    }
    assertEquals(0, plain.requests.size)
  }

  @Test fun aRedirectIsNotFollowedAndAnotherOriginIsNotAsked() {
    val base = "http://127.0.0.1:${plain.port}"
    plain.respond = { "HTTP/1.1 302 Found\r\nLocation: $base/elsewhere\r\nContent-Length: 0\r\nConnection: close\r\n\r\n" }
    val settings = withHeaders { done -> done(mapOf("X-Gateway" to "token")) }
    val (status, _) = runBlocking { sendBounded(NSURLRequest(uRL = NSURL(string = "$base/index.json")), 100, 20.seconds, settings.at(base)) }
    assertEquals(302, status)
    assertEquals(1, plain.requests.size)
    assertFailsWith<BundleHttpRefused> { get(settings, "http://localhost:${plain.port}", url = "$base/index.json") }
    assertEquals(1, plain.requests.size)
  }

  @Test fun theSizeLimitStays() {
    val server = TlsServer()
    for (asFile in listOf(false, true)) {
      val refused = runCatching { get(pinned(IN_USE, NEXT), server.base, maxBytes = 1, asFile = asFile) }.exceptionOrNull()
      assertTrue(refused != null && refused !is BundleHttpRefused, "$refused")
    }
  }

  private companion object {
    /** [TlsServer]'s key, as OpenSSL has its SHA-256. */
    const val IN_USE = "sha256/djtyWOTxZ/7zIyJGhqSta2rOpzfYBUjQ2cV825cW5IY="
    val NEXT = "sha256/${ByteArray(32) { 1 }.toByteString().base64()}"
    val OTHER = "sha256/${ByteArray(32) { 2 }.toByteString().base64()}"
  }
}

/** An https server on this machine that answers `ok` to every request, with [TEST_IDENTITY], which nothing trusts. */
private class TlsServer {
  @Volatile var requests = 0
    private set
  private val fd = socket(AF_INET, SOCK_STREAM, 0)
  val base: String = memScoped {
    val address = alloc<sockaddr_in>()
    address.sin_family = AF_INET.convert()
    address.sin_port = 0u // any free port
    address.sin_addr.s_addr = 0x0100007fu // 127.0.0.1, in network byte order
    check(bind(fd, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) == 0) { "bind failed" }
    check(listen(fd, 8) == 0) { "listen failed" }
    val size = alloc<socklen_tVar>().apply { value = sizeOf<sockaddr_in>().convert() }
    getsockname(fd, address.ptr.reinterpret(), size.ptr)
    val port = address.sin_port.toInt()
    "https://localhost:${((port and 0xff) shl 8) or (port shr 8)}"
  }

  init {
    val identity = testIdentity()
    // It listens until the test process ends: nothing asks this port again after its test.
    NSThread {
      while (true) {
        val client = accept(fd, null, null)
        if (client < 0) break
        answer(client, identity)
        close(client)
      }
    }.start()
  }

  /** One connection: the handshake, one request (they have no body), `ok`. */
  private fun answer(client: Int, identity: SecIdentityRef) = memScoped {
    // A client that hangs up early must not SIGPIPE the test process, nor an idle one hold it.
    val one = alloc<IntVar>().apply { value = 1 }
    setsockopt(client, SOL_SOCKET, SO_NOSIGPIPE, one.ptr, sizeOf<IntVar>().convert())
    val wait = alloc<timeval>().apply { tv_sec = 5; tv_usec = 0 }
    setsockopt(client, SOL_SOCKET, SO_RCVTIMEO, wait.ptr, sizeOf<timeval>().convert())
    val tls = SSLCreateContext(null, SSLProtocolSide.kSSLServerSide, SSLConnectionType.kSSLStreamType)
    val certificates = CFArrayCreateMutable(null, 1, kCFTypeArrayCallBacks.ptr)
    CFArrayAppendValue(certificates, identity)
    SSLSetIOFuncs(tls, staticCFunction(::readFromSocket), staticCFunction(::writeToSocket))
    SSLSetConnection(tls, client.toLong().toCPointer<CPointed>())
    SSLSetCertificate(tls, certificates)
    if (SSLHandshake(tls) == errSecSuccess) {
      val head = StringBuilder()
      val byte = alloc<ByteVar>()
      val done = alloc<size_tVar>()
      while (!head.endsWith("\r\n\r\n") && SSLRead(tls, byte.ptr, 1u, done.ptr) == errSecSuccess) head.append(byte.value.toInt().toChar())
      if (head.endsWith("\r\n\r\n")) {
        requests++
        OK.usePinned { SSLWrite(tls, it.addressOf(0), OK.size.convert(), done.ptr) }
      }
    }
    SSLClose(tls)
    CFRelease(certificates)
    CFRelease(tls)
  }

  private companion object {
    val OK = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok".encodeToByteArray()
  }
}

/** Secure Transport's reads from the socket whose number [socket] is: all of [length], or the connection is over. */
private fun readFromSocket(socket: COpaquePointer?, data: COpaquePointer?, length: CPointer<size_tVar>?): Int =
  wholeLength(length!!) { from, left -> recv(socket.toLong().toInt(), data!!.reinterpret<ByteVar>() + from, left.convert(), 0) }

private fun writeToSocket(socket: COpaquePointer?, data: COpaquePointer?, length: CPointer<size_tVar>?): Int =
  wholeLength(length!!) { from, left -> send(socket.toLong().toInt(), data!!.reinterpret<ByteVar>() + from, left.convert(), 0) }

private fun wholeLength(length: CPointer<size_tVar>, some: (from: Long, left: Long) -> Long): Int {
  val all = length.pointed.value.toLong()
  var done = 0L
  while (done < all) {
    val n = some(done, all - done)
    if (n <= 0) break
    done += n
  }
  length.pointed.value = done.convert()
  return if (done == all) errSecSuccess else errSSLClosedAbort
}

/** [TEST_IDENTITY], read as an app reads its own client certificate from a file. */
private fun testIdentity(): SecIdentityRef = memScoped {
  val bytes = TEST_IDENTITY.decodeBase64()!!.toByteArray()
  val file = bytes.usePinned { CFDataCreate(null, it.addressOf(0).reinterpret(), bytes.size.convert()) }
  val options = CFDictionaryCreateMutable(null, 1, kCFTypeDictionaryKeyCallBacks.ptr, kCFTypeDictionaryValueCallBacks.ptr)
  CFDictionaryAddValue(options, kSecImportExportPassphrase, CFBridgingRetain("keliver"))
  val items = alloc<CFArrayRefVar>()
  val status = SecPKCS12Import(file, options, items.ptr)
  check(status == errSecSuccess) { "the test's identity could not be read: $status" }
  val item: CFDictionaryRef = CFArrayGetValueAtIndex(items.value, 0)!!.reinterpret()
  CFDictionaryGetValue(item, kSecImportItemIdentity)!!.reinterpret()
}

/**
 * A key and a certificate made for these tests alone (localhost, self-signed, trusted by nothing, used nowhere else), as a
 * PKCS#12 file with the passphrase `keliver`: `keytool -J-Dkeystore.pkcs12.legacy=true -genkeypair -keyalg EC -groupname
 * secp256r1 -validity 36500 -dname CN=localhost -ext san=dns:localhost -storetype PKCS12`. For a new one, change IN_USE too.
 */
private const val TEST_IDENTITY =
  "MIIDZAIBAzCCAx0GCSqGSIb3DQEHAaCCAw4EggMKMIIDBjCB2wYJKoZIhvcNAQcBoIHNBIHKMIHHMIHEBgsqhkiG9w0BDAoBAqB3MHUwKQYKKoZIhvcNAQwB" +
    "AzAbBBQUyFJAlG2/e4NrgH44X6M2WBmxeQIDAMNQBEjcetPdUxce7HSKzT9XREU+KkV9vxIu0VzPCFmnQsO7WIEsD5eDDZN/GTyW2KoPjiNkXFyhciLrrGde" +
    "aSJyMdaQlsjBXo+EPEIxPDAXBgkqhkiG9w0BCRQxCh4IAHQAZQBzAHQwIQYJKoZIhvcNAQkVMRQEElRpbWUgMTc5ODMzNDc5NjUxNjCCAiQGCSqGSIb3DQEH" +
    "BqCCAhUwggIRAgEAMIICCgYJKoZIhvcNAQcBMCkGCiqGSIb3DQEMAQYwGwQU092SEJnR3Uy33Tzbctb+2HASYRkCAwDDUICCAdDWLtNcgkG9s48uSNljdHKp" +
    "OhuQLkRhIuqcowfMMUR+mBp12shLNnnvXtNuthBtk0GT9ulRsYg8gi7VAe7qjj6+j3wxbOv3aYxVHEJWFvoGsarpXhG5ebxSKcNVYHff66iQ//ZxS49DS1UM" +
    "4eIcQ+REhMQE7QP5DiJ7cPTLvfki14uWcS04Kf2+1sBg4ShMum6UFDy9V9LmiYTTxdUr5js5tdHmk35LXduWCRw/A4Ju0q3Dqz5hjuLhqGHhOWRe8cdcpwlH" +
    "XOO0RcgRbiOxqmR6EX0uys82Dr5Vu8+5/aKYtxv5o7xqlrYH2sNQ3JB54+QHcBaPYTxdHThEgu18K7xC3UD+GhGa0AuXCtYDqzoud2ZmQCxKKHPG9z0DlKdX" +
    "3qQIAVuCWSHJaKizX+FVt19vJKZkyMQP81zf1obgsG03b3A5ttnwHhKSb0KFKKECxjvL8Zv+LensvFq+X9bysl/LwwMAa0eUABjbV6Ny2WwNEeuSpNdnYY6t" +
    "7b8JIUzJXonaGKTzKbiE+SH8h0T0o3AA9jXvrEPS4Pk/YSnmV8L5AORRRh/6cM+k1SfjSPFDs7/+B5KegNimsrQdYqrA0DUQcaRozx9g6phjVlc3wvh06zA+" +
    "MCEwCQYFKw4DAhoFAAQUsfAqvMhSra9g9RMHqQ1i7UyZRDcEFHHJNH41o6MeWSGLrt5P6QsLbQ9sAgMBhqA="
