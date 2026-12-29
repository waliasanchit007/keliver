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

  @Test
  fun onlyTheMainProcessHasAHost() {
    val claimed = mutableSetOf<String>()
    val e = assertFailsWith<IllegalStateException> { claimHost(claimed, "keliver-production-aaaa", "com.example:push", "com.example") }
    assertTrue("the app's main process (com.example), and this is com.example:push" in e.message.orEmpty(), e.message)
    assertEquals(emptySet(), claimed)
    // The one the manifest declares, whatever its name; and one whose name cannot be read.
    claimHost(claimed, "keliver-production-aaaa", "com.example:ui", "com.example:ui")
    claimHost(mutableSetOf(), "keliver-production-aaaa", null, "com.example")
  }

  /** The crash record's question to the system: how did the process end that set the marker? */
  @Test
  fun anExitRecordedWithAClockThatWasSetBackIsStillFound() {
    fun found(markedAt: Long, vararg newestFirst: Long) = exitOfTheMarked(newestFirst.toList(), markedAt) { it }
    assertEquals(1_200, found(markedAt = 1_000, 1_200, 400))
    assertEquals(300, found(markedAt = 1_000, 300, 200)) // set back by the time it ended
    assertEquals(null, found(markedAt = 1_000))
  }
}
