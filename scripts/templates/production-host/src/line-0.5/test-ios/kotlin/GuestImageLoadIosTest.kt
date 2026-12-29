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
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * The guests' image loader as this host makes it (KeliverLine.kt, guestImageLoaderFor, with the list from GuestImageOrigins.kt),
 * through the Darwin engine, against two servers on 127.0.0.1 (LocalServer, AppHeadersHostHttpTest.kt) that count what they are asked.
 */
class GuestImageLoadIosTest {
  private val policyServer = imageServer()
  private val other = imageServer()
  private val logged = mutableListOf<String>()

  @BeforeTest fun forget() {
    ImageOriginRefusals.reset()
    ImageFailures.reset()
  }

  @AfterTest fun close() {
    policyServer.stop()
    other.stop()
    forget()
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
  private suspend fun load(url: String, setting: ImageOrigins? = null, policy: Boolean = true, beside: Boolean = false, debug: Boolean = false): ImageResult {
    val origins = guestImageOriginList(setting, if (policy) policyServer.origin else null, "https://bundles.example.com")
    val loader = guestImageLoaderFor(PlatformContext.INSTANCE, besideAppLoader = beside, origins = origins, debug = debug, log = { logged += it }) {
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

  private fun LocalServer.answerNotFound() {
    respondRaw = null
    respond = { "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n" }
  }

  @Test fun aDebugBuildLogsEachFailedAddressOnceWithTheReason() : Unit = runBlocking {
    policyServer.answerNotFound()
    val missing = "${policyServer.origin}/missing.png"
    repeat(2) { assertIs<ErrorResult>(load(missing, debug = true)) }
    assertEquals(1, logged.size, logged.toString())
    assertTrue(missing in logged[0] && "404" in logged[0], logged[0])

    val gone = imageServer()
    val stopped = "${gone.origin}/a.png"
    gone.stop()
    assertIs<ErrorResult>(load(stopped, policy = false, debug = true))
    assertEquals(2, logged.size, logged.toString())
    assertTrue(stopped in logged[1], logged[1])
  }

  @Test fun aReleaseBuildLogsNoFailedAddress() : Unit = runBlocking {
    policyServer.answerNotFound()
    assertIs<ErrorResult>(load("${policyServer.origin}/missing.png"))
    assertEquals(emptyList(), logged)
  }

  @Test fun aRefusalHasItsOwnLineOnlyInADebugBuildToo() : Unit = runBlocking {
    assertTrue(load("${other.origin}/a.png", debug = true).refused())
    assertTrue(load("${other.origin}/b.png", debug = true).refused())
    assertEquals(1, logged.size, logged.toString())
    assertTrue(IMAGE_ORIGINS_SETTING in logged[0], logged[0])
  }

  // The host's settings, read when the first screen makes the loader, as Keliver's slot reads requestPolicy and imageOrigins.
  private var policyNow: String? = null
  private var settingNow: ImageOrigins? = null

  /** The slot as Keliver makes it (MainViewController.kt, `images`), standalone. */
  private fun slot() = GuestImageLoaderSlot(
    make = {
      val origins = guestImageOriginList(settingNow, policyNow, "https://bundles.example.com")
      lineGuestImageLoader(PlatformContext.INSTANCE, false, origins, false) { logged += it }
    },
    makeForClearing = { lineImageLoader(false) { beside -> guestImageLoaderFor(PlatformContext.INSTANCE, beside, null, false, {}) } },
  )

  private suspend fun GuestImageLoaderSlot.show(url: String): ImageResult =
    checkNotNull(loader).execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(url).build())

  /** wipeGuestData() before the first screen, then the policy: the first screen's loader has the policy's list. */
  @Test fun aWipeThenThePolicyThenTheFirstScreenRefusesAnotherOrigin(): Unit = runBlocking {
    val images = slot()
    images.clear()
    policyNow = policyServer.origin
    assertTrue(images.show("${other.origin}/a.png").refused())
    assertEquals(emptyList(), other.paths())
  }

  /** start() finishes a wipe the last process left (finishWipe, on Dispatchers.Default); the policy comes after it. */
  @Test fun aWipeFinishedByStartThenThePolicyRefusesAnotherOrigin(): Unit = runBlocking {
    val images = slot()
    withContext(Dispatchers.Default) { images.clear() }
    policyNow = policyServer.origin
    assertTrue(images.show("${other.origin}/a.png").refused())
    assertEquals(emptyList(), other.paths())
    assertLoaded(images.show("${policyServer.origin}/a.png"))
  }

  /** A wipe before the first screen still deletes the guests' images on disk, through the process's one disk cache. */
  @Test fun aWipeBeforeTheFirstScreenClearsTheImages(): Unit = runBlocking {
    val url = "${policyServer.origin}/kept.png"
    val earlier = lineImageLoader(false) { beside -> guestImageLoaderFor(PlatformContext.INSTANCE, beside, null, false, {}) { memoryCachePolicy(CachePolicy.DISABLED) } }!!
    assertLoaded(earlier.execute(ImageRequest.Builder(PlatformContext.INSTANCE).data(url).build()))
    val disk = checkNotNull(earlier.diskCache)
    val another = lineImageLoader(false) { beside -> guestImageLoaderFor(PlatformContext.INSTANCE, beside, null, false, {}) }!!
    assertSame(disk, another.diskCache, "two loaders have the process's one disk cache, not each its own on the same directory")
    assertTrue(disk.openSnapshot(url)?.use { true } ?: false, "the image is on disk")
    val images = slot()
    images.clear()
    assertFalse(images.made)
    assertEquals(null, disk.openSnapshot(url), "the wipe deleted it")
  }

  private companion object {
    /** A 1 x 1 PNG. */
    val PNG = Base64.decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==")
  }
}
