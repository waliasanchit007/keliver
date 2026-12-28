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
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import java.net.URLEncoder
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** The guest's loader with a list of origins, against real servers and the real OkHttp client ([KeliverImage.guestImageLoader]). */
class ImageOriginsServerTest {
  private val context = PlatformContext.INSTANCE
  private val allowed = LocalServer()
  private val other = LocalServer()

  @AfterTest fun close() {
    allowed.close()
    other.close()
  }

  private fun loader(origins: Set<String>?): ImageLoader = KeliverImage.guestImageLoader(context, allowedImageOrigins = origins) {
    memoryCachePolicy(CachePolicy.DISABLED)
    diskCachePolicy(CachePolicy.DISABLED)
  }

  private fun ImageLoader.load(url: String): ImageResult = runBlocking { execute(ImageRequest.Builder(context).data(url).build()) }

  private fun redirectTo(to: String) = "${allowed.origin}/redirect?to=${URLEncoder.encode(to, "UTF-8")}"

  private fun ImageResult.message(): String = assertIs<ErrorResult>(this).throwable.message.orEmpty()

  @Test fun anAddressOutsideTheListIsRefusedWithoutARequest() {
    val loader = loader(setOf(allowed.origin))
    val said = loader.load("${other.origin}/a.png").message()
    assertTrue(said.startsWith(RefusedImages.REFUSED), said)
    assertEquals(emptyList(), other.requests.toList(), "nothing reached the other server")
    assertIs<SuccessResult>(loader.load("${allowed.origin}/a.png"))
    assertEquals(listOf("/a.png"), allowed.requests.toList())
  }

  @Test fun aRedirectOutOfTheListIsRefusedBeforeItIsFollowed() {
    val said = loader(setOf(allowed.origin)).load(redirectTo("${other.origin}/a.png?d=secret")).message()
    assertTrue(said.startsWith(RefusedImages.REFUSED), said)
    assertEquals(listOf("/redirect"), allowed.requests.toList())
    assertEquals(emptyList(), other.requests.toList(), "the redirect was not followed")
  }

  @Test fun aRedirectWithinTheListIsFollowedAndChecked() {
    val both = loader(setOf(allowed.origin, other.origin))
    assertIs<SuccessResult>(both.load(redirectTo("${other.origin}/b.png")))
    assertEquals(listOf("/b.png"), other.requests.toList())
    // Relative: the same origin.
    assertIs<SuccessResult>(both.load(redirectTo("/c.png")))
    assertEquals(listOf("/redirect", "/redirect", "/c.png"), allowed.requests.toList())
  }

  @Test fun redirectsEndAfterFive() {
    var url = "${allowed.origin}/a.png"
    repeat(6) { url = redirectTo(url) }
    assertTrue(loader(setOf(allowed.origin)).load(url).message().contains("redirects"))
    assertEquals(6, allowed.requests.size)
  }

  /** No list: as before, any address, and the HTTP library follows redirects. */
  @Test fun withoutAListAnyAddressAndAnyRedirectLoad() {
    val loader = loader(null)
    assertIs<SuccessResult>(loader.load("${other.origin}/a.png"))
    assertIs<SuccessResult>(loader.load(redirectTo("${other.origin}/b.png")))
    assertEquals(listOf("/a.png", "/b.png"), other.requests.toList())
  }

  @Test fun theLimitsStayWithAList() {
    val loader = KeliverImage.guestImageLoader(context, limits = KeliverImageLimits(maxSourcePixels = 399), allowedImageOrigins = setOf(allowed.origin)) {
      memoryCachePolicy(CachePolicy.DISABLED)
      diskCachePolicy(CachePolicy.DISABLED)
    }
    val said = loader.load("${allowed.origin}/a.png").message()
    assertTrue(said.startsWith(RefusedImages.TOO_LARGE), said)
  }

  @Test fun theHostsLineHoldsNoAddress() {
    val lines = mutableListOf<String>()
    val sink = RefusedImages.sink
    RefusedImages.reset()
    RefusedImages.sink = { lines += it }
    try {
      loader(setOf(allowed.origin)).load("${other.origin}/secret.png").message()
      loader(setOf(allowed.origin)).load("${other.origin}/secret.png").message()
    } finally {
      RefusedImages.sink = sink
      RefusedImages.reset()
    }
    assertEquals(1, lines.size, "said once: $lines")
    assertTrue("allowedImageOrigins" in lines[0] && "secret" !in lines[0] && "127.0.0.1" !in lines[0], lines[0])
  }
}
