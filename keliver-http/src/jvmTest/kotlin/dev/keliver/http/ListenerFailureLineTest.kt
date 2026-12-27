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

import dev.keliver.capabilities.GuestHostFeatures
import dev.keliver.capabilities.HOST_HTTP_FEATURE_2
import dev.keliver.capabilities.HOST_HTTP_FEATURE_3
import dev.keliver.capabilities.InternalKeliverGuestApi
import dev.keliver.capabilities.withRequestProgress
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** The line about a progress listener that threw can reach the log of a release app: it names the error's class, not its message. */
class ListenerFailureLineTest {
  @Test fun theLineDoesNotQuoteTheError() = runTest {
    val host = object : HostHttpProvider {
      override suspend fun execute(request: HttpRequest) = HttpResponse(200, "1")
      override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener): HttpResponse {
        listener.onProgress(HttpProgress(sent = 1, sentTotal = 2))
        return HttpResponse(200, "1")
      }
    }
    GuestHostFeatures.source = { setOf(HOST_HTTP_FEATURE_2, HOST_HTTP_FEATURE_3) }
    val out = System.out
    val printed = ByteArrayOutputStream()
    System.setOut(PrintStream(printed, true))
    try {
      val answer = withRequestProgress(onUpload = { _, _ -> error("what the user typed") }) { KeliverHttp(host).get<Int>("/n") }
      assertEquals(1, answer)
    } finally {
      System.setOut(out)
      GuestHostFeatures.source = null
    }
    val text = printed.toString()
    assertTrue("a progress listener threw" in text && "IllegalStateException" in text, text)
    assertFalse("typed" in text, text)
  }
}
