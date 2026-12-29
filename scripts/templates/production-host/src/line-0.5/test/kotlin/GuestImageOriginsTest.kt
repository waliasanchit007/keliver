package @@PACKAGE@@

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The image origins a host's setting and request policy give its guests' image loader (GuestImageOrigins.kt); pure Kotlin. */
class GuestImageOriginsTest {
  private val bundles = "https://bundles.example.com/app"
  private val api = "https://api.example.com/"

  @BeforeTest @AfterTest fun forget() {
    ImageOriginRefusals.reset()
    ImageFailures.reset()
  }

  @Test fun withNeitherAPolicyNorASettingAnyAddressIsAllowed() {
    assertNull(guestImageOriginList(null, policyOrigin = null, bundleServer = bundles))
  }

  @Test fun aPolicyAloneAllowsItsOriginAndTheBundleServersOnly() {
    assertEquals(setOf("https://api.example.com:443", "https://bundles.example.com:443"), guestImageOriginList(null, api, bundles))
  }

  @Test fun moreOriginsAreNamedBesideThem() {
    val list = guestImageOriginList(ImageOrigins.Also(setOf("https://images.example.com")), api, bundles)
    assertEquals(setOf("https://api.example.com:443", "https://bundles.example.com:443", "https://images.example.com"), list)
    // Without a policy too: the bundle server's origin and the named ones.
    assertEquals(setOf("https://bundles.example.com:443", "https://images.example.com"), guestImageOriginList(ImageOrigins.Also(setOf("https://images.example.com")), null, bundles))
  }

  @Test fun anyHttpsIsSaidExplicitly() {
    assertNull(guestImageOriginList(ImageOrigins.AnyHttps, api, bundles))
  }

  /** A debug build's local http server: its own origin, port and scheme as they are. */
  @Test fun aDebugServerOverHttpIsListedAsItIs() {
    assertEquals(setOf("http://10.0.2.2:8080", "http://127.0.0.1:8077"), guestImageOriginList(null, "http://10.0.2.2:8080", "http://127.0.0.1:8077/"))
  }

  @Test fun anOriginTheLibraryCannotListIsLeftOutAndSaid() {
    val skipped = mutableListOf<String>()
    assertEquals(setOf("https://api.example.com:443"), guestImageOriginList(null, api, "http://[::1]:8077") { skipped += it })
    assertEquals(listOf("http://[::1]:8077"), skipped)
  }

  @Test fun originsAreReadPlainly() {
    assertEquals("https://a.example:443", imageOriginOf("HTTPS://A.Example/x?y#z"))
    assertEquals("http://a.example:8080", imageOriginOf("http://a.example:8080"))
    assertNull(imageOriginOf("https://user@a.example/"))
    assertNull(imageOriginOf("https://a_b.example/"))
    assertNull(imageOriginOf("ftp://a.example/"))
    assertNull(imageOriginOf("https://a.example:0/"))
  }

  @Test fun theLibrarysRefusalForItsOriginIsRecognised() {
    assertTrue(isOutsideImageOrigins("the image is not loaded (refused): its address is outside the host's image origins (allowedImageOrigins)"))
    assertFalse(isOutsideImageOrigins("the image is not loaded (too large): it brings more than 1 bytes"))
    assertFalse(isOutsideImageOrigins(null))
  }

  @Test fun theLineIsSaidOnceAndAReleaseLineHoldsNoAddress() {
    val line = assertNotNull(ImageOriginRefusals.line("https://evil.example.com/collect/p.png?secret=1", debug = false))
    assertTrue(IMAGE_ORIGINS_SETTING in line, line)
    for (part in listOf("evil", "example.com", "collect", "secret", "https://")) assertFalse(part in line, line)
    assertNull(ImageOriginRefusals.line("https://other.example.com/a.png", debug = false))
  }

  @Test fun aDebugLineNamesTheHostOnly() {
    val line = assertNotNull(ImageOriginRefusals.line("https://evil.example.com:8443/collect/p.png?secret=1", debug = true))
    assertTrue("evil.example.com" in line, line)
    for (part in listOf("8443", "collect", "secret", "https://")) assertFalse(part in line, line)
  }

  @Test fun aDebugBuildSaysEachFailedAddressOnceWithItsReason() {
    val line = assertNotNull(ImageFailures.line("https://a.example/x.png", IllegalStateException("no\nanswer"), debug = true))
    for (part in listOf("https://a.example/x.png", "IllegalStateException", "no answer")) assertTrue(part in line, line)
    assertFalse('\n' in line, line)
    assertNull(ImageFailures.line("https://a.example/x.png", IllegalStateException("another reason"), debug = true))
    assertNotNull(ImageFailures.line("https://a.example/y.png", IllegalStateException("no answer"), debug = true))
  }

  @Test fun aReleaseBuildSaysNothingOfAFailedAddress() {
    assertNull(ImageFailures.line("https://a.example/x.png?token=1", IllegalStateException("no answer"), debug = false))
  }

  @Test fun onlySoManyFailedAddressesAreRememberedAndALongOneIsCut() {
    fun said(address: String) = ImageFailures.line(address, IllegalStateException("no answer"), debug = true)
    for (i in 0..ImageFailures.MAX_ADDRESSES) assertNotNull(said("https://a.example/$i.png"))
    assertNull(said("https://a.example/1.png"), "the oldest one kept")
    assertNotNull(said("https://a.example/0.png"), "forgotten for the last one")
    assertNull(said("https://a.example/${ImageFailures.MAX_ADDRESSES}.png"))
    val line = assertNotNull(said("data:image/png;base64," + "A".repeat(100_000)))
    assertTrue(line.length < 1_000, "${line.length}")
  }
}
