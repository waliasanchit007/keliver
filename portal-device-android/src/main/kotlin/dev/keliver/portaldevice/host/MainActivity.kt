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
@file:OptIn(dev.keliver.leaks.RedwoodLeakApi::class)

package dev.keliver.portaldevice.host

import android.content.Context
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import app.cash.zipline.QuickJs
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ManifestVerifier
import dev.keliver.capabilities.HOST_HTTP_CAPABILITY
import dev.keliver.capabilities.HOST_HTTP_CAPABILITY_2
import dev.keliver.http.HOST_HTTP_SERVICE
import dev.keliver.http.HostHttpProvider
import dev.keliver.leaks.LeakDetector
import dev.keliver.portal.sql.HOST_SQL_CAPABILITY
import dev.keliver.portal.sql.HostSqlDriver
import dev.keliver.portaldevice.HostApi
import dev.keliver.portaldevice.PortalPresenter
import dev.keliver.storage.HOST_STORAGE_CAPABILITY
import dev.keliver.storage.HOST_STORAGE_SERVICE
import dev.keliver.storage.HostStorage
import dev.keliver.treehouse.EventListener
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseAppFactory
import dev.keliver.treehouse.TreehouseContentSource
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.modules.EmptySerializersModule
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.decodeHex

/*
 * The ready-made development host: it loads the bundle an app's `serveDevelopmentZipline` serves and shows it as a
 * scaffolded 0.5 host does. What draws the guest, and what makes it feel native, is that host's own source, compiled
 * into this module (build.gradle, hostTemplateSource): the widget system and protocol, theme, links, host signals, back,
 * the download limits and the refusals. Here is only what is this host's own: where the bundle comes from, the
 * relay's replay behind HostHttp, and a problem told on the screen.
 */

/** The host template's files log under it too. */
internal const val TAG = "PortalDevice"

// The Zipline dev server (serveDevelopmentZipline) serves the bundle on 8080;
// 10.0.2.2 is the emulator's alias for the host machine's localhost.
private const val MANIFEST_URL = "http://10.0.2.2:8080/manifest.zipline.json"
internal const val PORTAL_SERVER = "http://10.0.2.2:8077"

class MainActivity : ComponentActivity() {
  /** Null until [onCreate] has made it, and for good when it refused production mode. */
  private var app: TreehouseApp<PortalPresenter>? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    // The screens handle the window insets themselves, as in a scaffolded host.
    enableEdgeToEdge()
    super.onCreate(savedInstanceState)

    // P4: `adb shell am start ... --es mode prod` loads the PUBLISHED, SIGNED
    // bundle from the portal-server bundle store.
    val prodMode = intent.getStringExtra("mode") == "prod"
    val publicKeyHex = runCatching {
      assets.open("portal_ed25519.pub").bufferedReader().use { it.readText().trim() }
    }.getOrNull()

    // U22: decided BEFORE any factory, any fetch, any bundle load. A request for
    // production is either honoured with signature verification or refused with
    // a message saying what to do — never quietly downgraded.
    val verifier = when (val trust = decideHostTrust(prodMode, BuildConfig.DEV_ONLY, publicKeyHex)) {
      is HostTrust.Refused -> {
        Log.e(TAG, "refusing production mode: ${trust.message}")
        setContent { KeliverTheme { ProblemScreen(HostProblem("Production mode refused", trust.message)) } }
        return
      }
      is HostTrust.ProductionVerified -> {
        Log.d(TAG, "prod mode: verifying manifests with portal-ed25519 ${trust.publicKeyHex.take(8)}…")
        ManifestVerifier.Builder().addEd25519("portal-ed25519", trust.publicKeyHex.decodeHex()).build()
      }
      HostTrust.DevelopmentUnsigned -> ManifestVerifier.NO_SIGNATURE_CHECKS
    }
    Log.d(TAG, "onCreate — mode=${if (prodMode) "prod" else "dev"}, devOnlyHost=${BuildConfig.DEV_ONLY}")

    val okhttp = OkHttpClient()
    val engine = engineOfQuickJsVersion(QuickJs.version)
    // Both refuse, before any module is downloaded, a bundle this host cannot run, and say why.
    val bundles = BoundedZiplineHttpClient(okhttp)
    val production = ManifestPinningHttpClient(bundles, manifestUrl = "$PORTAL_SERVER/bundles/", sha256 = null, engine = engine)

    val factory = TreehouseAppFactory(
      context = applicationContext,
      httpClient = if (prodMode) production else DevelopmentHttpClient(bundles, MANIFEST_URL, engine),
      manifestVerifier = verifier,
      embeddedFileSystem = null,
      embeddedDir = null,
      // Separate caches: the dev cache holds unsigned bundles the prod
      // verifier must never even see.
      cacheName = if (prodMode) "portal-device-zipline-prod" else "portal-device-zipline",
      cacheMaxSizeInBytes = 50L * 1024L * 1024L,
      concurrentDownloads = 4,
      stateStore = GuestStates(),
      leakDetector = LeakDetector.none(),
      hostProtocolFactory = LINE_HOST_PROTOCOL_FACTORY,
    )

    // Prod mode resolves the newest COMPATIBLE bundle from the store; the flow
    // updates once the lookup completes (Treehouse reloads on flow emissions).
    // U28: nothing is emitted before the lookup has a URL — an empty one made
    // every production start log a false codeLoadFailed ("no scheme was found").
    val manifestFlow = MutableStateFlow<String?>(if (prodMode) null else MANIFEST_URL)
    fun lookUp(attempt: LoadProblems.Attempt) {
      lifecycleScope.launch {
        val pick = withContext(Dispatchers.IO) { runCatching { newestBundle(okhttp, engine) } }
          .onFailure {
            Log.e(TAG, "prod mode: bundle lookup failed", it)
            attempt.failed(lookupProblem(it, PORTAL_SERVER))
          }.getOrNull() ?: return@launch
        pick.onSuccess {
          val url = "$PORTAL_SERVER/bundles/${it.manifestPath}"
          Log.d(TAG, "prod mode: loading $url")
          production.pin(url, it.manifestSha256, it.sequence)
          manifestFlow.value = url
        }.onFailure {
          Log.e(TAG, "prod mode: no compatible bundle (${it.message})")
          attempt.failed(HostProblem("No bundle for this host", it.message.orEmpty()))
        }
      }
    }

    // Trying again keeps the app, its database and its image loader. Stopping ends the earlier load and closes its
    // Zipline, whether it failed or crashed; starting loads from the first step, production's lookup included.
    lateinit var problems: LoadProblems
    problems = LoadProblems {
      Log.d(TAG, "retry: loading again")
      app?.stop()
      if (prodMode) {
        manifestFlow.value = null
        lookUp(problems.attempt())
      }
      app?.start()
    }
    if (prodMode) lookUp(problems.attempt())

    val sql = processSqlHost(applicationContext)
    val http = ReplayHostHttp(okhttp, PORTAL_SERVER)
    val spec = object : KeliverSpec<PortalPresenter>(httpBound = true) {
      override val name = "portal-device"
      override val manifestUrl = manifestFlow.filterNotNull()
      override val serializersModule = EmptySerializersModule()

      override suspend fun bindServices(treehouseApp: TreehouseApp<PortalPresenter>, zipline: Zipline) {
        zipline.bind<HostApi>("HostApi", RealHostApi(okhttp))
        zipline.bind<HostSqlDriver>("HostSqlDriver", sql)
        zipline.bind<HostStorage>(HOST_STORAGE_SERVICE, SqlHostStorage(sql))
        // #16 H1 dogfood: one generic transport, pointed at deterministic
        // relay replay. Real adopters point the same service at their API base.
        zipline.bind<HostHttpProvider>(HOST_HTTP_SERVICE, http)
      }

      override fun create(zipline: Zipline): PortalPresenter = zipline.take("PortalPresenter")
    }

    val app = factory.create(
      appScope = lifecycleScope,
      spec = spec,
      eventListenerFactory = object : EventListener.Factory {
        override fun create(app: TreehouseApp<*>, manifestUrl: String?): EventListener = ProblemListener(problems.attempt())
        override fun close() {}
      },
    ).also { this.app = it }

    val widgetSystem = lineWidgetSystem(
      lineGuestImageLoader(applicationContext, shareAppImageLoader = false, origins = null, debug = BuildConfig.DEBUG) { Log.w(TAG, it) },
    )
    val contentSource = object : TreehouseContentSource<PortalPresenter> {
      override fun get(app: PortalPresenter) = app.launch()
    }
    setContent {
      val shown by problems.shown.collectAsState()
      val waiting = remember { WaitingContent() }
      Box(Modifier.fillMaxSize()) {
        KeliverTreehouseContent(
          treehouseApp = app,
          widgetSystem = widgetSystem,
          contentSource = contentSource,
          modifier = Modifier.fillMaxSize(),
          dynamicContentWidgetFactory = waiting,
          backEnabled = shown == null,
          stateKey = screenStateKey(),
        )
        shown?.let { KeliverTheme { ProblemScreen(it.problem, it.retrying, problems::retry) } }
      }
    }
  }

  /** A rotation makes another activity, with an app of its own. The database stays open: a write under way still ends. */
  override fun onDestroy() {
    super.onDestroy()
    app?.close()
  }
}

/** The process's one database, as in a scaffolded host: two connections, or one closed while it writes, can lock the file. Main thread. */
private var processSql: AndroidSqlHost? = null

private fun processSqlHost(context: Context): AndroidSqlHost = processSql ?: AndroidSqlHost(context).also { processSql = it }

/** What this host has bound, as a published entry's required capabilities name it. */
private val CAPABILITIES = listOf(HOST_SQL_CAPABILITY, HOST_HTTP_CAPABILITY, HOST_HTTP_CAPABILITY_2, HOST_STORAGE_CAPABILITY)

/** The newest bundle in the relay's index that this host can run. Throws when the index cannot be read. */
private fun newestBundle(client: OkHttpClient, engine: String): Result<IndexPick> {
  val url = "$PORTAL_SERVER/bundles/index.json"
  val body = client.newCall(Request.Builder().url(url).build()).execute().use { response ->
    if (!response.isSuccessful) throw IOException("failed to fetch $url: HTTP ${response.code}")
    val source = response.body.source()
    if (source.request(MAX_INDEX_BYTES + 1)) throw IOException(tooLarge(url, MAX_INDEX_BYTES))
    source.readUtf8()
  }
  return pickFromIndex(
    body,
    CAPABILITIES,
    facts = HostFacts(installId = "", hostVersion = BuildConfig.VERSION_CODE.toLong(), floor = 0, engine = engine),
  )
}

/** Host impl of the guest's HostApi: does the actual OkHttp GET on Android. */
private class RealHostApi(private val client: OkHttpClient) : HostApi {
  override suspend fun httpCall(url: String): String = withContext(Dispatchers.IO) {
    client.newCall(Request.Builder().url(url).build()).execute().use { it.body.string() }
  }
}

/** Logs one load, and tells [attempt] how it, or the code it brought, ends. */
private class ProblemListener(private val attempt: LoadProblems.Attempt) : KeliverEventListener() {
  override fun codeLoadSuccess(manifest: ZiplineManifest, zipline: Zipline, startValue: Any?) {
    Log.d(TAG, "codeLoadSuccess modules=${manifest.modules.keys.size}")
    attempt.loaded()
  }

  override fun codeLoadFailed(exception: Exception, startValue: Any?) {
    Log.e(TAG, "codeLoadFailed: ${exception.message}", exception)
    attempt.failed(loadProblem(exception))
  }

  override fun uncaughtException(exception: Throwable) {
    Log.e(TAG, "uncaughtException: ${exception.message}", exception)
    attempt.failed(crashProblem(exception))
  }

  override fun onSchemaMismatch(detail: String) {
    Log.w(TAG, "schema mismatch: $detail (this host ignores it)")
  }
}
