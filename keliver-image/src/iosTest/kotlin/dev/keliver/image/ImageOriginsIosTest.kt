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
@file:OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class, DelicateCoroutinesApi::class, ExperimentalCoroutinesApi::class)

package dev.keliver.image

import coil3.PlatformContext
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.newSingleThreadContext
import kotlinx.coroutines.test.runTest
import platform.posix.AF_INET
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_REUSEADDR
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.connect
import platform.posix.getsockname
import platform.posix.listen
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar

/** The list of origins through the real Darwin engine, against two servers on 127.0.0.1 that count what they are asked. */
class ImageOriginsIosTest {
  private val allowed = PosixServer()
  private val other = PosixServer()

  @AfterTest fun close() {
    allowed.stop()
    other.stop()
  }

  private suspend fun load(url: String, origins: Set<String>? = setOf(allowed.origin)): ImageResult {
    val loader = KeliverImage.guestImageLoader(PlatformContext.INSTANCE, allowedImageOrigins = origins) {
      memoryCachePolicy(CachePolicy.DISABLED)
      diskCachePolicy(CachePolicy.DISABLED)
    }
    return loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(url).build())
  }

  private fun ImageResult.message(): String = assertIs<ErrorResult>(this, "$this").throwable.message.orEmpty()

  @Test fun anAddressOutsideTheListIsRefusedWithoutARequest() = runTest {
    val said = load("${other.origin}/a.png").message()
    assertTrue(said.startsWith(RefusedImages.REFUSED), said)
    assertEquals(emptyList(), other.requests())
    val loaded = load("${allowed.origin}/a.png")
    assertIs<SuccessResult>(loaded, (loaded as? ErrorResult)?.throwable?.toString())
  }

  /** Neither the session nor Ktor follows it: the other server is never asked. */
  @Test fun aRedirectOutOfTheListIsRefused() = runTest {
    allowed.redirectTo = "${other.origin}/a.png"
    val said = load("${allowed.origin}/redirect").message()
    assertTrue(said.startsWith(RefusedImages.REFUSED), said)
    assertEquals(listOf("/redirect"), allowed.requests())
    assertEquals(emptyList(), other.requests())
  }

  @Test fun aRedirectWithinTheListIsFollowed() = runTest {
    allowed.redirectTo = "${other.origin}/a.png"
    val loaded = load("${allowed.origin}/redirect", origins = setOf(allowed.origin, other.origin))
    assertIs<SuccessResult>(loaded, (loaded as? ErrorResult)?.throwable?.toString())
    assertEquals(listOf("/a.png"), other.requests())
  }

  @Test fun withoutAListKtorFollowsRedirects() = runTest {
    allowed.redirectTo = "${other.origin}/a.png"
    val loaded = load("${allowed.origin}/redirect", origins = null)
    assertIs<SuccessResult>(loaded, (loaded as? ErrorResult)?.throwable?.toString())
    assertEquals(listOf("/a.png"), other.requests())
  }
}

/** A blocking HTTP/1.0 server on 127.0.0.1, one connection at a time: `/redirect` answers 302 to [redirectTo], anything else a PNG. */
private class PosixServer {
  private val fd = socket(AF_INET, SOCK_STREAM, 0)
  private val seen = AtomicReference(listOf<String>())
  private val stopped = AtomicReference(false)
  private val redirect = AtomicReference("")
  private val thread = newSingleThreadContext("image-server")
  val port: Int
  val origin: String

  var redirectTo: String
    get() = redirect.load()
    set(value) = redirect.store(value)

  fun requests(): List<String> = seen.load()

  init {
    check(fd >= 0)
    port = memScoped {
      val one = alloc<IntVar>().apply { value = 1 }
      setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, one.ptr, sizeOf<IntVar>().convert())
      val address = loopback(0)
      check(bind(fd, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert()) == 0) { "bind" }
      check(listen(fd, 8) == 0) { "listen" }
      val length = alloc<socklen_tVar>().apply { value = sizeOf<sockaddr_in>().convert() }
      getsockname(fd, address.ptr.reinterpret(), length.ptr)
      swap(address.sin_port.toInt())
    }
    origin = "http://127.0.0.1:$port"
    CoroutineScope(thread).launch {
      while (true) {
        val connection = accept(fd, null, null)
        if (connection < 0 || stopped.load()) {
          if (connection >= 0) close(connection)
          break
        }
        serve(connection)
      }
    }
  }

  private fun kotlinx.cinterop.MemScope.loopback(port: Int): sockaddr_in = alloc<sockaddr_in>().apply {
    sin_len = sizeOf<sockaddr_in>().convert()
    sin_family = AF_INET.convert()
    sin_port = swap(port).convert()
    sin_addr.s_addr = 0x0100007fu // 127.0.0.1, network order on a little-endian machine.
  }

  private fun swap(port: Int): Int = ((port and 0xff) shl 8) or ((port shr 8) and 0xff)

  private fun serve(connection: Int) {
    val head = StringBuilder()
    val buffer = ByteArray(4096)
    while ("\r\n\r\n" !in head) {
      val read = buffer.usePinned { recv(connection, it.addressOf(0), buffer.size.convert(), 0) }
      if (read <= 0) break
      head.append(buffer.decodeToString(0, read.toInt()))
    }
    val path = head.lineSequence().first().split(' ').getOrElse(1) { "" }.substringBefore('?')
    while (true) {
      val now = seen.load()
      if (seen.compareAndSet(now, now + path)) break
    }
    val answer = if (path == "/redirect") {
      "HTTP/1.0 302 Found\r\nLocation: ${redirect.load()}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".encodeToByteArray()
    } else {
      val body = png(20, 20).toByteArray()
      "HTTP/1.0 200 OK\r\nContent-Type: image/png\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".encodeToByteArray() + body
    }
    answer.usePinned { send(connection, it.addressOf(0), answer.size.convert(), 0) }
    close(connection)
  }

  fun stop() {
    stopped.store(true)
    // Wakes the accept() it waits in.
    val wake = socket(AF_INET, SOCK_STREAM, 0)
    memScoped {
      val address = loopback(port)
      connect(wake, address.ptr.reinterpret(), sizeOf<sockaddr_in>().convert())
    }
    close(wake)
    close(fd)
    thread.close()
  }
}
