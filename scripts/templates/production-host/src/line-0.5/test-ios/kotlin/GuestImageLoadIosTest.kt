@file:OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)

package @@PACKAGE@@

import coil3.PlatformContext
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.request.ImageRequest
import coil3.request.ImageResult
import coil3.request.SuccessResult
import kotlin.io.encoding.Base64
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/**
 * The guests' image loader as this host makes it (KeliverLine.kt, guestImageLoaderFor, with the list from GuestImageOrigins.kt),
 * through the Darwin engine, against two servers on 127.0.0.1 (LocalServer, AppHeadersHostHttpTest.kt) that count what they are asked.
 */
class GuestImageLoadIosTest {
  private val policyServer = imageServer()
  private val other = imageServer()
  private val logged = mutableListOf<String>()

  @BeforeTest fun forget() = ImageOriginRefusals.reset()

  @AfterTest fun close() {
    policyServer.stop()
    other.stop()
    ImageOriginRefusals.reset()
  }

  private fun imageServer(): LocalServer = LocalServer().apply {
    respondRaw = { connection -> connection.write("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: ${PNG.size}\r\nConnection: close\r\n\r\n".encodeToByteArray() + PNG) }
  }

  private val LocalServer.origin: String get() = "http://127.0.0.1:$port"

  private fun LocalServer.paths(): List<String> = requests.map { it.substringBefore("\r\n").split(' ')[1] }

  private fun LocalServer.redirectTo(to: String) {
    respondRaw = null
    respond = { "HTTP/1.1 302 Found\r\nLocation: $to\r\nContent-Length: 0\r\nConnection: close\r\n\r\n" }
  }

  /** A host whose request policy names [policyServer] (its API base), with [setting]; the bundle server is elsewhere. */
  private suspend fun load(url: String, setting: ImageOrigins? = null, policy: Boolean = true, beside: Boolean = false): ImageResult {
    val origins = guestImageOriginList(setting, if (policy) policyServer.origin else null, "https://bundles.example.com")
    val loader = guestImageLoaderFor(PlatformContext.INSTANCE, besideAppLoader = beside, origins = origins, debug = false, log = { logged += it }) {
      memoryCachePolicy(CachePolicy.DISABLED)
      diskCachePolicy(CachePolicy.DISABLED)
    }
    return loader.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(url).build())
  }

  private fun ImageResult.refused(): Boolean = this is ErrorResult && isOutsideImageOrigins(throwable.message)

  private fun assertLoaded(result: ImageResult) = assertIs<SuccessResult>(result, (result as? ErrorResult)?.throwable?.toString())

  @Test fun withAPolicyAnImageFromAnotherOriginIsRefusedWithoutARequest() : Unit = runBlocking {
    assertTrue(load("${other.origin}/a.png").refused())
    assertEquals(emptyList(), other.paths())
    assertLoaded(load("${policyServer.origin}/a.png"))
  }

  /** The loader beside an app's own keeps the list too. */
  @Test fun theLoaderBesideAnAppsKeepsTheList() : Unit = runBlocking {
    assertTrue(load("${other.origin}/a.png", beside = true).refused())
    assertEquals(emptyList(), other.paths())
  }

  @Test fun aRedirectToAnotherOriginIsRefused() : Unit = runBlocking {
    policyServer.redirectTo("${other.origin}/a.png")
    assertTrue(load("${policyServer.origin}/redirect").refused())
    assertEquals(listOf("/redirect"), policyServer.paths())
    assertEquals(emptyList(), other.paths())
  }

  @Test fun aNamedOriginIsAllowed() : Unit = runBlocking {
    assertLoaded(load("${other.origin}/a.png", ImageOrigins.Also(setOf(other.origin))))
    assertEquals(listOf("/a.png"), other.paths())
  }

  @Test fun withoutAPolicyAnyAddressIsAllowed() : Unit = runBlocking {
    assertLoaded(load("${other.origin}/a.png", policy = false))
    assertLoaded(load("${other.origin}/b.png", ImageOrigins.AnyHttps))
    assertEquals(listOf("/a.png", "/b.png"), other.paths())
  }

  @Test fun theFirstRefusalIsLoggedOnceWithoutTheAddress() : Unit = runBlocking {
    load("${other.origin}/a.png?q=secret")
    load("${other.origin}/b.png")
    assertEquals(1, logged.size, logged.toString())
    val line = logged.single()
    assertTrue(IMAGE_ORIGINS_SETTING in line, line)
    for (part in listOf("127.0.0.1", "${other.port}", "a.png", "secret")) assertFalse(part in line, line)
  }

  private companion object {
    /** A 1 x 1 PNG. */
    val PNG = Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")
  }
}
