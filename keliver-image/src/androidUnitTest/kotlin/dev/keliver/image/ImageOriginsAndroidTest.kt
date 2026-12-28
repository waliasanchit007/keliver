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
import coil3.request.ImageResult
import coil3.request.SuccessResult
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The list of origins with Android's own client ([ImageOriginsServerTest] has the rest), against real servers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageOriginsAndroidTest {
  private val context = RuntimeEnvironment.getApplication()
  private val allowed = LocalServer()
  private val other = LocalServer()

  @After fun close() {
    allowed.close()
    other.close()
  }

  private fun load(url: String, origins: Set<String>? = setOf(allowed.origin)): ImageResult = runBlocking {
    val loader = KeliverImage.guestImageLoader(context, allowedImageOrigins = origins) {
      memoryCachePolicy(CachePolicy.DISABLED)
      diskCachePolicy(CachePolicy.DISABLED)
      coroutineContext(Dispatchers.Default)
    }
    loader.execute(ImageRequest.Builder(context).data(url).build())
  }

  private fun ImageResult.message(): String = (this as ErrorResult).throwable.message.orEmpty()

  private fun redirectTo(to: String) = "${allowed.origin}/redirect?to=${URLEncoder.encode(to, "UTF-8")}"

  @Test fun anAddressOutsideTheListIsRefusedWithoutARequest() {
    val said = load("${other.origin}/a.png").message()
    assertTrue(said, said.startsWith(RefusedImages.REFUSED))
    assertEquals(emptyList<String>(), other.requests.toList())
    assertTrue(load("${allowed.origin}/a.png") is SuccessResult)
  }

  @Test fun aRedirectOutOfTheListIsRefused() {
    val said = load(redirectTo("${other.origin}/a.png")).message()
    assertTrue(said, said.startsWith(RefusedImages.REFUSED))
    assertEquals(listOf("/redirect"), allowed.requests.toList())
    assertEquals(emptyList<String>(), other.requests.toList())
  }

  @Test fun withoutAListTheClientFollowsRedirects() {
    assertTrue(load(redirectTo("${other.origin}/a.png"), origins = null) is SuccessResult)
    assertEquals(listOf("/a.png"), other.requests.toList())
  }
}
