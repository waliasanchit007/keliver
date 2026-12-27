package @@PACKAGE@@

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The record of the last good release (LastGoodRecord.kt), with the process killed at every moment it can be. */
class LastGoodRecordTest {
  /** The user defaults: one value at a time, in the order given. [writesLeft]: how many more reach them before the process is killed. */
  private class Defaults(val values: MutableMap<String, String> = mutableMapOf(), var writesLeft: Int = Int.MAX_VALUE) : CrashStore {
    override fun read(key: String): String? = values[key]

    override fun write(values: Map<String, String?>): Boolean {
      for ((k, v) in values) {
        if (writesLeft-- <= 0) return false
        if (v == null) this.values.remove(k) else this.values[k] = v
      }
      return true
    }

    override fun <T> locked(block: () -> T): T = block()
  }

  private fun release(sequence: Long) =
    LastGoodRecord("https://b.example/bundles/v$sequence/manifest.zipline.json", "sha$sequence", "quickjs-2026", sequence, "digest$sequence")

  private val five = release(5)
  private val six = release(6)

  /** What a host before this record left for [five]. */
  private fun older() = mutableMapOf(
    "lastGoodManifestUrl-$CACHE" to five.manifestUrl,
    "lastGoodManifestSha256-$CACHE" to "sha5",
    "lastGoodEngine-$CACHE" to "quickjs-2026",
    "lastGoodSequence-$CACHE" to "5",
    "lastGoodModuleDigest-$CACHE" to "digest5",
  )

  /** Records [six] over [before], killed after each number of single writes; every start then finds [five] or [six], whole. */
  private fun killedAnywhere(before: Map<String, String>) {
    val found = (0..10).map { writes ->
      val defaults = Defaults(before.toMutableMap(), writesLeft = writes)
      LastGoodRecords(defaults, CACHE).write(six)
      LastGoodRecords(Defaults(defaults.values), CACHE).read()
    }
    assertEquals(five, found.first(), "killed before the first write")
    assertEquals(six, found.last(), "not killed")
    assertTrue(found.all { it == five || it == six }, "$found")
  }

  @Test fun killedWhileItRecordsOverItsOwnRecord() {
    val defaults = Defaults()
    LastGoodRecords(defaults, CACHE).write(five)
    killedAnywhere(defaults.values)
  }

  @Test fun killedWhileItRecordsOverAnOlderHostsParts() = killedAnywhere(older())

  @Test fun anOlderHostsPartsAreReadUntilThisHostRecords() {
    val defaults = Defaults(older())
    assertEquals(five, LastGoodRecords(defaults, CACHE).read())
    assertTrue(LastGoodRecords(defaults, CACHE).write(six))
    assertEquals(six, LastGoodRecords(defaults, CACHE).read())
    assertEquals(setOf("lastGoodRecord-$CACHE"), defaults.values.keys)
  }

  @Test fun partsThatWereNeverRecordedStayAbsent() {
    val bare = LastGoodRecord("https://b.example/manifest.zipline.json", null, null, null, null)
    val defaults = Defaults(mutableMapOf("lastGoodManifestUrl-$CACHE" to bare.manifestUrl))
    assertEquals(bare, LastGoodRecords(defaults, CACHE).read())
    LastGoodRecords(defaults, CACHE).write(bare)
    assertEquals(bare, LastGoodRecords(defaults, CACHE).read())
  }

  @Test fun nothingAndAnUnreadableRecordAreNone() {
    assertNull(LastGoodRecords(Defaults(), CACHE).read())
    for (text in listOf("", "1", "2\n5\n\n\n\nhttps://b.example/m", "1\nx\n\n\n\nhttps://b.example/m", "1\n5\n\n\n\n")) {
      assertNull(LastGoodRecord.decode(text), text)
    }
  }

  private companion object {
    const val CACHE = "keliver-production-abcd"
  }
}
