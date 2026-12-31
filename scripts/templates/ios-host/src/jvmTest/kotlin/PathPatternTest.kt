package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Which requests a rule allows. The Android and the iOS host have this same file. */
class PathPatternTest {
  private fun rule(path: String) = RequestPolicy.Rule("GET", path)

  @Test fun aVariableIsExactlyOnePart() {
    val order = rule("orders/{id}")
    for (path in listOf("orders/123", "/orders/123/", "orders//123")) assertTrue(order.allows("GET", path), path)
    for (path in listOf("orders", "orders/", "orders//", "orders/1/2", "orders/1/cancel", "x/orders/1", "order/1", "")) {
      assertFalse(order.allows("GET", path), path)
    }
    val cancel = RequestPolicy.Rule("POST", "orders/{id}/cancel")
    assertTrue(cancel.allows("POST", "orders/123/cancel"))
    // An empty part is dropped before the comparison, as it is before sending: "orders//cancel" is "orders/cancel".
    for (path in listOf("orders//cancel", "orders/cancel", "orders/123", "orders/1/2/cancel", "orders/1/Cancel")) {
      assertFalse(cancel.allows("POST", path), path)
    }
    assertFalse(cancel.allows("GET", "orders/123/cancel"))
    val two = rule("{shop}/orders/{id}")
    assertTrue(two.allows("GET", "north/orders/7"))
    assertFalse(two.allows("GET", "north/items/7"))
  }

  @Test fun aValueIsPlainText() {
    val order = rule("orders/{id}")
    for (value in listOf("0", "123", "a", "A-1_b.c~d", "6f9619ff-8b86-d011-b42d-00cf4fc964ff", "a..b", ".a", "v1.", "-", "~")) {
      assertTrue(order.allows("GET", "orders/$value"), value)
    }
    val refused = listOf(
      // Dots alone.
      ".", "..", "...",
      // Percent-encoded once, twice, or badly.
      "%2F", "1%2Fadmin", "%2e%2e", "%2E", "%252F", "%25", "%", "%00", "a%20b",
      // What some servers cut a path at, or read as a separator.
      ";", "1;admin", "..;", ".;x", "1;v=2", "\\", "..\\admin", "1?x=1", "?", "1#a", "#",
      " ", "1 ", "a b", "+", "a+b", "a:b", "a@b", "a,b", "a=b", "a&b", "$", "*", "'", "\"", "(1)", "{id}", "{", "<1>", "|",
      // Control and invisible characters.
      "\u0000", "1\n", "\r\n", "\t", "\u007F", "\u0085", "\u200B", "\uFEFF",
      // Not ASCII: letters, a digit of another script, full-width forms of . / and 1, a surrogate pair and half of one.
      "\u00E9", "e\u0301", "\u0661", "\uFF0E\uFF0E", "\uFF0F", "\uFF11", "\u2024", "\uD83D\uDE00", "\uD83D",
    )
    for (value in refused) assertFalse(order.allows("GET", "orders/$value"), "orders/$value")
  }

  @Test fun anExactRuleIsComparedAsText() {
    assertTrue(rule("/orders//recent/").allows("GET", "orders/recent"))
    for (path in listOf("orders/Recent", "orders/recent2", "orders", "orders/%72ecent")) {
      assertFalse(rule("orders/recent").allows("GET", path), path)
    }
    // Characters a variable refuses are allowed, as before, where the rule itself has them.
    for (path in listOf("a:b/c d", "100%", "\u00E9", "*", "orders/*", "[0-9]+")) assertTrue(rule(path).allows("GET", path), path)
    // Nothing but {name} is a pattern.
    for (path in listOf("orders/*", "orders/**", "orders/.*", "orders/:id", "orders/[0-9]+")) {
      assertFalse(rule(path).allows("GET", "orders/1"), path)
    }
  }

  @Test fun aPathThatReallyHoldsABraceHasAnExactRule() {
    val exact = RequestPolicy.Rule.exact("get", "/orders/{id}/")
    assertTrue(exact.allows("GET", "orders/{id}"))
    assertFalse(exact.allows("GET", "orders/123"))
    assertTrue(RequestPolicy.Rule.exact("GET", "a{b").allows("GET", "a{b"))
    assertEquals("GET /orders/{id}", exact.toString())
    // The two read the same, and are not the same rule.
    assertFalse(rule("orders/{id}").allows("GET", "orders/{id}"))
    assertFalse(exact == rule("orders/{id}"))
    assertEquals(2, setOf(exact, rule("orders/{id}"), rule("/orders/{id}")).size)
    assertEquals(RequestPolicy.Rule.exact("GET", "orders"), rule("orders"))
  }

  @Test fun aMalformedVariableFailsWhenTheRuleIsMadeAndIsNamed() {
    val bad = listOf(
      "{}", "{id", "id}", "}{", "{{id}}", "{id}}", "a{id}", "{id}a", "{id}.json", "{a}{b}", "{a}-{b}", "{id?}", "{id*}", "{*}", "{...}",
      "{id:[0-9]+}", "{i d}", "{ id }", "{a-b}", "{\u00E9}", "{id}?x=1",
    )
    for (part in bad) {
      val e = assertFailsWith<IllegalArgumentException>(part) { RequestPolicy.Rule("get", "orders/$part/cancel") }
      assertTrue("RequestPolicy.Rule GET /orders/$part/cancel: '$part' is not a variable" in e.message.orEmpty(), e.message)
    }
    assertFailsWith<IllegalArgumentException> { rule("orders/{a/b}") }
    for (name in listOf("{id}", "{order_id}", "{orderId2}", "{2}", "{_}")) {
      assertTrue(rule("orders/$name").allows("GET", "orders/1"), name)
    }
  }
}
