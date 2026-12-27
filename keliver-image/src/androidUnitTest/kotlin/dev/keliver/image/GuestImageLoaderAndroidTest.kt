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

import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The limits with Android's own header reader and Coil's Android side ([GuestImageLoaderTest] has the rest). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
// Android's own decoder: Robolectric's stand-in unpacks the whole image even when only its header is asked for.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuestImageLoaderAndroidTest {
  private val context = RuntimeEnvironment.getApplication()

  private fun refusal(client: FakeClient, limits: KeliverImageLimits = KeliverImageLimits()): String {
    var said = ""
    runTest {
      val loader = buildGuestImageLoader(context, besideAppLoader = false, limits, { client }) {
        diskCachePolicy(CachePolicy.DISABLED)
        coroutineContext(Dispatchers.Default)
      }
      val request = ImageRequest.Builder(context).data("https://images.example.invalid/a.png").build()
      said = (loader.execute(request) as ErrorResult).throwable.message.orEmpty()
    }
    return said
  }

  @Test fun anImageWhoseHeaderNamesAHugeSizeIsRefused() {
    val said = refusal(FakeClient(png(30_000, 30_000)))
    assertTrue(said, "30000 x 30000 pixels" in said)
  }

  /** The photos of today's phones: the largest sensors make 200 megapixels (16,320 x 12,240). */
  @Test fun aPhotoOf200MegapixelsIsWithinTheBound() {
    val size = imageSizeOf(Buffer().write(png(16_320, 12_240)))!!
    val pixels = size.width.toLong() * size.height
    assertTrue("$pixels pixels", pixels <= KeliverImageLimits().maxSourcePixels)
    val said = refusal(FakeClient(png(15_000, 15_000)))
    assertTrue(said, "15000 x 15000 pixels" in said)
  }

  @Test fun aLongDownloadIsCutOff() {
    val said = refusal(FakeClient(Buffer().write(ByteArray(1_000_000)).readByteString(), sayLength = false), KeliverImageLimits(maxDownloadBytes = 20_000))
    assertTrue(said, "20000 bytes" in said)
  }

  @Test fun theHeaderIsReadAndWhatIsNoImageHasNoSize() {
    val size = imageSizeOf(Buffer().write(png(30_000, 20_000)))!!
    assertEquals(30_000 to 20_000, size.width to size.height)
    assertNull(imageSizeOf(Buffer().writeUtf8("<svg/>")))
  }

  @Test fun besideAnAppsLoaderItHasADirectoryOfItsOwn() {
    val loader = KeliverImage.guestImageLoader(context, besideAppLoader = true)
    assertEquals("keliver_image_cache", loader.diskCache!!.directory.name)
    val default = KeliverImage.guestImageLoader(context).memoryCache!!.maxSize
    println("memory cache: Coil's default $default, beside it ${loader.memoryCache!!.maxSize}")
    assertTrue(loader.memoryCache!!.maxSize < default)
  }
}
