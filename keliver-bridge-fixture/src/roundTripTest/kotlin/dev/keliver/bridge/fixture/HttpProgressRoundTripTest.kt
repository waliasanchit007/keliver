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
@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package dev.keliver.bridge.fixture

import app.cash.zipline.Zipline
import app.cash.zipline.loader.DefaultFreshnessCheckerNotFresh
import app.cash.zipline.loader.LoadResult
import app.cash.zipline.loader.ManifestVerifier
import app.cash.zipline.loader.ZiplineHttpClient
import app.cash.zipline.loader.ZiplineLoader
import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.http.HOST_HTTP_SERVICE
import dev.keliver.http.HostHttpProgressListener
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.http.reporting
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.ByteString
import okio.FileSystem
import okio.Path
import okio.SYSTEM

/**
 * `withRequestProgress` in a real guest, over a real Zipline bridge: the host hears the guest's listener as a service that the
 * guest passed, and the guest keeps that service until the host closes it. HostHttpProgressTest (keliver-http) and the hosts'
 * own tests hold what is reported; this one, that nothing of a request stays in the guest however it ended.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HttpProgressRoundTripTest {
  private class Files(private val dir: Path) : ZiplineHttpClient() {
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString =
      FileSystem.SYSTEM.read(dir / url.substringAfterLast('/')) { readByteString() }
  }

  /** Answers by the request's path, and keeps how many of the guest's services were alive during each request. */
  private class Host(private val zipline: Zipline) : HostHttpProvider {
    val servicesDuring = mutableMapOf<String, Int>()

    override suspend fun execute(request: HttpRequest): HttpResponse {
      servicesDuring[request.path] = zipline.clientNames.size
      return HttpResponse(200, "done")
    }

    override suspend fun executeWithProgress(request: HttpRequest, listener: HostHttpProgressListener): HttpResponse {
      servicesDuring[request.path] = zipline.clientNames.size
      return listener.reporting { counter ->
        counter.sent(0, 10)
        delay(150)
        counter.sent(10, 10)
        when (request.path) {
          "/success" -> HttpResponse(200, "done")
          "/failure" -> throw HostHttpFailed(HostHttpFailureKind.Offline, "the connection was lost")
          else -> awaitCancellation()
        }
      }
    }
  }

  @Test fun theGuestHearsItAndKeepsNothing() {
    val thread = ziplineDispatcher()
    try {
      runBlocking(thread) {
        lateinit var host: Host
        val loaded = ZiplineLoader(thread, ManifestVerifier.NO_SIGNATURE_CHECKS, Files(fixtureGuestDir()))
          .loadOnce("fixture-guest", DefaultFreshnessCheckerNotFresh, "https://fixture.invalid/manifest.zipline.json") {
            host = Host(it)
            it.bind<HostHttpProvider>(HOST_HTTP_SERVICE, host)
          }
        val zipline = (loaded as? LoadResult.Success)?.zipline ?: error("the guest did not load: $loaded")
        try {
          val driver = zipline.take<RoundTripDriver>("HttpDriver")
          // Internal to Zipline (suppressed above): the one way to see, without a garbage collection, what the guest still keeps.
          val atRest = zipline.clientNames
          suspend fun step(name: String): String = withTimeout(20_000) {
            val answer = driver.run(name)
            // The host's side of a cancelled call ends after the guest's.
            while (zipline.clientNames != atRest) delay(10)
            answer
          }

          assertEquals("done []", step("plain"))
          assertEquals("done [0/10, 10/10]", step("success"))
          assertEquals("Offline [0/10]", step("failure"))
          assertEquals("Timeout", step("timeout").substringBefore(' '))
          assertEquals("cancelled [0/10]", step("cancel"))

          // The listener is one service more than a plain request has, so the checks above would have seen it stay.
          val plain = host.servicesDuring.getValue("/plain")
          assertEquals(
            listOf("/success", "/failure", "/timeout", "/cancel").associateWith { plain + 1 },
            host.servicesDuring - "/plain",
          )
        } finally {
          zipline.close()
        }
      }
    } finally {
      thread.close()
    }
  }
}
