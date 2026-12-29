@file:OptIn(ExperimentalForeignApi::class)

package @@PACKAGE@@

import app.cash.zipline.loader.ZiplineHttpClient
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import kotlinx.cinterop.ExperimentalForeignApi
import kotlin.time.Duration
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.seconds
import platform.Foundation.NSHTTPCookieAcceptPolicy
import kotlinx.coroutines.withTimeoutOrNull
import okio.ByteString
import okio.ByteString.Companion.toByteString
import okio.IOException
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableData
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLRequestUseProtocolCachePolicy
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseCancel
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.addValue
import platform.Foundation.appendData
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataUsingEncoding
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One request; returns (status, body bytes, headers). Never follows a redirect when [session] says so. */
internal suspend fun send(
  session: NSURLSession,
  request: NSURLRequest,
): Triple<Int, ByteString, Map<String, String>> = suspendCancellableCoroutine { continuation ->
  val task = session.dataTaskWithRequest(
    request = request,
    completionHandler = { data: NSData?, response: NSURLResponse?, error: NSError? ->
      when {
        error != null -> continuation.resumeWithException(IOException(error.localizedDescription))
        response !is NSHTTPURLResponse -> continuation.resumeWithException(IOException("not an HTTP response: $response"))
        else -> continuation.resume(
          Triple(
            response.statusCode.toInt(),
            data?.toByteString() ?: ByteString.EMPTY,
            response.allHeaderFields.entries.associate { (k, v) -> k.toString() to v.toString() },
          ),
        )
      }
    },
  )
  continuation.invokeOnCancellation { task.cancel() }
  task.resume()
}

internal fun getRequest(url: String, timeoutSeconds: Double): NSURLRequest =
  NSMutableURLRequest(
    uRL = NSURL(string = url) ?: throw IOException("not a URL: $url"),
    cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
    timeoutInterval = timeoutSeconds,
  )

/**
 * A GET for the bundle lookup: refused past [maxBytes] (at its Content-Length,
 * or as soon as more arrives, so a huge answer is never held in memory), and
 * cancelled at [timeout] in all. NSURLRequest's timeoutInterval is only an idle
 * timeout: a server that trickles bytes never trips it.
 *
 * One session per request, invalidated when its task finishes, because the
 * delegate (which counts the bytes) belongs to this one task.
 */
internal suspend fun sendBounded(request: NSURLRequest, maxBytes: Long, timeout: Duration): Pair<Int, ByteString> {
  if (!timeout.isPositive()) throw IOException("the bundle lookup used up its time")
  return withTimeoutOrNull(timeout) {
    suspendCancellableCoroutine { continuation ->
      val session = NSURLSession.sessionWithConfiguration(
        configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration,
        delegate = BoundedFetch(maxBytes) { continuation.resumeWith(it) },
        delegateQueue = null,
      )
      val task = session.dataTaskWithRequest(request)
      continuation.invokeOnCancellation { task.cancel() }
      task.resume()
      session.finishTasksAndInvalidate()
    }
  } ?: throw UrlSessionError(NS_URL_ERROR_DOMAIN, URL_ERROR_TIMED_OUT, "timed out: ${request.URL?.absoluteString} did not answer within $timeout")
}

/**
 * A request NSURLSession failed, with the error's [domain] and [code]: the first start's lookup asks again after some
 * (LookupStall.kt's [urlErrorStalled]); any other code (no network, TLS, a name that does not resolve) is shown at once.
 */
internal class UrlSessionError(val domain: String?, val code: Long, message: String) : IOException(message)

/** [askAgain]'s "stalled": the lookup request timed out, could not connect, or lost its connection. */
internal fun lookupStalled(e: Throwable): Boolean = e is UrlSessionError && urlErrorStalled(e.domain, e.code)

/**
 * Collects one task's body up to [maxBytes] ([tooLarge] says why it is refused past them) and, for a
 * bundle's file, within its load's share ([arriving], [loadTooLarge]); [done] is called once, when the
 * task completes.
 */
private class BoundedFetch(
  private val maxBytes: Long,
  private val tooLarge: String = "the answer is larger than $maxBytes bytes",
  private val arriving: ArrivingBytes? = null,
  private val loadTooLarge: String = tooLarge,
  private val done: (Result<Pair<Int, ByteString>>) -> Unit,
) : NSObject(), NSURLSessionDataDelegateProtocol {
  private val data = NSMutableData()
  private var status = 0
  private var refused: String? = null

  override fun URLSession(
    session: NSURLSession,
    dataTask: NSURLSessionDataTask,
    didReceiveResponse: NSURLResponse,
    completionHandler: (NSURLSessionResponseDisposition) -> Unit,
  ) {
    status = (didReceiveResponse as? NSHTTPURLResponse)?.statusCode?.toInt() ?: 0
    val declared = didReceiveResponse.expectedContentLength
    if (declared > maxBytes) {
      refused = "$tooLarge (Content-Length $declared)"
      completionHandler(NSURLSessionResponseCancel)
    } else {
      completionHandler(NSURLSessionResponseAllow)
    }
  }

  override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
    if (refused != null) return
    if (data.length.toLong() + didReceiveData.length.toLong() > maxBytes) {
      refused = tooLarge
      dataTask.cancel()
      return
    }
    if (arriving?.add(didReceiveData.length.toLong()) == false) {
      refused = loadTooLarge
      dataTask.cancel()
      return
    }
    data.appendData(didReceiveData)
  }

  override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
    val why = refused
    done(
      when {
        why != null -> Result.failure(IOException(why))
        didCompleteWithError != null -> Result.failure(UrlSessionError(didCompleteWithError.domain, didCompleteWithError.code, didCompleteWithError.localizedDescription))
        status == 0 -> Result.failure(IOException("not an HTTP response"))
        else -> Result.success(status to data.toByteString())
      },
    )
  }
}

/** A JSON POST: a host report (W6). */
internal fun postJsonRequest(url: String, json: String, timeoutSeconds: Double): NSURLRequest =
  NSMutableURLRequest(
    uRL = NSURL(string = url) ?: throw IOException("not a URL: $url"),
    cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
    timeoutInterval = timeoutSeconds,
  ).apply {
    setHTTPMethod("POST")
    setValue("application/json", forHTTPHeaderField = "Content-Type")
    setHTTPBody((json as NSString).dataUsingEncoding(NSUTF8StringEncoding))
  }

/**
 * Zipline's downloads (manifests and modules), over NSURLSession, each refused past [maxBytes] while
 * it arrives (counted after NSURLSession has undone its gzip), and past its load's MAX_LOAD_BYTES:
 * Zipline checks a file only once all of it is in memory. How long one may take is bounded in
 * ManifestPinningHttpClient (BundleIndex.kt), whose cancellation cancels the task here. The Android
 * host's twin is BoundedZiplineHttpClient. They go through a session of their own ([bundleSession]).
 */
internal class NSURLSessionZiplineHttpClient(
  private val session: NSURLSession = bundleSession,
  private val maxBytes: Long = MAX_DOWNLOAD_BYTES,
) : ZiplineHttpClient() {
  override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
    val request = NSMutableURLRequest(
      uRL = NSURL(string = url) ?: throw IOException("not a URL: $url"),
      cachePolicy = NSURLRequestUseProtocolCachePolicy,
      timeoutInterval = 60.0,
    ).apply { requestHeaders.forEach { (k, v) -> addValue(v, forHTTPHeaderField = k) } }
    // The task's own delegate (iOS 15), so every download still shares one session and its connections.
    val (status, body) = suspendCancellableCoroutine { continuation ->
      val task = session.dataTaskWithRequest(request)
      val arriving = continuation.context[ArrivingBytes]
      task.delegate = BoundedFetch(maxBytes, tooLarge(url, maxBytes), arriving, loadTooLarge(url)) { continuation.resumeWith(it) }
      continuation.invokeOnCancellation { task.cancel() }
      task.resume()
    }
    if (status !in 200 until 300) throw IOException("failed to fetch $url: HTTP $status")
    return body
  }
}

/** Refuses every redirect: the completion handler gets null, so the 3xx itself is returned. */
private class NoRedirects : NSObject(), NSURLSessionTaskDelegateProtocol {
  override fun URLSession(
    session: NSURLSession,
    task: NSURLSessionTask,
    willPerformHTTPRedirection: NSHTTPURLResponse,
    newRequest: NSURLRequest,
    completionHandler: (NSURLRequest?) -> Unit,
  ) = completionHandler(null)
}

/**
 * For Zipline's downloads: not the app's shared session, so none of the app's cookies or credentials go to the
 * bundle server, none of the server's are kept, and nothing is answered from or written to a disk cache
 * (Zipline has its own, which checks what it holds). One for all downloads, which share its connections.
 */
internal val bundleSession: NSURLSession by lazy {
  NSURLSession.sessionWithConfiguration(
    NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
      HTTPShouldSetCookies = false
      HTTPCookieAcceptPolicy = NSHTTPCookieAcceptPolicy.NSHTTPCookieAcceptPolicyNever
      HTTPCookieStorage = null
      URLCache = null
      URLCredentialStorage = null
    },
  )
}

/** Sends [request], and ends it when the server begins to answer: nobody reads a report's answer, however long it is. */
internal suspend fun sendUnread(session: NSURLSession, request: NSURLRequest): Unit = suspendCancellableCoroutine { continuation ->
  val task = session.dataTaskWithRequest(request)
  task.delegate = AnswerUnread { continuation.resumeWith(it) } // iOS 15; redirects are still the session's delegate's to refuse
  continuation.invokeOnCancellation { task.cancel() }
  task.resume()
}

/** [done] is called once: when the answer begins, or when the request failed before it. */
private class AnswerUnread(private val done: (Result<Unit>) -> Unit) : NSObject(), NSURLSessionDataDelegateProtocol {
  private var answered = false

  override fun URLSession(
    session: NSURLSession,
    dataTask: NSURLSessionDataTask,
    didReceiveResponse: NSURLResponse,
    completionHandler: (NSURLSessionResponseDisposition) -> Unit,
  ) {
    answered = true
    completionHandler(NSURLSessionResponseCancel)
    done(Result.success(Unit))
  }

  override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
    if (!answered) done(Result.failure(IOException(didCompleteWithError?.localizedDescription ?: "no answer")))
  }
}

/** For host reports (W6): ephemeral, and no redirect is followed (a 3xx is the answer). */
internal val reportSession: NSURLSession by lazy {
  NSURLSession.sessionWithConfiguration(
    configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration,
    delegate = NoRedirects(),
    delegateQueue = null,
  )
}

/**
 * B2: your app's credentials for one guest HostHttp request ([Keliver.requestHeaders]). It is
 * called on the main thread with the request's method and its path relative to API_BASE_URL,
 * both already allowed by the [RequestPolicy]. Call `done` once, with the headers to add, or
 * with null to refuse the request (nothing is sent).
 */
public typealias KeliverRequestHeaders = (method: String, path: String, done: (Map<String, String>?) -> Unit) -> Unit

/**
 * The HostHttp capability: guests send a RELATIVE request, and it goes to YOUR
 * API base over real HTTP, and nowhere else. The rules match the Android
 * host's OkHttpHostHttp:
 * - `.` and `..` segments (also with `;…` after them) and backslashes are refused;
 * - `Host` and hop-by-hop headers from the guest are dropped;
 * - redirects are not followed;
 * - with a [RequestPolicy], only its origin and its exact `(method, path)`
 *   pairs, checked before anything is sent; a refused request fails in the
 *   guest and is logged (the path only in a DEBUG binary);
 * - the method-override and path-override headers (`X-Original-URL` and kin)
 *   are dropped;
 * - with [appHeaders] (B2, [Keliver.requestHeaders]: your app's credentials),
 *   it needs a [RequestPolicy] (without one every request is refused), and
 *   is asked for each request the policy allowed; the guest's own
 *   `Authorization`, `Proxy-Authorization` and `Cookie` are dropped, a
 *   response's `Set-Cookie` is not handed back, and this session keeps no
 *   cookies, cache or credentials of its own. Other credentials (a query
 *   parameter, an API-key header) are your callback's to set. No code of
 *   yours runs between the check and the wire, so the URL sent is the one
 *   checked.
 * - NF4: requests the app declares in [Keliver.prefetch] are sent at a start
 *   toward a screen, through these same checks ([startPrefetch]), and a
 *   guest's identical GET takes the response once (HostPrefetch.kt). Any
 *   other method drops what was not taken.
 *
 * Retries or certificate pinning: add them here — this is your code.
 */
internal class NSURLSessionHostHttp(
  private val base: String,
  private val policy: RequestPolicy? = null,
  private val appHeaders: KeliverRequestHeaders? = null,
  /** Where [appHeaders] is called: the main thread (a test passes another context). */
  private val appHeadersContext: CoroutineContext = Dispatchers.Main,
  private val appHeadersTimeout: Duration = 30.seconds,
  /** NF4: the app's declared first requests (HostPrefetch.kt); null = none. */
  private val prefetched: PrefetchedRequests? = null,
) : HostHttpProvider {
  private val appOwnsCredentials = appHeaders != null

  /** Set when nothing can be allowed: a wrong origin, or your credentials with no policy. */
  private val baseRefusal: String? = (
    if (appHeaders != null && policy == null) {
      "Keliver.requestHeaders needs a requestPolicy (the paths guests may call with your credentials)"
    } else {
      policy?.baseRefusal(base)
    }
  )?.also { consoleLine("KeliverHost: HostHttp: $it; every request is refused") }

  private val session = NSURLSession.sessionWithConfiguration(
    configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration.apply {
      if (appOwnsCredentials) {
        // Your credentials come from requestHeaders alone: nothing a response set is sent again.
        HTTPShouldSetCookies = false
        HTTPCookieAcceptPolicy = NSHTTPCookieAcceptPolicy.NSHTTPCookieAcceptPolicyNever
        HTTPCookieStorage = null
        URLCache = null
        URLCredentialStorage = null
      }
    },
    delegate = NoRedirects(),
    delegateQueue = null,
  )

  override suspend fun execute(request: HttpRequest): HttpResponse {
    // NF4: a request that may change what the screens show (anything but a GET, refused or not)
    // drops every prefetched response not taken yet, before it goes out.
    if (prefetched != null && !request.method.equals("GET", ignoreCase = true)) {
      prefetched.discard("a ${request.method.uppercase()} went through HostHttp")
    }
    return exchange(request, prefetchable = true)
  }

  /**
   * NF4: how the requests the app declared ([Keliver.prefetch]) go out, in [scope], exactly as a
   * guest's would (every check below, and your requestHeaders): once the process starts toward a
   * screen ([PrefetchedRequests.uiStarting]); a guest's identical request takes the response.
   */
  fun startPrefetch(scope: CoroutineScope) {
    prefetched?.arm(scope) { request -> exchange(request, prefetchable = false) }
  }

  private suspend fun exchange(request: HttpRequest, prefetchable: Boolean): HttpResponse {
    val segments = request.path.split('/').filter { it.isNotEmpty() }
    // "..;x" and ".;x" too: a server that drops what follows a ';' reads them as ".." and ".".
    require(segments.none { it == "." || it == ".." || it.startsWith(".;") || it.startsWith("..;") || '\\' in it }) {
      "HostHttp: '${request.path}' is not a plain relative path under the API base"
    }
    val method = request.method.uppercase()
    require(METHOD.matches(method)) { "HostHttp: '${request.method}' is not an HTTP method" }
    // A path can carry ids: logged only in a DEBUG binary (baseRefusal names no path).
    baseRefusal?.let { refused(it) }
    policy?.refusal(method, request.path)?.let { why ->
      refused(why, if (isDebugBinary) why else "a request outside the app's RequestPolicy")
    }
    // TRACE echoes the request, your credentials included, back to the guest; CONNECT is for proxies.
    if (appOwnsCredentials && method in ECHOING_METHODS) refused("$method is never sent with the app's credentials")
    request.headers.forEach { (k, v) ->
      require(validHeader(k, v)) { "HostHttp: header '$k' is not a valid header name and value" }
    }
    if (prefetchable && prefetched != null) {
      // NF4: the app declared this request and the host already sent it (HostPrefetch.kt), with
      // your requestHeaders' answer as it was then: they are not asked again for it.
      val kept = request.headers.filterKeys {
        val name = it.lowercase()
        name !in DROPPED_HEADERS && !(appOwnsCredentials && name in CREDENTIAL_HEADERS)
      }
      prefetched.responseFor(request, kept)?.let { return it }
    }
    val added = appHeaders?.let { credentials(it, method, segments.joinToString("/")) }.orEmpty()
    val replaced = added.keys.mapTo(HashSet()) { it.lowercase() }
    val query = request.query.entries.joinToString("&") { (k, v) -> "${percentEncode(k)}=${percentEncode(v)}" }
    val url = base.trimEnd('/') + segments.joinToString("") { "/" + percentEncode(it) } +
      (if (query.isEmpty()) "" else "?$query")
    val call = NSMutableURLRequest(
      uRL = NSURL(string = url) ?: throw IOException("HostHttp: not a URL: $url"),
      cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
      timeoutInterval = 30.0,
    ).apply {
      setHTTPMethod(method)
      request.headers.filterKeys {
        val name = it.lowercase()
        name !in DROPPED_HEADERS && name !in replaced && !(appOwnsCredentials && name in CREDENTIAL_HEADERS)
      }.forEach { (k, v) -> setValue(v, forHTTPHeaderField = k) }
      added.filterKeys { it.lowercase() !in DROPPED_HEADERS }.forEach { (k, v) -> setValue(v, forHTTPHeaderField = k) }
      request.body?.let { setHTTPBody((it as NSString).dataUsingEncoding(NSUTF8StringEncoding)) }
    }
    val (status, body, headers) = send(session, call)
    return HttpResponse(
      status = status,
      body = body.utf8(),
      headers = headers.filterKeys { !(appOwnsCredentials && it.lowercase() in RESPONSE_CREDENTIAL_HEADERS) },
    )
  }

  /**
   * Asks your [KeliverRequestHeaders] for this request's credentials: null, none in time, or a bad
   * header refuses it. The call is posted to [appHeadersContext] and only the answer is awaited,
   * so a busy main thread, or a callback that blocks it, refuses the request in time rather than
   * holding the guest's call (a `withContext` there would wait for the main thread even when
   * cancelled). A call that reaches the main thread after the time is up is not made.
   */
  private suspend fun credentials(appHeaders: KeliverRequestHeaders, method: String, path: String): Map<String, String> {
    val answer = CompletableDeferred<Map<String, String>?>()
    val asked = CoroutineScope(appHeadersContext).launch {
      if (answer.isCompleted) return@launch
      // Your callback must not take the guest's call down with it; a second `done` is ignored.
      runCatching { appHeaders(method, path) { answer.complete(it) } }.onFailure {
        // Its message could hold a token: logged only in a DEBUG binary.
        consoleLine("KeliverHost: HostHttp: requestHeaders threw${if (isDebugBinary) ": ${it.message}" else ""}")
        answer.complete(null)
      }
    }
    var timedOut = false
    val added = try {
      // Wrapped, so that `done(null)` (refused) and no answer in time (timed out) differ.
      val got = withTimeoutOrNull(appHeadersTimeout) { Answer(answer.await()) }
      if (got == null) timedOut = true
      got?.headers
    } finally {
      // Timed out, or the guest's call was cancelled: no answer is taken from now on, and a call
      // still waiting for the main thread is not made.
      answer.complete(null)
      asked.cancel()
    }
    if (added == null) {
      refused(if (timedOut) "the app's requestHeaders did not answer within $appHeadersTimeout" else "the app's requestHeaders gave no headers")
    }
    added.forEach { (k, v) ->
      if (!validHeader(k, v)) refused("the app's requestHeaders gave header '$k', which is not a valid header name and value")
    }
    return added
  }

  private fun refused(why: String, logged: String = why): Nothing {
    consoleLine("KeliverHost: HostHttp refused: $logged")
    throw HostHttpRefused("HostHttp refused: $why")
  }

  private fun validHeader(name: String, value: String) =
    TOKEN.matches(name) && value.none { it == '\r' || it == '\n' || it == '\u0000' }

  private companion object {
    @OptIn(kotlin.experimental.ExperimentalNativeApi::class)
    val isDebugBinary = kotlin.native.Platform.isDebugBinary
    val METHOD = Regex("^[A-Z]{1,16}$")
    val TOKEN = Regex("^[!#$%&'*+.^_`|~0-9A-Za-z-]+$")
    val DROPPED_HEADERS = setOf(
      "host", "connection", "content-length", "transfer-encoding", "keep-alive",
      "proxy-connection", "te", "trailer", "upgrade",
      "x-http-method-override", "x-http-method", "x-method-override",
      "x-original-url", "x-rewrite-url", "x-forwarded-host", "x-forwarded-prefix", "x-forwarded-proto",
    )
    val CREDENTIAL_HEADERS = setOf("authorization", "proxy-authorization", "cookie")
    val RESPONSE_CREDENTIAL_HEADERS = setOf("set-cookie", "set-cookie2")
    val ECHOING_METHODS = setOf("TRACE", "TRACK", "CONNECT")
  }

  private class Answer(val headers: Map<String, String>?)
}

/** A request the app's [RequestPolicy] does not allow; nothing was sent. */
public class HostHttpRefused(message: String) : IllegalArgumentException(message)

/**
 * NF4: the guests' one HostHttp for this process, and the app's declared first requests
 * ([Keliver.prefetch], HostPrefetch.kt). Both are made at the host's FIRST start ([firstStart]),
 * from `requestPolicy`, `requestHeaders` and `prefetch` as they are then, and kept for the process:
 * every code load binds the same HostHttp, so the first request finds what the prefetch sent, and a
 * start retried after "no bundle" changes neither (a prefetch may already have gone out with those
 * settings). The requests go out once the host passed its own checks ([checksPassed]: the key and
 * the bundle server, as Android's run()) AND the process starts toward a screen ([UiStartWatch]),
 * in either order: a host that refuses to load, or a background launch, sends nothing.
 * Main thread.
 */
internal class ProcessHostHttp(
  private val uiStart: UiStartWatch,
  /** Where the declared requests go out (off the main thread). */
  private val scope: CoroutineScope,
  private val log: (String) -> Unit,
  /** What the prefetch reports went unused (the host logs it in a debug binary only). */
  private val prefetchLog: (String) -> Unit = {},
  /** Makes the HostHttp (a test passes one that does not hop to the main thread for requestHeaders). */
  private val make: (base: String, RequestPolicy?, KeliverRequestHeaders?, PrefetchedRequests?) -> NSURLSessionHostHttp =
    { base, policy, headers, prefetched -> NSURLSessionHostHttp(base, policy, headers, prefetched = prefetched) },
) {
  /** Whether the host has started in this process: the settings are fixed from then on. */
  var started = false
    private set

  /** The guests' HostHttp; null before the first start, or without an API base. */
  var http: NSURLSessionHostHttp? = null
    private set

  /** The app's declared first requests; null when it declared none (or there is no API base). Read from any thread. */
  @kotlin.concurrent.Volatile var prefetched: PrefetchedRequests? = null
    private set

  /** The host's first start in this process: fixes the settings. Later calls (a retried start) do nothing. */
  fun firstStart(apiBase: String?, policy: RequestPolicy?, headers: KeliverRequestHeaders?, prefetch: List<KeliverPrefetch>) {
    if (started) return
    started = true
    if (apiBase == null) {
      if (prefetch.isNotEmpty()) log("prefetch is set but there is no API_BASE_URL: nothing is prefetched")
      return
    }
    val made = prefetch.takeIf { it.isNotEmpty() }?.let { PrefetchedRequests(it, log = prefetchLog) }
    prefetched = made
    http = make(apiBase, policy, headers, made)
    // Watched from the start, as on Android: a scene may enter the foreground while the host checks.
    if (made != null) uiStart.whenStarted { made.uiStarting() }
  }

  /** The host passed its checks (the key, the bundle server): the declared requests may go out. Again: nothing more. */
  fun checksPassed() {
    http?.startPrefetch(scope)
  }

  /** Drops every prefetched response not taken yet. From any thread. */
  fun discard(why: String) {
    prefetched?.discard(why)
  }
}
