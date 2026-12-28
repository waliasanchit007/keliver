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
@file:OptIn(ExperimentalCoilApi::class)

package dev.keliver.image

import coil3.annotation.ExperimentalCoilApi
import coil3.network.NetworkClient
import coil3.network.NetworkHeaders
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** How the guest's loader reads an image's origin ([ImageOrigins]) and a redirect's address. */
class ImageOriginsTest {
  private val origins = ImageOrigins(setOf("https://images.example.com", "http://127.0.0.1:8080/"))

  @Test fun theListedOriginsPass() {
    for (url in listOf(
      "https://images.example.com/a.png",
      "HTTPS://Images.Example.COM:443/a.png?x=1#y",
      "https://images.example.com",
      "https://images.example.com?q",
      "http://127.0.0.1:8080/a.png",
    )) {
      assertTrue(origins.allows(url), url)
    }
  }

  /** Anything another HTTP library might read another host out of is refused, not guessed at. */
  @Test fun everythingElseIsRefused() {
    for (url in listOf(
      "https://other.example.com/a.png",
      "http://images.example.com/a.png",
      "https://images.example.com:8443/a.png",
      "https://images.example.com.evil.example/a.png",
      "https://evil.example/images.example.com",
      "https://images.example.com@evil.example/a.png",
      "https://user@images.example.com/a.png",
      "https://images.example.com\\@evil.example/",
      "https://evil.example\\.images.example.com/",
      "https://images.example.com%2eevil.example/",
      "https://images.example.com./a.png",
      "https://images.example.com\t/a.png",
      " https://images.example.com/a.png",
      "https://ımages.example.com/a.png",
      "https://images.example.\u212Aom/a.png",
      "https://images.example.com:/a.png",
      "https://images.example.com:0443x/a.png",
      "http://127.0.0.1:80800/a.png",
      "//images.example.com/a.png",
      "file:///images.example.com/a.png",
      "data:image/png;base64,AAAA",
      "",
    )) {
      assertFalse(origins.allows(url), url)
    }
  }

  @Test fun anEntryThatIsNoOriginIsAnError() {
    for (entry in listOf("images.example.com", "https://images.example.com/path", "https://a@images.example.com", "ftp://x.example", "https://x.example?q", "https://my_host.example", "https://[::1]")) {
      assertFailsWith<IllegalArgumentException>(entry) { ImageOrigins(setOf(entry)) }
    }
  }

  @Test fun aRedirectIsReadAgainstTheAddressItAnswers() {
    val base = "https://a.example/images/one.png?x=1"
    fun resolve(location: String) = OriginCheckedNetworkClient.resolve(base, location)
    assertEquals("https://b.example/x.png", resolve("https://b.example/x.png"))
    assertEquals("https://b.example/x.png", resolve("//b.example/x.png"))
    assertEquals("https://a.example/x.png", resolve("/x.png"))
    assertEquals("https://a.example/images/two.png", resolve("two.png"))
    assertEquals("https://a.example/images/one.png?y=2", resolve("?y=2"))
    // A colon after a `?` or `#` is no scheme's: the address is relative, on the same origin.
    assertEquals("https://a.example/images/two.png?t=12:30", resolve("two.png?t=12:30"))
    assertEquals("https://a.example/images/two.png#at:1", resolve("two.png#at:1"))
    assertEquals("https://a.example/images/one.png?next=https://b.example/", resolve("?next=https://b.example/"))
    assertEquals("https://a.example/x.png?t=1:2", resolve("/x.png?t=1:2"))
    assertEquals("https://a.example/images/one.png?x=1#top", resolve("#top"))
    // RFC 3986 5.2.2, an empty path: the base's path stays; its query too, unless the reference has one.
    assertEquals("https://a.example/images/one.png?x=1", resolve(""))
    fun against(other: String, location: String) = OriginCheckedNetworkClient.resolve(other, location)
    assertEquals("https://a.example/images/one.png?x=1", against("https://a.example/images/one.png?x=1#old", ""))
    assertEquals("https://a.example/images/one.png?y=2", against("https://a.example/images/one.png?x=1#old", "?y=2"))
    assertEquals("https://a.example?y=2", against("https://a.example?x=1", "?y=2"))
    assertEquals("https://a.example/images/?y=2#z", against("https://a.example/images/", "?y=2#z"))
  }

  /** What each hop is asked with: the credentials stay with their origin, the other headers go on. */
  @Test fun credentialsAreNotSentOnToAnotherOrigin() = runTest {
    val asked = mutableListOf<NetworkRequest>()
    val hops = mapOf(
      "https://a.example/one.png" to "/two.png",
      "https://a.example/two.png" to "https://b.example/three.png",
      "https://b.example/three.png" to "https://a.example/four.png",
    )
    val client = object : NetworkClient {
      override suspend fun <T> executeRequest(request: NetworkRequest, block: suspend (response: NetworkResponse) -> T): T {
        asked += request
        val next = hops[request.url]
        val headers = NetworkHeaders.Builder().apply { if (next != null) set("Location", next) }.build()
        return block(NetworkResponse(code = if (next != null) 302 else 200, headers = headers))
      }
    }
    val headers = NetworkHeaders.Builder()
      .set("Authorization", "Bearer secret")
      .set("Cookie", "session=secret")
      .set("Accept", "image/*")
      .build()
    val checked = OriginCheckedNetworkClient(client, ImageOrigins(setOf("https://a.example", "https://b.example")))
    checked.executeRequest(NetworkRequest(url = "https://a.example/one.png", headers = headers)) { it.code }
    assertEquals(
      listOf("https://a.example/one.png", "https://a.example/two.png", "https://b.example/three.png", "https://a.example/four.png"),
      asked.map { it.url },
    )
    // The same origin keeps them; once another origin was asked, they are not sent again, even back on the first.
    assertEquals(listOf("Bearer secret", "Bearer secret", null, null), asked.map { it.headers["Authorization"] })
    assertEquals(listOf("session=secret", "session=secret", null, null), asked.map { it.headers["Cookie"] })
    assertEquals(List(4) { "image/*" }, asked.map { it.headers["Accept"] })
  }
}
