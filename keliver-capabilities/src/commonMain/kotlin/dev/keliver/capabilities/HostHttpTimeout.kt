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

package dev.keliver.capabilities

import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext

/**
 * Gives each request made inside [block] [timeout] to get its whole answer, instead of [HOST_HTTP_DEFAULT_TIMEOUT_SECONDS]:
 * longer for a big upload or download, shorter for a screen that will not wait. It is what Ktor calls
 * `timeout { requestTimeoutMillis = … }`, for `KeliverHttp` and for the `HostHttp` that `asHostHttp()` makes:
 *
 * ```
 * withRequestTimeout(5.minutes) { http.postBytes<Saved>("/videos", video) }
 * ```
 *
 * Each request has the whole of [timeout] to itself; coroutines' `withTimeout` instead bounds the block as a whole, and
 * can only shorten. Past the limit the request is stopped and fails as [HostHttpFailureKind.Timeout]. A host has limits
 * of its own that this does not raise: Keliver's stop any request at [HOST_HTTP_MAX_TIMEOUT_SECONDS], and one in which
 * nothing moves for 30 s, or with a body for as long as its last 4 MiB take at 32 KiB per second (158 s at most). Inside
 * nested blocks the innermost one counts.
 */
public suspend fun <T> withRequestTimeout(timeout: Duration, block: suspend CoroutineScope.() -> T): T {
  require(timeout.isPositive()) { "A request's timeout must be positive: $timeout" }
  return withContext(RequestTimeout(timeout), block)
}

/** What [withRequestTimeout] puts in the coroutine context, for `keliver-http` to read. */
@InternalKeliverGuestApi
public class RequestTimeout(
  public val timeout: Duration,
) : AbstractCoroutineContextElement(Key) {
  public companion object Key : CoroutineContext.Key<RequestTimeout>
}
