package @@PACKAGE@@

import dev.keliver.capabilities.HostHttpFailed
import dev.keliver.capabilities.HostHttpFailureKind
import dev.keliver.http.HostHttpProgressListener
import dev.keliver.http.HttpProgress
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.SocketFactory
import kotlin.concurrent.thread
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import okio.Buffer
import okio.BufferedSink
import okio.GzipSink
import okio.buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * `keliver.hostHttp@3` on Android: a guest that asks hears how far its request is (docs/DEVICE_HOST.md, "What HostHttp
 * carries"). No test here reads the clock: the server waits for what the guest hears before it takes or sends the next byte.
 */
class OkHttpHostHttpProgressTest {
  private val sockets = mutableListOf<ServerSocket>()

  @After fun stop() = sockets.forEach { it.close() }

  /** The guest's listener: what it heard, and how often it was closed. [heard] runs at each report. */
  private class Guest(private val heard: (HttpProgress) -> Unit = {}) : HostHttpProgressListener {
    val told = mutableListOf<HttpProgress>()
    var closed = 0

    override fun onProgress(progress: HttpProgress) {
      assertEquals("nothing is told on a closed service", 0, closed)
      told += progress
      heard(progress)
    }

    override fun close() {
      closed++
    }
  }

  /** A server whose connections are read and answered by [serve], with buffers so small that the body does not fit in them. */
  private fun server(serve: (connection: Int, socket: Socket, input: DataInputStream) -> Unit): HttpUrl {
    val listening = ServerSocket()
    listening.receiveBufferSize = 32 * 1024
    listening.bind(java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
    sockets += listening
    thread(isDaemon = true) {
      var connection = 0
      while (true) {
        val socket = runCatching { listening.accept() }.getOrNull() ?: break
        runCatching {
          socket.use {
            val input = DataInputStream(it.getInputStream())
            val head = StringBuilder()
            while (!head.endsWith("\r\n\r\n")) head.append(input.readByte().toInt().toChar())
            serve(connection++, it, input)
          }
        }
      }
    }
    return "http://127.0.0.1:${listening.localPort}/api/".toHttpUrl()
  }

  private fun Socket.answer(status: String, body: ByteArray = ByteArray(0)) {
    getOutputStream().run {
      write("HTTP/1.1 $status\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
      write(body)
      flush()
    }
  }

  private fun client() = OkHttpClient.Builder().socketFactory(SmallBuffers)

  private fun send(request: HttpRequest, guest: Guest, http: OkHttpHostHttp): HttpResponse =
    runBlocking { http.executeWithProgress(request, guest) }

  private fun CountDownLatch.hold() = assertTrue("the other side did not get there", await(20, TimeUnit.SECONDS))

  @Test fun anUploadIsToldAsItGoesOutAndEndsAtItsTotal() {
    val body = ByteArray(SIZE) { it.toByte() }
    val partWay = CountDownLatch(1)
    val arrived = ByteArray(SIZE)
    val url = server { _, socket, input ->
      partWay.hold()
      input.readFully(arrived)
      socket.answer("200 OK")
    }
    val guest = Guest { if (it.sent in 1 until SIZE) partWay.countDown() }
    assertEquals(200, send(HttpRequest.of("POST", "/photos", body = body), guest, OkHttpHostHttp(client().build(), url)).status)
    assertArrayEquals(body, arrived)
    val sent = guest.told.map { it.sent }
    // Not always 0: the newest count wins from the first report on.
    assertTrue("$sent", sent.first() < SIZE)
    assertEquals(SIZE.toLong(), sent.last())
    assertEquals("$sent", sent.sorted(), sent)
    assertEquals(setOf<Long?>(SIZE.toLong()), guest.told.map { it.sentTotal }.toSet())
    assertEquals(1, guest.closed)
  }

  @Test fun aDownloadIsToldAsItComesInAndEndsAtItsTotal() {
    val half = CountDownLatch(1)
    val url = server { _, socket, _ ->
      val out = socket.getOutputStream()
      out.write("HTTP/1.1 200 OK\r\nContent-Length: $SIZE\r\nConnection: close\r\n\r\n".toByteArray())
      out.write(ByteArray(SIZE / 2) { 'a'.code.toByte() })
      out.flush()
      half.hold()
      out.write(ByteArray(SIZE / 2) { 'a'.code.toByte() })
    }
    val guest = Guest { if (it.received == SIZE / 2L) half.countDown() }
    assertEquals(SIZE, send(HttpRequest("GET", "/report"), guest, OkHttpHostHttp(client().build(), url)).body.length)
    val received = guest.told.map { it.received }
    assertTrue("$received", SIZE / 2L in received)
    assertEquals(SIZE.toLong(), received.last())
    assertEquals("$received", received.sorted(), received)
    assertEquals(setOf<Long?>(SIZE.toLong()), guest.told.map { it.receivedTotal }.toSet())
    assertEquals(1, guest.closed)
  }

  /** The guest is stuck in its first report until the server has sent it all: were the transfer to wait for it, neither would end. */
  @Test fun aSlowGuestDoesNotHoldUpTheTransferAndMissesWhatIsOld() {
    val allSent = CountDownLatch(1)
    val url = server { _, socket, _ ->
      socket.answer("200 OK", ByteArray(SIZE))
      allSent.countDown()
    }
    val guest = Guest { allSent.hold() }
    send(HttpRequest("GET", "/report"), guest, OkHttpHostHttp(client().build(), url))
    assertTrue("${guest.told}", guest.told.size <= 3)
    assertEquals(SIZE.toLong(), guest.told.last().received)
  }

  @Test fun aCancelledCallStopsTheTransferAndTellsNothingMore() {
    val hungUp = CountDownLatch(1)
    val partWay = CountDownLatch(1)
    val url = server { _, _, input ->
      partWay.hold()
      // All that was sent before the cancel, then the end.
      runCatching { while (input.read() >= 0) Unit }
      hungUp.countDown()
    }
    var stop = {}
    val guest = Guest { if (it.sent > 0) stop() }
    runBlocking {
      val call = launch { OkHttpHostHttp(client().build(), url).executeWithProgress(HttpRequest.of("POST", "/photos", body = ByteArray(SIZE)), guest) }
      stop = { call.cancel() }
      call.join()
      partWay.countDown()
      call.cancelAndJoin()
      assertTrue(call.isCancelled)
    }
    hungUp.hold()
    assertEquals("the report that led to the cancel was the last", 1, guest.told.count { it.sent > 0 })
    assertTrue(guest.told.last().sent < SIZE)
    assertEquals(1, guest.closed)
  }

  /** The body goes out twice, and the guest sees it start again. */
  @Test fun aRetryStartsTheCountAgain() {
    val wasSent = CountDownLatch(1)
    val again = CountDownLatch(1)
    val url = server { connection, socket, input ->
      if (connection == 0) {
        input.readFully(ByteArray(SIZE))
        wasSent.hold()
        socket.answer("401 Unauthorized")
      } else {
        again.hold()
        input.readFully(ByteArray(SIZE))
        socket.answer("200 OK")
      }
    }
    val guest = Guest {
      if (it.sent == SIZE.toLong()) wasSent.countDown() else if (wasSent.count == 0L) again.countDown()
    }
    val asked = AtomicInteger()
    val client = client().authenticator { _, response ->
      asked.incrementAndGet()
      response.request.newBuilder().header("Authorization", "again").build()
    }.build()
    assertEquals(200, send(HttpRequest.of("POST", "/photos", body = ByteArray(SIZE)), guest, OkHttpHostHttp(client, url)).status)
    assertEquals(1, asked.get())
    val sent = guest.told.map { it.sent }
    assertTrue("$sent", sent.zipWithNext().count { (a, b) -> b < a } == 1)
    assertEquals(SIZE.toLong(), sent.last())
  }

  @Test fun anAnswerOfUnknownLengthHasNoTotal() {
    MockWebServer().use { server ->
      server.start()
      val packed = Buffer().also { packed -> GzipSink(packed).buffer().use { it.write(ByteArray(5000)) } }
      server.enqueue(MockResponse.Builder().code(200).addHeader("Content-Encoding", "gzip").body(packed).build())
      server.enqueue(MockResponse.Builder().code(200).chunkedBody("a".repeat(5000), 700).build())
      repeat(2) {
        val guest = Guest()
        assertEquals(5000, send(HttpRequest("GET", "/items"), guest, OkHttpHostHttp(OkHttpClient(), server.url("/api/"))).body.length)
        assertEquals(HttpProgress(received = 5000), guest.told.last())
      }
      // Nor does an answer to HEAD, whose size is that of a body it does not have.
      server.enqueue(MockResponse.Builder().code(200).setHeader("Content-Length", "5000").build())
      val guest = Guest()
      send(HttpRequest("HEAD", "/items"), guest, OkHttpHostHttp(OkHttpClient(), server.url("/api/")))
      assertEquals(emptyList<HttpProgress>(), guest.told)
      assertEquals(1, guest.closed)
    }
  }

  @Test fun theSameBytesGoOutAsWithoutProgress() {
    MockWebServer().use { server ->
      server.start()
      val http = OkHttpHostHttp(OkHttpClient(), server.url("/api/"))
      val requests = listOf(
        HttpRequest.of("POST", "/photos", headers = listOf("Content-Type" to "image/png"), body = ByteArray(100_000) { it.toByte() }),
        HttpRequest("PUT", "/notes", body = "né"),
        HttpRequest("POST", "/refresh"),
        HttpRequest("GET", "/items", query = mapOf("q" to "1")),
      )
      for (request in requests) {
        val sent = List(2) { with ->
          server.enqueue(MockResponse.Builder().code(200).build())
          runBlocking { if (with == 0) http.execute(request) else http.executeWithProgress(request, Guest()) }
          server.takeRequest(5, TimeUnit.SECONDS)!!
        }
        assertEquals(sent[0].requestLine, sent[1].requestLine)
        assertEquals(sent[0].headers, sent[1].headers)
        assertEquals(sent[0].body, sent[1].body)
      }
    }
  }

  /** An app's interceptor that makes every body the one [write] writes, of a length nobody knows. */
  private fun rewriting(write: (body: RequestBody, sink: BufferedSink) -> Unit) = OkHttpClient.Builder().addInterceptor { chain ->
    val body = chain.request().body!!
    val rewritten = object : RequestBody() {
      override fun contentType() = body.contentType()
      override fun writeTo(sink: BufferedSink) = write(body, sink)
    }
    chain.proceed(chain.request().newBuilder().method(chain.request().method, rewritten).build())
  }.build()

  /** OkHttp's own gzip example does so: closing the gzip sink closes the one it was given. */
  @Test fun aBodyThatClosesItsSinkIsSentAndCountedToTheEnd() {
    val body = ByteArray(100_000) { (it * it / 7).toByte() }
    val clients = mapOf(
      "gzip" to rewriting { plain, sink -> GzipSink(sink).buffer().use(plain::writeTo) },
      "close" to rewriting { plain, sink -> sink.use(plain::writeTo) },
    )
    MockWebServer().use { server ->
      server.start()
      for ((name, client) in clients) {
        val sent = List(2) { with ->
          server.enqueue(MockResponse.Builder().code(200).build())
          val http = OkHttpHostHttp(client, server.url("/api/"))
          val request = HttpRequest.of("POST", "/photos", body = body)
          val guest = Guest()
          assertEquals(name, 200, runBlocking { if (with == 0) http.execute(request) else http.executeWithProgress(request, guest) }.status)
          val taken = server.takeRequest(5, TimeUnit.SECONDS)!!
          if (with == 1) {
            assertEquals(name, HttpProgress(sent = taken.bodySize), guest.told.last())
            assertEquals(name, 1, guest.closed)
          }
          taken
        }
        assertTrue(name, sent[0].bodySize > 0)
        assertEquals(name, sent[0].body, sent[1].body)
      }
    }
  }

  /** The app hears what its own interceptor threw, whether or not the sink was closed on the way, as without progress. */
  @Test fun aBodyThatThrowsPartWayFailsAsItDoesWithoutProgress() {
    val clients = listOf(
      rewriting { _, sink ->
        sink.write(ByteArray(1000))
        throw IOException("the file is gone")
      },
      rewriting { _, sink ->
        GzipSink(sink).buffer().use {
          it.write(ByteArray(1000))
          throw IOException("the file is gone")
        }
      },
    )
    MockWebServer().use { server ->
      server.start()
      for (client in clients) {
        val http = OkHttpHostHttp(client, server.url("/api/"))
        val request = HttpRequest.of("POST", "/photos", body = ByteArray(10))
        val guest = Guest()
        val failures = List(2) { with ->
          runCatching { runBlocking { if (with == 0) http.execute(request) else http.executeWithProgress(request, guest) } }
            .exceptionOrNull() as HostHttpFailed
        }
        assertEquals(HostHttpFailureKind.Other, failures[0].kind)
        assertEquals(failures[0].message, failures[1].message)
        assertEquals(failures[0].kind, failures[1].kind)
        assertEquals(1, guest.closed)
      }
    }
  }

  @Test fun theHostsRulesHoldAndTheListenerIsClosed() {
    MockWebServer().use { server ->
      server.start()
      val http = OkHttpHostHttp(OkHttpClient(), server.url("/api/"), maxBodyBytes = 10)
      server.enqueue(MockResponse.Builder().code(200).body("12345678901").build())
      val refused = listOf(
        HttpRequest("POST", "/notes", body = "12345678901") to HostHttpFailureKind.TooLarge,
        HttpRequest("GET", "/a/../b") to HostHttpFailureKind.Refused,
        HttpRequest("GET", "/notes") to HostHttpFailureKind.TooLarge,
      )
      for ((request, kind) in refused) {
        val guest = Guest()
        try {
          send(request, guest, http)
          fail("nothing failed")
        } catch (e: HostHttpFailed) {
          assertEquals(e.message, kind, e.kind)
        }
        assertEquals(1, guest.closed)
      }
      assertEquals("only the last one was sent", 1, server.requestCount)
    }
  }

  /** The phone's own send buffer grows to a few MiB, and would take these bodies whole. */
  private object SmallBuffers : SocketFactory() {
    override fun createSocket() = Socket().apply { sendBufferSize = 32 * 1024 }
    override fun createSocket(host: String?, port: Int) = throw UnsupportedOperationException()
    override fun createSocket(host: String?, port: Int, localHost: InetAddress?, localPort: Int) = throw UnsupportedOperationException()
    override fun createSocket(host: InetAddress?, port: Int) = throw UnsupportedOperationException()
    override fun createSocket(address: InetAddress?, port: Int, localAddress: InetAddress?, localPort: Int) = throw UnsupportedOperationException()
  }

  private companion object {
    const val SIZE = 4 * 1024 * 1024
  }
}
