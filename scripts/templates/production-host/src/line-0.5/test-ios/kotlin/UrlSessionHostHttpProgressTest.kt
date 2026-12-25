package @@PACKAGE@@

import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.http.HostHttpProgressListener
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpProgress
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * `keliver.hostHttp@3` on iOS, as the Android host's OkHttpHostHttpProgressTest: a guest that asks hears how far its request is
 * (docs/DEVICE_HOST.md, "What HostHttp carries"). The server waits for what the guest hears before it sends the next byte.
 */
class UrlSessionHostHttpProgressTest {
  private val server = LocalServer()

  @AfterTest fun stop() = server.stop()

  /** The guest's listener: what it heard, and how often it was closed. [heard] runs at each report. */
  private class Guest(private val heard: (HttpProgress) -> Unit = {}) : HostHttpProgressListener {
    val told = mutableListOf<HttpProgress>()
    var closed = 0

    override fun onProgress(progress: HttpProgress) {
      assertEquals(0, closed, "nothing is told on a closed service")
      told += progress
      heard(progress)
    }

    override fun close() {
      closed++
    }
  }

  private fun http(maxBodyBytes: Int = 10 * 1024 * 1024) =
    NSURLSessionHostHttp("http://127.0.0.1:${server.port}/api", maxBodyBytes = maxBodyBytes)

  private fun send(request: HttpRequest, guest: Guest, http: HostHttpProvider = http()): HttpResponse =
    runBlocking { http.executeWithProgress(request, guest) }

  private fun <T> CompletableDeferred<T>.hold(): T = runBlocking { withTimeout(20.seconds) { await() } }

  @Test fun anUploadIsToldAndEndsAtItsTotal() {
    val body = "a".repeat(SIZE)
    val guest = Guest()
    assertEquals("ok", send(HttpRequest("POST", "/notes", headers = mapOf("Content-Type" to "text/plain"), body = body), guest).body)
    assertEquals(SIZE, server.requests.single().substringAfter("\r\n\r\n").length)
    val sent = guest.told.map { it.sent }
    // The first count told need not be 0: the newest one wins from the first report on.
    assertEquals(SIZE.toLong(), sent.last())
    assertEquals(sent.sorted(), sent)
    assertEquals(setOf<Long?>(SIZE.toLong()), guest.told.map { it.sentTotal }.toSet())
    assertEquals(1, guest.closed)
  }

  @Test fun aDownloadIsToldAsItComesInAndEndsAtItsTotal() {
    val half = CompletableDeferred<Unit>()
    val part = ByteArray(SIZE / 2) { 'a'.code.toByte() }
    server.respondRaw = { connection ->
      connection.write("HTTP/1.1 200 OK\r\nContent-Length: $SIZE\r\nConnection: close\r\n\r\n".encodeToByteArray())
      connection.write(part)
      half.hold()
      connection.write(part)
    }
    val guest = Guest { if (it.received == SIZE / 2L) half.complete(Unit) }
    assertEquals(SIZE, send(HttpRequest("GET", "/report"), guest).body.length)
    val received = guest.told.map { it.received }
    assertTrue(SIZE / 2L in received, "$received")
    assertEquals(SIZE.toLong(), received.last())
    assertEquals(received.sorted(), received)
    assertEquals(setOf<Long?>(SIZE.toLong()), guest.told.map { it.receivedTotal }.toSet())
    assertEquals(1, guest.closed)
  }

  @Test fun anAnswerOfUnknownLengthHasNoTotal() {
    server.respond = { "HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n12345" }
    val guest = Guest()
    assertEquals("12345", send(HttpRequest("GET", "/items"), guest).body)
    assertEquals(HttpProgress(received = 5), guest.told.last())
    // Nor has a compressed one, whose length is not that of the bytes the host counts ("hello", in gzip).
    val packed = byteArrayOf(31, -117, 8, 0, 0, 0, 0, 0, 0, 3, -53, 72, -51, -55, -55, 7, 0, -122, -90, 16, 54, 5, 0, 0, 0)
    server.respondRaw = { connection ->
      connection.write("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: ${packed.size}\r\nConnection: close\r\n\r\n".encodeToByteArray())
      connection.write(packed)
    }
    val unpacked = Guest()
    assertEquals("hello", send(HttpRequest("GET", "/items"), unpacked).body)
    assertEquals(HttpProgress(received = 5), unpacked.told.last())
  }

  @Test fun aCancelledCallStopsTheTransferAndTellsNothingMore() {
    val hungUp = CompletableDeferred<Boolean>()
    server.respondRaw = { connection ->
      connection.write("HTTP/1.1 200 OK\r\nContent-Length: $SIZE\r\nConnection: close\r\n\r\n".encodeToByteArray())
      connection.write(ByteArray(SIZE / 2))
      hungUp.complete(connection.awaitHangUp())
    }
    var stop = {}
    val guest = Guest { if (it.received > 0) stop() }
    runBlocking {
      val call = launch { http().executeWithProgress(HttpRequest("GET", "/report"), guest) }
      stop = { call.cancel() }
      call.join()
      assertTrue(call.isCancelled)
    }
    assertTrue(hungUp.hold(), "the transfer was stopped")
    assertEquals(1, guest.told.count { it.received > 0 }, "the report that led to the cancel was the last")
    assertEquals(1, guest.closed)
  }

  @Test fun theHostsRulesHoldAndTheListenerIsClosed() {
    server.respond = { "HTTP/1.1 200 OK\r\nContent-Length: 11\r\nConnection: close\r\n\r\n12345678901" }
    val limited = http(maxBodyBytes = 10)
    for (request in listOf(HttpRequest("POST", "/notes", body = "12345678901"), HttpRequest("GET", "/a/../b"), HttpRequest("GET", "/notes"))) {
      val guest = Guest()
      assertFailsWith<HostHttpFailed> { send(request, guest, limited) }
      assertEquals(1, guest.closed)
    }
    assertEquals(1, server.requests.size, "only the last one was sent")
  }

  /** CallGates.kt: a held app's request waits as any other, and its listener is closed however it ends. */
  @Test fun aHeldAppsRequestWaitsAndADroppedOnesListenerIsClosed() = runBlocking {
    val shown = LoadFence(held = true, post = { it() })
    val goes = Guest()
    val call = async(start = CoroutineStart.UNDISPATCHED) { GatedHostHttp(http(), shown.calls).executeWithProgress(HttpRequest("GET", "/items"), goes) }
    assertEquals(0, goes.closed)
    shown.goLive()
    assertEquals("ok", call.await().body)
    assertEquals(1, goes.closed)

    val dropped = LoadFence(held = true, post = { it() })
    val fails = Guest()
    val unsent = async(start = CoroutineStart.UNDISPATCHED) { runCatching { GatedHostHttp(http(), dropped.calls).executeWithProgress(HttpRequest("GET", "/items"), fails) } }
    dropped.drop()
    assertTrue(DROPPED_CALL in unsent.await().exceptionOrNull()?.message.orEmpty())

    val leaves = Guest()
    val left = launch(start = CoroutineStart.UNDISPATCHED) { GatedHostHttp(http(), LoadFence(held = true, post = { it() }).calls).executeWithProgress(HttpRequest("GET", "/items"), leaves) }
    left.cancelAndJoin()
    assertEquals(1 to 1, fails.closed to leaves.closed)
    assertEquals(1, server.requests.size)
  }

  private companion object {
    const val SIZE = 1024 * 1024
  }
}
