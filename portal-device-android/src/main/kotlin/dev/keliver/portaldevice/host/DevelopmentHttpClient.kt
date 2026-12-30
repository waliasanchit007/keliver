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
import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.Flow
import okio.ByteString

/**
 * The development server's bundle, with the checks and limits a scaffolded host has ([ManifestPinningHttpClient]).
 *
 * One rule differs. A bundle names its engine only once it is signed (the publishing setup's signing.gradle), and a
 * manifest without a name reads as one for the older engine. A development bundle is mostly unsigned, so here a
 * missing name is accepted; a name that is there must be [hostEngine].
 */
internal class DevelopmentHttpClient(
  private val network: ZiplineHttpClient,
  private val manifestUrl: String,
  hostEngine: String,
) : ZiplineHttpClient() {
  /** The manifest's bytes as the server last sent them, before any check. */
  @Volatile private var manifest: ByteString? = null

  private val recorded = object : ZiplineHttpClient() {
    override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString =
      network.download(url, requestHeaders).also { if (url == manifestUrl) manifest = it }

    override suspend fun openDevelopmentServerWebSocket(url: String, requestHeaders: List<Pair<String, String>>): Flow<String> =
      network.openDevelopmentServerWebSocket(url, requestHeaders)
  }

  private val withoutName = ManifestPinningHttpClient(recorded, manifestUrl, sha256 = null, engine = DEFAULT_ENGINE)
  private val withName = ManifestPinningHttpClient(recorded, manifestUrl, sha256 = null, engine = hostEngine)

  /** The one that took the manifest: it counts what the load's modules hold. */
  @Volatile private var current = withoutName

  override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString {
    if (url != manifestUrl) return current.download(url, requestHeaders)
    manifest = null
    current = withoutName
    try {
      val accepted = withoutName.download(url, requestHeaders)
      if (!namesAnEngine()) return accepted
    } catch (e: IOException) {
      if (!namesAnEngine()) throw e
    }
    // Also when it was accepted: the name may be the older engine's.
    current = withName
    return withName.download(url, requestHeaders)
  }

  private fun namesAnEngine(): Boolean = manifest?.let { manifestEngine(it.utf8()) } != null

  override suspend fun openDevelopmentServerWebSocket(url: String, requestHeaders: List<Pair<String, String>>): Flow<String> =
    network.openDevelopmentServerWebSocket(url, requestHeaders)
}
