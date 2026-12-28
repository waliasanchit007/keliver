package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** One host per process (KeliverHost.kt, claimHost): for one key, and for another. */
class HostClaimTest {
  @Test
  fun aSecondHostForTheSameKeyIsRefused() {
    val claimed = mutableSetOf<String>()
    claimHost(claimed, "keliver-production-aaaa")
    val e = assertFailsWith<IllegalStateException> { claimHost(claimed, "keliver-production-aaaa") }
    assertTrue("already exists in this process" in e.message.orEmpty(), e.message)
  }

  @Test
  fun aSecondHostForAnotherKeyIsRefusedTooForItWouldShareTheGuestsDatabase() {
    val claimed = mutableSetOf<String>()
    claimHost(claimed, "keliver-production-aaaa")
    val e = assertFailsWith<IllegalStateException> { claimHost(claimed, "keliver-production-bbbb") }
    assertTrue("share the guests' database and storage" in e.message.orEmpty(), e.message)
    assertEquals(setOf("keliver-production-aaaa"), claimed)
  }
}
