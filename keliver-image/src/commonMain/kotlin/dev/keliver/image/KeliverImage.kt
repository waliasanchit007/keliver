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

import androidx.compose.runtime.Composable
import coil3.ComponentRegistry
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.compose.setSingletonImageLoaderFactory
import coil3.request.crossfade

/**
 * Configures Coil 3 for the schema's `AsyncImage` widget in one call.
 *
 * The Keliver `AsyncImage` widget renders through Coil's singleton
 * `ImageLoader`. Without an installed singleton, AsyncImage shows a
 * blank rectangle and never errors — the most-reported silent failure
 * in adopter onboarding (see KNOWN_BUGS.md U5). [installSingleton]
 * eliminates that gotcha: one call in your root `@Composable` and the
 * image pipeline works, with a platform-appropriate network fetcher
 * pre-wired (OkHttp on Android / JVM, Ktor 3 + Darwin engine on iOS).
 *
 * Typical adopter usage:
 *
 * ```
 * @Composable
 * fun App(treehouseApp: TreehouseApp<MyAppService>?) {
 *     KeliverImage.installSingleton()
 *     MaterialTheme { /* … your host UI … */ }
 * }
 * ```
 *
 * Customize the underlying `ImageLoader.Builder` via [additional]:
 *
 * ```
 * KeliverImage.installSingleton(
 *     crossfade = true,
 *     additional = {
 *         diskCachePolicy(CachePolicy.ENABLED)
 *         memoryCacheKeyExtras(mapOf("variant" to "dark"))
 *     },
 * )
 * ```
 *
 * Replace the default network fetcher entirely:
 *
 * ```
 * KeliverImage.installSingleton(
 *     fetcher = { /* nothing — disable default */ },
 *     additional = { components { add(MyCustomFetcherFactory()) } },
 * )
 * ```
 */
public object KeliverImage {
  /**
   * @param crossfade Enable Coil's crossfade transition (default true).
   * @param fetcher Configures the network fetcher component. Default
   *   adds the platform-appropriate fetcher (OkHttp on Android / JVM,
   *   Ktor 3 + Darwin engine on iOS). Override with a custom block
   *   to bring your own.
   * @param additional Extra configuration applied to the
   *   `ImageLoader.Builder` after the defaults — disk cache size,
   *   memory cache policy, custom mappers, etc.
   */
  // Intentionally lowercase: this is a setup/installer entry point (mirrors
  // Coil's `setSingletonImageLoaderFactory`), not a UI-emitting composable.
  @Suppress("ktlint:compose:naming-check")
  @Composable
  public fun installSingleton(
    crossfade: Boolean = true,
    fetcher: ComponentRegistry.Builder.() -> Unit = { installCoilNetworkFetcher() },
    additional: ImageLoader.Builder.() -> Unit = {},
  ) {
    setSingletonImageLoaderFactory { context ->
      ImageLoader.Builder(context)
        .components { fetcher() }
        .crossfade(crossfade)
        .apply(additional)
        .build()
    }
  }

  /**
   * An image loader for the images a guest's screens name: Keliver's own HTTP client (none of the app's interceptors, cookies or
   * stored credentials), and [limits] on what one image may bring and unpack to. The host templates give it to the generated widget
   * factory; it sets no singleton.
   *
   * @param besideAppLoader The app has a loader of its own in this process: this one then keeps a smaller memory cache (10% of what the
   *   app may use) and at most 64 MiB on disk, in a directory of its own. False: Coil's own default sizes.
   * @param limits What one image may bring; an image above it fails as an ordinary image error.
   * @param allowedImageOrigins The only origins the guest's images may come from, each `https://host` or `https://host:port`
   *   (`http` too). A host is ASCII letters, digits, dots and hyphens, an international name in its `xn--` form: a host with an `_`
   *   and an IPv6 literal (`[::1]`) cannot be listed, and an entry with one is an error. An http(s) address outside them is refused
   *   before any connection, and so is a redirect out of them: this loader follows redirects itself, at most 5, checks each address
   *   before it asks it, and sends no `Authorization` or `Cookie` header on to another origin. Null (the default): any http(s) address, and
   *   redirects followed by the HTTP library, as before. **Images are outside a host's `RequestPolicy`**: a guest can put what it
   *   read into an image's address, and send it to any server without a tap. A host that sets a `RequestPolicy` should set this
   *   list too (the policy's origins, with the image services the screens use); the 0.5 host templates set it from their
   *   `imageOrigins` setting, which by default follows the policy. The limits and the disk cache are the same either
   *   way; an image already in the disk cache is shown without a request. Images that need no network (`data:`, the app's assets)
   *   are not affected.
   * @param additional Extra configuration of the `ImageLoader.Builder`, after the above. Its `components` replace the ones here, the
   *   limits and the origin check with them.
   * @throws IllegalArgumentException when an entry of [allowedImageOrigins] is not an origin.
   */
  public fun guestImageLoader(
    context: PlatformContext,
    besideAppLoader: Boolean = false,
    limits: KeliverImageLimits = KeliverImageLimits(),
    allowedImageOrigins: Set<String>? = null,
    additional: ImageLoader.Builder.() -> Unit = {},
  ): ImageLoader {
    val origins = allowedImageOrigins?.let(::ImageOrigins)
    return buildGuestImageLoader(context, besideAppLoader, limits, { guestNetworkClient(followRedirects = origins == null) }, origins, additional)
  }
}

/**
 * Per-platform install of the Coil 3 network fetcher.
 *
 *   - Android: [`OkHttpNetworkFetcherFactory`](https://coil-kt.github.io/coil/api/coil-network-okhttp/)
 *     (no Ktor in the consumer's transitive deps; OkHttp is already
 *     pulled in by Zipline's loader on Android).
 *   - JVM: same — OkHttp.
 *   - iOS: [`KtorNetworkFetcherFactory`](https://coil-kt.github.io/coil/api/coil-network-ktor3/)
 *     with the Darwin engine.
 *
 * Exposed as `internal` so adopters can't accidentally call it
 * outside the [KeliverImage.installSingleton] entry point.
 */
internal expect fun ComponentRegistry.Builder.installCoilNetworkFetcher()
