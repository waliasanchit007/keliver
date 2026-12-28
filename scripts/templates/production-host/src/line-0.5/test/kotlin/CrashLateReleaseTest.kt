package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Crash rollback of a release that loaded late, for the next start (EarlyStart.kt; the rest of it: CrashRollbackTest). */
class CrashLateReleaseTest {
  private class MemoryStore : CrashStore {
    val values = mutableMapOf<String, String>()

    override fun read(key: String): String? = values[key]

    override fun write(values: Map<String, String?>): Boolean {
      values.forEach { (k, v) -> if (v == null) this.values.remove(k) else this.values[k] = v }
      return true
    }

    override fun <T> locked(block: () -> T): T = block()
  }

  private val store = MemoryStore()
  private val guard = CrashGuard(store, "keliver-production-abcd").apply { screens(true) }

  private fun kept(sequence: Long) =
    KeptBundle(sequence, "https://b.example/bundles/v$sequence/manifest.zipline.json", """{"metadata":{"keliver.sequence":"$sequence"},"modules":{}}""")

  private fun fromNetwork(sequence: Long) = kept(sequence).let { guard.loaded(sequence, it.manifestUrl, it.manifest) }

  /** [sequence] starts from the phone's cache, which hands no manifest over. */
  private fun startsFromTheCache(sequence: Long) {
    guard.loadStarting(sequence)
    guard.loaded(sequence, null, null)
    guard.windowOpened(sequence)
  }

  /** [sequence], newer than all others, fails until it is set aside. */
  private fun isSetAside(sequence: Long) {
    guard.loadStarting(sequence)
    repeat(DEFAULT_CRASH_THRESHOLD) { guard.failed(sequence, CrashKind.EXCEPTION) }
    assertEquals(sequence, guard.setAside())
  }

  @Test fun aReleaseThatLoadedLateBesideOneOnTrialCanBeGoneBackTo() {
    startsFromTheCache(5)
    fromNetwork(6) // late: for the next start
    assertEquals(5, guard.ledger().trial, "the trial is the shown one's")
    startsFromTheCache(6)
    assertTrue(guard.healthy(6))
    isSetAside(7)
    assertEquals(kept(6), guard.rollbackTo(floor = 7))
  }

  @Test fun theShownOneStartingAgainKeepsTheLateOnesManifest() {
    startsFromTheCache(5)
    fromNetwork(6)
    startsFromTheCache(5) // the next start could not be 6's
    startsFromTheCache(6)
    assertTrue(guard.healthy(6))
    isSetAside(7)
    assertEquals(kept(6), guard.rollbackTo(floor = 7))
  }

  @Test fun aLateReleaseThatNeverRanIsNotGoneBackTo() {
    startsFromTheCache(5)
    fromNetwork(6)
    startsFromTheCache(7)
    assertTrue(guard.healthy(7)) // from the cache only: there is no manifest of 7
    isSetAside(8)
    assertNull(guard.rollbackTo(floor = 8))
    assertTrue(store.values.keys.none { "crashLate" in it }, "an older one's manifest is not left behind")
  }

  /** 5 ran well from the network and is kept; 6 ran too and was set aside, so the floor is 6. */
  private fun fiveIsKeptAndSixSetAside() {
    guard.loadStarting(5)
    fromNetwork(5)
    guard.windowOpened(5)
    assertTrue(guard.healthy(5))
    isSetAside(6)
  }

  @Test fun aNamedReleaseThatDoesNotLoadDuringCrashRollbackLeavesTheKeptOne() {
    fiveIsKeptAndSixSetAside()
    // The recorded release is the one that was set aside: the floor's checker refuses it.
    assertEquals(kept(5), guard.fallBackTo(floor = 6, recorded = 6))
    // Nothing recorded (another engine's, say), or it was tried and failed; or its sequence is not known.
    assertEquals(kept(5), guard.fallBackTo(floor = 6, recorded = null))
  }

  @Test fun aRecordedReleaseNewerThanTheOneSetAsideIsTriedFirst() {
    fiveIsKeptAndSixSetAside()
    assertNull(guard.fallBackTo(floor = 6, recorded = 7))
  }

  @Test fun withoutCrashRollbackTheFallBackIsTheRecordedReleaseAsEver() {
    guard.loadStarting(5)
    fromNetwork(5)
    guard.windowOpened(5)
    assertTrue(guard.healthy(5))
    assertNull(guard.fallBackTo(floor = 5, recorded = 5))
    assertNull(guard.fallBackTo(floor = 5, recorded = null))
  }

  @Test fun anOlderReleaseAndOneSetAsideAreNotKept() {
    startsFromTheCache(5)
    assertTrue(guard.healthy(5))
    isSetAside(7)
    fromNetwork(4)
    fromNetwork(7)
    assertTrue(store.values.keys.none { "crashLate" in it })
  }
}
