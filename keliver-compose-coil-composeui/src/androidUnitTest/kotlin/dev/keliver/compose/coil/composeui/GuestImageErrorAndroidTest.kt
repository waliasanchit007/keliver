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

import android.graphics.ImageDecoder
import android.os.Build
import coil3.disk.DiskCache
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import com.sun.net.httpserver.HttpServer
import dev.keliver.image.KeliverImage
import dev.keliver.image.KeliverImageLimits
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.file.Files
import java.util.Base64
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okio.Path.Companion.toOkioPath
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What a guest is told of a failed image with Android's own decoders and keliver-image's real loader, the disk cache on: on Android 10
 * and later Coil decodes an image from its disk cache with `ImageDecoder`, whose failure is an `IOException` of its own.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuestImageErrorAndroidTest {
  private val context = RuntimeEnvironment.getApplication()
  private val cacheDirectory = Files.createTempDirectory("guest-image-error").toFile()
  private val requests = Collections.synchronizedList(mutableListOf<String>())
  private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
    createContext("/") { exchange ->
      val path = exchange.requestURI.rawPath
      requests += path
      when (path) {
        "/missing" -> exchange.sendResponseHeaders(404, -1)
        "/broken" -> exchange.sendResponseHeaders(500, -1)
        else -> {
          val body = when (path) {
            "/text" -> "<html>no image</html>".toByteArray()
            // A PNG's signature, then nothing a decoder can read.
            "/corrupt" -> ONE_PIXEL_PNG.copyOf(16) + ByteArray(64) { 0x5a }
            else -> ONE_PIXEL_PNG
          }
          exchange.sendResponseHeaders(200, body.size.toLong())
          exchange.responseBody.write(body)
        }
      }
      exchange.close()
    }
    start()
  }
  private val origin = "http://127.0.0.1:${server.address.port}"

  @AfterTest fun stop() {
    server.stop(0)
    cacheDirectory.deleteRecursively()
  }

  private fun failure(url: String, limits: KeliverImageLimits = KeliverImageLimits(), origins: Set<String>? = setOf(origin)): Throwable {
    val loader = KeliverImage.guestImageLoader(context, limits = limits, allowedImageOrigins = origins) {
      memoryCachePolicy(CachePolicy.DISABLED)
      diskCache { DiskCache.Builder().directory(cacheDirectory.toOkioPath()).build() }
      coroutineContext(Dispatchers.Default)
    }
    val result = runBlocking { loader.execute(ImageRequest.Builder(context).data(url).build()) }
    return assertIs<ErrorResult>(result, "$url: $result").throwable
  }

  private fun toldOf(url: String, limits: KeliverImageLimits = KeliverImageLimits(), origins: Set<String>? = setOf(origin)): String {
    val told = guestImageError(failure(url, limits, origins))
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
    assertEquals(GuestImageErrors.NOT_AN_IMAGE, toldOf("$origin/text"), "a page, not an image")
    assertEquals(GuestImageErrors.NOT_AN_IMAGE, toldOf("$origin/corrupt"), "a broken image")
    assertEquals(GuestImageErrors.NETWORK, toldOf("http://127.0.0.1:$closedPort/a.png", origins = null))
  }

  /** The case the kinds must cover: ImageDecoder's own failure, which is an IOException as a network's failure is. */
  @Test fun imageDecodersFailureIsNotAnImage() {
    val thrown = failure("$origin/text")
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      assertIs<ImageDecoder.DecodeException>(thrown, "$thrown")
    }
    assertEquals(GuestImageErrors.NOT_AN_IMAGE, guestImageError(thrown))
  }

  private companion object {
    val KINDS = setOf(GuestImageErrors.REFUSED, GuestImageErrors.NOT_FOUND, GuestImageErrors.TOO_LARGE, GuestImageErrors.NETWORK, GuestImageErrors.NOT_AN_IMAGE)
    val ONE_PIXEL_PNG: ByteArray = Base64.getDecoder()
      .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")
  }
}
