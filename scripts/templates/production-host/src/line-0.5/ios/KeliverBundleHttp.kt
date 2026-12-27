@file:OptIn(ExperimentalForeignApi::class)

package @@PACKAGE@@

import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.convert
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString
import okio.ByteString.Companion.toByteString
import platform.CoreFoundation.CFArrayGetCount
import platform.CoreFoundation.CFArrayGetValueAtIndex
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFRelease
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURLAuthenticationChallenge
import platform.Foundation.NSURLAuthenticationMethodClientCertificate
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLSessionAuthChallengeCancelAuthenticationChallenge
import platform.Foundation.NSURLSessionAuthChallengeDisposition
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential
import platform.Foundation.credentialForTrust
import platform.Foundation.serverTrust
import platform.Foundation.setValue
import platform.Security.SecCertificateCopyData
import platform.Security.SecCertificateRef
import platform.Security.SecTrustCopyCertificateChain
import platform.Security.SecTrustEvaluateWithError
import platform.Security.SecTrustRef

/** Your headers for one bundle request: call `done` once, with them, or with nil when there are none to give (nothing is sent). */
public typealias KeliverBundleHeaders = (done: (Map<String, String>?) -> Unit) -> Unit

/**
 * A stricter connection to the bundle server ([Keliver.bundleHttp]; docs/DEVICE_HOST.md, "Hardening the connection to the
 * bundle server"): for the index, the manifests, the modules and a debug build's live updates. Guests' requests have
 * [Keliver.requestHeaders]; reports go without it. In Swift:
 * `Keliver.shared.bundleHttp = KeliverBundleHttp(publicKeyPins: ["sha256/…", "sha256/…"], clientCertificate: nil, headers: nil)`.
 *
 * It only adds checks. A server must still pass the phone's own trust, each manifest is still held to your signing key, and
 * the host's limits on size and time and its rules for addresses stay. With it no redirect is followed, and a file on
 * another origin than the bundle server's is not fetched, so your headers and your certificate go nowhere else.
 *
 * - `publicKeyPins`: the keys the server's certificates may hold: `sha256/` and the base64 of the SHA-256 of a
 *   certificate's public key, the same text as on Android. Empty: not checked. At least two otherwise, the key in use and
 *   the one that replaces it (one alone, or text that is not a pin, ends the process: the app's programming error). A server
 *   that has none of them counts as not reached, and the report's reason is `pin-mismatch`.
 * - `clientCertificate`: your app's identity, for a server that asks for one: `URLCredential(identity:certificates:persistence:)`.
 * - `headers`: headers for a gateway in front of the server, asked for on the main thread before each request. No answer
 *   within 5 s, nil, or a header the host sets itself: that request is not sent. A value is never logged.
 */
public class KeliverBundleHttp internal constructor(
  publicKeyPins: List<String>,
  internal val clientCertificate: NSURLCredential?,
  internal val headers: KeliverBundleHeaders?,
  /** Whether a server's certificates are trusted: the phone says so, always in an app (a test's server has one no phone trusts). */
  internal val trusted: (SecTrustRef) -> Boolean,
  /** Where [headers] is called: the main thread (a test passes another context). */
  internal val headersContext: CoroutineContext = Dispatchers.Main,
  internal val headersLimit: Duration = BUNDLE_HEADERS_LIMIT_MILLIS.milliseconds,
) {
  public constructor(
    publicKeyPins: List<String> = emptyList(),
    clientCertificate: NSURLCredential? = null,
    headers: KeliverBundleHeaders? = null,
  ) : this(publicKeyPins, clientCertificate, headers, trusted = { SecTrustEvaluateWithError(it, null) })

  internal val pins: List<ByteString> = pinnedKeys(publicKeyPins)

  /** Whether a server without TLS leaves something of this unchecked. */
  internal val needsTls: Boolean get() = pins.isNotEmpty() || clientCertificate != null
}

/** [settings] for the requests to one bundle server, [server]. */
internal class BundleAccess(private val settings: KeliverBundleHttp, private val server: BundleServer) {
  /** [request] as it goes out: to the bundle server only, with the app's headers. */
  suspend fun prepared(request: NSURLRequest): NSURLRequest {
    if (!server.owns(request.URL?.absoluteString)) throw BundleHttpRefused("bundle request refused: the file is not on the bundle server")
    val ask = settings.headers ?: return request
    val given = answer(ask) ?: throw BundleHttpRefused("$BUNDLE_HEADERS_REFUSED: the app gave none within ${settings.headersLimit}")
    bundleHeadersProblem(given)?.let { throw BundleHttpRefused("$BUNDLE_HEADERS_REFUSED: $it") }
    return (request.mutableCopy() as NSMutableURLRequest).apply { given.forEach { (name, value) -> setValue(value, forHTTPHeaderField = name) } }
  }

  /** Posted, and only the answer awaited, so a busy main thread cannot hold the request past its limit (as NSURLSessionHostHttp's credentials). */
  private suspend fun answer(ask: KeliverBundleHeaders): Map<String, String>? {
    val answer = CompletableDeferred<Map<String, String>?>()
    val asked = CoroutineScope(settings.headersContext).launch {
      if (answer.isCompleted) return@launch
      // Its message could hold a token, so what was thrown is not told.
      runCatching { ask { answer.complete(it) } }.onFailure { answer.complete(null) }
    }
    return try {
      withTimeoutOrNull(settings.headersLimit) { answer.await() }
    } finally {
      answer.complete(null)
      asked.cancel()
    }
  }

  /** NSURLSession's question about the server's certificates or for the app's: [done] once. [refuse] hears why the request ends here. */
  fun answer(
    challenge: NSURLAuthenticationChallenge,
    refuse: (String) -> Unit,
    done: (NSURLSessionAuthChallengeDisposition, NSURLCredential?) -> Unit,
  ) {
    fun end(why: String) {
      refuse(why)
      done(NSURLSessionAuthChallengeCancelAuthenticationChallenge, null)
    }
    val space = challenge.protectionSpace
    when (space.authenticationMethod) {
      NSURLAuthenticationMethodServerTrust -> {
        val trust = space.serverTrust
        when {
          // The phone's own trust first: a pin adds to it, and never stands in for it.
          trust == null || !settings.trusted(trust) -> end("could not connect: this device does not trust the bundle server's certificate")
          settings.pins.isNotEmpty() && keysOf(trust).none { it in settings.pins } -> end(PIN_REFUSED)
          else -> done(NSURLSessionAuthChallengeUseCredential, NSURLCredential.credentialForTrust(trust))
        }
      }
      NSURLAuthenticationMethodClientCertificate -> {
        val mine = settings.clientCertificate
        if (mine != null) done(NSURLSessionAuthChallengeUseCredential, mine) else done(NSURLSessionAuthChallengePerformDefaultHandling, null)
      }
      else -> done(NSURLSessionAuthChallengePerformDefaultHandling, null)
    }
  }

  /** The SHA-256 of the public key of each certificate in the chain [trust] was checked with. */
  private fun keysOf(trust: SecTrustRef): List<ByteString> {
    val chain = SecTrustCopyCertificateChain(trust) ?: return emptyList()
    try {
      return List(CFArrayGetCount(chain).toInt()) { i ->
        val certificate: SecCertificateRef = CFArrayGetValueAtIndex(chain, i.convert())!!.reinterpret()
        val data = SecCertificateCopyData(certificate) ?: return@List null
        try {
          CFDataGetBytePtr(data)?.readBytes(CFDataGetLength(data).toInt())?.toByteString()?.let(::publicKeyInfo)?.sha256()
        } finally {
          CFRelease(data)
        }
      }.filterNotNull()
    } finally {
      CFRelease(chain)
    }
  }
}
