package @@PACKAGE@@

import androidx.compose.ui.platform.UriHandler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The links a screen may open (KeliverLine.kt's KeliverUriHandler, design §45.8), one test per scheme. */
class KeliverLinksTest {
  private val asked = mutableListOf<Pair<String, KeliverLink>>()
  private val handler = KeliverUriHandler { url, route -> asked.add(url to route) }

  private fun opens(url: String, route: KeliverLink = KeliverLink.Open) {
    handler.openUri(url)
    assertEquals(listOf(url.trim() to route), asked)
  }

  private fun refused(url: String) {
    assertFailsWith<IllegalArgumentException> { handler.openUri(url) }
    assertEquals(emptyList(), asked, "nothing was asked to open it")
  }

  @Test fun https() = opens("https://example.com/a")

  @Test fun http() = opens("http://example.com/a")

  @Test fun tel() = opens("tel:+15550100")

  @Test fun mailto() = opens("mailto:a@example.com")

  @Test fun sms() = opens("sms:+15550100")

  @Test fun anUpperCaseSchemeAndSurroundingSpaceReachThePlatformInLowerCase() {
    handler.openUri("  HTTPS://Example.com ")
    assertEquals(listOf("https://Example.com" to KeliverLink.Open), asked)
  }

  private val appAsked = mutableListOf<String>()

  private fun withApp(refuses: String? = null) = KeliverUriHandler(
    object : UriHandler {
      override fun openUri(uri: String) {
        if (uri == refuses) throw IllegalArgumentException("the app says no")
        appAsked.add(uri)
      }
    },
  ) { url, route -> asked.add(url to route) }

  @Test fun theAppsHandlerIsAskedForAListedScheme() {
    withApp().openUri("https://example.com/a")
    assertEquals(listOf("https://example.com/a"), appAsked)
    assertEquals(emptyList(), asked, "the app's handler opens it")
  }

  @Test fun theAppsHandlerNarrows() {
    assertFailsWith<IllegalArgumentException> { withApp(refuses = "https://example.com/a").openUri("https://example.com/a") }
    assertEquals(emptyList(), asked)
  }

  @Test fun aHandlerOfTheAppsThatFailsRefusesTheLink() {
    val fails = object : UriHandler {
      override fun openUri(uri: String) = throw IllegalStateException("too long: $uri")
    }
    val refusal = assertFailsWith<IllegalArgumentException> { KeliverUriHandler(fails) { _, _ -> true }.openUri("https://example.com/SECRET") }
    assertFalse("SECRET" in refusal.message.orEmpty(), refusal.message)
  }

  @Test fun theAppsHandlerCannotWiden() {
    for (url in listOf("file:///a", "javascript:alert(1)", "intent://x#Intent;end", "myapp://open", "no-scheme")) {
      assertFailsWith<IllegalArgumentException> { withApp().openUri(url) }
    }
    assertEquals(emptyList(), appAsked, "none of them reached the app's handler")
    assertEquals(emptyList(), asked)
  }

  @Test fun aRefusedLinkWithoutASchemeIsNotInTheMessage() {
    for (url in listOf("/reset?token=SECRET&to=https://example.com", "reset?token=SECRET:x", "SECRET value:")) {
      val message = assertFailsWith<IllegalArgumentException> { handler.openUri(url) }.message.orEmpty()
      assertFalse("SECRET" in message, message)
    }
  }

  @Test fun aLinkThatResolvesToThisAppIsItsOwn() {
    assertTrue(keliverOpensThisApp(listOf("com.other", "com.me"), "com.me"))
    assertFalse(keliverOpensThisApp(listOf("com.other", null), "com.me"))
  }

  @Test fun anHttpOrHttpsLinkThisAppClaimsGoesToTheBrowser() {
    for (scheme in listOf("https", "http")) {
      assertEquals(KeliverLinkView.Browser, keliverLinkView(scheme, listOf("com.me"), "com.me"))
      assertEquals(KeliverLinkView.Browser, keliverLinkView(scheme, listOf("com.browser", "com.me"), "com.me"))
      assertEquals(KeliverLinkView.Resolve, keliverLinkView(scheme, listOf("com.browser"), "com.me"))
      assertEquals(KeliverLinkView.Resolve, keliverLinkView(scheme, emptyList(), "com.me"), "nothing seen: the platform says")
    }
  }

  @Test fun anyOtherLinkThisAppClaimsIsRefused() {
    for (scheme in listOf("tel", "mailto", "sms", "myapp")) {
      assertEquals(KeliverLinkView.Refuse, keliverLinkView(scheme, listOf("com.me"), "com.me"))
      assertEquals(KeliverLinkView.Resolve, keliverLinkView(scheme, listOf("com.other"), "com.me"))
    }
  }

  @Test fun intentGoesToTheAppsPolicy() = opens("intent://scan/#Intent;scheme=zxing;end", KeliverLink.AppPolicy)

  @Test fun anAppsOwnSchemeGoesToTheAppsPolicy() = opens("myapp://open", KeliverLink.AppPolicy)

  @Test fun javascriptIsRefused() = refused("javascript:alert(1)")

  @Test fun fileIsRefused() = refused("file:///sdcard/a.txt")

  @Test fun contentIsRefused() = refused("content://contacts/people/1")

  @Test fun dataIsRefused() = refused("data:text/html,hi")

  @Test fun aLinkWithNoSchemeIsRefused() = refused("example.com/a")

  @Test fun aSchemeWithANewlineInItIsRefused() = refused("java\nscript:alert(1)")

  @Test fun whatNothingOpensFailsToo() {
    assertFailsWith<IllegalArgumentException> { KeliverUriHandler { _, _ -> false }.openUri("https://example.com") }
  }
}
