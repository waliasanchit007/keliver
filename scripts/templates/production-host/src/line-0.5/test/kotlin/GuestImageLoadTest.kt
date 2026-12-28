package @@PACKAGE@@

import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import java.net.InetAddress
import java.util.Base64
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The guests' image loader as this host makes it (KeliverLine.kt, guestImageLoaderFor, with the list from GuestImageOrigins.kt),
 * against two servers on 127.0.0.1 that count what they are asked. Robolectric, for Coil's Android network fetcher and decoder.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GuestImageLoadTest {
  private class Server : AutoCloseable {
    @Volatile var redirectTo: String? = null
    private val seen = Collections.synchronizedList(mutableListOf<String>())
    private val server = MockWebServer().apply {
      dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
          seen += request.url.encodedPath
          val to = redirectTo
          return if (request.url.encodedPath == "/redirect" && to != null) {
            MockResponse.Builder().code(302).addHeader("Location", to).build()
          } else {
            MockResponse.Builder().code(200).addHeader("Content-Type", "image/png").body(Buffer().write(PNG)).build()
          }
        }
      }
      start(InetAddress.getByName("127.0.0.1"), 0)
    }
    val origin = "http://127.0.0.1:${server.port}"

    /** The paths asked so far. */
    val requests: List<String> get() = seen.toList()

    override fun close() = server.close()
  }

  private val context = RuntimeEnvironment.getApplication()
  private val policyServer = Server()
  private val other = Server()
  private val logged = Collections.synchronizedList(mutableListOf<String>())

  @Before fun forget() = ImageOriginRefusals.reset()

  @After fun close() {
    policyServer.close()
    other.close()
    ImageOriginRefusals.reset()
  }

  /** A host whose request policy names [policyServer] (its API base), with [setting]; the bundle server is elsewhere. */
  private fun load(url: String, setting: ImageOrigins? = null, policy: Boolean = true): ImageResult = runBlocking {
    val origins = guestImageOriginList(setting, if (policy) policyServer.origin else null, "https://bundles.example.com")
    val loader = guestImageLoaderFor(context, besideAppLoader = false, origins = origins, debug = false, log = { logged += it }) {
      memoryCachePolicy(CachePolicy.DISABLED)
      diskCachePolicy(CachePolicy.DISABLED)
      coroutineContext(Dispatchers.Default)
    }
    loader.execute(ImageRequest.Builder(context).data(url).build())
  }

  private fun ImageResult.said(): String = (this as? ErrorResult)?.throwable?.stackTraceToString() ?: toString()

  private fun assertRefused(result: ImageResult) =
    assertTrue(result.said(), result is ErrorResult && isOutsideImageOrigins(result.throwable.message))

  private fun assertLoaded(result: ImageResult) = assertTrue(result.said(), result is SuccessResult)

  @Test fun withAPolicyAnImageFromAnotherOriginIsRefusedWithoutARequest() {
    assertRefused(load("${other.origin}/a.png"))
    assertEquals(emptyList<String>(), other.requests)
    assertLoaded(load("${policyServer.origin}/a.png"))
    assertEquals(listOf("/a.png"), policyServer.requests)
  }

  @Test fun aRedirectToAnotherOriginIsRefused() {
    policyServer.redirectTo = "${other.origin}/a.png"
    assertRefused(load("${policyServer.origin}/redirect"))
    assertEquals(listOf("/redirect"), policyServer.requests)
    assertEquals(emptyList<String>(), other.requests)
  }

  @Test fun aNamedOriginIsAllowed() {
    assertLoaded(load("${other.origin}/a.png", ImageOrigins.Also(setOf(other.origin))))
    assertEquals(listOf("/a.png"), other.requests)
  }

  @Test fun withoutAPolicyAnyAddressIsAllowed() {
    assertLoaded(load("${other.origin}/a.png", policy = false))
    assertLoaded(load("${other.origin}/b.png", ImageOrigins.AnyHttps))
    assertEquals(listOf("/a.png", "/b.png"), other.requests)
  }

  @Test fun theFirstRefusalIsLoggedOnceWithoutTheAddress() {
    assertRefused(load("${other.origin}/a.png?q=secret"))
    assertRefused(load("${other.origin}/b.png"))
    assertEquals(logged.toString(), 1, logged.size)
    val line = logged.single()
    assertTrue(line, IMAGE_ORIGINS_SETTING in line)
    for (part in listOf("127.0.0.1", other.origin.substringAfterLast(':'), "a.png", "secret")) assertFalse(line, part in line)
  }

  private companion object {
    /** A 1 x 1 PNG. */
    val PNG: ByteArray = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")
  }
}
