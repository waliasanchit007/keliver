package @@PACKAGE@@

import android.content.SharedPreferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The record of the last good release (LastGoodStore.kt), also after an app went back to a version with an older host. */
class LastGoodStoreTest {
  private val name = "keliver-production-0123456789abcdef"
  private val prefs = MemoryPreferences()
  private val newer = "https://bundles.example.com/9/manifest.zipline.json"
  private val older = "https://bundles.example.com/7/manifest.zipline.json"
  private val sha = "a".repeat(64)
  private val q2026 = "quickjs-2026"

  private fun record(engine: String = DEFAULT_ENGINE) = prefs.writeLastGood(name, newer, sha, engine, LoadedRelease(9, "digest"))

  /** What every host before the parts writes. */
  private fun olderHostLoads(url: String) = prefs.edit().putString(lastGoodKey(name), url).apply()

  private fun parts() = listOf(lastGoodShaKey(name), lastGoodEngineKey(name), lastGoodSequenceKey(name), lastGoodModuleDigestKey(name)).map { prefs.all[it] }

  /** What a start of a host of [engine] has stored, read as KeliverHost.kt reads it. */
  private fun stored(engine: String): String? {
    prefs.dropForeignLastGoodParts(name)
    return lastGoodForEngine(prefs.getString(lastGoodKey(name), null), prefs.getString(lastGoodEngineKey(name), null), engine)
  }

  private fun start(policy: KeliverStartPolicy, stored: String?, floor: Long) = chooseStart(
    StartFacts(
      EffectiveStartPolicy(policy, "test"), cached = stored != null, crashRollback = false, channel = "stable", checkedChannel = "stable",
      newestSeen = null, floor = floor, storedSequence = if (prefs.contains(lastGoodSequenceKey(name))) prefs.getLong(lastGoodSequenceKey(name), 0) else null,
    ),
  ).mode

  @Test
  fun aRecordOfThisHostIsReadWholeAtEveryStart() {
    assertTrue(record())
    repeat(2) {
      assertEquals(newer, stored(DEFAULT_ENGINE))
      assertEquals(listOf<Any?>(sha, DEFAULT_ENGINE, 9L, "digest"), parts())
    }
    assertEquals(1, prefs.commits, "a start writes nothing when the record is its own")
  }

  @Test
  fun anOlderHostsReleaseHasNoneOfTheRecordsParts() {
    record()
    olderHostLoads(older)
    prefs.commits = 0
    assertEquals(older, stored(DEFAULT_ENGINE))
    assertEquals(listOf<Any?>(null, null, null, null), parts())
    assertEquals(1, prefs.commits, "removed in one edit")
    assertEquals(older, stored(DEFAULT_ENGINE))
    assertEquals(1, prefs.commits, "and only once")
  }

  /** The record's sequence 9 has not run here (the floor is 7), but the older host's release has: each policy starts as it is set. */
  @Test
  fun eachStartPolicyGoesByTheOlderHostsRelease() {
    for (policy in KeliverStartPolicy.entries) {
      record()
      assertEquals(KeliverStartPolicy.NETWORK_FIRST, start(policy, stored(DEFAULT_ENGINE), floor = 7), "$policy: its own record")
      olderHostLoads(older)
      assertEquals(policy, start(policy, stored(DEFAULT_ENGINE), floor = 7), "$policy")
    }
  }

  /** A parallel start confirms, and a cache-first one pins, the sha256 recorded for the stored release: here none is. */
  @Test
  fun theRecordsSha256IsNotHeldAgainstTheOlderHostsRelease() {
    record()
    olderHostLoads(older)
    val url = checkNotNull(stored(DEFAULT_ENGINE))
    val sha256 = prefs.getString(lastGoodShaKey(name), null)
    assertNull(sha256)
    val (step, why) = afterParallelLookup(older, "b".repeat(64), url, sha256)
    assertEquals(ParallelStep.LOAD_NAMED, step)
    assertTrue("no sha256 is recorded" in why, why)
  }

  /** A release of an older host is one for its engine, which a host of another engine cannot run: nothing is stored, under every policy. */
  @Test
  fun theRecordsEngineIsNotTakenForTheOlderHosts() {
    record(q2026)
    assertEquals(newer, stored(q2026))
    olderHostLoads(older)
    val stored = stored(q2026)
    assertNull(stored)
    for (policy in KeliverStartPolicy.entries) assertEquals(KeliverStartPolicy.NETWORK_FIRST, start(policy, stored, floor = 7), "$policy")
  }

  @Test
  fun aFirstUpdateFromAnOlderHostAndAFreshInstallWriteNothing() {
    assertNull(stored(DEFAULT_ENGINE))
    olderHostLoads(older)
    assertEquals(older, stored(DEFAULT_ENGINE))
    assertEquals(0, prefs.commits)
  }

  /** A host built between the parts and the record's URL (none was released) wrote the parts alone: they are taken for another host's. */
  @Test
  fun partsWithoutTheUrlTheyWereRecordedForAreRemoved() {
    olderHostLoads(newer)
    prefs.edit().putString(lastGoodShaKey(name), sha).putString(lastGoodEngineKey(name), q2026).putLong(lastGoodSequenceKey(name), 9).apply()
    assertNull(stored(q2026), "a start from the network")
    assertEquals(listOf<Any?>(null, null, null, null), parts())
    assertEquals(newer, stored(DEFAULT_ENGINE))
    assertEquals(1, prefs.commits)
  }

  @Test
  fun theNextReleaseFromTheNetworkIsRecordedWhole() {
    record()
    olderHostLoads(older)
    stored(DEFAULT_ENGINE)
    prefs.writeLastGood(name, newer, null, DEFAULT_ENGINE, LoadedRelease(null, "next"))
    assertEquals(newer, stored(DEFAULT_ENGINE))
    assertEquals(listOf<Any?>(null, DEFAULT_ENGINE, null, "next"), parts())
  }
}

/** Preferences in memory; [commits] counts the edits that were committed. */
private class MemoryPreferences : SharedPreferences {
  private val values = mutableMapOf<String, Any?>()
  var commits = 0

  override fun getAll(): MutableMap<String, *> = values.toMutableMap()
  override fun contains(key: String) = key in values
  override fun getString(key: String, defValue: String?) = values[key] as String? ?: defValue
  override fun getStringSet(key: String, defValues: MutableSet<String>?) = error("not used")
  override fun getInt(key: String, defValue: Int) = values[key] as Int? ?: defValue
  override fun getLong(key: String, defValue: Long) = values[key] as Long? ?: defValue
  override fun getFloat(key: String, defValue: Float) = values[key] as Float? ?: defValue
  override fun getBoolean(key: String, defValue: Boolean) = values[key] as Boolean? ?: defValue
  override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
  override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

  override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
    private val changes = mutableListOf<() -> Unit>()

    private fun change(block: () -> Unit) = apply { changes += block }

    override fun putString(key: String, value: String?) = change { if (value == null) values.remove(key) else values[key] = value }
    override fun putStringSet(key: String, value: MutableSet<String>?) = error("not used")
    override fun putInt(key: String, value: Int) = change { values[key] = value }
    override fun putLong(key: String, value: Long) = change { values[key] = value }
    override fun putFloat(key: String, value: Float) = change { values[key] = value }
    override fun putBoolean(key: String, value: Boolean) = change { values[key] = value }
    override fun remove(key: String) = change { values.remove(key) }
    override fun clear() = change { values.clear() }

    override fun commit(): Boolean {
      changes.forEach { it() }
      commits++
      return true
    }

    override fun apply() = changes.forEach { it() }
  }
}
