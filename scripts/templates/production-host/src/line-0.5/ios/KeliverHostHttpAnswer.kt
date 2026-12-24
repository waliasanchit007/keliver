/*
 * One guest request over NSURLSession, with its answer held to a size limit (IosHttp.kt's NSURLSessionHostHttp, as the 0.5 line
 * edits it: patches/IosHttp.kt.edits). Scaffolded by keliver-new-ios-host.sh; the Android host reads its answers in OkHttpHostHttp.kt.
 */
@file:OptIn(ExperimentalForeignApi::class)

package @@PACKAGE@@

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.ByteString.Companion.toByteString
import okio.IOException
import platform.Foundation.HTTPMethod
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableData
import platform.Foundation.NSURLRequest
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
import platform.darwin.NSObject

/** An answer as the server sent it; [headers] as NSURLSession gives them, one value per name. */
internal class HostHttpAnswer(val status: Int, val headers: List<Pair<String, String>>, val body: ByteArray)

/**
 * Sends [request] in [session]. No redirect is followed. An answer over [maxBytes] fails, and is logged: at its
 * Content-Length, or as soon as more arrives, so it is never held in memory.
 */
internal suspend fun sendForAnswer(session: NSURLSession, request: NSURLRequest, maxBytes: Int): HostHttpAnswer =
  suspendCancellableCoroutine { continuation ->
    val task = session.dataTaskWithRequest(request)
    // Of this task alone, over the session's own delegate.
    task.delegate = AnswerDelegate(maxBytes, bodyless = request.HTTPMethod == "HEAD") { answer ->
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
  private val done: (Result<HostHttpAnswer>) -> Unit,
) : NSObject(), NSURLSessionDataDelegateProtocol {
  private val data = NSMutableData()
  private var response: NSHTTPURLResponse? = null
  private var tooLarge = false

  override fun URLSession(
    session: NSURLSession,
    dataTask: NSURLSessionDataTask,
    didReceiveResponse: NSURLResponse,
    completionHandler: (NSURLSessionResponseDisposition) -> Unit,
  ) {
    response = didReceiveResponse as? NSHTTPURLResponse
    tooLarge = !bodyless && didReceiveResponse.expectedContentLength > maxBytes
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
    done(
      when {
        tooLarge -> {
          val why = "HostHttp: the answer is larger than $maxBytes bytes"
          consoleLine("KeliverHost: $why")
          Result.failure(IOException(why))
        }
        didCompleteWithError != null -> Result.failure(IOException(didCompleteWithError.localizedDescription))
        answered == null -> Result.failure(IOException("not an HTTP response"))
        else -> Result.success(
          HostHttpAnswer(
            answered.statusCode.toInt(),
            answered.allHeaderFields.entries.map { (k, v) -> k.toString() to v.toString() },
            data.toByteString().toByteArray(),
          ),
        )
      },
    )
  }
}

/** A copy of these bytes. */
internal fun ByteArray.toNSData(): NSData =
  if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }
