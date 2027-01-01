package @@PACKAGE@@

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A link's query keys that the app does not allow are said (a debug build logs them): their names, never a value. In both hosts. */
class KeliverRouteKeysTest {
  private val said = mutableListOf<String>()

  @AfterTest fun quiet() {
    KeliverRoute.onDropped = null
  }

  private fun leftOut(query: String): String? {
    said.clear()
    KeliverRoute.onDropped = { said += it }
    KeliverRoute.from("example://orders/42$query", setOf("tab"), setOf("example"))
    return said.singleOrNull()?.removePrefix("query keys of a link were left out, because allowedQueryKeys does not have them: ")
  }

  @Test fun theKeysThatAreNotAllowedAreNamed() {
    assertEquals("token, utm_source", leftOut("?tab=items&token=secret&utm_source=x&token=again"))
    assertEquals(null, leftOut("?tab=items&tab=again"))
    assertEquals(null, leftOut(""))
  }

  /** A stranger can send the link: no control characters, no long text and no long list in the log. */
  @Test fun aStrangersKeysAreBounded() {
    assertEquals("a.b-c_1, 4 more", leftOut("?a.b-c_1&x%0Ay=1&${"k".repeat(41)}=1&caf%C3%A9=1&=v"))
    assertEquals("k1, k2, k3, k4, k5, 995 more", leftOut("?" + (1..1000).joinToString("&") { "k$it=secret" }))
    assertEquals("1 more", leftOut("?a%20secret"))
  }

  /** The link that opened the app comes before the host that logs it. */
  @Test fun theKeysOfTheLinkThatOpenedTheAppAreKeptForTheHost() {
    KeliverRoute.onDropped = {}
    KeliverRoute.onDropped = null
    KeliverRoute.from("example://orders/42?token=secret", setOf("tab"), setOf("example"))
    KeliverRoute.onDropped = { said += it }
    assertEquals(listOf("query keys of a link were left out, because allowedQueryKeys does not have them: token"), said.toList())
  }
}
