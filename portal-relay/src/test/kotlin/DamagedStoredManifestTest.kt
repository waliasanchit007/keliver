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
@file:OptIn(EngineApi::class)

import app.cash.zipline.EngineApi
import app.cash.zipline.EventListener
import app.cash.zipline.QuickJs
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.CURRENT_ZIPLINE_VERSION
import app.cash.zipline.loader.DefaultFreshnessCheckerNotFresh
import app.cash.zipline.loader.FreshnessChecker
import app.cash.zipline.loader.LoadResult
import app.cash.zipline.loader.LoaderEventListener
import app.cash.zipline.loader.ManifestSigner
import app.cash.zipline.loader.ManifestVerifier
import app.cash.zipline.loader.ZiplineCache
import app.cash.zipline.loader.ZiplineFile
import app.cash.zipline.loader.ZiplineHttpClient
import app.cash.zipline.loader.ZiplineLoader
import hostline_0_5.CodeLoadProgress
import java.io.IOException
import java.security.KeyPairGenerator
import java.util.concurrent.Executors
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import okio.Buffer
import okio.ByteString
import okio.ByteString.Companion.encodeUtf8
import okio.ByteString.Companion.toByteString
import okio.FileSystem
import okio.Path.Companion.toOkioPath

/**
 * What Zipline's real loader tells a 0.5 host of a stored manifest that it cannot use, read as the hosts' listeners
 * read it ([CodeLoadProgress]): it is not the end of the load. Stored code that fails as it evaluates is, and is the
 * bundle's.
 *
 * The stored manifest here is whole and does not verify, as one stored by an app that trusted another key. (The loader
 * tells nothing of a stored file whose bytes changed: it no longer has its hash, and counts as not stored.)
 */
class DamagedStoredManifestTest {
  private val directory = createTempDirectory("stored-manifest").toFile()
  private val executor = Executors.newSingleThreadExecutor()
  private val dispatcher = executor.asCoroutineDispatcher()
  private val told = mutableListOf<String>()
  private val files = mutableMapOf<String, ByteString>()
  private val oldKey = Key()
  private val key = Key()

  private val anyStored = object : FreshnessChecker {
    override fun isFresh(manifest: ZiplineManifest, freshAtEpochMs: Long) = true
  }

  @AfterTest fun tearDown() {
    executor.shutdown()
    directory.deleteRecursively()
  }

  @Test fun networkFirst() {
    storeAManifestThatDoesNotVerify()
    serve("globalThis.ran = 1", key)
    assertIs<LoadResult.Success>(load(DefaultFreshnessCheckerNotFresh, key))
    assertEquals(listOf(GOES_ON, "loaded from the network"), told)
  }

  @Test fun networkFirstWithNoNetwork() {
    storeAManifestThatDoesNotVerify()
    files.clear()
    assertIs<LoadResult.Failure>(load(DefaultFreshnessCheckerNotFresh, key))
    assertEquals(1, told.count { it == "failed" }, "$told")
    assertEquals(1, told.count { it == GOES_ON }, "$told")
  }

  @Test fun fromTheCache() {
    storeAManifestThatDoesNotVerify()
    serve("globalThis.ran = 1", key)
    assertIs<LoadResult.Success>(load(anyStored, key))
    assertEquals(listOf(GOES_ON, "loaded from the network"), told)
  }

  @Test fun storedCodeThatFailsAsItEvaluatesEndsTheLoadAndIsTheBundles() {
    // It runs once, and throws where it finds what is set before the second load.
    serve("if (globalThis.secondLoad) throw new Error('broken')", key)
    load(DefaultFreshnessCheckerNotFresh, key)
    assertEquals(listOf("loaded from the network"), told)

    told.clear()
    load(anyStored, key, before = { it.quickJs.evaluate("globalThis.secondLoad = true") })
    assertEquals("the bundle's failure", told.first())
  }

  private fun storeAManifestThatDoesNotVerify() {
    serve("globalThis.ran = 0", oldKey)
    load(DefaultFreshnessCheckerNotFresh, oldKey)
    assertEquals(listOf("loaded from the network"), told)
    told.clear()
  }

  private fun load(freshness: FreshnessChecker, trusted: Key, before: (Zipline) -> Unit = {}): LoadResult = runBlocking(dispatcher) {
    val cache = ZiplineCache(FileSystem.SYSTEM, directory.toOkioPath(), 10L * 1024 * 1024, LoaderEventListener.None)
    try {
      val client = object : ZiplineHttpClient() {
        override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString =
          files[url.substringAfterLast('/')] ?: throw IOException("offline")
      }
      val listeners = EventListener.Factory { _, manifestUrl -> Listener(manifestUrl, before) }
      ZiplineLoader(dispatcher, ManifestVerifier.Builder().addEd25519(KEY_NAME, trusted.public).build(), client)
        .withEventListenerFactory(listeners)
        .withCache(cache, dispatcher)
        .loadOnce("app", freshness, MANIFEST_URL)
        .also { (it as? LoadResult.Success)?.zipline?.close() }
    } finally {
      cache.close()
    }
  }

  /** Reads the events as the hosts' LoggingEventListener does. */
  private inner class Listener(private val url: String?, private val before: (Zipline) -> Unit) : EventListener() {
    private val progress = CodeLoadProgress()

    override fun ziplineCreated(zipline: Zipline) = before(zipline)

    override fun manifestReady(applicationName: String, manifestUrl: String?, manifest: ZiplineManifest) =
      progress.manifestReady(manifest.modules.size)

    override fun downloadFailed(applicationName: String, url: String, exception: Exception, startValue: Any?) = progress.downloadFailed()

    override fun moduleLoadStart(zipline: Zipline, moduleId: String): Any? {
      progress.moduleLoadStart()
      return null
    }

    override fun moduleLoadEnd(zipline: Zipline, moduleId: String, startValue: Any?) = progress.moduleLoadEnd()

    override fun applicationLoadSuccess(applicationName: String, manifestUrl: String?, manifest: ZiplineManifest, zipline: Zipline, startValue: Any?) {
      told += "loaded from ${if (url == null) "the cache" else "the network"}"
    }

    override fun applicationLoadFailed(applicationName: String, manifestUrl: String?, exception: Exception, startValue: Any?) {
      told += when {
        !progress.endsTheLoad(url) -> GOES_ON
        progress.failureIsTheBundles(exception) { it is IOException } -> "the bundle's failure"
        else -> "failed"
      }
    }
  }

  private fun serve(script: String, signedBy: Key) {
    val bytecode = QuickJs.create().use { it.compile(script, "main.js") }
    val module = ZiplineFile(CURRENT_ZIPLINE_VERSION, Buffer().write(bytecode).readByteString()).toByteString()
    val manifest = ZiplineManifest.create(
      modules = mapOf("main" to ZiplineManifest.Module(url = "main.zipline", sha256 = module.sha256())),
      mainFunction = null,
    )
    files["main.zipline"] = module
    files["manifest.zipline.json"] = signedBy.signer.sign(manifest).encodeJson().encodeUtf8()
  }

  private class Key {
    private val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
    val public = raw32(pair.public.encoded)
    val signer = ManifestSigner.Builder().addEd25519(KEY_NAME, raw32(pair.private.encoded)).build()

    private fun raw32(encoded: ByteArray) = encoded.copyOfRange(encoded.size - 32, encoded.size).toByteString()
  }

  private companion object {
    const val GOES_ON = "a stored copy cannot be used; the load goes on"
    const val KEY_NAME = "key"
    const val MANIFEST_URL = "https://b.example/manifest.zipline.json"
  }
}
