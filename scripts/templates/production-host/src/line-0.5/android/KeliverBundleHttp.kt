package @@PACKAGE@@

import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509KeyManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import okhttp3.CertificatePinner
import okhttp3.HttpUrl
import okhttp3.OkHttpClient

/**
 * A stricter connection to the bundle server ([KeliverConfig.bundleHttp]; docs/DEVICE_HOST.md, "Hardening the connection
 * to the bundle server"): for the index, the manifests, the modules and a debug build's live updates. Guests' requests
 * have [KeliverConfig.httpClient]; reports go without it.
 *
 * It only adds checks. A server must still pass the phone's own trust, each manifest is still held to your signing key, and
 * the host's limits on size and time and its rules for addresses stay. With it no redirect is followed, and a file on
 * another origin than the bundle server's is not fetched, so your headers and your certificate go nowhere else.
 *
 * @param publicKeyPins the keys the server's certificates may hold: `sha256/` and the base64 of the SHA-256 of a
 *   certificate's public key, as OkHttp's CertificatePinner has them. Empty: not checked. At least two otherwise, the key in
 *   use and the one that replaces it. A server that has none of them counts as not reached, and the report's reason is
 *   `pin-mismatch`.
 * @param clientCertificate your app's certificate, for a server that asks for one (from the Android Keystore, say).
 * @param headers headers for a gateway in front of the server, asked for before each request, off the main thread and
 *   perhaps for several at once. No answer within 5 s, null, an exception, or a header the host sets itself: that request is
 *   not sent. A value is never logged.
 */
class KeliverBundleHttp internal constructor(
  publicKeyPins: List<String>,
  private val clientCertificate: X509KeyManager?,
  private val headers: (() -> Map<String, String>?)?,
  /** A test's server has a certificate no phone trusts; null: the phone's own trust, always so in an app. */
  private val trust: X509TrustManager?,
  private val headersLimitMillis: Long = BUNDLE_HEADERS_LIMIT_MILLIS,
) {
  constructor(
    publicKeyPins: List<String> = emptyList(),
    clientCertificate: X509KeyManager? = null,
    headers: (() -> Map<String, String>?)? = null,
  ) : this(publicKeyPins, clientCertificate, headers, trust = null)

  private val pins = pinnedKeys(publicKeyPins).map { "sha256/${it.base64()}" }

  /** Whether a server without TLS leaves something of this unchecked. */
  internal val needsTls: Boolean get() = pins.isNotEmpty() || clientCertificate != null

  /** The client for everything that comes from [server]. */
  internal fun client(server: HttpUrl): OkHttpClient {
    val builder = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
    if (pins.isNotEmpty()) {
      builder.certificatePinner(CertificatePinner.Builder().add(server.host, *pins.toTypedArray()).build())
    }
    if (clientCertificate != null || trust != null) {
      val trusted = trust ?: phonesTrust()
      val tls = SSLContext.getInstance("TLS")
      tls.init(clientCertificate?.let { arrayOf(it) }, arrayOf(trusted), null)
      builder.sslSocketFactory(tls.socketFactory, trusted)
    }
    return builder.addInterceptor { chain ->
      val request = chain.request()
      if (!sameOrigin(request.url, server)) throw BundleHttpRefused("bundle request refused: the file is not on the bundle server")
      val ready = request.newBuilder()
      headers?.let { ask -> answer(ask).forEach { (name, value) -> ready.header(name, value) } }
      try {
        chain.proceed(ready.build())
      } catch (e: IOException) {
        // OkHttp's text lists the certificates: ours says only what happened. A server with several addresses (IPv4 and IPv6) may
        // be told by another address's failure, with this one suppressed in it.
        val failures = generateSequence(listOf<Throwable>(e)) { last -> last.flatMap { listOfNotNull(it.cause) + it.suppressed }.ifEmpty { null } }
        val pin = failures.take(4).flatten().any { it is SSLPeerUnverifiedException && it.message.orEmpty().startsWith("Certificate pinning failure!") }
        if (pin) throw BundleHttpRefused(PIN_REFUSED)
        throw e
      }
    }.build()
  }

  /** The app's headers for one request, in time: its code may wait for a token, or never answer. */
  private fun answer(ask: () -> Map<String, String>?): Map<String, String> {
    val asked = FutureTask { ask()?.toMap() }
    val asker = thread(isDaemon = true, name = "keliver-bundle-headers") { asked.run() }
    val given = try {
      asked.get(headersLimitMillis, TimeUnit.MILLISECONDS)
    } catch (_: TimeoutException) {
      throw BundleHttpRefused("$BUNDLE_HEADERS_REFUSED: the app gave none within $headersLimitMillis ms")
    } catch (e: ExecutionException) {
      // Its message could hold a token.
      throw BundleHttpRefused("$BUNDLE_HEADERS_REFUSED: the app's code threw ${e.cause?.javaClass?.simpleName}")
    } catch (_: InterruptedException) {
      Thread.currentThread().interrupt()
      throw BundleHttpRefused("$BUNDLE_HEADERS_REFUSED: the request was given up")
    } finally {
      asker.interrupt()
    } ?: throw BundleHttpRefused("$BUNDLE_HEADERS_REFUSED: the app gave none")
    bundleHeadersProblem(given)?.let { throw BundleHttpRefused("$BUNDLE_HEADERS_REFUSED: $it") }
    return given
  }

  private fun phonesTrust(): X509TrustManager =
    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
      .trustManagers.filterIsInstance<X509TrustManager>().single()

  private fun sameOrigin(url: HttpUrl, server: HttpUrl) = url.scheme == server.scheme && url.host == server.host && url.port == server.port
}
