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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
    for (entry in listOf("images.example.com", "https://images.example.com/path", "https://a@images.example.com", "ftp://x.example", "https://x.example?q")) {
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
  }
}
