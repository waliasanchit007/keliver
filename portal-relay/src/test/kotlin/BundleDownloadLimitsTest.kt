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
import dev.keliver.capabilities.HOST_HTTP_MAX_TIMEOUT_SECONDS
import dev.keliver.http.HttpRequest
import hosthttptemplate.OkHttpHostHttp
import hosttemplate.ArrivingBytes
import hosttemplate.BoundedZiplineHttpClient
import hosttemplate.KeptBundle
import hosttemplate.LOAD_BUDGET_MILLIS
import hosttemplate.MANIFEST_BUDGET_MILLIS
import hosttemplate.MAX_LOAD_BYTES
import hosttemplate.MAX_MANIFEST_BYTES
import hosttemplate.MODULE_BUDGET_MILLIS
import hosttemplate.ManifestPinningHttpClient
import hosttemplate.loadTooLarge
import hosttemplate.reportReason
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.testTimeSource
import kotlinx.coroutines.withContext
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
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

  /** Zipline's loader: the manifest, then every module not in [cache], four at a time; one failure ends the load. */
  private suspend fun load(client: ManifestPinningHttpClient, modules: List<String>, cache: MutableSet<String>) {
    client.download(manifest, emptyList())
    val permits = Semaphore(4)
    coroutineScope {
      modules.filter { it !in cache }.forEach { url ->
        launch {
          permits.withPermit { client.download(url, emptyList()) }
          cache += url
        }
      }
    }
  }

  private fun TestScope.client(server: ZiplineHttpClient) = ManifestPinningHttpClient(server, manifest, null, timeSource = testTimeSource)

  /** A server where every file takes [each] ms, within its own budget. */
  private class Late(private val each: Long, private val answer: ByteString) : ZiplineHttpClient() {
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
      delay(if (url.endsWith(".json")) 1_000 else each)
      return answer
    }
  }

  /** 47 modules, each inside its own 90 s: with a cached release the load still ends at 60 s. */
  @Test
  fun aLoadWithACachedReleaseEndsAtItsDeadline() = runTest(timeout = 10.seconds) {
    val modules = List(47) { "$module$it" }
    val client = client(Late(80_000, v4)).apply { limitLoad() }
    val e = assertFailsWith<IOException> { load(client, modules, mutableSetOf()) }
    assertEquals(LOAD_BUDGET_MILLIS, currentTime)
    assertEquals("network", reportReason("fell-back", e.message!!))
  }

  /** The manifest has the smaller of its own time and the load's. */
  @Test
  fun aLimitedLoadsManifestKeepsItsOwnTime() = runTest(timeout = 10.seconds) {
    val client = client(Trickling()).apply { limitLoad() }
    assertFailsWith<IOException> { client.download(manifest, emptyList()) }
    assertEquals(MANIFEST_BUDGET_MILLIS, currentTime)
    delay(LOAD_BUDGET_MILLIS - MANIFEST_BUDGET_MILLIS - 5_000)
    assertFailsWith<IOException> { client.download(manifest, emptyList()) }
    assertEquals(LOAD_BUDGET_MILLIS, currentTime)
  }

  /** Nothing cached: there is nothing to show instead, so the load takes the time its files need. */
  @Test
  fun aLoadWithNothingCachedKeepsTheFilesOwnTimes() = runTest(timeout = 10.seconds) {
    val cache = mutableSetOf<String>()
    load(client(Late(80_000, v4)), List(8) { "$module$it" }, cache)
    assertEquals(8, cache.size)
    assertEquals(1_000L + 2 * 80_000L, currentTime)
  }

  /** The fall-back's files may be gone from the cache: what it fetches ends at a deadline of its own. */
  @Test
  fun theFallBackHasADeadlineOfItsOwn() = runTest(timeout = 10.seconds) {
    val client = client(Late(80_000, v4)).apply { limitLoad() }
    delay(LOAD_BUDGET_MILLIS) // the first load used all of its time
    client.pinFallback(manifest)
    assertFailsWith<IOException> { load(client, List(8) { "$module$it" }, mutableSetOf()) }
    assertEquals(2 * LOAD_BUDGET_MILLIS, currentTime)
  }

  /** Its manifest may come from Zipline's cache, with no download: the modules still queue for a slow line. */
  @Test
  fun aFallBackWithACachedManifestStillKeepsWhatArrives() = runTest(timeout = 10.seconds) {
    val sizes = List(4) { "$module$it" }.associateWith { 300_000 }
    val cache = mutableSetOf<String>()
    val client = client(SlowLine(12_000, sizes, v4)).apply { pinFallback(manifest) }
    runCatching {
      coroutineScope {
        sizes.keys.forEach { url ->
          launch {
            client.download(url, emptyList())
            cache += url
          }
        }
      }
    }
    assertEquals(2, cache.size) // side by side for the whole time, not one of the four would arrive
    assertEquals(LOAD_BUDGET_MILLIS, currentTime)
  }

  /**
   * Without an app's own client, HostHttp's requests and the bundle's files share the host's OkHttpClient, and a request the app
   * prefetches is on its way while the release loads. The load ends at its 60 s; the request, which may take ten minutes, goes on
   * and gets its answer; what the load gave up does not hold up the next download. The load runs on virtual time, the request, a
   * real one, until the server is told to answer.
   */
  @Test
  fun aLoadsDeadlineEndsTheLoadAndNotALongerRequestBesideIt() = runTest(timeout = 30.seconds) {
    val answer = CountDownLatch(1)
    val server = MockWebServer()
    server.dispatcher = object : mockwebserver3.Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        if (request.url.encodedPath != "/bundles/next.zipline") answer.await(20, TimeUnit.SECONDS)
        return MockResponse.Builder().code(200).body("ok").build()
      }
    }
    server.start()
    try {
      val shared = OkHttpClient()
      val http = OkHttpHostHttp(shared, server.url("/api/"), timeout = HOST_HTTP_MAX_TIMEOUT_SECONDS.seconds)
      val request = async(Dispatchers.IO) { http.execute(HttpRequest("GET", "/report")) }
      assertEquals("/api/report", server.takeRequest(10, TimeUnit.SECONDS)?.url?.encodedPath)

      val client = client(BoundedZiplineHttpClient(shared)).apply { limitLoad() }
      val e = assertFailsWith<IOException> {
        coroutineScope { repeat(4) { launch { client.download("${server.url("/bundles/$it.zipline")}", emptyList()) } } }
      }
      assertEquals("network", reportReason("update-failed", e.message!!))
      assertEquals(LOAD_BUDGET_MILLIS, currentTime)
      assertTrue(request.isActive, "the load's end ended the request")

      client.loadDone()
      assertEquals("ok", withContext(Dispatchers.IO) { client.download("${server.url("/bundles/next.zipline")}", emptyList()) }.utf8())
      answer.countDown()
      assertEquals("ok", request.await().body)
    } finally {
      answer.countDown()
      server.close()
    }
  }

  /** What follows a load is not held to its time: a later pin, a rollback, or a restart after a crash. */
  @Test
  fun theDeadlineIsOneLoadsOnly() = runTest(timeout = 10.seconds) {
    val ends = listOf<(ManifestPinningHttpClient) -> Unit>(
      { it.loadDone() },
      { it.pin(manifest, null) },
      { it.pinLocal(KeptBundle(3, "https://cdn.example/bundles/v3/manifest.zipline.json", v4.utf8())) },
    )
    for (end in ends) {
      val client = client(Late(80_000, v4)).apply { limitLoad() }
      delay(LOAD_BUDGET_MILLIS)
      end(client)
      assertEquals(v4, client.download(module, emptyList()))
    }
  }

  /** A line of [bytesPerSecond] that the downloads in progress share. */
  private class SlowLine(private val bytesPerSecond: Int, private val sizes: Map<String, Int>, private val answer: ByteString) : ZiplineHttpClient() {
    private var active = 0
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
      var left = (sizes[url] ?: 4_000).toDouble()
      active++
      try {
        while (left > 0) {
          delay(100)
          left -= bytesPerSecond / 10.0 / active
        }
      } finally {
        active--
      }
      return answer
    }
  }

  /**
   * An honest slow phone network, and a cached release: a 2 MB bundle (four large modules first) at
   * 12 KB/s arrives over a few starts, because what arrived stays cached, and no start is held up
   * for longer than the deadline.
   */
  @Test
  fun aSlowConnectionGetsTheBundleOverAFewStarts() = runTest(timeout = 10.seconds) {
    val sizes = (List(4) { 300_000 } + List(43) { 19_000 }).withIndex().associate { "$module${it.index}" to it.value }
    assertEquals(2_017_000, sizes.values.sum())
    val line = SlowLine(12_000, sizes, v4)
    val cache = mutableSetOf<String>()
    var starts = 0
    while (cache.size < sizes.size) {
      assertTrue(++starts <= 4, "after ${starts - 1} starts only ${cache.size} of ${sizes.size} modules arrived")
      val from = currentTime
      runCatching { load(client(line).apply { limitLoad() }, sizes.keys.toList(), cache) }
      assertTrue(currentTime - from <= LOAD_BUDGET_MILLIS, "start $starts took ${currentTime - from} ms")
    }
    assertTrue(starts > 1, "the line is not slow")
  }

  /** A server whose files are [bytes] long, counted as the hosts' own clients count them. */
  private class Counting(private val bytes: Long, private val answer: ByteString, private val last: suspend (String) -> Unit) : ZiplineHttpClient() {
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
      val arriving = currentCoroutineContext()[ArrivingBytes]!!
      if (url.endsWith(".json")) return answer
      repeat(4) { if (!arriving.add(bytes / 4)) throw IOException(loadTooLarge(url)) }
      last(url)
      return answer
    }
  }

  /** Four side by side hold no more than one load may, and one that is given up gives its bytes back. */
  @Test
  fun aLoadsFilesShareOneAmountOfMemory() = runTest(timeout = 10.seconds) {
    val half = MAX_LOAD_BYTES / 2
    val e = assertFailsWith<IOException> { load(client(Counting(half, v4) { delay(1_000) }), List(4) { "$module$it" }, mutableSetOf()) }
    assertEquals("too-large", reportReason("fell-back", e.message!!))
    assertEquals(0, currentTime, "refused only once files had arrived")

    var broken = true
    val client = client(Counting(half, v4) { if (broken) throw IOException("the connection was reset") })
    repeat(4) { assertFailsWith<IOException> { client.download(module, emptyList()) } }
    broken = false
    repeat(2) { client.download(module, emptyList()) } // what arrived still counts
    assertFailsWith<IOException> { client.download(module, emptyList()) }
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
