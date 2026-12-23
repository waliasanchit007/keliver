package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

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

  @Test fun anUpperCaseSchemeAndSurroundingSpaceAreTheSameScheme() = opens("  HTTPS://example.com ")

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
