/*
 * Copyright (C) 2026 Keliver contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
@file:OptIn(InternalKeliverGuestApi::class)

package dev.keliver.http

import app.cash.zipline.ZiplineApiMismatchException
import app.cash.zipline.ZiplineException
import dev.keliver.capabilities.GuestHostFeatures
import dev.keliver.capabilities.HOST_HTTP_DEFAULT_TIMEOUT_SECONDS
import dev.keliver.capabilities.HOST_HTTP_FEATURE_2
import dev.keliver.capabilities.HOST_HTTP_FEATURE_3
import dev.keliver.capabilities.HOST_HTTP_MAX_BODY_BYTES
import dev.keliver.capabilities.HostHttp
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.capabilities.HostHttpRequest
import dev.keliver.capabilities.HostHttpResponse
import dev.keliver.capabilities.InternalKeliverGuestApi
import dev.keliver.capabilities.RequestProgress
import dev.keliver.capabilities.RequestTimeout
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Adapt the production Zipline service to the pure capability consumed by
 * shared guest repositories. Zipline remains at the composition-root edge.
 *
 * As [KeliverHttp] does, it throws [HostHttpFailed] when no answer came, and
 * instead of sending a request the host could not serve whole.
 */
public fun HostHttpProvider.asHostHttp(): HostHttp = HostHttp { request ->
  sendChecked(request.toHttpRequest()).toHostHttpResponse()
}

/** Every field of this request, as the Zipline service's own type. */
public fun HostHttpRequest.toHttpRequest(): HttpRequest = HttpRequest(
  method = method,
  path = path,
  query = query,
  headers = headers,
  body = body,
  bodyBase64 = bodyBase64,
  repeatedQuery = repeatedQuery,
  repeatedHeaders = repeatedHeaders,
  wantsBytes = wantsBytes,
)

/** Every field of this request, as the capability's type. */
public fun HttpRequest.toHostHttpRequest(): HostHttpRequest = HostHttpRequest(
  method = method,
  path = path,
  query = query,
  headers = headers,
  body = body,
  bodyBase64 = bodyBase64,
  repeatedQuery = repeatedQuery,
  repeatedHeaders = repeatedHeaders,
  wantsBytes = wantsBytes,
)

/** Every field of this answer, as the Zipline service's own type. */
public fun HostHttpResponse.toHttpResponse(): HttpResponse = HttpResponse(
  status = status,
  body = body,
  headers = headers,
  bodyBase64 = bodyBase64,
  repeatedHeaders = repeatedHeaders,
)

/** Every field of this answer, as the capability's type. */
public fun HttpResponse.toHostHttpResponse(): HostHttpResponse = HostHttpResponse(
  status = status,
  body = body,
  headers = headers,
  bodyBase64 = bodyBase64,
  repeatedHeaders = repeatedHeaders,
)

/**
 * The one way out of a guest: refuses, before anything is sent, what the host would drop or refuse, stops a request that
 * has had its time ([withRequestTimeout]'s, or [HOST_HTTP_DEFAULT_TIMEOUT_SECONDS]), and turns what the host threw back
 * into the [HostHttpFailed] it was.
 */
internal suspend fun HostHttpProvider.sendChecked(request: HttpRequest): HttpResponse {
  request.checkHostServes(GuestHostFeatures.source)
  request.bodySurelyOver(HOST_HTTP_MAX_BODY_BYTES)?.let { why ->
    throw HostHttpFailed(HostHttpFailureKind.TooLarge, "the ${request.method} was not sent: $why")
  }
  val limit = currentCoroutineContext()[RequestTimeout]?.timeout ?: HOST_HTTP_DEFAULT_TIMEOUT_SECONDS.seconds
  val listener = currentCoroutineContext()[RequestProgress]
    ?.takeIf { (it.onUpload != null || it.onDownload != null) && hostTellsProgress(GuestHostFeatures.source) }
    ?.let(::GuestProgressListener)
  return try {
    withTimeoutOrNull(limit) { if (listener == null) execute(request) else executeWithProgress(request, listener) }
      ?: throw HostHttpFailed(HostHttpFailureKind.Timeout, "the ${request.method} got no whole answer within $limit")
  } catch (e: ZiplineException) {
    throw HostHttpFailed.fromHostMessage(e.message) ?: noService(e) ?: unnamed(e)
  } catch (e: ZiplineApiMismatchException) {
    // It is no ZiplineException, though a guest may get one with the same text. Another mismatch (a call the host's service does not have) says what it is itself.
    throw noService(e) ?: e
  } finally {
    listener?.stop()
  }
}

/** The guest's end of [HostHttpProvider.executeWithProgress]: calls the app's listeners when their own number has changed. */
private class GuestProgressListener(asked: RequestProgress) : HostHttpProgressListener {
  private var asked: RequestProgress? = asked
  private var last = HttpProgress()
  private var saidItThrew = false

  override fun onProgress(progress: HttpProgress) {
    val before = last
    last = progress
    if (progress.sent != before.sent || progress.sentTotal != before.sentTotal) {
      tell { asked?.onUpload?.invoke(progress.sent, progress.sentTotal) }
    }
    if (progress.received != before.received || progress.receivedTotal != before.receivedTotal) {
      tell { asked?.onDownload?.invoke(progress.received, progress.receivedTotal) }
    }
  }

  /**
   * No listener is called from here on: a report may still be on its way when the request is cancelled. And a host that
   * never closes this service keeps nothing of the app's alive with it.
   */
  fun stop() {
    asked = null
  }

  private fun tell(listener: () -> Unit) {
    try {
      listener()
    } catch (e: Exception) {
      if (!saidItThrew) println("keliver-http: a progress listener threw, and the request goes on: ${e::class.simpleName}")
      saidItThrew = true
    }
  }
}

/** Whether this guest has said that its host tells no progress; `internal` for the tests. */
internal var saidNoProgress: Boolean = false

/** Whether it has said that a request came before the host had started the app; `internal` for the tests. */
internal var saidNotStarted: Boolean = false

/**
 * Whether the host has [HostHttpProvider.executeWithProgress]. When it does not, the request is still worth making, so the
 * guest says it once and goes on. Without a [features] source (a unit test's fake service) the call is made: a fake that
 * knows nothing of it does the plain request.
 */
private fun hostTellsProgress(features: (() -> Set<String>?)?): Boolean {
  if (features == null) return true
  val declared = features()
  if (declared != null && HOST_HTTP_FEATURE_2 in declared && HOST_HTTP_FEATURE_3 in declared) return true
  // A request made too early says so in a line of its own: the one about an older host is still to come.
  if (declared == null) {
    if (!saidNotStarted) sayNoProgress("the host has not started the app yet")
    saidNotStarted = true
  } else {
    if (!saidNoProgress) sayNoProgress("this app's host does not declare $HOST_HTTP_FEATURE_3. Keliver's hosts do from 0.5.0, while $API_BASE_IS_SET")
    saidNoProgress = true
  }
  return false
}

private fun sayNoProgress(why: String) =
  println("keliver-http: withRequestProgress hears nothing, and the request is made without it: $why")

/**
 * The failure when nothing is bound under the service's name: never, or closed or collected since. Zipline notices that at the
 * call, in the same words for each, so the message says both. Null when [e] is about something else.
 */
private fun noService(e: Exception): HostHttpFailed? {
  if (NO_SERVICE !in e.message.orEmpty().lineSequence().first()) return null
  return HostHttpFailed(
    HostHttpFailureKind.Refused,
    "this app's host has no HTTP service, or the service was closed. Keliver's hosts have it while $API_BASE_IS_SET",
  ).apply { addSuppressed(e) }
}

/** A failure of a host that throws no [HostHttpFailed] (the 0.4 line's, or an app's own): only the thrown class is told. */
private fun unnamed(e: ZiplineException): HostHttpFailed {
  val thrown = e.message.orEmpty().lineSequence().first().substringBefore(':').takeIf { CLASS_NAME.matches(it) }
  return HostHttpFailed(HostHttpFailureKind.Other, "the host threw ${thrown ?: "an exception"}").apply { addSuppressed(e) }
}

private val CLASS_NAME = Regex("""[\w$]+(\.[\w$]+)+""")

/** Zipline's words for a call to a name nobody bound. */
private const val NO_SERVICE = "no such service (service closed?)"

/** What makes Keliver's own hosts bind the service, in the words of an app's author. */
private const val API_BASE_IS_SET =
  "their API base is set: keliver.apiBaseUrl on Android, API_BASE_URL in HostConfig.kt on iOS"

/**
 * Level 1 is served by every host, so nothing is asked of the host for it. Without a [features] source (a unit test's
 * fake service) nothing is known of the host, and the request goes out.
 */
private fun HttpRequest.checkHostServes(features: (() -> Set<String>?)?) {
  if (level <= 1 || features == null) return
  val declared = features()
    ?: throw HostHttpFailed(
      HostHttpFailureKind.NotReady,
      "the $method was not sent: the host has not started the app yet, so it is not known whether it can serve ${needs()}",
    )
  if (HOST_HTTP_FEATURE_2 !in declared) {
    throw HostHttpFailed(
      HostHttpFailureKind.Refused,
      "the $method was not sent: it has ${needs()}, which this app's host would drop. " +
        "The host must declare $HOST_HTTP_FEATURE_2. Keliver's hosts do from 0.5.0, while $API_BASE_IS_SET",
    )
  }
}

/** What of level 2 the request uses, in words. */
private fun HttpRequest.needs(): String = listOfNotNull(
  "a body of bytes".takeIf { bodyBase64 != null },
  "a query name that comes more than once".takeIf { repeatedQuery.isNotEmpty() },
  "a header that comes more than once".takeIf { repeatedHeaders.isNotEmpty() },
  "an answer in bytes".takeIf { wantsBytes },
).joinToString(" and ")
