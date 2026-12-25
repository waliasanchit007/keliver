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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withContext

/**
 * Tells how far each request made inside [block] is: [onUpload] as its body goes out, [onDownload] as its answer comes in.
 * They are Ktor's `onUpload { sent, total -> … }` and `onDownload`, for `KeliverHttp` and for the `HostHttp` that
 * `asHostHttp()` makes, around the call as [withRequestTimeout] is, so that a repository between the screen and the request
 * need not know of them:
 *
 * ```
 * var part by remember { mutableStateOf<Float?>(null) }
 *
 * withRequestProgress(onUpload = { sent, total -> part = total?.let { sent.toFloat() / it } }) {
 *   http.postBytes<Saved>("/photos", png, contentType = "image/png")
 * }
 * ```
 *
 * The first number is the bytes so far, the second how many there will be, or null while nobody knows: a server that does
 * not say how long its answer is, or that sends it compressed.
 *
 * - A listener is called where the request was made from, about ten times a second at most, with the newest count (older
 *   ones are skipped), and once more at the end; never after the request has returned, failed or been cancelled.
 * - The bytes sent are the ones the phone's system has taken, up to a few MiB ahead of what the network has carried: a
 *   small body is "sent" at once, and only the answer says that the server has it.
 * - When the body has to be sent again, on a new connection or with new credentials, [onUpload] starts again at 0 on
 *   Android, so a count can go down. iOS does not tell the host about it: there the count stays at or below the total.
 * - The listeners do not suspend, where Ktor's may: they set a state or call `trySend`. One that throws is logged and the
 *   request goes on.
 * - An answer that the host fetched before the guest asked for it comes with no [onDownload].
 *
 * A host built before 0.5.0 cannot count: the request is made as ever, no listener is called, and the guest logs one line.
 * So draw a bar without a value until the first number comes. Several requests inside [block] each call the same listeners
 * with a count of their own. Of nested blocks the innermost replaces the outer one whole: a block with only [onUpload]
 * silences the [onDownload] of the block around it.
 */
public suspend fun <T> withRequestProgress(
  onUpload: ((sent: Long, total: Long?) -> Unit)? = null,
  onDownload: ((received: Long, total: Long?) -> Unit)? = null,
  block: suspend CoroutineScope.() -> T,
): T = withContext(RequestProgress(onUpload, onDownload), block)

/** What [withRequestProgress] puts in the coroutine context, for `keliver-http` to read. */
@InternalKeliverGuestApi
public class RequestProgress(
  public val onUpload: ((Long, Long?) -> Unit)?,
  public val onDownload: ((Long, Long?) -> Unit)?,
) : AbstractCoroutineContextElement(Key) {
  public companion object Key : CoroutineContext.Key<RequestProgress>
}
