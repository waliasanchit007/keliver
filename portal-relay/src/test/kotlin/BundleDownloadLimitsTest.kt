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
import app.cash.zipline.loader.ZiplineHttpClient
import hosttemplate.MANIFEST_BUDGET_MILLIS
import hosttemplate.MAX_MANIFEST_BYTES
import hosttemplate.MODULE_BUDGET_MILLIS
import hosttemplate.ManifestPinningHttpClient
import hosttemplate.reportReason
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.IOException

/**
 * How long a bundle's files may take, and how large a manifest may be, on both hosts: the shared
 * ManifestPinningHttpClient (the hosts' BundleIndex.kt), on virtual time. The bytes themselves are
 * counted in each host's own client: the template's BundleDownloadsTest (Android) and
 * BundleDownloadTest (iOS).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BundleDownloadLimitsTest {
  private val manifest = "https://cdn.example/bundles/v4/manifest.zipline.json"
  private val module = "https://cdn.example/bundles/v4/main.zipline"
  private val v4 = """{"modules":{},"metadata":{"keliver.sequence":"4"}}""".encodeUtf8()

  /** A server that sends a byte every few seconds: each one arrives, the file never does. */
  private class Trickling : ZiplineHttpClient() {
    var cancelled = 0
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString = try {
      awaitCancellation()
    } finally {
      cancelled++
    }
  }

  @Test
  fun aManifestThatNeverFinishesArrivingFailsInTime() = runTest(timeout = 10.seconds) {
    val server = Trickling()
    val e = assertFailsWith<IOException> { ManifestPinningHttpClient(server, manifest, null).download(manifest, emptyList()) }
    assertEquals(MANIFEST_BUDGET_MILLIS, currentTime)
    assertEquals(1, server.cancelled)
    assertEquals("network", reportReason("fell-back", e.message!!))
  }

  @Test
  fun aModuleThatNeverFinishesArrivingFailsInTime() = runTest(timeout = 10.seconds) {
    val server = Trickling()
    assertFailsWith<IOException> { ManifestPinningHttpClient(server, manifest, null).download(module, emptyList()) }
    assertEquals(MODULE_BUDGET_MILLIS, currentTime)
    assertEquals(1, server.cancelled)
  }

  @Test
  fun aSlowDownloadWithinItsTimeArrives() = runTest(timeout = 10.seconds) {
    val slow = object : ZiplineHttpClient() {
      override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
        delay(MANIFEST_BUDGET_MILLIS - 1)
        return v4
      }
    }
    assertEquals(v4, ManifestPinningHttpClient(slow, manifest, null).download(manifest, emptyList()))
  }

  /** The manifest is parsed before Zipline has verified it, so it is held to less than a module. */
  @Test
  fun aHugeManifestIsRefusedBeforeItIsParsed() = runTest(timeout = 10.seconds) {
    fun padded(size: Int) = v4.utf8().let { it + " ".repeat(size - it.length) }.encodeUtf8()
    fun client(body: ByteString) = ManifestPinningHttpClient(
      object : ZiplineHttpClient() {
        override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>) = body
      },
      manifest,
      null,
    )
    val largest = padded(MAX_MANIFEST_BYTES.toInt())
    assertEquals(largest, client(largest).download(manifest, emptyList()))
    val e = assertFailsWith<IOException> { client(padded(MAX_MANIFEST_BYTES.toInt() + 1)).download(manifest, emptyList()) }
    assertTrue("larger than" in e.message!!, e.message)
    assertEquals("too-large", reportReason("not-loaded", e.message!!))
  }
}
