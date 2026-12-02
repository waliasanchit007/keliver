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
@file:OptIn(ExperimentalTestApi::class, KeliverFrameWidgetApi::class, ExperimentalCoilApi::class)

package dev.keliver.compose.gatea.composeui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.disk.DiskCache
import coil3.network.NetworkClient
import coil3.network.NetworkFetcher
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import dev.keliver.widget.KeliverFrameWidgetApi
import dev.keliver.widget.compose.LocalFrameReplay
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.runBlocking
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/**
 * NF5 A5, precondition 1 (docs/SHOW_BEFORE_COMPUTE.md 2.5, I5): a stored frame's image is read from
 * Coil's caches only. The generated renderers hand Coil `frameReplayImage(model)`; under
 * `LocalFrameReplay` it is a request with the network disabled, and Coil's own `NetworkFetcher` (the
 * one the hosts install, over OkHttp on Android and Ktor on iOS) then sends nothing: the client below
 * counts what it is asked to send, whatever HTTP library sits behind it.
 */
class FrameReplayImageTest {
  private val url = "https://images.example.invalid/a.png"
  private val directory = Files.createTempDirectory("frame-replay-image").toOkioPath()

  @AfterTest fun cleanUp() {
    FileSystem.SYSTEM.deleteRecursively(directory, mustExist = false)
  }

  /** What Coil's NetworkFetcher asks the network for; answers 404 (a request that went out). */
  private class CountingClient : NetworkClient {
    val requests = mutableListOf<String>()

    override suspend fun <T> executeRequest(request: NetworkRequest, block: suspend (response: NetworkResponse) -> T): T {
      requests += request.url
      return block(NetworkResponse(code = 404))
    }
  }

  private fun loader(client: CountingClient) = ImageLoader.Builder(PlatformContext.INSTANCE)
    .components { add(NetworkFetcher.Factory(networkClient = { client })) }
    .diskCache { DiskCache.Builder().directory(directory / "coil").build() }
    .build()

  /** The models the generated helper gives a renderer outside a replayed frame and inside one. */
  private fun models(): Pair<Any?, Any?> {
    var live: Any? = null
    var replayed: Any? = null
    runComposeUiTest {
      setContent {
        live = frameReplayImage(url)
        CompositionLocalProvider(LocalFrameReplay provides true) { replayed = frameReplayImage(url) }
      }
      waitForIdle()
    }
    return live to replayed
  }

  @Test fun aReplayedImageSendsNoRequest() {
    val (live, replayed) = models()
    assertEquals(url, live, "outside a replayed frame the model is as sent")
    val request = assertIs<ImageRequest>(replayed)
    assertEquals(CachePolicy.DISABLED, request.networkCachePolicy)

    val client = CountingClient()
    val loader = loader(client)
    val result = runBlocking { loader.execute(request) }
    assertIs<ErrorResult>(result, "not cached: it draws as a failed load")
    assertEquals(emptyList(), client.requests, "a replayed frame's image issues no request")

    // The control: the same loader and client do send the live model's request.
    runBlocking { loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(live).build()) }
    assertEquals(listOf(url), client.requests)
  }

  @Test fun aCachedImageStillDrawsInAReplayedFrame() {
    val (_, replayed) = models()
    val client = CountingClient()
    val loader = loader(client)
    // A PNG in Coil's disk cache under the URL, as a load before this start would have left it.
    val png = Image.makeFromBitmap(Bitmap().apply { allocN32Pixels(2, 2) }).encodeToData(EncodedImageFormat.PNG)!!.bytes
    val diskCache = loader.diskCache!!
    val editor = diskCache.openEditor(url)!!
    diskCache.fileSystem.write(editor.data) { write(png) }
    editor.commitAndOpenSnapshot()!!.close()

    val result = runBlocking { loader.execute(replayed as ImageRequest) }
    assertIs<SuccessResult>(result, "a cached image is read from the disk cache")
    assertEquals(emptyList(), client.requests)
  }
}
