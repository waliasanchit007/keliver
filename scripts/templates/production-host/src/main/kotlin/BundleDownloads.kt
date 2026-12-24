/*
 * Zipline's downloads (manifests and modules) on Android, with a limit. Zipline checks a file's
 * hash and signature only once all of it is in memory, and it buffers whatever the server sends:
 * a small gzip answer that inflates to gigabytes would end the app at every start. So the bytes
 * are counted AFTER decompression, and an answer past MAX_DOWNLOAD_BYTES, or one that takes its
 * load past MAX_LOAD_BYTES, is refused while it arrives. How long a download may take is bounded
 * for both hosts in ManifestPinningHttpClient (BundleIndex.kt); its cancellation ends the call
 * here. Either way the load fails with an IOException, and the host falls back to the last good
 * bundle (W5).
 */
package @@PACKAGE@@

import app.cash.zipline.loader.ZiplineHttpClient
import app.cash.zipline.loader.asZiplineHttpClient
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.ByteString

internal class BoundedZiplineHttpClient(
  private val client: OkHttpClient,
  private val maxBytes: Long = MAX_DOWNLOAD_BYTES,
) : ZiplineHttpClient() {
  override suspend fun download(url: String, requestHeaders: List<Pair<String, String>>): ByteString =
    suspendCancellableCoroutine { continuation ->
      val request = Request.Builder().url(url).apply { requestHeaders.forEach { (k, v) -> addHeader(k, v) } }.build()
      val call = client.newCall(request)
      continuation.invokeOnCancellation { call.cancel() }
      call.enqueue(
        object : Callback {
          override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

          override fun onResponse(call: Call, response: Response) =
            continuation.resumeWith(runCatching { response.use { readBounded(url, it, continuation.context[ArrivingBytes]) } })
        },
      )
    }

  private fun readBounded(url: String, response: Response, arriving: ArrivingBytes?): ByteString {
    if (!response.isSuccessful) throw IOException("failed to fetch $url: HTTP ${response.code}")
    val source = response.body.source()
    // OkHttp has already undone the gzip here, so this counts what memory holds, a few KiB at a time.
    var held = 0L
    while (source.request(held + 1)) {
      val now = source.buffer.size
      if (now > maxBytes) throw IOException(tooLarge(url, maxBytes))
      if (arriving?.add(now - held) == false) throw IOException(loadTooLarge(url))
      held = now
    }
    return source.readByteString()
  }

  override suspend fun openDevelopmentServerWebSocket(
    url: String,
    requestHeaders: List<Pair<String, String>>,
  ): Flow<String> = client.asZiplineHttpClient().openDevelopmentServerWebSocket(url, requestHeaders)
}
