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

  /** Records [six] over [before], killed after each number of single writes; every start then finds [had] or [six], whole. */
  private fun killedAnywhere(before: Map<String, String>, had: LastGoodRecord = five) {
    val found = (0..20).map { writes ->
      val defaults = Defaults(before.toMutableMap(), writesLeft = writes)
      LastGoodRecords(defaults, CACHE).write(six)
      LastGoodRecords(Defaults(defaults.values), CACHE).read()
    }
    assertEquals(had, found.first(), "killed before the first write")
    assertEquals(six, found.last(), "not killed")
    assertTrue(found.all { it == had || it == six }, "$found")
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
    assertEquals(setOf("lastGoodRecord-$CACHE", "lastGoodManifestUrl-$CACHE"), defaults.values.keys)
  }

  /** The app goes back to a version with an older host, which knows the URL's name only, and then on to this one again. */
  @Test fun anOlderHostAfterThisOneFindsTheReleaseAndItsOwnIsTheNewer() {
    val defaults = Defaults()
    LastGoodRecords(defaults, CACHE).write(six)
    assertEquals(six.manifestUrl, defaults.values["lastGoodManifestUrl-$CACHE"])
    // It loads nothing new, or the same release: the record stays, whole.
    defaults.values["lastGoodManifestUrl-$CACHE"] = six.manifestUrl
    assertEquals(six, LastGoodRecords(defaults, CACHE).read())
    // It loads another one, here a lower sequence (the server took the newest back): newer than the record, and nothing of the record is in it.
    defaults.values["lastGoodManifestUrl-$CACHE"] = five.manifestUrl
    val older = LastGoodRecord(five.manifestUrl, null, null, null, null)
    assertEquals(older, LastGoodRecords(defaults, CACHE).read())
    killedAnywhere(defaults.values, older)
  }

  /** The same with a host that wrote all five names. */
  @Test fun anOlderHostsPartsBesideARecordAreTheNewer() {
    val defaults = Defaults()
    LastGoodRecords(defaults, CACHE).write(release(7))
    defaults.values += older()
    assertEquals(five, LastGoodRecords(defaults, CACHE).read())
    killedAnywhere(defaults.values)
  }

  @Test fun anInstallWithoutTheUrlsNameKeepsItsRecord() {
    val defaults = Defaults()
    LastGoodRecords(defaults, CACHE).write(five)
    defaults.values.remove("lastGoodManifestUrl-$CACHE")
    assertEquals(five, LastGoodRecords(defaults, CACHE).read())
    killedAnywhere(defaults.values)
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
