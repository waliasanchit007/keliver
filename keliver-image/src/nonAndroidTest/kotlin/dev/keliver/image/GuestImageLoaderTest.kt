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
package dev.keliver.image

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import okio.FileSystem
import okio.IOException
import okio.SYSTEM

/** The loader for a guest's images: what one image may bring and unpack to, and what it takes beside an app's own loader. */
class GuestImageLoaderTest {
  private val context = PlatformContext.INSTANCE
  private val url = "https://images.example.invalid/a.png"
  private val directory = FileSystem.SYSTEM_TEMPORARY_DIRECTORY / "guest-image-loader-test-${Random.nextLong()}"

  @AfterTest fun cleanUp() = FileSystem.SYSTEM.deleteRecursively(directory, mustExist = false)

  private fun loader(client: FakeClient, limits: KeliverImageLimits = KeliverImageLimits(), disk: Boolean = false): ImageLoader =
    buildGuestImageLoader(context, besideAppLoader = false, limits, { client }) {
      if (disk) diskCache { DiskCache.Builder().directory(directory).build() } else diskCachePolicy(CachePolicy.DISABLED)
    }

  private suspend fun ImageLoader.load(): ImageResult = execute(ImageRequest.Builder(context).data(url).build())

  private fun ImageResult.refusal(): String {
    val thrown = assertIs<ErrorResult>(this).throwable
    assertIs<IOException>(thrown, thrown.stackTraceToString())
    return thrown.message.orEmpty()
  }

  @Test fun anImageWhoseHeaderNamesAHugeSizeIsRefused() = runTest {
    val said = loader(FakeClient(png(30_000, 30_000))).load().refusal()
    assertTrue("30000 x 30000 pixels" in said, said)
  }

  @Test fun theBoundIsOnThePixelsOfTheHeader() = runTest {
    val image = png(20, 20)
    val loaded = assertIs<SuccessResult>(loader(FakeClient(image), KeliverImageLimits(maxSourcePixels = 400)).load())
    assertEquals(20, loaded.image.width)
    val said = loader(FakeClient(image), KeliverImageLimits(maxSourcePixels = 399)).load().refusal()
    assertTrue("20 x 20 pixels" in said, said)
  }

  @Test fun aLongerDownloadThanItSaysOrThanTheLimitIsCutOff() = runTest {
    val limits = KeliverImageLimits(maxDownloadBytes = 20_000)
    val content = png(20, 20).let { okio.Buffer().write(it).write(ByteArray(1_000_000)).readByteString() }
    for (disk in listOf(false, true)) {
      val named = FakeClient(content, sayLength = true)
      val byLength = loader(named, limits, disk)
      assertTrue("20000 bytes" in byLength.load().refusal())
      assertEquals(0, named.read, "its length is said first: nothing is read")

      val unnamed = FakeClient(content, sayLength = false)
      val counted = loader(unnamed, limits, disk)
      assertTrue("20000 bytes" in counted.load().refusal())
      assertTrue(unnamed.read < 100_000, "read ${unnamed.read} bytes of a million")
      if (disk) assertNull(counted.diskCache!!.openSnapshot(url), "nothing of it is cached")
    }
  }

  @Test fun anImageWithinTheLimitsLoadsThroughTheDiskCache() = runTest {
    val image = png(20, 20)
    val client = FakeClient(image)
    val loader = loader(client, KeliverImageLimits(maxDownloadBytes = image.size.toLong()), disk = true)
    assertIs<SuccessResult>(loader.load())
    loader.memoryCache?.clear()
    assertIs<SuccessResult>(loader.load())
    assertEquals(image.size.toLong(), client.read, "the second time from the disk")
  }

  @Test fun besideAnAppsLoaderItsCachesAreSmallAndItsOwn() {
    val apps = ImageLoader.Builder(context).build()
    val one = KeliverImage.guestImageLoader(context, besideAppLoader = true)
    val two = KeliverImage.guestImageLoader(context, besideAppLoader = true)
    println("memory cache: Coil's default ${apps.memoryCache!!.maxSize}, beside it ${one.memoryCache!!.maxSize}")
    assertTrue(one.memoryCache!!.maxSize * 10 <= apps.memoryCache!!.maxSize * 7, "less than Coil's default")
    assertEquals(64L * 1024 * 1024, one.diskCache!!.maxSize)
    assertSame(one.diskCache, two.diskCache, "two caches never share a directory")
    assertNotEquals(apps.diskCache!!.directory, one.diskCache!!.directory)
  }
}
