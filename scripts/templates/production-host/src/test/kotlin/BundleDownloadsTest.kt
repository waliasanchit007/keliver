package @@PACKAGE@@

import app.cash.zipline.loader.ZiplineHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bundle server decides what these downloads receive, and Zipline checks a file only once all of
 * it is in memory: an answer past the limit is refused while it arrives, counted after gzip
 * (BundleDownloads.kt), and a download that is given up ends its connection.
 */
class BundleDownloadsTest {
  /** Answers every request with [answer], which writes the whole response. */
  private class RawServer(private val answer: (OutputStream, Socket) -> Unit) : AutoCloseable {
    private val socket = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    val url = "http://127.0.0.1:${socket.localPort}/bundles/v1/main.zipline"
    private val acceptor = thread(isDaemon = true) {
      while (!socket.isClosed) {
        val s = runCatching { socket.accept() }.getOrNull() ?: break
        thread(isDaemon = true) {
          s.use {
            runCatching {
              val head = StringBuilder()
              while (!head.endsWith("\r\n\r\n")) {
                val c = s.getInputStream().read()
                if (c < 0) return@use
                head.append(c.toChar())
              }
              answer(s.getOutputStream(), s)
            }
          }
        }
      }
    }

    override fun close() = socket.close()
  }

  private val okhttp = OkHttpClient()
  private var server: RawServer? = null

  private fun client(maxBytes: Long): ZiplineHttpClient = BoundedZiplineHttpClient(okhttp, maxBytes)

  private fun serve(answer: (OutputStream, Socket) -> Unit): String = RawServer(answer).also { server = it }.url

  @After fun stop() {
    server?.close()
    okhttp.dispatcher.executorService.shutdown()
    okhttp.connectionPool.evictAll()
  }

  private fun gzip(size: Int): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { z -> repeat(size / 1024) { z.write(ByteArray(1024)) } }
    return out.toByteArray()
  }

  private fun refusal(url: String, maxBytes: Long): String =
    runCatching { runBlocking { client(maxBytes).download(url, emptyList()) } }.exceptionOrNull()
      .let { e ->
        assertTrue("not refused with an IOException: $e", e is IOException)
        e!!.message.orEmpty()
      }

  /** 4 MiB of zeros in about 4 KiB: its own length is far below the limit, what it becomes is not. */
  @Test fun aSmallAnswerThatInflatesPastTheLimitIsRefused() {
    val bomb = gzip(4 shl 20)
    assertTrue("${bomb.size}", bomb.size < 64 * 1024)
    val url = serve { out, _ ->
      out.write("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: ${bomb.size}\r\n\r\n".toByteArray())
      out.write(bomb)
      out.flush()
    }
    val message = refusal(url, 1L shl 20)
    assertTrue(message, "larger than ${1 shl 20} bytes" in message)
    assertEquals("too-large", reportReason("fell-back", message))
  }

  /** No length, and no end: refused at the limit, never read on. */
  @Test fun anEndlessAnswerIsRefusedAtTheLimit() {
    val url = serve { out, _ ->
      out.write("HTTP/1.1 200 OK\r\n\r\n".toByteArray())
      while (true) out.write(ByteArray(64 * 1024))
    }
    assertTrue("larger than" in refusal(url, 1L shl 20))
  }

  @Test fun aFileUpToTheLimitArrivesWholeAndGzipIsUndone() {
    val url = serve { out, _ ->
      val body = gzip(1 shl 20)
      out.write("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
      out.write(body)
      out.flush()
    }
    assertEquals(1 shl 20, runBlocking { client(1L shl 20).download(url, emptyList()) }.size)
  }

  /** Each file is within its own limit; what one load may hold in memory is not theirs to share out. */
  @Test fun theFilesOfOneLoadAreBoundedTogether() {
    val size = (6 shl 20).toLong()
    assertTrue(size < MAX_DOWNLOAD_BYTES && 2 * size < MAX_LOAD_BYTES && 3 * size > MAX_LOAD_BYTES)
    val url = serve { out, _ ->
      val body = gzip(size.toInt())
      out.write("HTTP/1.1 200 OK\r\nContent-Encoding: gzip\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray())
      out.write(body)
      out.flush()
    }
    val pinned = ManifestPinningHttpClient(client(MAX_DOWNLOAD_BYTES), "https://cdn.example/v1/manifest.zipline.json", null)
    fun module() = runCatching { runBlocking { pinned.download(url, emptyList()).size.toLong() } }
    repeat(2) { assertEquals(size, module().getOrThrow()) }
    val message = module().exceptionOrNull()?.message.orEmpty()
    assertTrue(message, "larger than $MAX_LOAD_BYTES bytes together" in message)
    assertEquals("too-large", reportReason("fell-back", message))
    // The next load counts from nothing.
    pinned.pin("https://cdn.example/v2/manifest.zipline.json", null)
    assertEquals(size, module().getOrThrow())
  }

  @Test fun anHttpErrorIsAFailure() {
    val url = serve { out, _ -> out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray()) }
    assertTrue("HTTP 404" in refusal(url, 1024))
  }

  /** ManifestPinningHttpClient's time limit cancels the download: the connection must end with it. */
  @Test fun aDownloadGivenUpClosesItsConnection() {
    val answering = CountDownLatch(1)
    val closed = CountDownLatch(1)
    val url = serve { out, s ->
      out.write("HTTP/1.1 200 OK\r\nContent-Length: 1000\r\n\r\nx".toByteArray())
      out.flush()
      answering.countDown()
      runCatching { s.getInputStream().read() } // returns only once the client closes
      closed.countDown()
    }
    runBlocking {
      val download = async(Dispatchers.IO) { client(1L shl 20).download(url, emptyList()) }
      assertTrue(answering.await(30, TimeUnit.SECONDS))
      download.cancelAndJoin()
    }
    assertTrue("the connection stayed open", closed.await(30, TimeUnit.SECONDS))
  }
}
