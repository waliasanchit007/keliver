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
package dev.keliver.portaldevice.host

import app.cash.zipline.loader.ZiplineHttpClient
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8

class DevelopmentHttpClientTest {
  @Test
  fun anUnsignedBundleThatNamesNoEngineLoads() {
    val manifest = manifest(""""keliver.compose":"10@1"""")
    assertEquals(manifest, load(manifest))
  }

  @Test
  fun aBundleForThisEngineLoads() {
    val manifest = manifest(""""keliver.compose":"10@1","keliver.engine":"$HOST"""")
    assertEquals(manifest, load(manifest))
  }

  @Test
  fun aBundleForAnotherEngineIsRefusedByName() {
    val refusal = assertFailsWith<IOException> { load(manifest(""""keliver.compose":"10@1","keliver.engine":"quickjs-2021"""")) }
    assertProblem(refusal, "quickjs-2021", HOST)
  }

  @Test
  fun aBundleOfThe04LineIsRefusedBeforeItsCodeIsAskedFor() {
    val refusal = assertFailsWith<IOException> { load(manifest("")) }
    assertProblem(refusal, "carries no keliver.compose")
  }

  private fun assertProblem(refusal: IOException, vararg parts: String) {
    val detail = loadProblem(refusal).detail
    for (part in parts) assertTrue(part in detail, "'$part' in: $detail")
  }

  private fun manifest(metadata: String): String = """{"metadata":{$metadata},"modules":{}}"""

  private fun load(manifest: String): String = runBlocking {
    val server = object : ZiplineHttpClient() {
      override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString = manifest.encodeUtf8()
    }
    DevelopmentHttpClient(server, URL, HOST).download(URL, emptyList()).utf8()
  }

  private companion object {
    const val HOST = "quickjs-2026"
    const val URL = "http://10.0.2.2:8080/manifest.zipline.json"
  }
}
