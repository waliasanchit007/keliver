/*
 * One guest request over NSURLSession, with its answer held to a size limit, its failures given a kind and its bytes counted
 * (IosHttp.kt's NSURLSessionHostHttp, as the 0.5 line edits it: patches/IosHttp.kt.edits). Scaffolded by keliver-new-ios-host.sh;
 * the Android host does all of it in OkHttpHostHttp.kt.
 */
@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package @@PACKAGE@@

import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.http.HttpProgressCounter
import dev.keliver.http.hostHttpIdleTimeout
import kotlin.time.DurationUnit
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.ByteString.Companion.toByteString
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringConvertEncodingToNSStringEncoding
import platform.CoreFoundation.CFStringConvertIANACharSetNameToEncoding
import platform.CoreFoundation.CFStringCreateWithCString
import platform.CoreFoundation.kCFStringEncodingInvalidId
import platform.CoreFoundation.kCFStringEncodingUTF8
import platform.Foundation.HTTPBody
import platform.Foundation.HTTPMethod
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableData
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLResponse
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionResponseAllow
import platform.Foundation.NSURLSessionResponseCancel
import platform.Foundation.NSURLSessionResponseDisposition
import platform.Foundation.NSURLSessionTask
import platform.Foundation.appendData
import platform.Foundation.create
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.darwin.NSObject

/** An answer as the server sent it; [headers] as NSURLSession gives them, one value per name. */
internal class HostHttpAnswer(val status: Int, val headers: List<Pair<String, String>>, val body: ByteArray)

/** A guest's request before its headers. Its timeoutInterval, an idle limit, is longer with a [body] ([hostHttpIdleTimeout]). */
internal fun hostHttpCall(url: String, method: String, body: ByteArray?): NSMutableURLRequest =
  NSMutableURLRequest(
    uRL = NSURL(string = url) ?: throw HostHttpFailed(HostHttpFailureKind.Other, "the API base and the path make no URL"),
    cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
    timeoutInterval = hostHttpIdleTimeout(body?.size ?: 0).toDouble(DurationUnit.SECONDS),
  ).apply {
    setHTTPMethod(method)
    body?.let { setHTTPBody(it.toNSData()) }
  }

/**
 * Sends [request] in [session]. No redirect is followed. An answer over [maxBytes] fails, and is logged: at its
 * Content-Length, or as soon as more arrives, so it is never held in memory. No answer is a [HostHttpFailed]. [counter] is
 * told of the bytes both ways, when the guest asked for them.
 */
internal suspend fun sendForAnswer(
  session: NSURLSession,
  request: NSURLRequest,
  maxBytes: Int,
  counter: HttpProgressCounter? = null,
  log: (String) -> Unit = ::consoleLine,
): HostHttpAnswer =
  suspendCancellableCoroutine { continuation ->
    val task = session.dataTaskWithRequest(request)
    val bodyBytes = request.HTTPBody?.length?.toLong() ?: 0
    counter?.sent(0, bodyBytes)
    // Of this task alone, over the session's own delegate.
    task.delegate = AnswerDelegate(maxBytes, bodyless = request.HTTPMethod == "HEAD", bodyBytes, counter) { answer ->
      // A request its caller cancelled (the guest's, or the host's time limit, which logs its own line) also ends in an
      // error here (NSURLErrorCancelled): not one to log.
      if (continuation.isActive) answer.exceptionOrNull()?.let { log("KeliverHost: ${it.message}") }
      continuation.resumeWith(answer)
    }
    continuation.invokeOnCancellation { task.cancel() }
    task.resume()
  }

/** Collects one task's answer; [done] is called once, when the task completes. */
private class AnswerDelegate(
  private val maxBytes: Int,
  /** An answer to HEAD declares the size of a body it does not have. */
  private val bodyless: Boolean,
  private val bodyBytes: Long,
  private val counter: HttpProgressCounter?,
  private val done: (Result<HostHttpAnswer>) -> Unit,
) : NSObject(), NSURLSessionDataDelegateProtocol {
  private val data = NSMutableData()
  private var response: NSHTTPURLResponse? = null
  private var tooLarge = false

  /** The answer's length; null when it is not known, or is that of the compressed bytes, which arrive here unpacked. */
  private var answerBytes: Long? = null

  override fun URLSession(
    session: NSURLSession,
    task: NSURLSessionTask,
    didSendBodyData: Long,
    totalBytesSent: Long,
    totalBytesExpectedToSend: Long,
  ) {
    counter?.sent(minOf(totalBytesSent, bodyBytes), bodyBytes)
  }

  override fun URLSession(
    session: NSURLSession,
    dataTask: NSURLSessionDataTask,
    didReceiveResponse: NSURLResponse,
    completionHandler: (NSURLSessionResponseDisposition) -> Unit,
  ) {
    response = didReceiveResponse as? NSHTTPURLResponse
    tooLarge = !bodyless && didReceiveResponse.expectedContentLength > maxBytes
    val compressed = response?.allHeaderFields?.keys.orEmpty().any { "$it".equals("Content-Encoding", ignoreCase = true) }
    answerBytes = didReceiveResponse.expectedContentLength.takeIf { !bodyless && !compressed }
    counter?.received(0, answerBytes)
    completionHandler(if (tooLarge) NSURLSessionResponseCancel else NSURLSessionResponseAllow)
  }

  override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
    if (tooLarge) return
    if (data.length.toLong() + didReceiveData.length.toLong() > maxBytes) {
      tooLarge = true
      dataTask.cancel()
      return
    }
    data.appendData(didReceiveData)
    counter?.received(data.length.toLong(), answerBytes)
  }

  override fun URLSession(
    session: NSURLSession,
    task: NSURLSessionTask,
    willPerformHTTPRedirection: NSHTTPURLResponse,
    newRequest: NSURLRequest,
    completionHandler: (NSURLRequest?) -> Unit,
  ) = completionHandler(null) // the 3xx is the answer

  override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
    val answered = response
    val failure = when {
      tooLarge -> HostHttpFailed(HostHttpFailureKind.TooLarge, "the answer is larger than $maxBytes bytes")
      didCompleteWithError != null -> urlSessionFailed(didCompleteWithError.domain, didCompleteWithError.code, didCompleteWithError.streamCode())
      answered == null -> HostHttpFailed(HostHttpFailureKind.Other, "not an HTTP response")
      else -> null
    }
    if (failure != null) {
      done(Result.failure(failure))
    } else {
      val headers = answered!!.allHeaderFields.entries.map { (k, v) -> k.toString() to v.toString() }
      done(Result.success(HostHttpAnswer(answered.statusCode.toInt(), headers, data.toByteString().toByteArray())))
    }
  }
}

/**
 * What an NSURLSession error is to the guest: a kind, with the error's domain and code. Its description is in the phone's
 * language and may hold the URL. The Android host's kinds are OkHttpHostHttp.kt's hostHttpFailed.
 * [stream] is the TLS library's own code ([streamCode]): a connection closed during the handshake is a -1200 too.
 */
internal fun urlSessionFailed(domain: String?, code: Long, stream: Long? = null): HostHttpFailed {
  val kind = if (domain != NS_URL_ERROR_DOMAIN) {
    HostHttpFailureKind.Other
  } else {
    when (code) {
      -1001L -> HostHttpFailureKind.Timeout
      // No host found (-1003, -1006), not connected (-1004), lost (-1005), no network (-1009), roaming off, in a call, no
      // mobile data (-1018 to -1020).
      -1003L, -1004L, -1005L, -1006L, -1009L, -1018L, -1019L, -1020L -> HostHttpFailureKind.Offline
      -1200L if stream in CLOSED_IN_HANDSHAKE -> HostHttpFailureKind.Offline
      in -1206L..-1200L -> HostHttpFailureKind.Tls
      // Cleartext that App Transport Security does not allow.
      -1022L -> HostHttpFailureKind.Refused
      else -> HostHttpFailureKind.Other
    }
  }
  return HostHttpFailed(kind, "no answer ($domain $code)")
}

/** errSSLClosedGraceful, errSSLClosedAbort and errSSLClosedNoNotify (Security framework, SecureTransport.h). */
private val CLOSED_IN_HANDSHAKE = listOf(-9805L, -9806L, -9816L)

/** The code of the layer below, which NSURLSession puts beside its own; null where it does not. */
private fun NSError.streamCode(): Long? = (userInfo["_kCFStreamErrorCodeKey"] as? Number)?.toLong()

/** [bytes] read in the charset an answer names, or null when iOS does not know it or they are not in it. */
internal fun textIn(charset: String, bytes: ByteArray): String? {
  val name = CFStringCreateWithCString(null, charset, kCFStringEncodingUTF8) ?: return null
  val encoding = CFStringConvertIANACharSetNameToEncoding(name)
  CFRelease(name)
  if (encoding == kCFStringEncodingInvalidId) return null
  return NSString.create(data = bytes.toNSData(), encoding = CFStringConvertEncodingToNSStringEncoding(encoding))?.toString()
}

/** A copy of these bytes. */
internal fun ByteArray.toNSData(): NSData =
  if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }
