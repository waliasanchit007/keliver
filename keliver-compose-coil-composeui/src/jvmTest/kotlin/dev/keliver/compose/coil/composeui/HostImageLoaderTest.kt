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
@file:OptIn(ExperimentalTestApi::class, ExperimentalCoilApi::class, DelicateCoilApi::class)

package dev.keliver.compose.coil.composeui

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.annotation.ExperimentalCoilApi
import coil3.network.NetworkClient
import coil3.network.NetworkFetcher
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.request.CachePolicy
import dev.keliver.compose.coil.widget.KeliverComposeCoilWidgetFactory
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A guest's images load through the loader the host gives the factory: the process's own one (the app's) is then asked for nothing. */
class HostImageLoaderTest {
  private class Client : NetworkClient {
    val requests = CopyOnWriteArrayList<String>()

    override suspend fun <T> executeRequest(request: NetworkRequest, block: suspend (response: NetworkResponse) -> T): T {
      requests += request.url
      return block(NetworkResponse(code = 404))
    }
  }

  private val apps = Client()
  private val hosts = Client()

  private fun loader(client: Client) = ImageLoader.Builder(PlatformContext.INSTANCE)
    .components { add(NetworkFetcher.Factory(networkClient = { client })) }
    .diskCachePolicy(CachePolicy.DISABLED)
    .build()

  @BeforeTest fun setTheAppsLoader() = SingletonImageLoader.setUnsafe(loader(apps))

  @AfterTest fun reset() = SingletonImageLoader.reset()

  private fun draw(factory: KeliverComposeCoilWidgetFactory<@androidx.compose.runtime.Composable (Modifier) -> Unit>) = runComposeUiTest {
    val first = factory.GenAsyncImage1().apply {
      model("https://images.example.invalid/1.png")
      contentDescription(null)
    }
    val second = factory.GenAsyncImage2().apply {
      model("https://images.example.invalid/2.png")
      contentDescription(null)
    }
    setContent {
      first.value(Modifier.size(10.dp))
      second.value(Modifier.size(10.dp))
    }
    waitUntil(timeoutMillis = 10_000) { apps.requests.size + hosts.requests.size == 2 }
  }

  private val both = listOf("https://images.example.invalid/1.png", "https://images.example.invalid/2.png")

  @Test fun theHostsLoaderLoadsTheGuestsImages() {
    draw(ComposeUiKeliverComposeCoilWidgetFactory(loader(hosts)))
    assertEquals(both, hosts.requests.sorted())
    assertEquals(emptyList(), apps.requests.toList(), "the app's loader is asked for nothing")
  }

  @Test fun withoutOneTheProcesssLoaderDoes() {
    draw(ComposeUiKeliverComposeCoilWidgetFactory())
    assertEquals(both, apps.requests.sorted())
  }
}
