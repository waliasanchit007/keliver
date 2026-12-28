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
@file:OptIn(ExperimentalCoilApi::class, ExperimentalAtomicApi::class)

package dev.keliver.image

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.annotation.ExperimentalCoilApi
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.disk.DiskCache
import coil3.fetch.SourceFetchResult
import coil3.memory.MemoryCache
import coil3.network.NetworkClient
import coil3.network.NetworkFetcher
import coil3.network.NetworkHeaders
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.NetworkResponseBody
import coil3.request.Options
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import okio.Buffer
import okio.BufferedSink
import okio.BufferedSource
import okio.FileSystem
import okio.IOException
import okio.Path
import okio.Sink
import okio.buffer
import okio.use

/**
 * How large an image a guest's screen names may be, for [KeliverImage.guestImageLoader]. An image above a limit is not loaded: it fails as
 * any other image does (the error painter, `onError`), and the host says so once.
 */
public class KeliverImageLimits(
  /** The most bytes one image may bring, counted as they arrive (and after the HTTP library unpacked them). */
  public val maxDownloadBytes: Long = DEFAULT_MAX_DOWNLOAD_BYTES,
  /**
   * The most pixels (width x height) the image's own header may name. Android decodes at about the size asked for, so its default is 210
   * million; iOS and the JVM unpack the whole image first (4 bytes a pixel) and then scale it, so theirs is 50 million.
   */
  public val maxSourcePixels: Long = platformMaxSourcePixels,
) {
  init {
    require(maxDownloadBytes > 0) { "KeliverImageLimits.maxDownloadBytes: $maxDownloadBytes is not a positive number" }
    require(maxSourcePixels > 0) { "KeliverImageLimits.maxSourcePixels: $maxSourcePixels is not a positive number" }
  }

  public companion object {
    /** 20 MiB. */
    public const val DEFAULT_MAX_DOWNLOAD_BYTES: Long = 20L * 1024 * 1024
  }
}

/** Beside an app's own loader: a share of memory below Coil's own default, so that the two do not take twice as much. */
internal const val BESIDE_APP_MEMORY_PERCENT = 0.10

/** Beside an app's own loader: the most the guest's images take on disk, in a directory of their own. */
internal const val BESIDE_APP_DISK_BYTES = 64L * 1024 * 1024

/**
 * [client] must not follow redirects itself when [origins] is set: [OriginCheckedNetworkClient] follows them, each checked.
 */
internal fun buildGuestImageLoader(
  context: PlatformContext,
  besideAppLoader: Boolean,
  limits: KeliverImageLimits,
  client: () -> NetworkClient,
  origins: ImageOrigins? = null,
  additional: ImageLoader.Builder.() -> Unit,
): ImageLoader = ImageLoader.Builder(context)
  .components {
    // Before the fetchers and decoders Coil finds by itself, which stay for everything else.
    add(
      NetworkFetcher.Factory(
        networkClient = {
          val checked = if (origins == null) client() else OriginCheckedNetworkClient(client(), origins)
          LimitedNetworkClient(checked, limits.maxDownloadBytes)
        },
      ),
    )
    add(SourcePixelLimit(limits.maxSourcePixels))
  }
  .apply {
    if (besideAppLoader) {
      memoryCache { MemoryCache.Builder().maxSizePercent(context, BESIDE_APP_MEMORY_PERCENT).build() }
      diskCache { besideAppDiskCache(context) }
    }
  }
  .apply(additional)
  .build()

/** One per process: two disk caches must never share a directory, and a process may make more than one host. */
private val besideAppDisk = AtomicReference<Lazy<DiskCache>?>(null)

internal fun besideAppDiskCache(context: PlatformContext): DiskCache {
  val made = lazy { DiskCache.Builder().directory(guestImageDirectory(context)).maxSizeBytes(BESIDE_APP_DISK_BYTES).build() }
  besideAppDisk.compareAndSet(null, made)
  return besideAppDisk.load()!!.value
}

/**
 * [client], whose responses may bring at most [maxBytes]: a longer one fails while it arrives, and nothing of it is cached. Its address is
 * remembered ([CutOffAddresses]), so that showing the image again does not download as much again.
 */
internal class LimitedNetworkClient(private val client: NetworkClient, private val maxBytes: Long) : NetworkClient {
  override suspend fun <T> executeRequest(request: NetworkRequest, block: suspend (response: NetworkResponse) -> T): T {
    if (CutOffAddresses.holds(request.url, maxBytes)) throw RefusedImages.cutOffBefore(maxBytes)
    return client.executeRequest(request) { response ->
      val declared = response.headers["Content-Length"]?.toLongOrNull()
      // Not remembered: nothing of it was read, and asking again costs as little.
      if (declared != null && declared > maxBytes) throw RefusedImages.tooManyBytes(maxBytes)
      block(response.copy(body = response.body?.let { LimitedBody(it, request.url, maxBytes) }))
    }
  }
}

/**
 * The origins (scheme, host and port) a guest's images may come from, for [KeliverImage.guestImageLoader]. Each entry is
 * `https://host` or `http://host`, with an optional `:port` and nothing after it but an optional `/`; a host is ASCII letters,
 * digits, dots and hyphens (write an international name in its `xn--` form). A host with an `_` and an IPv6 literal cannot be listed.
 */
internal class ImageOrigins(entries: Set<String>) {
  private val allowed: Set<String> = entries.mapTo(HashSet()) { entry ->
    val origin = originOf(entry)
    require(origin != null && origin.rest.let { it.isEmpty() || it == "/" }) {
      "allowedImageOrigins: \"$entry\" is not an origin: write scheme://host or scheme://host:port (http or https), with no path, user or query"
    }
    origin.key
  }

  /** Whether [url] is an http(s) address of one of the origins. Anything this cannot read for certain is refused. */
  fun allows(url: String): Boolean = originOf(url)?.key in allowed

  internal class Origin(val key: String, val rest: String)

  companion object {
    /**
     * The origin of [url], or null when it is not an http(s) address written plainly: only ASCII letters, digits, dots and hyphens
     * in the host, digits in the port, and nothing else (no user, no `\`, no `%`, no space) before the path. So no HTTP library
     * reads another host out of an address this accepts.
     */
    fun originOf(url: String): Origin? {
      val separator = url.indexOf("://")
      if (separator <= 0) return null
      val scheme = asciiLowercase(url.substring(0, separator)) ?: return null
      val defaultPort = when (scheme) {
        "https" -> 443
        "http" -> 80
        else -> return null
      }
      val start = separator + 3
      var end = start
      while (end < url.length && url[end] != '/' && url[end] != '?' && url[end] != '#') end++
      val authority = url.substring(start, end)
      val colon = authority.indexOf(':')
      val host = asciiLowercase(if (colon < 0) authority else authority.substring(0, colon)) ?: return null
      if (host.isEmpty() || host.any { !(it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-') }) return null
      val port = if (colon < 0) {
        defaultPort
      } else {
        val digits = authority.substring(colon + 1)
        if (digits.isEmpty() || digits.length > 5 || digits.any { it !in '0'..'9' }) return null
        digits.toInt().takeIf { it in 1..65535 } ?: return null
      }
      return Origin("$scheme://$host:$port", url.substring(end))
    }

    /** [text] in lower case when it is ASCII only (so no letter of another script is folded into an ASCII one), else null. */
    private fun asciiLowercase(text: String): String? {
      if (text.any { it.code > 0x7f }) return null
      return buildString { for (c in text) append(if (c in 'A'..'Z') c + ('a' - 'A') else c) }
    }
  }
}

/**
 * [client] (which follows no redirect itself) for the addresses of [origins] only: an address outside them is refused before any
 * request, and a redirect is followed here, at most [MAX_REDIRECTS] of them, each checked the same way before it is asked.
 *
 * Followed rather than refused: image services often redirect to a CDN, and a host that lists both keeps working. Followed here,
 * not by the HTTP library, so that the check sees every address the library would connect to.
 */
internal class OriginCheckedNetworkClient(private val client: NetworkClient, private val origins: ImageOrigins) : NetworkClient {
  override suspend fun <T> executeRequest(request: NetworkRequest, block: suspend (response: NetworkResponse) -> T): T {
    var url = request.url
    var asked = request
    repeat(MAX_REDIRECTS + 1) { hop ->
      if (!origins.allows(url)) throw RefusedImages.outsideOrigins()
      // As OkHttp and Ktor do: credentials go to the origin they were set for, never on to another one.
      if (hop > 0 && ImageOrigins.originOf(url)?.key != ImageOrigins.originOf(asked.url)?.key) {
        asked = asked.copy(headers = asked.headers.without(CREDENTIAL_HEADERS))
      }
      asked = asked.copy(url = url)
      var redirect: String? = null
      val result = client.executeRequest(asked) { response ->
        val location = response.headers["Location"]
        if (response.code in REDIRECT_CODES && location != null) {
          redirect = resolve(url, location)
          null
        } else {
          block(response)
        }
      }
      @Suppress("UNCHECKED_CAST")
      url = redirect ?: return result as T
    }
    throw IOException("more than $MAX_REDIRECTS redirects")
  }

  companion object {
    const val MAX_REDIRECTS = 5
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    /** Not sent on to another origin than the one they were asked of (lower case: [NetworkHeaders] keeps its names so). */
    private val CREDENTIAL_HEADERS = setOf("authorization", "cookie")

    private fun NetworkHeaders.without(names: Set<String>): NetworkHeaders = NetworkHeaders.Builder().apply {
      for ((name, values) in asMap()) if (name.lowercase() !in names) set(name, values)
    }.build()

    /**
     * [location] read against [base]; what comes out is checked as any address is, so an odd form is refused, never trusted. It
     * has a scheme only when a `:` comes before any `/`, `?` or `#` (`b.png?t=12:30` is relative).
     */
    fun resolve(base: String, location: String): String {
      val schemeEnd = location.indexOf(':')
      val beforeScheme = location.indexOfFirst { it == '/' || it == '?' || it == '#' }
      if (schemeEnd > 0 && (beforeScheme < 0 || schemeEnd < beforeScheme)) return location
      val baseOrigin = ImageOrigins.originOf(base) ?: return location
      val authorityEnd = base.length - baseOrigin.rest.length
      return when {
        location.startsWith("//") -> base.substring(0, base.indexOf("://") + 1) + location
        location.startsWith("/") -> base.substring(0, authorityEnd) + location
        // Empty, or only a fragment: the same path and query, not the directory (RFC 3986 5.2.2).
        location.isEmpty() || location.startsWith("#") -> base.substringBefore('#') + location
        else -> {
          val path = baseOrigin.rest.substringBefore('#').substringBefore('?')
          if (location.startsWith("?")) {
            base.substring(0, authorityEnd) + path + location
          } else {
            base.substring(0, authorityEnd) + path.substringBeforeLast('/', "") + "/" + location
          }
        }
      }
    }
  }
}

/** The addresses of the last [MAX] downloads that were cut off, each with the limit it passed; for the life of the process, in memory only. */
internal object CutOffAddresses {
  private const val MAX = 200

  private val addresses = AtomicReference<Map<String, Long>>(emptyMap())

  /** Whether [url] brought more than [maxBytes] before. A loader that allows more than the limit it passed asks again. */
  fun holds(url: String, maxBytes: Long): Boolean = (addresses.load()[url] ?: return false) >= maxBytes

  fun add(url: String, passed: Long) {
    while (true) {
      val now = addresses.load()
      // The order of a map is the order its keys were added in, so the first is the oldest.
      val next = LinkedHashMap(now).apply {
        remove(url)
        put(url, maxOf(passed, now[url] ?: 0))
        if (size > MAX) remove(keys.first())
      }
      if (addresses.compareAndSet(now, next)) return
    }
  }

  /** For tests. */
  fun clear() = addresses.store(emptyMap())
}

private class LimitedBody(private val body: NetworkResponseBody, private val url: String, private val maxBytes: Long) : NetworkResponseBody {
  override suspend fun writeTo(sink: BufferedSink) {
    val limited = LimitedSink(sink, url, maxBytes).buffer()
    body.writeTo(limited)
    limited.flush()
  }

  override suspend fun writeTo(fileSystem: FileSystem, path: Path) {
    fileSystem.sink(path).buffer().use { writeTo(it) }
  }

  override fun close() = body.close()
}

private class LimitedSink(private val sink: Sink, private val url: String, private val maxBytes: Long) : Sink by sink {
  private var written = 0L

  override fun write(source: Buffer, byteCount: Long) {
    written += byteCount
    if (written > maxBytes) {
      CutOffAddresses.add(url, passed = maxBytes)
      throw RefusedImages.tooManyBytes(maxBytes)
    }
    sink.write(source, byteCount)
  }
}

/** Reads the image's header before any decoder does; within [maxPixels], or in a format it does not know, the usual decoders go on. */
internal class SourcePixelLimit(private val maxPixels: Long) : Decoder.Factory {
  override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
    val size = imageSizeOf(result.source.source().peek()) ?: return null
    if (size.width.toLong() * size.height <= maxPixels) return null
    return object : Decoder {
      override suspend fun decode(): DecodeResult = throw RefusedImages.tooManyPixels(size, maxPixels)
    }
  }
}

internal class SourceSize(val width: Int, val height: Int)

/**
 * The refusals' errors, which the app's own code may read, and the host's one line for each kind (never the address).
 *
 * Each message begins with [TOO_LARGE] or [REFUSED]: the generated image renderers (keliver-compose-coil-composeui, `guestImageError`)
 * read that to give the guest a fixed text of the kind, and never the message itself.
 */
internal object RefusedImages {
  const val TOO_LARGE = "the image is not loaded (too large): "
  const val REFUSED = "the image is not loaded (refused): "

  @Volatile private var saidBytes = false

  @Volatile private var saidPixels = false

  @Volatile private var saidOrigin = false

  fun tooManyBytes(limit: Long): IOException {
    val why = "it brings more than $limit bytes (KeliverImageLimits.maxDownloadBytes)"
    if (!saidBytes) {
      saidBytes = true
      say("$why. Serve a smaller image, or raise the host's limit")
    }
    return IOException("$TOO_LARGE$why")
  }

  /** The host's line was written when the download was cut off. */
  fun cutOffBefore(limit: Long): IOException = IOException(
    "${TOO_LARGE}it brought more than $limit bytes before (KeliverImageLimits.maxDownloadBytes), and is not downloaded again " +
      "until the app starts again",
  )

  fun tooManyPixels(size: SourceSize, limit: Long): IOException {
    val most = "more than $limit in all (KeliverImageLimits.maxSourcePixels)"
    if (!saidPixels) {
      saidPixels = true
      say("it has too many pixels, $most. Serve a smaller image, or raise the host's limit")
    }
    return IOException("${TOO_LARGE}it is ${size.width} x ${size.height} pixels, $most")
  }

  /** An address, or a redirect, outside the host's `allowedImageOrigins`: nothing was asked of it. */
  fun outsideOrigins(): IOException {
    val why = "its address is outside the host's image origins (allowedImageOrigins)"
    if (!saidOrigin) {
      saidOrigin = true
      say("$why. Add the image's origin to the list, or serve it from a listed one")
    }
    return IOException("$REFUSED$why")
  }

  /** For tests: where the lines go. */
  internal var sink: (String) -> Unit = { println(it) }

  /** For tests: forget what was said. */
  internal fun reset() {
    saidBytes = false
    saidPixels = false
    saidOrigin = false
  }

  private fun say(why: String) = sink("keliver: an image is not loaded: $why. Said once.")
}

/** [KeliverImageLimits.maxSourcePixels]'s default here. */
internal expect val platformMaxSourcePixels: Long

/** The size the header of [source] names, or null for a format the platform's decoder does not know. Reads [source] (a peek) only. */
internal expect fun imageSizeOf(source: BufferedSource): SourceSize?

/** Where the guest's images are kept beside an app's own loader. */
internal expect fun guestImageDirectory(context: PlatformContext): Path

/**
 * An HTTP client of Keliver's own: no interceptor, no cookies and no stored credentials of the app's. It follows redirects only when
 * [followRedirects]; with a list of origins it must not, so that [OriginCheckedNetworkClient] checks every address.
 */
internal expect fun guestNetworkClient(followRedirects: Boolean): NetworkClient
