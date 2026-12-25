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
package dev.keliver.http

import app.cash.zipline.ZiplineService
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * What a guest hands to [HostHttpProvider.executeWithProgress] to hear how far the request is. An app does not implement
 * it: `withRequestProgress` does.
 *
 * It is the guest's object. A host that is given one must [close] it when the exchange ends, however it ends, or the guest
 * keeps it for as long as it runs. [reporting] does that.
 *
 * A function added later is called only when the guest asked with a call that came with it: a bundle built earlier does not
 * have it.
 */
public interface HostHttpProgressListener : ZiplineService {
  /** The newest counts. Called where Zipline called the host, never after `executeWithProgress` has returned. */
  public fun onProgress(progress: HttpProgress)
}

/**
 * How far an exchange is, both ways at once, so that a report may be skipped: the next one still says all there is to know.
 * A total is null while it is not known. A field added later needs a default value, and an older guest drops it.
 */
@Serializable
public data class HttpProgress(
  /** The request's bytes that the phone's system has taken. */
  public val sent: Long = 0,
  public val sentTotal: Long? = null,
  /** The answer's bytes that the host has read. */
  public val received: Long = 0,
  public val receivedTotal: Long? = null,
)

/** Where a host's HTTP client says what it has sent and received, from any thread and as often as it likes: see [reporting]. */
public class HttpProgressCounter internal constructor() {
  internal val latest = MutableStateFlow(HttpProgress())

  /** [bytes] of the body are out, of [total]. A body that is sent again starts again at 0. */
  public fun sent(bytes: Long, total: Long?) {
    latest.update { it.copy(sent = bytes, sentTotal = known(total, bytes)) }
  }

  /**
   * [bytes] of the answer are in, of [total]: null (or anything under [bytes], as the -1 some clients give) when the length
   * is not known, or is that of a compressed answer whose bytes are counted unpacked.
   */
  public fun received(bytes: Long, total: Long?) {
    latest.update { it.copy(received = bytes, receivedTotal = known(total, bytes)) }
  }

  private fun known(total: Long?, bytes: Long): Long? = total?.takeIf { it > 0 && it >= bytes }
}

/**
 * Runs [exchange] and passes on to this listener what it counts, for a host's [HostHttpProvider.executeWithProgress]:
 *
 * ```
 * override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener): HttpResponse =
 *   listener.reporting { counter -> exchange(request, counter) }
 * ```
 *
 * The listener hears the first count at once, then the newest one every 100 ms while it changes, and the last one before
 * the answer is returned; none after that, and none when the exchange fails. [exchange] never waits for it, and one that
 * fails is not called again. It is closed when the exchange has succeeded, failed or been cancelled.
 *
 * Call it where Zipline called the host, and change to the client's threads inside [exchange]: the listener is the guest's.
 */
public suspend fun HostHttpProgressListener.reporting(
  exchange: suspend (HttpProgressCounter) -> HttpResponse,
): HttpResponse {
  val listener = this
  try {
    return coroutineScope {
      val counter = HttpProgressCounter()
      var told = HttpProgress()
      var listening = true

      fun tell(progress: HttpProgress): Boolean {
        if (!listening || progress == told) return false
        told = progress
        listening = runCatching { listener.onProgress(progress) }.isSuccess
        return listening
      }

      // A StateFlow keeps the newest value only, so nothing piles up during the pause.
      val reporter = launch {
        counter.latest.collect { if (tell(it)) delay(BETWEEN_REPORTS) }
      }
      val answer = exchange(counter)
      reporter.cancelAndJoin()
      tell(counter.latest.value)
      answer
    }
  } finally {
    // Fails when the guest itself is gone, and its services with it.
    runCatching { listener.close() }
  }
}

private val BETWEEN_REPORTS = 100.milliseconds
