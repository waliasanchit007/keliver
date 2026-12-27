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

internal fun buildGuestImageLoader(
  context: PlatformContext,
  besideAppLoader: Boolean,
  limits: KeliverImageLimits,
  client: () -> NetworkClient,
  additional: ImageLoader.Builder.() -> Unit,
): ImageLoader = ImageLoader.Builder(context)
  .components {
    // Before the fetchers and decoders Coil finds by itself, which stay for everything else.
    add(NetworkFetcher.Factory(networkClient = { LimitedNetworkClient(client(), limits.maxDownloadBytes) }))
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

/** The refusals' errors, which the guest's image gets, and the host's one line for each kind (never the address). */
internal object RefusedImages {
  @Volatile private var saidBytes = false

  @Volatile private var saidPixels = false

  fun tooManyBytes(limit: Long): IOException {
    val why = "it brings more than $limit bytes (KeliverImageLimits.maxDownloadBytes)"
    if (!saidBytes) {
      saidBytes = true
      say(why)
    }
    return IOException("the image is not loaded: $why")
  }

  /** The host's line was written when the download was cut off. */
  fun cutOffBefore(limit: Long): IOException = IOException(
    "the image is not loaded: it brought more than $limit bytes before (KeliverImageLimits.maxDownloadBytes), and is not downloaded again " +
      "until the app starts again",
  )

  fun tooManyPixels(size: SourceSize, limit: Long): IOException {
    val most = "more than $limit in all (KeliverImageLimits.maxSourcePixels)"
    if (!saidPixels) {
      saidPixels = true
      say("it has too many pixels, $most")
    }
    return IOException("the image is not loaded: it is ${size.width} x ${size.height} pixels, $most")
  }

  /** For tests: where the lines go. */
  internal var sink: (String) -> Unit = { println(it) }

  /** For tests: forget what was said. */
  internal fun reset() {
    saidBytes = false
    saidPixels = false
  }

  private fun say(why: String) = sink("keliver: an image is not loaded: $why. Serve a smaller image, or raise the host's limit. Said once.")
}

/** [KeliverImageLimits.maxSourcePixels]'s default here. */
internal expect val platformMaxSourcePixels: Long

/** The size the header of [source] names, or null for a format the platform's decoder does not know. Reads [source] (a peek) only. */
internal expect fun imageSizeOf(source: BufferedSource): SourceSize?

/** Where the guest's images are kept beside an app's own loader. */
internal expect fun guestImageDirectory(context: PlatformContext): Path

/** An HTTP client of Keliver's own: no interceptor, no cookies and no stored credentials of the app's. */
internal expect fun guestNetworkClient(): NetworkClient
