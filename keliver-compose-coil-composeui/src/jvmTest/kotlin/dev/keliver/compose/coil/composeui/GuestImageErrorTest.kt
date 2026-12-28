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
package dev.keliver.compose.coil.composeui

import coil3.PlatformContext
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import com.sun.net.httpserver.HttpServer
import dev.keliver.image.KeliverImage
import dev.keliver.image.KeliverImageLimits
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * What a guest is told of a failed image ([guestImageError]): a fixed text of its kind, from keliver-image's real guest loader and
 * real failures, never the exception's message (which names addresses and ports).
 */
class GuestImageErrorTest {
  private val requests = Collections.synchronizedList(mutableListOf<String>())
  private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
    createContext("/") { exchange ->
      val path = exchange.requestURI.rawPath
      requests += path
      when (path) {
        "/missing" -> exchange.sendResponseHeaders(404, -1)
        "/broken" -> exchange.sendResponseHeaders(500, -1)
        else -> {
          val body = if (path == "/text") "<html>no image</html>".toByteArray() else ONE_PIXEL_PNG
          exchange.sendResponseHeaders(200, body.size.toLong())
          exchange.responseBody.write(body)
        }
      }
      exchange.close()
    }
    start()
  }
  private val origin = "http://127.0.0.1:${server.address.port}"

  @AfterTest fun stop() = server.stop(0)

  private fun toldOf(url: String, limits: KeliverImageLimits = KeliverImageLimits(), origins: Set<String>? = setOf(origin)): String {
    val loader = KeliverImage.guestImageLoader(PlatformContext.INSTANCE, limits = limits, allowedImageOrigins = origins) {
      memoryCachePolicy(CachePolicy.DISABLED)
      diskCachePolicy(CachePolicy.DISABLED)
    }
    val result = runBlocking { loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(url).build()) } as ErrorResult
    val told = guestImageError(result.throwable)
    assertTrue(told in KINDS, told)
    return told
  }

  @Test fun eachKindHasItsFixedText() {
    val closedPort = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
    assertEquals(GuestImageErrors.REFUSED, toldOf("http://127.0.0.1:$closedPort/a.png"), "outside the list")
    assertEquals(emptyList(), requests.toList())
    assertEquals(GuestImageErrors.NOT_FOUND, toldOf("$origin/missing"))
    assertEquals(GuestImageErrors.NETWORK, toldOf("$origin/broken"))
    assertEquals(GuestImageErrors.TOO_LARGE, toldOf("$origin/a.png", KeliverImageLimits(maxDownloadBytes = 10)))
    assertEquals(GuestImageErrors.NOT_AN_IMAGE, toldOf("$origin/text"))
    // A closed port on the local network: the guest cannot tell it from any other failure of the network.
    assertEquals(GuestImageErrors.NETWORK, toldOf("http://127.0.0.1:$closedPort/a.png", origins = null))
    assertEquals(GuestImageErrors.NETWORK, toldOf("http://unknown-host.invalid/a.png", origins = null))
  }

  @Test fun theWireCarriesTheTextNotTheMessage() {
    val request = ImageRequest.Builder(PlatformContext.INSTANCE).data("http://10.0.0.1:22/a.png").build()
    val failed = coil3.compose.AsyncImagePainter.State.Error(
      null,
      ErrorResult(null, request, java.net.ConnectException("Failed to connect to /10.0.0.1:22")),
    )
    assertEquals(GuestImageErrors.NETWORK, failed.toWire(1).message)
    // A request with no data: the address was refused (refusedImageAddress) before any loader.
    assertEquals(GuestImageErrors.REFUSED, guestImageError(coil3.request.NullRequestDataException()))
  }

  private companion object {
    val KINDS = setOf(GuestImageErrors.REFUSED, GuestImageErrors.NOT_FOUND, GuestImageErrors.TOO_LARGE, GuestImageErrors.NETWORK, GuestImageErrors.NOT_AN_IMAGE)
    val ONE_PIXEL_PNG: ByteArray = java.util.Base64.getDecoder()
      .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")
  }
}
