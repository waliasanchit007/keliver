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
@file:OptIn(dev.keliver.leaks.RedwoodLeakApi::class, dev.keliver.compose.ExperimentalKeliverHostFeaturesApi::class)

package dev.keliver.portaldevice.host

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import app.cash.zipline.Zipline
import app.cash.zipline.ZiplineManifest
import app.cash.zipline.loader.ManifestVerifier
import app.cash.zipline.loader.asZiplineHttpClient
import coil3.ImageLoader
import dev.keliver.http.HOST_HTTP_SERVICE
import dev.keliver.http.HostHttpProvider
import dev.keliver.http.HttpRequest
import dev.keliver.http.HttpResponse
import dev.keliver.leaks.LeakDetector
import dev.keliver.material.composeui.ComposeUiKeliverMaterialWidgetSystem
import dev.keliver.material.protocol.host.KeliverMaterialHostProtocol
import dev.keliver.portaldevice.HostApi
import dev.keliver.portaldevice.PortalPresenter
import dev.keliver.treehouse.EventListener
import dev.keliver.treehouse.MemoryStateStore
import dev.keliver.treehouse.TreehouseApp
import dev.keliver.treehouse.TreehouseAppFactory
import dev.keliver.treehouse.TreehouseContentSource
import dev.keliver.treehouse.composeui.TreehouseContent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.modules.EmptySerializersModule
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okio.ByteString.Companion.decodeHex

/*
 * spike/keliver-web portal M2 Option X — Android Treehouse HOST.
 * Loads the keliver-material guest bundle (unsigned, from the local serve task),
 * binds HostApi (OkHttp GET of the relay), and mounts TreehouseContent with the
 * published keliver-material renderers. Template: sample/host-android.
 */

private const val TAG = "PortalDevice"

// The Zipline dev server (:guest:serveDevelopmentZipline) serves the bundle on 8080;
// 10.0.2.2 is the emulator's alias for the host machine's localhost.
private const val MANIFEST_URL = "http://10.0.2.2:8080/manifest.zipline.json"
private const val PORTAL_SERVER = "http://10.0.2.2:8077"

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    // P4: `adb shell am start ... --es mode prod` loads the PUBLISHED, SIGNED
    // bundle from the portal-server bundle store (no relay, no interpreter).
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
        setContent { RefusedScreen(trust.message) }
        return
      }
      is HostTrust.ProductionVerified -> {
        Log.d(TAG, "prod mode: verifying manifests with portal-ed25519 ${trust.publicKeyHex.take(8)}…")
        ManifestVerifier.Builder().addEd25519("portal-ed25519", trust.publicKeyHex.decodeHex()).build()
      }
      HostTrust.DevelopmentUnsigned -> ManifestVerifier.NO_SIGNATURE_CHECKS
    }
    Log.d(TAG, "onCreate — mode=${if (prodMode) "prod" else "dev"}, devOnlyHost=${BuildConfig.DEV_ONLY}")

    val ziplineHttpClient = OkHttpClient().asZiplineHttpClient()
    val okhttp = OkHttpClient()

    val factory = TreehouseAppFactory(
      context = applicationContext,
      httpClient = ziplineHttpClient,
      manifestVerifier = verifier,
      embeddedFileSystem = null,
      embeddedDir = null,
      // Separate caches: the dev cache holds unsigned bundles the prod
      // verifier must never even see.
      cacheName = if (prodMode) "portal-device-zipline-prod" else "portal-device-zipline",
      cacheMaxSizeInBytes = 50L * 1024L * 1024L,
      concurrentDownloads = 4,
      stateStore = MemoryStateStore(),
      leakDetector = LeakDetector.none(),
      hostProtocolFactory = KeliverMaterialHostProtocol.Factory,
    )

    // Prod mode resolves the newest COMPATIBLE bundle from the store; the flow
    // updates once the lookup completes (Treehouse reloads on flow emissions).
    // U28: nothing is emitted before the lookup has a URL — an empty one made
    // every production start log a false codeLoadFailed ("no scheme was found").
    val manifestFlow = MutableStateFlow<String?>(if (prodMode) null else MANIFEST_URL)
    if (prodMode) {
      lifecycleScope.launch(Dispatchers.IO) {
        runCatching {
          val hostCapabilities = listOf(
            dev.keliver.portal.sql.HOST_SQL_CAPABILITY,
            dev.keliver.capabilities.HOST_HTTP_CAPABILITY,
            dev.keliver.capabilities.HOST_HTTP_CAPABILITY_2,
          ).joinToString(",")
          val body = okhttp.newCall(Request.Builder().url("$PORTAL_SERVER/bundles/latest?widgetVersion=1&caps=" + java.net.URLEncoder.encode(hostCapabilities, "UTF-8")).build())
            .execute().use { it.body?.string() ?: "" }
          val path = Regex("\"manifestUrl\":\"([^\"]+)\"").find(body)?.groupValues?.get(1)
          if (path != null) {
            Log.d(TAG, "prod mode: loading $PORTAL_SERVER$path")
            manifestFlow.value = "$PORTAL_SERVER$path"
          } else {
            Log.e(TAG, "prod mode: no compatible bundle ($body)")
          }
        }.onFailure { Log.e(TAG, "prod mode: bundle lookup failed", it) }
      }
    }

    val spec = object : TreehouseApp.Spec<PortalPresenter>() {
      override val name = "portal-device"
      override val manifestUrl = manifestFlow.filterNotNull()
      override val serializersModule = EmptySerializersModule()

      // The relay's replay reads every field of a request (bytes, repeated names); the SQL database is bound below.
      override val hostFeatures: Set<String>
        get() = setOf(dev.keliver.capabilities.HOST_HTTP_FEATURE_2, "keliver.hostSql@1")

      override suspend fun bindServices(treehouseApp: TreehouseApp<PortalPresenter>, zipline: Zipline) {
        zipline.bind<HostApi>("HostApi", RealHostApi(okhttp))
        // M7: the data-layer capability (declared to /bundles/latest as HostSqlDriver@1).
        zipline.bind<dev.keliver.portal.sql.HostSqlDriver>("HostSqlDriver", AndroidSqlHost(applicationContext))
        // #16 H1 dogfood: one generic transport, pointed at deterministic
        // relay replay. Real adopters point the same service at their API base.
        zipline.bind<HostHttpProvider>(HOST_HTTP_SERVICE, AndroidReplayHttpHost(okhttp))
      }

      override fun create(zipline: Zipline): PortalPresenter = zipline.take("PortalPresenter")
    }

    val app = factory.create(
      appScope = lifecycleScope,
      spec = spec,
      eventListenerFactory = LoggingEventListenerFactory,
    )

    setContent {
      MaterialTheme {
        Surface(modifier = Modifier.fillMaxSize()) {
          val widgetSystem = remember {
            ComposeUiKeliverMaterialWidgetSystem(
              ImageLoader.Builder(applicationContext).build(),
            )
          }
          val contentSource = remember {
            object : TreehouseContentSource<PortalPresenter> {
              override fun get(app: PortalPresenter) = app.launch()
            }
          }
          TreehouseContent(
            treehouseApp = app,
            widgetSystem = widgetSystem,
            contentSource = contentSource,
            modifier = Modifier.fillMaxSize(),
          )
        }
      }
    }
  }
}

/** Host impl of the guest's HostApi: does the actual OkHttp GET on Android. */
private class RealHostApi(private val client: OkHttpClient) : HostApi {
  override suspend fun httpCall(url: String): String = withContext(Dispatchers.IO) {
    client.newCall(Request.Builder().url(url).build()).execute().use { it.body?.string() ?: "{}" }
  }
}

private class AndroidReplayHttpHost(
  private val client: OkHttpClient,
) : HostHttpProvider {
  private val json = Json { ignoreUnknownKeys = true }

  override suspend fun execute(request: HttpRequest): HttpResponse = withContext(Dispatchers.IO) {
    val endpoint =
      "$PORTAL_SERVER/http-replay?project=default&fixtureSet=field-researcher&session=device-android"
    val body = json.encodeToString(request)
      .toRequestBody("application/json".toMediaType())
    client.newCall(Request.Builder().url(endpoint).post(body).build()).execute().use { response ->
      val payload = response.body?.string().orEmpty()
      check(response.isSuccessful) { "HTTP replay ${response.code}: $payload" }
      json.decodeFromString(payload)
    }
  }
}

private object LoggingEventListenerFactory : EventListener.Factory {
  override fun create(app: TreehouseApp<*>, manifestUrl: String?): EventListener = LoggingEventListener
  override fun close() {}
}

private object LoggingEventListener : EventListener() {
  override fun codeLoadSuccess(manifest: ZiplineManifest, zipline: Zipline, startValue: Any?) {
    Log.d(TAG, "codeLoadSuccess modules=${manifest.modules.keys.size}")
  }
  override fun codeLoadFailed(exception: Exception, startValue: Any?) {
    Log.e(TAG, "codeLoadFailed: ${exception.message}", exception)
  }
  override fun uncaughtException(exception: Throwable) {
    Log.e(TAG, "uncaughtException: ${exception.message}", exception)
  }
}

/** What a refused production request looks like on the device: the reason, on screen. */
@androidx.compose.runtime.Composable
private fun RefusedScreen(message: String) {
  MaterialTheme {
    Surface(modifier = Modifier.fillMaxSize()) {
      androidx.compose.foundation.layout.Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(24.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
      ) {
        androidx.compose.material.Text(
          text = "Production mode refused",
          style = MaterialTheme.typography.h6,
        )
        androidx.compose.foundation.layout.Spacer(Modifier.height(12.dp))
        androidx.compose.material.Text(text = message)
      }
    }
  }
}
