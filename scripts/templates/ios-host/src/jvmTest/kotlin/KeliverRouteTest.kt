package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * The host kit's routes: a deep link's route, only the allowed query keys, and the text the guest
 * receives. The same file in the Android and iOS hosts, so both are held to the same vectors.
 */
class KeliverRouteTest {
  private val schemes = setOf("example", "https")
  private val hosts = setOf("example.com")
  private fun route(uri: String, vararg keys: String) = KeliverRoute.from(uri, keys.toSet(), schemes, hosts)?.encode()

  /** Another app hands the exported activity a link this app never declared. */
  @Test fun aLinkOfAnotherSchemeOrHostIsNoRoute() {
    for (foreign in listOf(
      "x:orders/42/cancel",
      "x://orders/42/cancel",
      "javascript:orders/42",
      "file:///orders/42",
      "content://example/orders/42",
      "http://example.com/orders/42", // http is not among the schemes
      "https://evil.com/orders/42",
      "https://example.com.evil.com/orders/42",
      "https://evil.com/example.com/orders/42",
      "https://example.com@evil.com/orders/42",
      "https://user@example.com/orders/42",
      "https://example.com\\.evil.com/orders/42",
      "https://example.com:8443/orders/42",
      "https://example.com./orders/42",
      "https:///orders/42",
      "https:orders/42",
      "https:/example.com/orders/42",
    )) {
      assertNull(route(foreign), foreign)
    }
    // Nothing declared: no link is a route, whatever it says.
    for (any in listOf("example://orders/42", "https://example.com/orders/42")) {
      assertNull(KeliverRoute.from(any, emptySet(), emptySet()), any)
      assertNull(KeliverRoute.from(any, emptySet(), emptySet(), hosts), any)
    }
    assertNull(KeliverRoute.from("https://example.com/orders/42", emptySet(), schemes))
  }

  @Test fun aDeclaredLinkIsARouteHoweverItIsWritten() {
    assertEquals("orders/42", route("https://EXAMPLE.com:443/orders/42"))
    assertEquals("orders/42", route("Example://orders/42"))
    assertEquals("?tab=x", route("https://example.com?tab=x", "tab"))
    assertEquals("orders/42", KeliverRoute.from("myApp://orders/42", emptySet(), setOf("myApp"))?.encode())
    assertEquals("orders/42", KeliverRoute.from("https://Example.com:8443/orders/42", emptySet(), schemes, setOf("example.com:8443"))?.encode())
    assertEquals("orders/42", KeliverRoute.from("http://example.com:80/orders/42", emptySet(), setOf("http"), hosts)?.encode())
  }

  /** An app that lists its host with the scheme's own port means the same host. */
  @Test fun aHostListedWithTheSchemesOwnPortIsTheHost() {
    fun from(uri: String, host: String) = KeliverRoute.from(uri, emptySet(), setOf("http", "https"), setOf(host))?.encode()
    assertEquals("a", from("https://example.com/a", "Example.com:443"))
    assertEquals("a", from("https://example.com:443/a", "example.com:443"))
    assertEquals("a", from("http://example.com/a", "example.com:80"))
    assertNull(from("http://example.com/a", "example.com:443"))
    assertNull(from("https://example.com/a", "example.com:80"))
    assertNull(from("https://example.com:8443/a", "example.com:443"))
  }

  /** Why a link was no route is said (a debug build logs it), without the link's path or query. */
  @Test fun aDroppedLinkIsSaid() {
    val said = mutableListOf<String>()
    try {
      // The link that opened the app comes before the host that logs it.
      route("https://evil.com/orders/42?token=secret")
      KeliverRoute.onDropped = { said += it }
      route("other://orders/42?token=secret")
      route("https://me:secret@example.com/orders/42")
      route("orders/42")
      route("https:orders/42")
      route("example://orders/ 42")
      // A route, and no link at all, are not said.
      route("https://example.com/orders/42")
      KeliverRoute.from(null, emptySet(), schemes, hosts)
    } finally {
      KeliverRoute.onDropped = null
    }
    assertEquals(
      listOf(
        "its host, evil.com, is not in allowedHosts",
        "its scheme, other, is not in allowedSchemes",
        "it has a user@ before its host",
        "it has no scheme",
        "it names no host",
        "it holds a space or a control character",
      ).map { "a link was dropped, so no route: $it" },
      said.toList(),
    )
  }

  @Test fun theSameLinkGivesTheSameTextOnEveryHost() {
    val vectors = listOf(
      "example://orders/42?tab=items&token=secret&utm_source=x" to "orders/42?tab=items",
      "https://example.com/orders/42/" to "orders/42",
      "HTTPS://example.com/orders/42" to "orders/42",
      "example://order_list/42" to "order_list/42",
      "example://user@orders:8080/x" to "orders/x",
      "example:orders/42?tab=x" to "orders/42?tab=x",
      "example://x?tab=a&tab=b" to "x?tab=a",
      "example://search?tab=a%26b%3Dc" to "search?tab=a%26b%3Dc",
      "example://a%2Fb/c" to "a/b/c",
      "example://x/100%zz" to "x/100%25zz",
      "example://x/a+b" to "x/a%2Bb",
      "example://x/caf%C3%A9" to "x/caf%C3%A9",
      "example://x/😀" to "x/%F0%9F%98%80",
    )
    for ((link, text) in vectors) assertEquals(text, route(link, "tab"), link)
  }

  @Test fun notALinkIsNoRoute() {
    for (bad in listOf("no scheme here", "orders/42", "/orders/42", "example://bad path", "example://x\n", "1x://a")) {
      assertNull(KeliverRoute.from(bad, emptySet(), schemes, hosts), bad)
    }
    assertNull(KeliverRoute.from(null, emptySet(), schemes, hosts))
  }

  @Test fun encodeAndDecodeRoundTrip() {
    val r = KeliverRoute("orders/a b/ü?&=", mapOf("q" to "x&y=z", "tab" to "items"))
    assertEquals("orders/a+b/%C3%BC%3F%26%3D?q=x%26y%3Dz&tab=items", r.encode())
    assertEquals(r, KeliverRoute.decode(r.encode()))
    val s = KeliverRoute.from("example://search?q=a%26b%3Dc", setOf("q"), schemes)!!
    assertEquals("a&b=c", s.query["q"])
    assertEquals(s, KeliverRoute.decode(s.encode()))
  }

  @Test fun aMalformedEscapeStaysAsItIs() {
    assertEquals("100%", KeliverRoute.percentDecode("100%", plusIsSpace = true))
    assertEquals("%zz", KeliverRoute.percentDecode("%zz", plusIsSpace = true))
    assertEquals("😀x", KeliverRoute.percentDecode("😀x", plusIsSpace = false))
  }
}
